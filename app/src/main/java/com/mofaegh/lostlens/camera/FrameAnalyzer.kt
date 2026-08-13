package com.mofaegh.lostlens.camera

import android.graphics.Color
import android.graphics.Rect
import android.graphics.RectF
import android.util.Log
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

class FrameAnalyzer(
    private val selectedColorName: String?,
    private val selectedColorArgb: Int?,
    private val onDetectionResult: (ColorDetectionResult) -> Unit
) : ImageAnalysis.Analyzer {

    private var frameCount = 0

    /*
     * Stabilization state
     */
    private var previousBoundingBox: RectF? = null
    private var missedDetections = 0

    private var smoothedMatchPercent = 0f
    private var hasSmoothedMatchPercent = false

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
             * Region detection is heavier than simple
             * pixel matching, so we do not run it on
             * every camera frame.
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
             * Build a smaller sampled mask.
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
             * Build color mask.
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
                     * CameraX RGBA_8888
                     *
                     * +0 = R
                     * +1 = G
                     * +2 = B
                     * +3 = A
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
             * Raw percentage for this frame.
             */
            val rawMatchPercent =
                if (sampledPixels > 0) {

                    matchedPixels.toFloat() /
                            sampledPixels.toFloat() *
                            100f

                } else {

                    0f
                }

            /*
             * Smooth the displayed percentage too,
             * otherwise it jumps rapidly between frames.
             */
            val stableMatchPercent =
                smoothMatchPercent(
                    rawMatchPercent
                )

            /*
             * Find largest connected color region.
             */
            val largestRegion =
                findLargestConnectedRegion(
                    mask = colorMask,
                    width = gridWidth,
                    height = gridHeight
                )

            /*
             * Raw bounding box generated from
             * the current analysis frame.
             */
            val rawBoundingBox =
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

            /*
             * Stabilized bounding box.
             */
            val stableBoundingBox =
                stabilizeBoundingBox(
                    rawBoundingBox
                )

            val result =
                ColorDetectionResult(
                    matchPercent =
                        stableMatchPercent,

                    boundingBox =
                        stableBoundingBox,

                    cropRect =
                        Rect(cropRect),

                    rotationDegrees =
                        image.imageInfo.rotationDegrees
                )

            onDetectionResult(result)

            /*
             * Diagnostics.
             */
            if (
                frameCount % LOG_EVERY_N_FRAMES == 0
            ) {

                Log.d(
                    TAG,
                    """
                    Target:
                    ${selectedColorName ?: "None"}

                    Raw match:
                    ${
                        String.format(
                            Locale.US,
                            "%.2f",
                            rawMatchPercent
                        )
                    }%

                    Smoothed match:
                    ${
                        String.format(
                            Locale.US,
                            "%.2f",
                            stableMatchPercent
                        )
                    }%

                    Largest region samples:
                    ${largestRegion?.pixelCount ?: 0}

                    Raw bounding box:
                    ${rawBoundingBox ?: "None"}

                    Stable bounding box:
                    ${stableBoundingBox ?: "None"}

                    Missed detections:
                    $missedDetections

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

    /*
     * Smooth Bounding Box coordinates.
     *
     * This is effectively a low-pass filter.
     */
    private fun stabilizeBoundingBox(
        currentBox: RectF?
    ): RectF? {

        /*
         * No region detected in this analysis.
         */
        if (currentBox == null) {

            missedDetections++

            /*
             * Keep the previous box for a short period.
             *
             * This prevents the overlay from blinking
             * when one or two frames fail because of
             * lighting, motion blur, etc.
             */
            if (
                missedDetections <=
                MAX_MISSED_DETECTIONS
            ) {

                return previousBoundingBox
                    ?.let { RectF(it) }
            }

            /*
             * Candidate has really disappeared.
             */
            previousBoundingBox = null

            return null
        }

        missedDetections = 0

        val previous =
            previousBoundingBox

        /*
         * First detection.
         */
        if (previous == null) {

            val firstBox =
                RectF(currentBox)

            previousBoundingBox =
                RectF(firstBox)

            return firstBox
        }

        /*
         * Determine whether this new candidate
         * is probably the same physical object.
         */
        val iou =
            intersectionOverUnion(
                previous,
                currentBox
            )

        /*
         * If overlap is extremely small,
         * the candidate probably moved a lot
         * or another object became dominant.
         *
         * Do not slowly animate across the screen;
         * snap directly to the new candidate.
         */
        if (
            iou < SNAP_IOU_THRESHOLD
        ) {

            val snappedBox =
                RectF(currentBox)

            previousBoundingBox =
                RectF(snappedBox)

            return snappedBox
        }

        /*
         * Exponential smoothing.
         *
         * New =
         * Old + alpha * (Current - Old)
         */
        val stableBox =
            RectF(
                lerp(
                    previous.left,
                    currentBox.left,
                    BOX_SMOOTHING_ALPHA
                ),

                lerp(
                    previous.top,
                    currentBox.top,
                    BOX_SMOOTHING_ALPHA
                ),

                lerp(
                    previous.right,
                    currentBox.right,
                    BOX_SMOOTHING_ALPHA
                ),

                lerp(
                    previous.bottom,
                    currentBox.bottom,
                    BOX_SMOOTHING_ALPHA
                )
            )

        previousBoundingBox =
            RectF(stableBox)

        return stableBox
    }

    /*
     * Smooth color percentage shown in UI.
     */
    private fun smoothMatchPercent(
        currentPercent: Float
    ): Float {

        if (!hasSmoothedMatchPercent) {

            smoothedMatchPercent =
                currentPercent

            hasSmoothedMatchPercent =
                true

            return smoothedMatchPercent
        }

        smoothedMatchPercent =
            lerp(
                smoothedMatchPercent,
                currentPercent,
                MATCH_SMOOTHING_ALPHA
            )

        return smoothedMatchPercent
    }

    private fun intersectionOverUnion(
        first: RectF,
        second: RectF
    ): Float {

        val intersectionLeft =
            max(
                first.left,
                second.left
            )

        val intersectionTop =
            max(
                first.top,
                second.top
            )

        val intersectionRight =
            min(
                first.right,
                second.right
            )

        val intersectionBottom =
            min(
                first.bottom,
                second.bottom
            )

        val intersectionWidth =
            max(
                0f,
                intersectionRight -
                        intersectionLeft
            )

        val intersectionHeight =
            max(
                0f,
                intersectionBottom -
                        intersectionTop
            )

        val intersectionArea =
            intersectionWidth *
                    intersectionHeight

        if (intersectionArea <= 0f) {
            return 0f
        }

        val firstArea =
            max(
                0f,
                first.width()
            ) *
                    max(
                        0f,
                        first.height()
                    )

        val secondArea =
            max(
                0f,
                second.width()
            ) *
                    max(
                        0f,
                        second.height()
                    )

        val unionArea =
            firstArea +
                    secondArea -
                    intersectionArea

        if (unionArea <= 0f) {
            return 0f
        }

        return intersectionArea /
                unionArea
    }

    private fun lerp(
        start: Float,
        end: Float,
        amount: Float
    ): Float {

        return start +
                (end - start) *
                amount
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
             * Breadth-first flood fill.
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
                 * 8-connected neighborhood.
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
                    pixelCount =
                        pixelCount,

                    minX =
                        minX,

                    minY =
                        minY,

                    maxX =
                        maxX,

                    maxY =
                        maxY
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
         * Low-saturation colors need
         * special handling.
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
         * Hue is circular.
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
         * Pixel sampling density.
         */
        const val SAMPLE_STEP =
            4

        /*
         * Heavy analysis frequency.
         */
        const val ANALYZE_EVERY_N_FRAMES =
            3

        /*
         * Minimum connected component size.
         */
        const val MIN_REGION_SAMPLES =
            12

        /*
         * Bounding box smoothing.
         *
         * Lower = smoother but slower.
         * Higher = faster but more jittery.
         */
        const val BOX_SMOOTHING_ALPHA =
            0.28f

        /*
         * Percentage smoothing.
         */
        const val MATCH_SMOOTHING_ALPHA =
            0.25f

        /*
         * If two boxes hardly overlap,
         * treat them as different positions.
         */
        const val SNAP_IOU_THRESHOLD =
            0.08f

        /*
         * Keep the last box for a couple
         * of missed analyses to avoid blinking.
         */
        const val MAX_MISSED_DETECTIONS =
            2

        const val LOG_EVERY_N_FRAMES =
            15
    }
}