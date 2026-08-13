package com.mofaegh.lostlens.camera

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Rect
import android.graphics.RectF
import android.util.Log
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import com.google.mediapipe.tasks.components.containers.Embedding
import com.mofaegh.lostlens.ai.ImageSimilarityEngine
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

class FrameAnalyzer(
    private val selectedColorName: String?,
    private val selectedColorArgb: Int?,
    private val imageSimilarityEngine: ImageSimilarityEngine?,
    private val referenceEmbedding: Embedding?,
    private val onDetectionResult: (ColorDetectionResult) -> Unit,
    private val onVisualSimilarityCalculated: (Float?) -> Unit
) : ImageAnalysis.Analyzer {

    private var frameCount = 0

    /*
     * Bounding-box stabilization state.
     */
    private var previousBoundingBox: RectF? = null
    private var missedDetections = 0

    /*
     * Color percentage stabilization state.
     */
    private var smoothedMatchPercent = 0f
    private var hasSmoothedMatchPercent = false

    /*
     * AI similarity stabilization state.
     *
     * We do NOT want one noisy inference to suddenly
     * change the similarity score shown to the user.
     */
    private var smoothedVisualSimilarity = 0f
    private var hasSmoothedVisualSimilarity = false

    /*
     * Candidate used during the previous AI comparison.
     *
     * If the current candidate moves to a completely
     * different area, it may be a different object.
     * In that situation the old AI score must not
     * contaminate the new candidate.
     */
    private var previousAiBoundingBox: RectF? = null

    private val targetHsv: FloatArray? =
        selectedColorArgb?.let { argb ->

            FloatArray(3).also { hsv ->

                Color.colorToHSV(
                    argb,
                    hsv
                )
            }
        }

    override fun analyze(
        image: ImageProxy
    ) {

        try {

            frameCount++

            /*
             * Current candidate generation still uses
             * the selected color.
             *
             * Photo-only search will be implemented
             * in a later stage.
             */
            val target =
                targetHsv ?: return

            /*
             * HSV + connected-component analysis
             * does not need to run on every frame.
             */
            if (
                frameCount %
                ANALYZE_EVERY_N_FRAMES != 0
            ) {
                return
            }

            val plane =
                image.planes.firstOrNull()
                    ?: return

            val buffer =
                plane.buffer

            val pixelStride =
                plane.pixelStride

            val rowStride =
                plane.rowStride

            val bufferStart =
                buffer.position()

            val cropRect =
                image.cropRect

            val cropWidth =
                cropRect.width()

            val cropHeight =
                cropRect.height()

            if (
                cropWidth <= 0 ||
                cropHeight <= 0
            ) {
                return
            }

            /*
             * Create sampled binary mask.
             */
            val gridWidth =
                (
                        cropWidth +
                                SAMPLE_STEP - 1
                        ) / SAMPLE_STEP

            val gridHeight =
                (
                        cropHeight +
                                SAMPLE_STEP - 1
                        ) / SAMPLE_STEP

            val colorMask =
                BooleanArray(
                    gridWidth *
                            gridHeight
                )

            var matchedPixels = 0
            var sampledPixels = 0

            val pixelHsv =
                FloatArray(3)

            /*
             * Build HSV color mask.
             */
            for (
            gridY in
            0 until gridHeight
            ) {

                val y =
                    cropRect.top +
                            gridY * SAMPLE_STEP

                if (
                    y >= cropRect.bottom
                ) {
                    continue
                }

                val rowOffset =
                    bufferStart +
                            y * rowStride

                for (
                gridX in
                0 until gridWidth
                ) {

                    val x =
                        cropRect.left +
                                gridX * SAMPLE_STEP

                    if (
                        x >= cropRect.right
                    ) {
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

                    val matches =
                        isColorMatch(
                            pixelHsv = pixelHsv,
                            targetHsv = target
                        )

                    if (matches) {

                        colorMask[
                            gridY *
                                    gridWidth +
                                    gridX
                        ] = true

                        matchedPixels++
                    }

                    sampledPixels++
                }
            }

            /*
             * Raw HSV percentage.
             */
            val rawMatchPercent =
                if (
                    sampledPixels > 0
                ) {

                    matchedPixels.toFloat() /
                            sampledPixels.toFloat() *
                            100f

                } else {

                    0f
                }

            /*
             * Stabilized HSV percentage.
             */
            val stableMatchPercent =
                smoothMatchPercent(
                    rawMatchPercent
                )

            /*
             * Find largest connected matching region.
             */
            val largestRegion =
                findLargestConnectedRegion(
                    mask = colorMask,
                    width = gridWidth,
                    height = gridHeight
                )

            /*
             * Raw candidate bounding box.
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
                                    (
                                            largestRegion.maxX + 1
                                            ) *
                                    SAMPLE_STEP.toFloat()
                        ),

                        min(
                            cropRect.bottom.toFloat(),

                            cropRect.top +
                                    (
                                            largestRegion.maxY + 1
                                            ) *
                                    SAMPLE_STEP.toFloat()
                        )
                    )

                } else {

                    null
                }

            /*
             * Smooth candidate position.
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
                        image.imageInfo
                            .rotationDegrees
                )

            onDetectionResult(
                result
            )

            /*
             * Candidate disappeared.
             *
             * Do not keep showing the AI score
             * of an object that is no longer present.
             */
            if (
                stableBoundingBox == null
            ) {

                resetVisualSimilarity()

                onVisualSimilarityCalculated(
                    null
                )

            } else {

                runAiComparisonIfNeeded(
                    image = image,
                    candidateBox =
                        stableBoundingBox
                )
            }

            /*
             * Diagnostic CV logs.
             */
            if (
                frameCount %
                LOG_EVERY_N_FRAMES == 0
            ) {

                Log.d(
                    TAG,
                    """
                    Target:
                    ${selectedColorName ?: "None"}

                    Raw color match:
                    ${
                        String.format(
                            Locale.US,
                            "%.2f",
                            rawMatchPercent
                        )
                    }%

                    Stable color match:
                    ${
                        String.format(
                            Locale.US,
                            "%.2f",
                            stableMatchPercent
                        )
                    }%

                    Region samples:
                    ${largestRegion?.pixelCount ?: 0}

                    Raw bounding box:
                    ${rawBoundingBox ?: "None"}

                    Stable bounding box:
                    ${stableBoundingBox ?: "None"}
                    """.trimIndent()
                )
            }

        } catch (
            exception: Exception
        ) {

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
     * Run MobileNet only occasionally.
     *
     * Neural inference is substantially heavier
     * than HSV matching.
     */
    private fun runAiComparisonIfNeeded(
        image: ImageProxy,
        candidateBox: RectF
    ) {

        val engine =
            imageSimilarityEngine
                ?: return

        val reference =
            referenceEmbedding
                ?: return

        if (
            frameCount %
            AI_EVERY_N_FRAMES != 0
        ) {
            return
        }

        /*
         * Before mixing the new similarity with
         * previous scores, check whether this is
         * probably still the same candidate.
         */
        val previousAiBox =
            previousAiBoundingBox

        if (
            previousAiBox != null
        ) {

            val candidateIou =
                intersectionOverUnion(
                    previousAiBox,
                    candidateBox
                )

            /*
             * Almost no overlap means that the
             * dominant candidate probably changed.
             *
             * Example:
             * case leaves the frame and scissors
             * becomes the largest red object.
             */
            if (
                candidateIou <
                AI_CANDIDATE_RESET_IOU
            ) {

                resetVisualSimilarity()

                Log.d(
                    AI_TAG,
                    """
                    AI candidate changed.
                    Similarity history reset.
                    IoU: ${
                        String.format(
                            Locale.US,
                            "%.3f",
                            candidateIou
                        )
                    }
                    """.trimIndent()
                )
            }
        }

        var candidateBitmap: Bitmap? =
            null

        try {

            candidateBitmap =
                createCandidateBitmap(
                    image = image,
                    candidateBox =
                        candidateBox
                )

            if (
                candidateBitmap == null
            ) {
                return
            }

            /*
             * Candidate -> 1024-D embedding.
             */
            val candidateEmbedding =
                engine
                    .createEmbeddingFromBitmap(
                        candidateBitmap
                    )

            /*
             * Raw cosine similarity.
             */
            val rawSimilarity =
                engine
                    .cosineSimilarity(
                        reference =
                            reference,

                        candidate =
                            candidateEmbedding
                    )
                    .coerceIn(
                        -1f,
                        1f
                    )

            /*
             * Multi-frame stable similarity.
             */
            val stableSimilarity =
                smoothVisualSimilarity(
                    rawSimilarity
                )

            /*
             * Save the candidate that produced
             * this AI measurement.
             */
            previousAiBoundingBox =
                RectF(
                    candidateBox
                )

            /*
             * UI only receives stable value.
             */
            onVisualSimilarityCalculated(
                stableSimilarity
            )

            Log.d(
                AI_TAG,
                """
                Raw visual similarity: ${
                    String.format(
                        Locale.US,
                        "%.4f",
                        rawSimilarity
                    )
                }

                Stable visual similarity: ${
                    String.format(
                        Locale.US,
                        "%.4f",
                        stableSimilarity
                    )
                }
                """.trimIndent()
            )

        } catch (
            exception: Exception
        ) {

            Log.e(
                AI_TAG,
                "Candidate AI comparison failed",
                exception
            )

        } finally {

            candidateBitmap
                ?.recycle()
        }
    }

    /*
     * Exponential Moving Average for AI score.
     *
     * stable =
     * previous + alpha * (new - previous)
     *
     * A low alpha rejects sudden noisy changes.
     */
    private fun smoothVisualSimilarity(
        currentSimilarity: Float
    ): Float {

        if (
            !hasSmoothedVisualSimilarity
        ) {

            smoothedVisualSimilarity =
                currentSimilarity

            hasSmoothedVisualSimilarity =
                true

            return smoothedVisualSimilarity
        }

        smoothedVisualSimilarity =
            lerp(
                start =
                    smoothedVisualSimilarity,

                end =
                    currentSimilarity,

                amount =
                    AI_SIMILARITY_SMOOTHING_ALPHA
            )

        return smoothedVisualSimilarity
    }

    private fun resetVisualSimilarity() {

        smoothedVisualSimilarity =
            0f

        hasSmoothedVisualSimilarity =
            false

        previousAiBoundingBox =
            null
    }

    /*
     * Candidate crop used by MobileNet.
     *
     * Padding is intentional because HSV often
     * detects only the colored part of an object.
     * MobileNet should see some surrounding shape
     * and structure as well.
     */
    private fun createCandidateBitmap(
        image: ImageProxy,
        candidateBox: RectF
    ): Bitmap? {

        val plane =
            image.planes.firstOrNull()
                ?: return null

        val cropRect =
            image.cropRect

        val paddingX =
            candidateBox.width() *
                    AI_BOX_PADDING_RATIO

        val paddingY =
            candidateBox.height() *
                    AI_BOX_PADDING_RATIO

        val left =
            floor(
                max(
                    cropRect.left.toFloat(),

                    candidateBox.left -
                            paddingX
                )
            )
                .toInt()
                .coerceIn(
                    0,
                    image.width - 1
                )

        val top =
            floor(
                max(
                    cropRect.top.toFloat(),

                    candidateBox.top -
                            paddingY
                )
            )
                .toInt()
                .coerceIn(
                    0,
                    image.height - 1
                )

        val right =
            ceil(
                min(
                    cropRect.right.toFloat(),

                    candidateBox.right +
                            paddingX
                )
            )
                .toInt()
                .coerceIn(
                    left + 1,
                    image.width
                )

        val bottom =
            ceil(
                min(
                    cropRect.bottom.toFloat(),

                    candidateBox.bottom +
                            paddingY
                )
            )
                .toInt()
                .coerceIn(
                    top + 1,
                    image.height
                )

        val bitmapWidth =
            right - left

        val bitmapHeight =
            bottom - top

        if (
            bitmapWidth < 2 ||
            bitmapHeight < 2
        ) {
            return null
        }

        val buffer =
            plane.buffer

        val bufferStart =
            buffer.position()

        val pixelStride =
            plane.pixelStride

        val rowStride =
            plane.rowStride

        val pixels =
            IntArray(
                bitmapWidth *
                        bitmapHeight
            )

        for (
        localY in
        0 until bitmapHeight
        ) {

            val sourceY =
                top + localY

            val rowOffset =
                bufferStart +
                        sourceY *
                        rowStride

            for (
            localX in
            0 until bitmapWidth
            ) {

                val sourceX =
                    left + localX

                val pixelOffset =
                    rowOffset +
                            sourceX *
                            pixelStride

                if (
                    pixelOffset + 3 >=
                    buffer.limit()
                ) {
                    continue
                }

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

                pixels[
                    localY *
                            bitmapWidth +
                            localX
                ] =
                    Color.argb(
                        255,
                        red,
                        green,
                        blue
                    )
            }
        }

        val rawBitmap =
            Bitmap.createBitmap(
                pixels,
                bitmapWidth,
                bitmapHeight,
                Bitmap.Config.ARGB_8888
            )

        val rotationDegrees =
            image.imageInfo
                .rotationDegrees

        if (
            rotationDegrees == 0
        ) {
            return rawBitmap
        }

        val rotationMatrix =
            Matrix().apply {

                postRotate(
                    rotationDegrees
                        .toFloat()
                )
            }

        val rotatedBitmap =
            Bitmap.createBitmap(
                rawBitmap,
                0,
                0,
                rawBitmap.width,
                rawBitmap.height,
                rotationMatrix,
                true
            )

        if (
            rotatedBitmap !==
            rawBitmap
        ) {

            rawBitmap.recycle()
        }

        return rotatedBitmap
    }

    private fun stabilizeBoundingBox(
        currentBox: RectF?
    ): RectF? {

        if (
            currentBox == null
        ) {

            missedDetections++

            /*
             * Keep box for a few missed frames
             * to prevent visible blinking.
             */
            if (
                missedDetections <=
                MAX_MISSED_DETECTIONS
            ) {

                return previousBoundingBox
                    ?.let {
                        RectF(it)
                    }
            }

            previousBoundingBox =
                null

            return null
        }

        missedDetections =
            0

        val previous =
            previousBoundingBox

        if (
            previous == null
        ) {

            val first =
                RectF(
                    currentBox
                )

            previousBoundingBox =
                RectF(
                    first
                )

            return first
        }

        val iou =
            intersectionOverUnion(
                previous,
                currentBox
            )

        /*
         * Candidate jumped to a very different
         * location. Snap rather than slowly
         * animating the old box toward it.
         */
        if (
            iou <
            SNAP_IOU_THRESHOLD
        ) {

            val snapped =
                RectF(
                    currentBox
                )

            previousBoundingBox =
                RectF(
                    snapped
                )

            return snapped
        }

        val stable =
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
            RectF(
                stable
            )

        return stable
    }

    private fun smoothMatchPercent(
        currentPercent: Float
    ): Float {

        if (
            !hasSmoothedMatchPercent
        ) {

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

        if (
            intersectionArea <= 0f
        ) {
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

        if (
            unionArea <= 0f
        ) {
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
                (
                        end - start
                        ) * amount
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

        var bestRegion: Region? =
            null

        for (
        startIndex in
        mask.indices
        ) {

            if (
                !mask[startIndex] ||
                visited[startIndex]
            ) {
                continue
            }

            var queueStart =
                0

            var queueEnd =
                0

            queue[
                queueEnd++
            ] =
                startIndex

            visited[
                startIndex
            ] =
                true

            var pixelCount =
                0

            var minX =
                width

            var minY =
                height

            var maxX =
                0

            var maxY =
                0

            /*
             * 8-connected BFS flood fill.
             */
            while (
                queueStart <
                queueEnd
            ) {

                val index =
                    queue[
                        queueStart++
                    ]

                val x =
                    index % width

                val y =
                    index / width

                pixelCount++

                if (x < minX) minX = x
                if (x > maxX) maxX = x
                if (y < minY) minY = y
                if (y > maxY) maxY = y

                for (
                dy in -1..1
                ) {

                    for (
                    dx in -1..1
                    ) {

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
                            nextY *
                                    width +
                                    nextX

                        if (
                            mask[nextIndex] &&
                            !visited[nextIndex]
                        ) {

                            visited[
                                nextIndex
                            ] =
                                true

                            queue[
                                queueEnd++
                            ] =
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
         * Hue has little meaning for
         * white / gray / black.
         */
        if (
            targetSaturation <
            0.15f
        ) {

            // White
            if (
                targetValue >
                0.80f
            ) {

                return (
                        pixelSaturation <
                                0.25f &&
                                pixelValue >
                                0.65f
                        )
            }

            // Black
            if (
                targetValue <
                0.25f
            ) {

                return (
                        pixelValue <
                                0.35f
                        )
            }

            // Gray
            return (
                    pixelSaturation <
                            0.25f &&
                            abs(
                                pixelValue -
                                        targetValue
                            ) <
                            0.30f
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

        private const val AI_TAG =
            "LostLensAI"

        /*
         * Sample one pixel from each 4x4 block.
         */
        const val SAMPLE_STEP =
            4

        /*
         * HSV region analysis frequency.
         */
        const val ANALYZE_EVERY_N_FRAMES =
            3

        /*
         * Reject tiny HSV components.
         */
        const val MIN_REGION_SAMPLES =
            12

        /*
         * Bounding-box smoothing.
         */
        const val BOX_SMOOTHING_ALPHA =
            0.28f

        /*
         * Color percentage smoothing.
         */
        const val MATCH_SMOOTHING_ALPHA =
            0.25f

        /*
         * Bounding boxes with almost no overlap
         * are considered a new position.
         */
        const val SNAP_IOU_THRESHOLD =
            0.08f

        const val MAX_MISSED_DETECTIONS =
            2

        const val LOG_EVERY_N_FRAMES =
            15

        /*
         * MobileNet inference frequency.
         *
         * ~2 times / second on a 30 fps stream.
         */
        const val AI_EVERY_N_FRAMES =
            15

        /*
         * AI crop padding around HSV candidate.
         */
        const val AI_BOX_PADDING_RATIO =
            0.18f

        /*
         * EMA smoothing for cosine similarity.
         *
         * Smaller:
         * smoother, slower reaction.
         *
         * Larger:
         * faster, more jitter.
         */
        const val AI_SIMILARITY_SMOOTHING_ALPHA =
            0.30f

        /*
         * If the AI candidate suddenly moves
         * somewhere else, forget the previous
         * similarity history.
         */
        const val AI_CANDIDATE_RESET_IOU =
            0.10f
    }
}