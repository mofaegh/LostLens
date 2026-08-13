package com.mofaegh.lostlens.camera

import android.graphics.Color
import android.util.Log
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import java.util.Locale
import kotlin.math.abs
import kotlin.math.min

class FrameAnalyzer(
    private val selectedColorName: String?,
    private val selectedColorArgb: Int?,
    private val onColorMatchCalculated: (Float) -> Unit
) : ImageAnalysis.Analyzer {

    private var frameCount = 0

    private val targetHsv: FloatArray? =
        selectedColorArgb?.let { argb ->
            FloatArray(3).also { hsv ->
                Color.colorToHSV(
                    argb,
                    hsv
                )
            }
        }

    override fun analyze(image: ImageProxy) {

        try {
            frameCount++

            val target = targetHsv ?: return

            val plane = image.planes.firstOrNull()
                ?: return

            val buffer = plane.buffer

            val width = image.width
            val height = image.height

            val pixelStride = plane.pixelStride
            val rowStride = plane.rowStride
            val bufferStart = buffer.position()

            var matchedPixels = 0
            var sampledPixels = 0

            /*
             * Sample one pixel from each 4x4 area.
             * This keeps real-time analysis lightweight.
             */
            val sampleStep = 4

            val pixelHsv = FloatArray(3)

            for (y in 0 until height step sampleStep) {

                val rowOffset =
                    bufferStart + (y * rowStride)

                for (x in 0 until width step sampleStep) {

                    val pixelOffset =
                        rowOffset + (x * pixelStride)

                    if (pixelOffset + 3 >= buffer.limit()) {
                        continue
                    }

                    /*
                     * CameraX RGBA_8888:
                     * +0 = Red
                     * +1 = Green
                     * +2 = Blue
                     * +3 = Alpha
                     */
                    val red =
                        buffer.get(pixelOffset)
                            .toInt() and 0xFF

                    val green =
                        buffer.get(pixelOffset + 1)
                            .toInt() and 0xFF

                    val blue =
                        buffer.get(pixelOffset + 2)
                            .toInt() and 0xFF

                    Color.RGBToHSV(
                        red,
                        green,
                        blue,
                        pixelHsv
                    )

                    if (
                        isColorMatch(
                            pixelHsv = pixelHsv,
                            targetHsv = target
                        )
                    ) {
                        matchedPixels++
                    }

                    sampledPixels++
                }
            }

            val matchPercent =
                if (sampledPixels > 0) {

                    matchedPixels.toFloat() /
                            sampledPixels.toFloat() * 100f

                } else {

                    0f
                }

            /*
             * Update UI about 6 times per second
             * instead of on every camera frame.
             */
            if (frameCount % 5 == 0) {
                onColorMatchCalculated(matchPercent)
            }

            /*
             * Keep occasional diagnostics in Logcat.
             */
            if (frameCount % 15 == 0) {

                Log.d(
                    TAG,
                    """
                    Target color: ${selectedColorName ?: "None"}
                    Matched pixels: $matchedPixels
                    Sampled pixels: $sampledPixels
                    Color match: ${
                        String.format(
                            Locale.US,
                            "%.2f",
                            matchPercent
                        )
                    }%
                    """.trimIndent()
                )
            }

        } catch (exception: Exception) {

            Log.e(
                TAG,
                "Frame analysis failed",
                exception
            )

        } finally {

            /*
             * CameraX requires every ImageProxy
             * to be released after analysis.
             */
            image.close()
        }
    }

    private fun isColorMatch(
        pixelHsv: FloatArray,
        targetHsv: FloatArray
    ): Boolean {

        val pixelHue = pixelHsv[0]
        val pixelSaturation = pixelHsv[1]
        val pixelValue = pixelHsv[2]

        val targetHue = targetHsv[0]
        val targetSaturation = targetHsv[1]
        val targetValue = targetHsv[2]

        /*
         * Hue is unreliable for colors with
         * very low saturation.
         */
        if (targetSaturation < 0.15f) {

            // White
            if (targetValue > 0.80f) {
                return pixelSaturation < 0.25f &&
                        pixelValue > 0.65f
            }

            // Black
            if (targetValue < 0.25f) {
                return pixelValue < 0.35f
            }

            // Gray
            return pixelSaturation < 0.25f &&
                    abs(
                        pixelValue - targetValue
                    ) < 0.30f
        }

        val rawHueDistance =
            abs(
                pixelHue - targetHue
            )

        /*
         * Hue is circular:
         * 359° and 1° are only 2° apart.
         */
        val hueDistance =
            min(
                rawHueDistance,
                360f - rawHueDistance
            )

        val saturationDistance =
            abs(
                pixelSaturation -
                        targetSaturation
            )

        val valueDistance =
            abs(
                pixelValue -
                        targetValue
            )

        return hueDistance <= 18f &&
                saturationDistance <= 0.45f &&
                valueDistance <= 0.50f
    }

    companion object {
        const val TAG = "LostLensFrame"
    }
}