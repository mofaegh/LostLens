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

    private var previousBoundingBox: RectF? = null
    private var missedDetections = 0

    private var smoothedMatchPercent = 0f
    private var hasSmoothedMatchPercent = false

    private var smoothedVisualSimilarity = 0f
    private var hasSmoothedVisualSimilarity = false
    private var previousAiBoundingBox: RectF? = null

    private val targetHsv: FloatArray? =
        selectedColorArgb?.let { argb ->
            FloatArray(3).also { hsv ->
                Color.colorToHSV(argb, hsv)
            }
        }

    override fun analyze(image: ImageProxy) {

        try {

            frameCount++

            val hasColor =
                targetHsv != null

            val hasReference =
                imageSimilarityEngine != null &&
                        referenceEmbedding != null

            when {

                /*
                 * MODE 1 / MODE 3
                 *
                 * Color only
                 * or
                 * Color + reference photo
                 */
                hasColor -> {

                    if (
                        frameCount %
                        ANALYZE_EVERY_N_FRAMES != 0
                    ) {
                        return
                    }

                    analyzeColorCandidate(
                        image = image,
                        targetHsv = targetHsv!!,
                        useAiVerification = hasReference
                    )
                }

                /*
                 * MODE 2
                 *
                 * Reference photo only.
                 *
                 * No color is required.
                 */
                hasReference -> {

                    if (
                        frameCount %
                        PHOTO_ONLY_SCAN_EVERY_N_FRAMES != 0
                    ) {
                        return
                    }

                    analyzePhotoOnly(
                        image
                    )
                }

                else -> {

                    onDetectionResult(
                        ColorDetectionResult(
                            matchPercent = 0f,
                            boundingBox = null,
                            cropRect = Rect(image.cropRect),
                            rotationDegrees =
                                image.imageInfo.rotationDegrees
                        )
                    )

                    onVisualSimilarityCalculated(null)
                }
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
     * ---------------------------------------------------------
     * COLOR-BASED CANDIDATE GENERATION
     * ---------------------------------------------------------
     */
    private fun analyzeColorCandidate(
        image: ImageProxy,
        targetHsv: FloatArray,
        useAiVerification: Boolean
    ) {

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
                gridWidth * gridHeight
            )

        var matchedPixels = 0
        var sampledPixels = 0

        val pixelHsv =
            FloatArray(3)

        for (
        gridY in 0 until gridHeight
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
            gridX in 0 until gridWidth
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
                        pixelHsv,
                        targetHsv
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

        val stableMatchPercent =
            smoothMatchPercent(
                rawMatchPercent
            )

        val largestRegion =
            findLargestConnectedRegion(
                mask = colorMask,
                width = gridWidth,
                height = gridHeight
            )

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

        val stableBoundingBox =
            stabilizeBoundingBox(
                rawBoundingBox
            )

        onDetectionResult(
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
        )

        if (
            stableBoundingBox == null
        ) {

            if (useAiVerification) {
                resetVisualSimilarity()
                onVisualSimilarityCalculated(null)
            }

            return
        }

        if (useAiVerification) {

            runAiComparisonIfNeeded(
                image = image,
                candidateBox =
                    stableBoundingBox
            )
        }
    }

    /*
     * ---------------------------------------------------------
     * PHOTO-ONLY VISUAL SEARCH
     * ---------------------------------------------------------
     *
     * This mode does NOT require a selected color.
     *
     * The visible frame is divided into overlapping
     * candidate windows. Each candidate is embedded
     * and compared against the reference photo.
     */
    private fun analyzePhotoOnly(
        image: ImageProxy
    ) {

        val engine =
            imageSimilarityEngine
                ?: return

        val reference =
            referenceEmbedding
                ?: return

        val cropRect =
            image.cropRect

        if (
            cropRect.width() <= 0 ||
            cropRect.height() <= 0
        ) {
            return
        }

        val regions =
            buildPhotoOnlyRegions(
                cropRect
            )

        var bestBox: RectF? = null
        var bestSimilarity =
            Float.NEGATIVE_INFINITY

        for (region in regions) {

            var bitmap: Bitmap? = null

            try {

                bitmap =
                    createCandidateBitmap(
                        image = image,
                        candidateBox = region,
                        paddingRatio = 0f
                    )

                if (
                    bitmap == null
                ) {
                    continue
                }

                val candidateEmbedding =
                    engine
                        .createEmbeddingFromBitmap(
                            bitmap
                        )

                val similarity =
                    engine
                        .cosineSimilarity(
                            reference = reference,
                            candidate =
                                candidateEmbedding
                        )
                        .coerceIn(
                            -1f,
                            1f
                        )

                if (
                    similarity >
                    bestSimilarity
                ) {

                    bestSimilarity =
                        similarity

                    bestBox =
                        RectF(region)
                }

            } catch (
                exception: Exception
            ) {

                Log.e(
                    AI_TAG,
                    "Photo-only candidate failed",
                    exception
                )

            } finally {

                bitmap?.recycle()
            }
        }

        if (
            bestBox == null ||
            bestSimilarity ==
            Float.NEGATIVE_INFINITY
        ) {

            resetVisualSimilarity()

            onDetectionResult(
                ColorDetectionResult(
                    matchPercent = 0f,
                    boundingBox = null,
                    cropRect = Rect(cropRect),
                    rotationDegrees =
                        image.imageInfo.rotationDegrees
                )
            )

            onVisualSimilarityCalculated(null)

            return
        }

        /*
         * Stabilize the window selected by AI.
         */
        val stableBox =
            stabilizeBoundingBox(
                bestBox
            )

        /*
         * If AI suddenly jumps to a different
         * part of the image, reset previous score.
         */
        val previousAiBox =
            previousAiBoundingBox

        if (
            previousAiBox != null &&
            stableBox != null
        ) {

            val iou =
                intersectionOverUnion(
                    previousAiBox,
                    stableBox
                )

            if (
                iou <
                AI_CANDIDATE_RESET_IOU
            ) {

                resetVisualSimilarity()
            }
        }

        val stableSimilarity =
            smoothVisualSimilarity(
                bestSimilarity
            )

        previousAiBoundingBox =
            stableBox?.let {
                RectF(it)
            }

        onDetectionResult(
            ColorDetectionResult(
                matchPercent = 0f,
                boundingBox = stableBox,
                cropRect = Rect(cropRect),
                rotationDegrees =
                    image.imageInfo.rotationDegrees
            )
        )

        onVisualSimilarityCalculated(
            stableSimilarity
        )

        Log.d(
            AI_TAG,
            """
            PHOTO-ONLY SEARCH

            Best raw similarity: ${
                String.format(
                    Locale.US,
                    "%.4f",
                    bestSimilarity
                )
            }

            Stable similarity: ${
                String.format(
                    Locale.US,
                    "%.4f",
                    stableSimilarity
                )
            }

            Best region:
            $bestBox
            """.trimIndent()
        )
    }

    /*
     * 3 x 3 overlapping search regions.
     *
     * Each region covers roughly half
     * the visible crop.
     */
    private fun buildPhotoOnlyRegions(
        cropRect: Rect
    ): List<RectF> {

        val result =
            mutableListOf<RectF>()

        val cropWidth =
            cropRect.width()
                .toFloat()

        val cropHeight =
            cropRect.height()
                .toFloat()

        val windowWidth =
            cropWidth *
                    PHOTO_WINDOW_SIZE

        val windowHeight =
            cropHeight *
                    PHOTO_WINDOW_SIZE

        val halfWidth =
            windowWidth / 2f

        val halfHeight =
            windowHeight / 2f

        val centers =
            floatArrayOf(
                0.25f,
                0.50f,
                0.75f
            )

        for (
        centerYFraction in centers
        ) {

            for (
            centerXFraction in centers
            ) {

                val centerX =
                    cropRect.left +
                            cropWidth *
                            centerXFraction

                val centerY =
                    cropRect.top +
                            cropHeight *
                            centerYFraction

                val left =
                    (
                            centerX -
                                    halfWidth
                            ).coerceAtLeast(
                            cropRect.left.toFloat()
                        )

                val top =
                    (
                            centerY -
                                    halfHeight
                            ).coerceAtLeast(
                            cropRect.top.toFloat()
                        )

                val right =
                    (
                            centerX +
                                    halfWidth
                            ).coerceAtMost(
                            cropRect.right.toFloat()
                        )

                val bottom =
                    (
                            centerY +
                                    halfHeight
                            ).coerceAtMost(
                            cropRect.bottom.toFloat()
                        )

                if (
                    right > left &&
                    bottom > top
                ) {

                    result.add(
                        RectF(
                            left,
                            top,
                            right,
                            bottom
                        )
                    )
                }
            }
        }

        return result
    }

    /*
     * ---------------------------------------------------------
     * COLOR + PHOTO AI VERIFICATION
     * ---------------------------------------------------------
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

            if (
                candidateIou <
                AI_CANDIDATE_RESET_IOU
            ) {

                resetVisualSimilarity()
            }
        }

        var candidateBitmap: Bitmap? =
            null

        try {

            candidateBitmap =
                createCandidateBitmap(
                    image = image,
                    candidateBox =
                        candidateBox,
                    paddingRatio =
                        AI_BOX_PADDING_RATIO
                )

            if (
                candidateBitmap == null
            ) {
                return
            }

            val candidateEmbedding =
                engine
                    .createEmbeddingFromBitmap(
                        candidateBitmap
                    )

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

            val stableSimilarity =
                smoothVisualSimilarity(
                    rawSimilarity
                )

            previousAiBoundingBox =
                RectF(
                    candidateBox
                )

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

            candidateBitmap?.recycle()
        }
    }

    /*
     * ---------------------------------------------------------
     * CAMERA FRAME -> BITMAP
     * ---------------------------------------------------------
     */
    private fun createCandidateBitmap(
        image: ImageProxy,
        candidateBox: RectF,
        paddingRatio: Float
    ): Bitmap? {

        val plane =
            image.planes.firstOrNull()
                ?: return null

        val cropRect =
            image.cropRect

        val paddingX =
            candidateBox.width() *
                    paddingRatio

        val paddingY =
            candidateBox.height() *
                    paddingRatio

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

        val matrix =
            Matrix().apply {
                postRotate(
                    rotationDegrees.toFloat()
                )
            }

        val rotatedBitmap =
            Bitmap.createBitmap(
                rawBitmap,
                0,
                0,
                rawBitmap.width,
                rawBitmap.height,
                matrix,
                true
            )

        if (
            rotatedBitmap !== rawBitmap
        ) {
            rawBitmap.recycle()
        }

        return rotatedBitmap
    }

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

            return currentSimilarity
        }

        smoothedVisualSimilarity =
            lerp(
                smoothedVisualSimilarity,
                currentSimilarity,
                AI_SIMILARITY_SMOOTHING_ALPHA
            )

        return smoothedVisualSimilarity
    }

    private fun resetVisualSimilarity() {

        smoothedVisualSimilarity = 0f
        hasSmoothedVisualSimilarity = false
        previousAiBoundingBox = null
    }

    private fun stabilizeBoundingBox(
        currentBox: RectF?
    ): RectF? {

        if (
            currentBox == null
        ) {

            missedDetections++

            if (
                missedDetections <=
                MAX_MISSED_DETECTIONS
            ) {

                return previousBoundingBox
                    ?.let {
                        RectF(it)
                    }
            }

            previousBoundingBox = null

            return null
        }

        missedDetections = 0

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

            return currentPercent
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

        val left =
            max(
                first.left,
                second.left
            )

        val top =
            max(
                first.top,
                second.top
            )

        val right =
            min(
                first.right,
                second.right
            )

        val bottom =
            min(
                first.bottom,
                second.bottom
            )

        val width =
            max(
                0f,
                right - left
            )

        val height =
            max(
                0f,
                bottom - top
            )

        val intersection =
            width * height

        if (
            intersection <= 0f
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

        val union =
            firstArea +
                    secondArea -
                    intersection

        return if (
            union > 0f
        ) {
            intersection / union
        } else {
            0f
        }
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

            var queueStart = 0
            var queueEnd = 0

            queue[
                queueEnd++
            ] =
                startIndex

            visited[
                startIndex
            ] =
                true

            var pixelCount = 0

            var minX = width
            var minY = height

            var maxX = 0
            var maxY = 0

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

        if (
            targetSaturation <
            0.15f
        ) {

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

            if (
                targetValue <
                0.25f
            ) {

                return (
                        pixelValue <
                                0.35f
                        )
            }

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

        const val SAMPLE_STEP =
            4

        const val ANALYZE_EVERY_N_FRAMES =
            3

        const val MIN_REGION_SAMPLES =
            12

        const val BOX_SMOOTHING_ALPHA =
            0.28f

        const val MATCH_SMOOTHING_ALPHA =
            0.25f

        const val SNAP_IOU_THRESHOLD =
            0.08f

        const val MAX_MISSED_DETECTIONS =
            2

        const val AI_EVERY_N_FRAMES =
            15

        const val AI_BOX_PADDING_RATIO =
            0.18f

        const val AI_SIMILARITY_SMOOTHING_ALPHA =
            0.30f

        const val AI_CANDIDATE_RESET_IOU =
            0.10f

        /*
         * Photo-only scanning is intentionally
         * slower because one scan performs
         * multiple MobileNet inferences.
         */
        const val PHOTO_ONLY_SCAN_EVERY_N_FRAMES =
            30

        /*
         * 50% x 50% overlapping windows.
         */
        const val PHOTO_WINDOW_SIZE =
            0.50f
    }
}