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
                Color.colorToHSV(
                    argb,
                    hsv
                )
            }
        }

    override fun analyze(image: ImageProxy) {

        try {

            frameCount++

            val target = targetHsv
                ?: return

            /*
             * Region analysis is heavier than our previous
             * percentage-only calculation, so we do not
             * process every camera frame.
             */
            if (
                frameCount % ANALYZE_EVERY_N_FRAMES != 0
            ) {
                return
            }

            val plane = image.planes.firstOrNull()
                ?: return

            val buffer = plane.buffer

            val pixelStride = plane.pixelStride
            val rowStride = plane.rowStride
            val bufferStart = buffer.position()

            /*
             * CameraX ViewPort can set a crop rect
             * so Preview and ImageAnalysis represent
             * the same visible part of the camera sensor.
             */
            val cropRect = image.cropRect

            val cropWidth = cropRect.width()
            val cropHeight = cropRect.height()

            if (
                cropWidth <= 0 ||
                cropHeight <= 0
            ) {
                return
            }

            /*
             * We create a smaller sampled mask instead
             * of analyzing every single pixel.
             *
             * Each cell represents one sampled pixel
             * from the camera frame.
             */
            val gridWidth =
                (cropWidth + SAMPLE_STEP - 1) /
                        SAMPLE_STEP

            val gridHeight =
                (cropHeight + SAMPLE_STEP - 1) /
                        SAMPLE_STEP

            val colorMask =
                BooleanArray(
                    gridWidth * gridHeight
                )

            var matchedPixels = 0
            var sampledPixels = 0

            val pixelHsv =
                FloatArray(3)

            /*
             * Build the binary color mask.
             */
            for (
            gridY in 0 until gridHeight
            ) {

                val y =
                    cropRect.top +
                            gridY * SAMPLE_STEP

                if (y >= cropRect.bottom) {
                    continue
                }

                val rowOffset =
                    bufferStart +
                            y * rowStride

                for (
                gridX in 0 until gridWidth
                ) {

                    val x =
                        cropRect.left +
                                gridX * SAMPLE_STEP

                    if (x >= cropRect.right) {
                        continue
                    }

                    val pixelOffset =
                        rowOffset +
                                x * pixelStride

                    if (
                        pixelOffset + 3 >=
                        buffer.limit()
                    ) {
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
                        buffer.get(
                            pixelOffset
                        ).toInt() and 0xFF

                    val green =
                        buffer.get(
                            pixelOffset + 1
                        ).toInt() and 0xFF

                    val blue =
                        buffer.get(
                            pixelOffset + 2
                        ).toInt() and 0xFF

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
                            gridY * gridWidth +
                                    gridX
                        ] = true

                        matchedPixels++
                    }

                    sampledPixels++
                }
            }

            /*
             * Percentage of sampled pixels matching
             * the selected target color.
             */
            val matchPercent =
                if (sampledPixels > 0) {

                    matchedPixels.toFloat() /
                            sampledPixels.toFloat() *
                            100f

                } else {

                    0f
                }

            /*
             * Find the largest continuous region
             * in our binary color mask.
             */
            val largestRegion =
                findLargestConnectedRegion(
                    mask = colorMask,
                    width = gridWidth,
                    height = gridHeight
                )

            /*
             * Convert the sampled-grid region back
             * into ImageAnalysis buffer coordinates.
             *
             * Notice cropRect.left/top are included.
             * This is important because the mapping
             * matrix in SearchScreen works with the
             * original ImageProxy coordinate system.
             */
            val boundingBox =
                if (
                    largestRegion != null &&
                    largestRegion.pixelCount >=
                    MIN_REGION_SAMPLES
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

            /*
             * Occasional diagnostics.
             */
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

                    Crop rect:
                    $cropRect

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

            /*
             * Critical:
             * CameraX requires the ImageProxy
             * to be released after analysis.
             */
            image.close()
        }
    }

    private fun findLargestConnectedRegion(
        mask: BooleanArray,
        width: Int,
        height: Int
    ): Region? {

        if (
            width <= 0 ||
            height <= 0 ||
            mask.isEmpty()
        ) {
            return null
        }

        val visited =
            BooleanArray(
                mask.size
            )

        /*
         * Reused integer queue for flood fill.
         */
        val queue =
            IntArray(
                mask.size
            )

        var bestRegion: Region? = null

        for (
        startIndex in mask.indices
        ) {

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

            /*
             * Flood fill / BFS.
             */
            while (
                queueStart < queueEnd
            ) {

                val index =
                    queue[queueStart++]

                val x =
                    index % width

                val y =
                    index / width

                pixelCount++

                if (x < minX) {
                    minX = x
                }

                if (x > maxX) {
                    maxX = x
                }

                if (y < minY) {
                    minY = y
                }

                if (y > maxY) {
                    maxY = y
                }

                /*
                 * 8-connected neighborhood:
                 * diagonally touching samples can
                 * belong to the same region.
                 */
                for (dy in -1..1) {

                    for (dx in -1..1) {

                        if (
                            dx == 0 &&
                            dy == 0
                        ) {
                            continue
                        }

                        val nextX =
                            x + dx

                        val nextY =
                            y + dy

                        if (
                            nextX !in
                            0 until width ||
                            nextY !in
                            0 until height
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

                bestRegion =
                    region
            }
        }

        return bestRegion
    }

    private fun isColorMatch(
        pixelHsv: FloatArray,
        targetHsv: FloatArray
    ): Boolean {

        val pixelHue =
            pixelHsv[0]

        val pixelSaturation =
            pixelHsv[1]

        val pixelValue =
            pixelHsv[2]

        val targetHue =
            targetHsv[0]

        val targetSaturation =
            targetHsv[1]

        val targetValue =
            targetHsv[2]

        /*
         * Hue is unreliable when saturation
         * is very low, so white/gray/black
         * need special handling.
         */
        if (
            targetSaturation < 0.15f
        ) {

            // White
            if (
                targetValue > 0.80f
            ) {

                return (
                        pixelSaturation < 0.25f &&
                                pixelValue > 0.65f
                        )
            }

            // Black
            if (
                targetValue < 0.25f
            ) {

                return (
                        pixelValue < 0.35f
                        )
            }

            // Gray
            return (
                    pixelSaturation < 0.25f &&
                            abs(
                                pixelValue -
                                        targetValue
                            ) < 0.30f
                    )
        }

        /*
         * Hue is circular:
         *
         * 359° and 1° are only
         * two degrees apart.
         */
        val rawHueDistance =
            abs(
                pixelHue -
                        targetHue
            )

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

        /*
         * Broad tolerance is intentional:
         * lighting can strongly affect the
         * appearance of the real object.
         */
        return (
                hueDistance <= 18f &&
                        saturationDistance <= 0.45f &&
                        valueDistance <= 0.50f
                )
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

        /*
         * Analyze one pixel per 4 x 4 block.
         */
        const val SAMPLE_STEP =
            4

        /*
         * Perform the heavier region analysis
         * every three camera frames.
         */
        const val ANALYZE_EVERY_N_FRAMES =
            3

        /*
         * Reject extremely tiny connected areas.
         */
        const val MIN_REGION_SAMPLES =
            12
    }
}