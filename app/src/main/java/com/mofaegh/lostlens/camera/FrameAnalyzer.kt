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
    private val onVisualSimilarityCalculated: (Float?) -> Unit,
    private val onMatchStateChanged: (VisualMatchState) -> Unit
) : ImageAnalysis.Analyzer {

    private var frameCount = 0

    /*
     * Candidate bounding-box stabilization.
     */
    private var previousBoundingBox: RectF? = null
    private var missedDetections = 0

    /*
     * HSV percentage stabilization.
     */
    private var smoothedMatchPercent = 0f
    private var hasSmoothedMatchPercent = false

    /*
     * AI similarity stabilization.
     */
    private var smoothedVisualSimilarity = 0f
    private var hasSmoothedVisualSimilarity = false

    /*
     * Last region evaluated by AI.
     */
    private var previousAiBoundingBox: RectF? = null

    /*
     * In Color + Photo mode this is the most recent
     * color candidate that AI actually accepted.
     *
     * The raw HSV box is never shown directly.
     */
    private var verifiedColorPhotoBoundingBox: RectF? = null

    /*
     * Temporal match state.
     */
    private var currentMatchState =
        VisualMatchState.SEARCHING

    private var positiveConfirmationCount = 0
    private var negativeConfirmationCount = 0

    /*
     * Convert the selected color to HSV once.
     */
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

            val hasColor =
                targetHsv != null

            val hasReference =
                imageSimilarityEngine != null &&
                        referenceEmbedding != null

            when {

                /*
                 * COLOR ONLY
                 * or
                 * COLOR + PHOTO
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
                 * PHOTO ONLY
                 */
                hasReference -> {

                    if (
                        frameCount %
                        PHOTO_ONLY_SCAN_EVERY_N_FRAMES != 0
                    ) {
                        return
                    }

                    analyzePhotoOnly(
                        image = image
                    )
                }

                /*
                 * No usable clue.
                 */
                else -> {

                    resetMatchState()

                    onDetectionResult(
                        ColorDetectionResult(
                            matchPercent = 0f,
                            boundingBox = null,
                            cropRect = Rect(
                                image.cropRect
                            ),
                            rotationDegrees =
                                image.imageInfo.rotationDegrees
                        )
                    )

                    onVisualSimilarityCalculated(
                        null
                    )
                }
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

    // =========================================================
    // COLOR CANDIDATE GENERATION
    // =========================================================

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
                    ) /
                    SAMPLE_STEP

        val gridHeight =
            (
                    cropHeight +
                            SAMPLE_STEP - 1
                    ) /
                    SAMPLE_STEP

        val colorMask =
            BooleanArray(
                gridWidth *
                        gridHeight
            )

        var matchedPixels = 0
        var sampledPixels = 0

        val pixelHsv =
            FloatArray(3)

        for (
        gridY in
        0 until gridHeight
        ) {

            val y =
                cropRect.top +
                        gridY *
                        SAMPLE_STEP

            if (
                y >= cropRect.bottom
            ) {
                continue
            }

            val rowOffset =
                bufferStart +
                        y *
                        rowStride

            for (
            gridX in
            0 until gridWidth
            ) {

                val x =
                    cropRect.left +
                            gridX *
                            SAMPLE_STEP

                if (
                    x >= cropRect.right
                ) {
                    continue
                }

                val pixelOffset =
                    rowOffset +
                            x *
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

                Color.RGBToHSV(
                    red,
                    green,
                    blue,
                    pixelHsv
                )

                val matches =
                    isColorMatch(
                        pixelHsv =
                            pixelHsv,

                        targetHsv =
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
                mask =
                    colorMask,

                width =
                    gridWidth,

                height =
                    gridHeight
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

        /*
         * Stabilize the HSV candidate before sending it
         * into AI.
         */
        val stableCandidateBox =
            stabilizeBoundingBox(
                rawBoundingBox
            )

        if (
            useAiVerification
        ) {

            /*
             * COLOR + PHOTO
             *
             * Never draw stableCandidateBox directly.
             *
             * AI owns the final decision.
             */
            analyzeColorPhotoFusion(
                image = image,
                colorMatchPercent =
                    stableMatchPercent,
                candidateBox =
                    stableCandidateBox,
                cropRect =
                    cropRect
            )

        } else {

            /*
             * COLOR ONLY
             *
             * HSV candidate itself is the final result.
             */
            onDetectionResult(
                ColorDetectionResult(
                    matchPercent =
                        stableMatchPercent,

                    boundingBox =
                        stableCandidateBox,

                    cropRect =
                        Rect(
                            cropRect
                        ),

                    rotationDegrees =
                        image.imageInfo.rotationDegrees
                )
            )
        }

        if (
            frameCount %
            COLOR_LOG_EVERY_N_FRAMES == 0
        ) {

            Log.d(
                TAG,
                """
                COLOR SEARCH

                Color:
                ${selectedColorName ?: "Unknown"}

                Stable color match:
                ${
                    String.format(
                        Locale.US,
                        "%.2f",
                        stableMatchPercent
                    )
                }%

                HSV candidate:
                ${stableCandidateBox ?: "None"}

                AI verification:
                $useAiVerification
                """.trimIndent()
            )
        }
    }

    // =========================================================
    // COLOR + PHOTO FUSION
    // =========================================================

    /*
     * Architecture:
     *
     * HSV
     *   ↓
     * candidate proposal
     *   ↓
     * MobileNet embedding
     *   ↓
     * visual similarity
     *   ↓
     * temporal confirmation
     *   ↓
     * verified bounding box
     */
    private fun analyzeColorPhotoFusion(
        image: ImageProxy,
        colorMatchPercent: Float,
        candidateBox: RectF?,
        cropRect: Rect
    ) {

        /*
         * AI is deliberately slower than HSV.
         *
         * HSV keeps tracking candidates between
         * expensive neural inference passes.
         */
        if (
            frameCount %
            AI_EVERY_N_FRAMES == 0
        ) {

            if (
                candidateBox != null
            ) {

                runColorPhotoAiComparison(
                    image = image,
                    candidateBox =
                        candidateBox
                )

            } else {

                handleMissingColorPhotoCandidate()
            }
        }

        /*
         * Critical fusion rule:
         *
         * The HSV candidate is NEVER displayed
         * unless AI has accepted visual evidence.
         */
        val displayBoundingBox =
            if (
                currentMatchState ==
                VisualMatchState.SEARCHING
            ) {

                null

            } else {

                verifiedColorPhotoBoundingBox
                    ?.let {
                        RectF(it)
                    }
            }

        onDetectionResult(
            ColorDetectionResult(
                matchPercent =
                    colorMatchPercent,

                boundingBox =
                    displayBoundingBox,

                cropRect =
                    Rect(
                        cropRect
                    ),

                rotationDegrees =
                    image.imageInfo.rotationDegrees
            )
        )
    }

    private fun runColorPhotoAiComparison(
        image: ImageProxy,
        candidateBox: RectF
    ) {

        val engine =
            imageSimilarityEngine
                ?: return

        val reference =
            referenceEmbedding
                ?: return

        val oldAiBox =
            previousAiBoundingBox

        if (
            oldAiBox != null
        ) {

            val candidateIou =
                intersectionOverUnion(
                    oldAiBox,
                    candidateBox
                )

            if (
                candidateIou <
                AI_CANDIDATE_RESET_IOU
            ) {

                /*
                 * Candidate moved drastically.
                 *
                 * Do not blend the new candidate's
                 * UI score with the old candidate.
                 */
                resetVisualSimilarity()

                Log.d(
                    AI_TAG,
                    """
                    COLOR + PHOTO CANDIDATE CHANGED

                    Similarity smoothing reset.

                    IoU:
                    ${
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

            /*
             * Stable score is for UI.
             */
            val stableSimilarity =
                smoothVisualSimilarity(
                    rawSimilarity
                )

            /*
             * Raw score drives decisions.
             */
            val matchState =
                updateVisualMatchState(
                    rawSimilarity
                )

            /*
             * Only update the visible location when
             * current visual evidence is not weak.
             *
             * If one weak scan arrives during a
             * confirmed match, keep the previous
             * verified box until the second weak scan.
             */
            if (
                matchState !=
                VisualMatchState.SEARCHING &&
                rawSimilarity >=
                POSSIBLE_MATCH_EXIT_THRESHOLD
            ) {

                verifiedColorPhotoBoundingBox =
                    RectF(
                        candidateBox
                    )
            }

            if (
                matchState ==
                VisualMatchState.SEARCHING
            ) {

                verifiedColorPhotoBoundingBox =
                    null
            }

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
                COLOR + PHOTO FUSION

                Raw visual similarity:
                ${formatScore(rawSimilarity)}

                Stable visual similarity:
                ${formatScore(stableSimilarity)}

                Match state:
                $matchState

                HSV candidate:
                $candidateBox

                Verified box:
                ${verifiedColorPhotoBoundingBox ?: "None"}
                """.trimIndent()
            )

        } catch (
            exception: Exception
        ) {

            Log.e(
                AI_TAG,
                "Color + Photo AI comparison failed",
                exception
            )

        } finally {

            candidateBitmap
                ?.recycle()
        }
    }

    /*
     * No HSV candidate is also negative evidence.
     *
     * But it is counted only at the AI cadence,
     * otherwise HSV running every few frames would
     * destroy the temporal hysteresis too quickly.
     */
    private fun handleMissingColorPhotoCandidate() {

        val matchState =
            updateVisualMatchState(
                0f
            )

        if (
            matchState ==
            VisualMatchState.SEARCHING
        ) {

            verifiedColorPhotoBoundingBox =
                null

            resetVisualSimilarity()

            onVisualSimilarityCalculated(
                null
            )
        }

        Log.d(
            AI_TAG,
            """
            COLOR + PHOTO FUSION

            No HSV candidate.

            Match state:
            $matchState

            Verified box:
            ${verifiedColorPhotoBoundingBox ?: "None"}
            """.trimIndent()
        )
    }

    // =========================================================
    // PHOTO-ONLY SEARCH
    // =========================================================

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

        val fullBounds =
            RectF(
                cropRect
            )

        /*
         * -----------------------------------------------------
         * STAGE 1
         * Global square search.
         * -----------------------------------------------------
         */
        val coarseRegions =
            buildGlobalSquareRegions(
                bounds =
                    fullBounds
            )

        val coarseBest =
            findBestVisualRegion(
                image = image,
                regions =
                    coarseRegions,
                engine =
                    engine,
                reference =
                    reference
            )

        if (
            coarseBest == null
        ) {

            clearPhotoOnlyResult(
                image
            )

            return
        }

        /*
         * -----------------------------------------------------
         * STAGE 2
         * Multi-scale local refinement.
         * -----------------------------------------------------
         */
        val refinementRegions =
            buildMultiScaleRefinementRegions(
                parent =
                    coarseBest.rect,

                bounds =
                    fullBounds
            )

        val fineBest =
            findBestVisualRegion(
                image = image,
                regions =
                    refinementRegions,
                engine =
                    engine,
                reference =
                    reference
            )

        /*
         * A tighter crop can naturally have a slightly
         * lower embedding score because context changes.
         */
        val selectedRegion =
            if (
                fineBest != null &&
                fineBest.similarity >=
                coarseBest.similarity -
                PHOTO_REFINE_MAX_SCORE_DROP
            ) {

                fineBest

            } else {

                coarseBest
            }

        val candidateBox =
            selectedRegion.rect

        val rawSimilarity =
            selectedRegion.similarity

        /*
         * Candidate jump detection.
         */
        val oldAiBox =
            previousAiBoundingBox

        if (
            oldAiBox != null
        ) {

            val candidateIou =
                intersectionOverUnion(
                    oldAiBox,
                    candidateBox
                )

            if (
                candidateIou <
                AI_CANDIDATE_RESET_IOU
            ) {

                resetVisualSimilarity()
            }
        }

        /*
         * Smoothed score for display.
         */
        val stableSimilarity =
            smoothVisualSimilarity(
                rawSimilarity
            )

        /*
         * Raw measurement for temporal decisions.
         */
        val previousState =
            currentMatchState

        val matchState =
            updateVisualMatchState(
                rawSimilarity
            )

        /*
         * No temporal evidence yet.
         */
        if (
            matchState ==
            VisualMatchState.SEARCHING
        ) {

            previousBoundingBox =
                null

            previousAiBoundingBox =
                null

            missedDetections =
                0

            onDetectionResult(
                ColorDetectionResult(
                    matchPercent = 0f,
                    boundingBox = null,
                    cropRect =
                        Rect(
                            cropRect
                        ),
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
                PHOTO-ONLY: SEARCHING

                Coarse similarity:
                ${formatScore(coarseBest.similarity)}

                Fine similarity:
                ${
                    fineBest
                        ?.similarity
                        ?.let(::formatScore)
                        ?: "None"
                }

                Raw similarity:
                ${formatScore(rawSimilarity)}

                Stable similarity:
                ${formatScore(stableSimilarity)}

                Match state:
                $matchState

                Bounding box hidden.
                """.trimIndent()
            )

            return
        }

        /*
         * One weak scan should not immediately move
         * an already confirmed box to an unrelated area.
         */
        val keepPreviousBox =
            previousState ==
                    VisualMatchState.MATCH_CONFIRMED &&
                    matchState ==
                    VisualMatchState.MATCH_CONFIRMED &&
                    rawSimilarity <
                    POSSIBLE_MATCH_EXIT_THRESHOLD &&
                    previousBoundingBox != null

        val finalBoundingBox =
            if (
                keepPreviousBox
            ) {

                RectF(
                    previousBoundingBox!!
                )

            } else {

                stabilizeBoundingBox(
                    candidateBox
                )
            }

        if (
            !keepPreviousBox
        ) {

            previousAiBoundingBox =
                RectF(
                    candidateBox
                )
        }

        onDetectionResult(
            ColorDetectionResult(
                matchPercent = 0f,
                boundingBox =
                    finalBoundingBox,
                cropRect =
                    Rect(
                        cropRect
                    ),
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
            PHOTO-ONLY VISUAL SEARCH

            Coarse similarity:
            ${formatScore(coarseBest.similarity)}

            Coarse region:
            ${coarseBest.rect}

            Fine similarity:
            ${
                fineBest
                    ?.similarity
                    ?.let(::formatScore)
                    ?: "None"
            }

            Fine region:
            ${fineBest?.rect ?: "None"}

            Raw similarity:
            ${formatScore(rawSimilarity)}

            Stable similarity:
            ${formatScore(stableSimilarity)}

            Match state:
            $matchState

            Final region:
            ${finalBoundingBox ?: "None"}
            """.trimIndent()
        )
    }

    // =========================================================
    // GLOBAL PHOTO SEARCH
    // =========================================================

    private fun buildGlobalSquareRegions(
        bounds: RectF
    ): List<RectF> {

        if (
            bounds.width() <= 1f ||
            bounds.height() <= 1f
        ) {
            return emptyList()
        }

        val minimumDimension =
            min(
                bounds.width(),
                bounds.height()
            )

        val squareSize =
            minimumDimension *
                    PHOTO_COARSE_SQUARE_FRACTION

        val half =
            squareSize /
                    2f

        val centerXPositions =
            floatArrayOf(
                bounds.left +
                        half,

                bounds.centerX(),

                bounds.right -
                        half
            )

        val centerYPositions =
            floatArrayOf(
                bounds.top +
                        half,

                bounds.centerY(),

                bounds.bottom -
                        half
            )

        val result =
            ArrayList<RectF>(
                9
            )

        for (
        centerY in
        centerYPositions
        ) {

            for (
            centerX in
            centerXPositions
            ) {

                result.add(
                    createSquareRect(
                        centerX =
                            centerX,

                        centerY =
                            centerY,

                        requestedSize =
                            squareSize,

                        bounds =
                            bounds
                    )
                )
            }
        }

        return result
    }

    // =========================================================
    // MULTI-SCALE PHOTO REFINEMENT
    // =========================================================

    private fun buildMultiScaleRefinementRegions(
        parent: RectF,
        bounds: RectF
    ): List<RectF> {

        val baseSize =
            min(
                parent.width(),
                parent.height()
            )

        if (
            baseSize <= 1f
        ) {
            return emptyList()
        }

        val result =
            ArrayList<RectF>(
                PHOTO_FINE_SCALE_FACTORS.size *
                        5
            )

        for (
        scale in
        PHOTO_FINE_SCALE_FACTORS
        ) {

            val candidateSize =
                baseSize *
                        scale

            val movement =
                max(
                    0f,

                    (
                            baseSize -
                                    candidateSize
                            ) /
                            2f
                ) *
                        PHOTO_FINE_CENTER_SHIFT

            val centers =
                arrayOf(
                    Pair(
                        parent.centerX(),
                        parent.centerY()
                    ),

                    Pair(
                        parent.centerX() -
                                movement,
                        parent.centerY() -
                                movement
                    ),

                    Pair(
                        parent.centerX() +
                                movement,
                        parent.centerY() -
                                movement
                    ),

                    Pair(
                        parent.centerX() -
                                movement,
                        parent.centerY() +
                                movement
                    ),

                    Pair(
                        parent.centerX() +
                                movement,
                        parent.centerY() +
                                movement
                    )
                )

            for (
            center in
            centers
            ) {

                result.add(
                    createSquareRect(
                        centerX =
                            center.first,

                        centerY =
                            center.second,

                        requestedSize =
                            candidateSize,

                        bounds =
                            bounds
                    )
                )
            }
        }

        return result
    }

    private fun createSquareRect(
        centerX: Float,
        centerY: Float,
        requestedSize: Float,
        bounds: RectF
    ): RectF {

        val maximumSize =
            min(
                bounds.width(),
                bounds.height()
            )

        val size =
            requestedSize
                .coerceIn(
                    2f,
                    maximumSize
                )

        val half =
            size /
                    2f

        val minimumLeft =
            bounds.left

        val maximumLeft =
            bounds.right -
                    size

        val minimumTop =
            bounds.top

        val maximumTop =
            bounds.bottom -
                    size

        val left =
            (
                    centerX -
                            half
                    )
                .coerceIn(
                    minimumLeft,
                    maximumLeft
                )

        val top =
            (
                    centerY -
                            half
                    )
                .coerceIn(
                    minimumTop,
                    maximumTop
                )

        return RectF(
            left,
            top,
            left +
                    size,
            top +
                    size
        )
    }

    // =========================================================
    // VISUAL REGION COMPARISON
    // =========================================================

    private fun findBestVisualRegion(
        image: ImageProxy,
        regions: List<RectF>,
        engine: ImageSimilarityEngine,
        reference: Embedding
    ): ScoredRegion? {

        var bestRegion: RectF? =
            null

        var bestSimilarity =
            Float.NEGATIVE_INFINITY

        for (
        region in
        regions
        ) {

            var candidateBitmap: Bitmap? =
                null

            try {

                candidateBitmap =
                    createCandidateBitmap(
                        image = image,
                        candidateBox =
                            region,
                        paddingRatio =
                            0f
                    )

                if (
                    candidateBitmap == null
                ) {
                    continue
                }

                val candidateEmbedding =
                    engine
                        .createEmbeddingFromBitmap(
                            candidateBitmap
                        )

                val similarity =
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

                if (
                    similarity >
                    bestSimilarity
                ) {

                    bestSimilarity =
                        similarity

                    bestRegion =
                        RectF(
                            region
                        )
                }

            } catch (
                exception: Exception
            ) {

                Log.e(
                    AI_TAG,
                    "Visual region comparison failed",
                    exception
                )

            } finally {

                candidateBitmap
                    ?.recycle()
            }
        }

        val region =
            bestRegion
                ?: return null

        if (
            bestSimilarity ==
            Float.NEGATIVE_INFINITY
        ) {
            return null
        }

        return ScoredRegion(
            rect =
                region,

            similarity =
                bestSimilarity
        )
    }

    // =========================================================
    // MATCH STATE MACHINE
    // =========================================================

    private fun updateVisualMatchState(
        similarity: Float
    ): VisualMatchState {

        val previousState =
            currentMatchState

        when (
            currentMatchState
        ) {

            VisualMatchState.SEARCHING -> {

                negativeConfirmationCount =
                    0

                if (
                    similarity >=
                    POSSIBLE_MATCH_ENTER_THRESHOLD
                ) {

                    currentMatchState =
                        VisualMatchState
                            .POSSIBLE_MATCH

                    positiveConfirmationCount =
                        if (
                            similarity >=
                            MATCH_CONFIRM_THRESHOLD
                        ) {
                            1
                        } else {
                            0
                        }

                } else {

                    positiveConfirmationCount =
                        0
                }
            }

            VisualMatchState.POSSIBLE_MATCH -> {

                when {

                    similarity >=
                            MATCH_CONFIRM_THRESHOLD -> {

                        positiveConfirmationCount++

                        negativeConfirmationCount =
                            0

                        if (
                            positiveConfirmationCount >=
                            MATCH_CONFIRMATION_SCANS
                        ) {

                            currentMatchState =
                                VisualMatchState
                                    .MATCH_CONFIRMED

                            positiveConfirmationCount =
                                0

                            negativeConfirmationCount =
                                0
                        }
                    }

                    similarity <
                            POSSIBLE_MATCH_EXIT_THRESHOLD -> {

                        negativeConfirmationCount++

                        positiveConfirmationCount =
                            0

                        if (
                            negativeConfirmationCount >=
                            MATCH_LOST_SCANS
                        ) {

                            currentMatchState =
                                VisualMatchState
                                    .SEARCHING

                            negativeConfirmationCount =
                                0
                        }
                    }

                    else -> {

                        positiveConfirmationCount =
                            0

                        negativeConfirmationCount =
                            0
                    }
                }
            }

            VisualMatchState.MATCH_CONFIRMED -> {

                if (
                    similarity <
                    POSSIBLE_MATCH_EXIT_THRESHOLD
                ) {

                    negativeConfirmationCount++

                    if (
                        negativeConfirmationCount >=
                        MATCH_LOST_SCANS
                    ) {

                        currentMatchState =
                            VisualMatchState
                                .SEARCHING

                        positiveConfirmationCount =
                            0

                        negativeConfirmationCount =
                            0
                    }

                } else {

                    negativeConfirmationCount =
                        0
                }
            }
        }

        if (
            currentMatchState !=
            previousState
        ) {

            onMatchStateChanged(
                currentMatchState
            )

            Log.d(
                AI_TAG,
                """
                MATCH STATE CHANGED

                $previousState
                ->
                $currentMatchState

                Similarity:
                ${formatScore(similarity)}
                """.trimIndent()
            )
        }

        Log.d(
            AI_TAG,
            """
            Match state: $currentMatchState
            Positive confirmations: $positiveConfirmationCount
            Negative confirmations: $negativeConfirmationCount
            """.trimIndent()
        )

        return currentMatchState
    }

    private fun resetMatchState() {

        val changed =
            currentMatchState !=
                    VisualMatchState.SEARCHING

        currentMatchState =
            VisualMatchState.SEARCHING

        positiveConfirmationCount =
            0

        negativeConfirmationCount =
            0

        verifiedColorPhotoBoundingBox =
            null

        if (
            changed
        ) {

            onMatchStateChanged(
                currentMatchState
            )
        }
    }

    // =========================================================
    // CAMERA REGION -> BITMAP
    // =========================================================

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
            right -
                    left

        val bitmapHeight =
            bottom -
                    top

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
                top +
                        localY

            val rowOffset =
                bufferStart +
                        sourceY *
                        rowStride

            for (
            localX in
            0 until bitmapWidth
            ) {

                val sourceX =
                    left +
                            localX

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

    // =========================================================
    // CLEAR PHOTO-ONLY RESULT
    // =========================================================

    private fun clearPhotoOnlyResult(
        image: ImageProxy
    ) {

        previousBoundingBox =
            null

        previousAiBoundingBox =
            null

        missedDetections =
            0

        resetVisualSimilarity()
        resetMatchState()

        onDetectionResult(
            ColorDetectionResult(
                matchPercent = 0f,
                boundingBox = null,
                cropRect =
                    Rect(
                        image.cropRect
                    ),
                rotationDegrees =
                    image.imageInfo.rotationDegrees
            )
        )

        onVisualSimilarityCalculated(
            null
        )
    }

    // =========================================================
    // SMOOTHING
    // =========================================================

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
                start =
                    smoothedMatchPercent,

                end =
                    currentPercent,

                amount =
                    MATCH_SMOOTHING_ALPHA
            )

        return smoothedMatchPercent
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

        val candidateIou =
            intersectionOverUnion(
                previous,
                currentBox
            )

        if (
            candidateIou <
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

    // =========================================================
    // GEOMETRY
    // =========================================================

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
            intersectionArea <=
            0f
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
            unionArea <=
            0f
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
                        end -
                                start
                        ) *
                amount
    }

    // =========================================================
    // CONNECTED COMPONENT SEARCH
    // =========================================================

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

            while (
                queueStart <
                queueEnd
            ) {

                val index =
                    queue[
                        queueStart++
                    ]

                val x =
                    index %
                            width

                val y =
                    index /
                            width

                pixelCount++

                if (
                    x < minX
                ) {
                    minX = x
                }

                if (
                    x > maxX
                ) {
                    maxX = x
                }

                if (
                    y < minY
                ) {
                    minY = y
                }

                if (
                    y > maxY
                ) {
                    maxY = y
                }

                for (
                dy in
                -1..1
                ) {

                    for (
                    dx in
                    -1..1
                    ) {

                        if (
                            dx == 0 &&
                            dy == 0
                        ) {
                            continue
                        }

                        val nextX =
                            x +
                                    dx

                        val nextY =
                            y +
                                    dy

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

    // =========================================================
    // HSV COLOR MATCH
    // =========================================================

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
         * White / Gray / Black
         */
        if (
            targetSaturation <
            0.15f
        ) {

            /*
             * White
             */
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

            /*
             * Black
             */
            if (
                targetValue <
                0.25f
            ) {

                return (
                        pixelValue <
                                0.35f
                        )
            }

            /*
             * Gray
             */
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
                hueDistance <=
                        18f &&
                        saturationDistance <=
                        0.45f &&
                        valueDistance <=
                        0.50f
                )
    }

    private fun formatScore(
        value: Float
    ): String {

        return String.format(
            Locale.US,
            "%.4f",
            value
        )
    }

    // =========================================================
    // INTERNAL DATA
    // =========================================================

    private data class Region(
        val pixelCount: Int,
        val minX: Int,
        val minY: Int,
        val maxX: Int,
        val maxY: Int
    )

    private data class ScoredRegion(
        val rect: RectF,
        val similarity: Float
    )

    companion object {

        const val TAG =
            "LostLensFrame"

        private const val AI_TAG =
            "LostLensAI"

        /*
         * HSV
         */
        const val SAMPLE_STEP =
            4

        const val ANALYZE_EVERY_N_FRAMES =
            3

        const val MIN_REGION_SAMPLES =
            12

        const val COLOR_LOG_EVERY_N_FRAMES =
            30

        /*
         * Bounding-box stabilization
         */
        const val BOX_SMOOTHING_ALPHA =
            0.28f

        const val MATCH_SMOOTHING_ALPHA =
            0.25f

        const val SNAP_IOU_THRESHOLD =
            0.08f

        const val MAX_MISSED_DETECTIONS =
            2

        /*
         * Color + Photo AI
         *
         * HSV runs frequently.
         * Neural verification is less frequent.
         */
        const val AI_EVERY_N_FRAMES =
            15

        const val AI_BOX_PADDING_RATIO =
            0.18f

        /*
         * AI similarity smoothing
         */
        const val AI_SIMILARITY_SMOOTHING_ALPHA =
            0.30f

        const val AI_CANDIDATE_RESET_IOU =
            0.10f

        /*
         * Photo-only search
         */
        const val PHOTO_ONLY_SCAN_EVERY_N_FRAMES =
            60

        const val PHOTO_COARSE_SQUARE_FRACTION =
            0.68f

        val PHOTO_FINE_SCALE_FACTORS =
            floatArrayOf(
                0.78f,
                0.64f,
                0.52f,
                0.42f
            )

        const val PHOTO_FINE_CENTER_SHIFT =
            0.90f

        const val PHOTO_REFINE_MAX_SCORE_DROP =
            0.16f

        /*
         * =====================================================
         * TEMPORARY MATCH THRESHOLDS
         * =====================================================
         *
         * Development values.
         * Calibration comes later.
         */

        const val POSSIBLE_MATCH_ENTER_THRESHOLD =
            0.40f

        const val MATCH_CONFIRM_THRESHOLD =
            0.50f

        const val POSSIBLE_MATCH_EXIT_THRESHOLD =
            0.32f

        const val MATCH_CONFIRMATION_SCANS =
            2

        const val MATCH_LOST_SCANS =
            2
    }
}