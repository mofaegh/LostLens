package com.mofaegh.lostlens.camera

import android.graphics.Color
import android.graphics.Rect
import android.graphics.RectF
import android.util.Log
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import java.util.Locale
import kotlin.math.abs
import kotlin.math.min

class FrameAnalyzer(
    private val selectedColorName: String?,
    private val selectedColorArgb: Int?,
    private val onDetectionResult: (ColorDetectionResult) -> Unit
) : ImageAnalysis.Analyzer {

    private var frameCount = 0

    private val targetHsv: FloatArray? =
        selectedColorArgb?.let { argb ->
            FloatArray(3).also { hsv ->
                Color.colorToHSV(argb, hsv)
            }
        }

    override fun analyze(image: ImageProxy) {

        try {
            frameCount++

            val target = targetHsv ?: return

            /*
             * We don't need to perform the heavier region analysis
             * on every camera frame.
             */
            if (frameCount % ANALYZE_EVERY_N_FRAMES != 0) {
                return
            }

            val plane = image.planes.firstOrNull()
                ?: return

            val buffer = plane.buffer

            val pixelStride = plane.pixelStride
            val rowStride = plane.rowStride
            val bufferStart = buffer.position()

            val cropRect = image.cropRect

            val cropWidth = cropRect.width()
            val cropHeight = cropRect.height()

            /*
             * A sampled binary mask.
             *
             * true  = this sampled pixel matches target color
             * false = it does not
             */
            val gridWidth =
                (cropWidth + SAMPLE_STEP - 1) / SAMPLE_STEP

            val gridHeight =
                (cropHeight + SAMPLE_STEP - 1) / SAMPLE_STEP

            val colorMask =
                BooleanArray(gridWidth * gridHeight)

            var matchedPixels = 0
            var sampledPixels = 0

            val pixelHsv = FloatArray(3)

            for (gridY in 0 until gridHeight) {

                val y =
                    cropRect.top +
                            gridY * SAMPLE_STEP

                if (y >= cropRect.bottom) {
                    continue
                }

                val rowOffset =
                    bufferStart +
                            (y * rowStride)

                for (gridX in 0 until gridWidth) {

                    val x =
                        cropRect.left +
                                gridX * SAMPLE_STEP

                    if (x >= cropRect.right) {
                        continue
                    }

                    val pixelOffset =
                        rowOffset +
                                (x * pixelStride)

                    if (pixelOffset + 3 >= buffer.limit()) {
                        continue
                    }

                    /*
                     * CameraX RGBA_8888:
                     *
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

                    val isMatch =
                        isColorMatch(
                            pixelHsv = pixelHsv,
                            targetHsv = target
                        )

                    if (isMatch) {

                        colorMask[
                            gridY * gridWidth + gridX
                        ] = true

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
             * Find the largest connected group
             * of matching pixels.
             */
            val largestRegion =
                findLargestConnectedRegion(
                    mask = colorMask,
                    width = gridWidth,
                    height = gridHeight
                )

            val boundingBox =
                if (
                    largestRegion != null &&
                    largestRegion.pixelCount >= MIN_REGION_SAMPLES
                ) {

                    RectF(
                        cropRect.left +
                                largestRegion.minX *
                                SAMPLE_STEP.toFloat(),

                        cropRect.top +
                                largestRegion.minY *
                                SAMPLE_STEP.toFloat(),

                        min(
                            cropRect.right.toFloat(),
                            cropRect.left +
                                    (largestRegion.maxX + 1) *
                                    SAMPLE_STEP.toFloat()
                        ),

                        min(
                            cropRect.bottom.toFloat(),
                            cropRect.top +
                                    (largestRegion.maxY + 1) *
                                    SAMPLE_STEP.toFloat()
                        )
                    )

                } else {

                    null
                }

            val result =
                ColorDetectionResult(
                    matchPercent = matchPercent,
                    boundingBox = boundingBox,
                    cropRect = Rect(cropRect),
                    rotationDegrees =
                        image.imageInfo.rotationDegrees
                )

            onDetectionResult(result)

            if (frameCount % 15 == 0) {

                Log.d(
                    TAG,
                    """
                    Target: ${selectedColorName ?: "None"}
                    Color match: ${
                        String.format(
                            Locale.US,
                            "%.2f",
                            matchPercent
                        )
                    }%

                    Largest region samples:
                    ${largestRegion?.pixelCount ?: 0}

                    Bounding box:
                    ${boundingBox ?: "None"}

                    Rotation:
                    ${image.imageInfo.rotationDegrees}°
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

            image.close()
        }
    }

    private fun findLargestConnectedRegion(
        mask: BooleanArray,
        width: Int,
        height: Int
    ): Region? {

        if (width <= 0 || height <= 0) {
            return null
        }

        val visited =
            BooleanArray(mask.size)

        val queue =
            IntArray(mask.size)

        var bestRegion: Region? = null

        for (startIndex in mask.indices) {

            if (
                !mask[startIndex] ||
                visited[startIndex]
            ) {
                continue
            }

            var queueStart = 0
            var queueEnd = 0

            queue[queueEnd++] =
                startIndex

            visited[startIndex] =
                true

            var pixelCount = 0

            var minX = width
            var minY = height
            var maxX = 0
            var maxY = 0

            while (queueStart < queueEnd) {

                val index =
                    queue[queueStart++]

                val x =
                    index % width

                val y =
                    index / width

                pixelCount++

                if (x < minX) minX = x
                if (x > maxX) maxX = x

                if (y < minY) minY = y
                if (y > maxY) maxY = y

                /*
                 * 8-connected neighborhood.
                 *
                 * Diagonal pixels are considered
                 * part of the same region too.
                 */
                for (dy in -1..1) {

                    for (dx in -1..1) {

                        if (dx == 0 && dy == 0) {
                            continue
                        }

                        val nextX =
                            x + dx

                        val nextY =
                            y + dy

                        if (
                            nextX !in 0 until width ||
                            nextY !in 0 until height
                        ) {
                            continue
                        }

                        val nextIndex =
                            nextY * width +
                                    nextX

                        if (
                            mask[nextIndex] &&
                            !visited[nextIndex]
                        ) {

                            visited[nextIndex] =
                                true

                            queue[queueEnd++] =
                                nextIndex
                        }
                    }
                }
            }

            val region =
                Region(
                    pixelCount = pixelCount,
                    minX = minX,
                    minY = minY,
                    maxX = maxX,
                    maxY = maxY
                )

            if (
                bestRegion == null ||
                region.pixelCount >
                bestRegion.pixelCount
            ) {
                bestRegion = region
            }
        }

        return bestRegion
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
         * Hue has little meaning for
         * white, gray and black.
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
                        pixelValue -
                                targetValue
                    ) < 0.30f
        }

        val rawHueDistance =
            abs(
                pixelHue -
                        targetHue
            )

        /*
         * Hue is circular.
         *
         * 359° and 1° are only
         * two degrees apart.
         */
        val hueDistance =
            min(
                rawHueDistance,
                360f -
                        rawHueDistance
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

    private data class Region(
        val pixelCount: Int,
        val minX: Int,
        val minY: Int,
        val maxX: Int,
        val maxY: Int
    )

    companion object {

        const val TAG =
            "LostLensFrame"

        const val SAMPLE_STEP =
            4

        const val ANALYZE_EVERY_N_FRAMES =
            3

        const val MIN_REGION_SAMPLES =
            12
    }
}