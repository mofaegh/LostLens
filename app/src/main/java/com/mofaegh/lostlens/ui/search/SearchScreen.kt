package com.mofaegh.lostlens.ui.search

import android.graphics.Matrix
import android.graphics.Rect
import android.graphics.RectF
import android.net.Uri
import android.util.Log
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.core.UseCaseGroup
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import com.google.mediapipe.tasks.components.containers.Embedding
import com.mofaegh.lostlens.ai.ImageSimilarityEngine
import com.mofaegh.lostlens.camera.ColorDetectionResult
import com.mofaegh.lostlens.camera.FrameAnalyzer
import java.util.Locale
import java.util.concurrent.Executors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun SearchScreen(
    selectedColorName: String?,
    selectedColorArgb: Int?,
    selectedPhotoUri: String?,
    onBack: () -> Unit
) {

    val context =
        LocalContext.current

    var detectionResult by remember {
        mutableStateOf<ColorDetectionResult?>(null)
    }

    var imageSimilarityEngine by remember {
        mutableStateOf<ImageSimilarityEngine?>(null)
    }

    var referenceEmbedding by remember {
        mutableStateOf<Embedding?>(null)
    }

    var visualSimilarity by remember {
        mutableStateOf<Float?>(null)
    }

    var aiStatus by remember(
        selectedPhotoUri
    ) {

        mutableStateOf(
            if (
                selectedPhotoUri != null
            ) {
                "Preparing AI reference..."
            } else {
                null
            }
        )
    }

    val colorMatchPercent =
        detectionResult
            ?.matchPercent
            ?: 0f

    /*
     * Build reference embedding and keep both
     * the engine and embedding alive.
     */
    LaunchedEffect(
        selectedPhotoUri
    ) {

        imageSimilarityEngine =
            null

        referenceEmbedding =
            null

        visualSimilarity =
            null

        if (
            selectedPhotoUri == null
        ) {

            aiStatus =
                null

            return@LaunchedEffect
        }

        aiStatus =
            "Preparing AI reference..."

        try {

            val engineAndEmbedding =
                withContext(
                    Dispatchers.Default
                ) {

                    val engine =
                        ImageSimilarityEngine(
                            context
                        )

                    try {

                        val embedding =
                            engine
                                .createEmbeddingFromUri(
                                    Uri.parse(
                                        selectedPhotoUri
                                    )
                                )

                        Pair(
                            engine,
                            embedding
                        )

                    } catch (
                        exception: Exception
                    ) {

                        engine.close()

                        throw exception
                    }
                }

            imageSimilarityEngine =
                engineAndEmbedding.first

            referenceEmbedding =
                engineAndEmbedding.second

            aiStatus =
                "AI reference ready"

            Log.d(
                AI_TAG,
                """
                Reference embedding created successfully.
                Dimensions: ${
                    engineAndEmbedding
                        .second
                        .floatEmbedding()
                        .size
                }
                """.trimIndent()
            )

        } catch (
            exception: Exception
        ) {

            aiStatus =
                "AI reference failed"

            Log.e(
                AI_TAG,
                "Failed to create reference embedding",
                exception
            )
        }
    }

    /*
     * Close the MediaPipe task when its engine
     * is replaced or SearchScreen disappears.
     */
    DisposableEffect(
        imageSimilarityEngine
    ) {

        val engineForThisEffect =
            imageSimilarityEngine

        onDispose {

            engineForThisEffect
                ?.close()
        }
    }

    Box(
        modifier =
            Modifier.fillMaxSize()
    ) {

        CameraPreview(
            selectedColorName =
                selectedColorName,

            selectedColorArgb =
                selectedColorArgb,

            imageSimilarityEngine =
                imageSimilarityEngine,

            referenceEmbedding =
                referenceEmbedding,

            onDetectionResult = { result ->

                detectionResult =
                    result
            },

            onVisualSimilarityCalculated = {
                    similarity ->

                visualSimilarity =
                    similarity
            },

            modifier =
                Modifier.fillMaxSize()
        )

        val boundingBox =
            detectionResult
                ?.boundingBox

        if (
            boundingBox != null
        ) {

            Canvas(
                modifier =
                    Modifier.fillMaxSize()
            ) {

                drawRoundRect(
                    color =
                        Color.White,

                    topLeft =
                        Offset(
                            x =
                                boundingBox.left,

                            y =
                                boundingBox.top
                        ),

                    size =
                        Size(
                            width =
                                boundingBox.width(),

                            height =
                                boundingBox.height()
                        ),

                    cornerRadius =
                        CornerRadius(
                            x = 22f,
                            y = 22f
                        ),

                    style =
                        Stroke(
                            width =
                                4.dp.toPx()
                        )
                )
            }
        }

        TextButton(
            onClick =
                onBack,

            modifier =
                Modifier
                    .align(
                        Alignment.TopStart
                    )
                    .padding(
                        start = 16.dp,
                        top = 18.dp
                    )
                    .background(
                        color =
                            Color.Black.copy(
                                alpha = 0.45f
                            ),

                        shape =
                            RoundedCornerShape(
                                18.dp
                            )
                    )
        ) {

            Text(
                text =
                    "← Back",

                color =
                    Color.White,

                fontSize =
                    15.sp
            )
        }

        Column(
            modifier =
                Modifier
                    .align(
                        Alignment.BottomCenter
                    )
                    .padding(
                        horizontal = 20.dp,
                        vertical = 32.dp
                    )
                    .background(
                        color =
                            Color.Black.copy(
                                alpha = 0.62f
                            ),

                        shape =
                            RoundedCornerShape(
                                24.dp
                            )
                    )
                    .padding(
                        horizontal = 22.dp,
                        vertical = 14.dp
                    ),

            horizontalAlignment =
                Alignment.CenterHorizontally
        ) {

            Text(
                text =
                    when {

                        selectedColorName != null ->

                            "Searching for $selectedColorName"

                        selectedPhotoUri != null ->

                            "Searching with reference photo"

                        else ->

                            "Searching..."
                    },

                color =
                    Color.White,

                fontSize =
                    15.sp,

                fontWeight =
                    FontWeight.SemiBold
            )

            if (
                selectedColorArgb != null
            ) {

                Text(
                    text =
                        String.format(
                            Locale.US,
                            "Color match: %.1f%%",
                            colorMatchPercent
                        ),

                    modifier =
                        Modifier.padding(
                            top = 4.dp
                        ),

                    color =
                        Color.White.copy(
                            alpha = 0.85f
                        ),

                    fontSize =
                        13.sp
                )

                Text(
                    text =
                        if (
                            detectionResult
                                ?.boundingBox != null
                        ) {

                            "Candidate region detected"

                        } else {

                            "Looking for a clear region..."
                        },

                    modifier =
                        Modifier.padding(
                            top = 3.dp
                        ),

                    color =
                        Color.White.copy(
                            alpha = 0.70f
                        ),

                    fontSize =
                        12.sp
                )
            }

            if (
                aiStatus != null
            ) {

                Text(
                    text =
                        aiStatus!!,

                    modifier =
                        Modifier.padding(
                            top = 3.dp
                        ),

                    color =
                        Color.White.copy(
                            alpha =
                                if (
                                    aiStatus ==
                                    "AI reference ready"
                                ) {
                                    0.90f
                                } else {
                                    0.70f
                                }
                        ),

                    fontSize =
                        12.sp
                )
            }

            if (
                aiStatus ==
                "AI reference ready"
            ) {

                if (
                    aiStatus ==
                    "AI reference ready"
                ) {

                    if (
                        visualSimilarity != null
                    ) {

                        Text(
                            text =
                                String.format(
                                    Locale.US,
                                    "Visual similarity: %.3f",
                                    visualSimilarity
                                ),

                            modifier =
                                Modifier.padding(
                                    top = 4.dp
                                ),

                            color =
                                Color.White,

                            fontSize =
                                13.sp,

                            fontWeight =
                                FontWeight.SemiBold
                        )

                    } else {

                        Text(
                            text =
                                if (
                                    selectedColorArgb == null
                                ) {
                                    "Scanning visually for the reference..."
                                } else {
                                    "Waiting for AI candidate comparison..."
                                },

                            modifier =
                                Modifier.padding(
                                    top = 3.dp
                                ),

                            color =
                                Color.White.copy(
                                    alpha = 0.65f
                                ),

                            fontSize =
                                12.sp
                        )
                    }
                } else if (
                    visualSimilarity != null
                ) {

                    Text(
                        text =
                            String.format(
                                Locale.US,
                                "Visual similarity: %.3f",
                                visualSimilarity
                            ),

                        modifier =
                            Modifier.padding(
                                top = 4.dp
                            ),

                        color =
                            Color.White,

                        fontSize =
                            13.sp,

                        fontWeight =
                            FontWeight.SemiBold
                    )

                } else {

                    Text(
                        text =
                            "Waiting for AI candidate comparison...",

                        modifier =
                            Modifier.padding(
                                top = 3.dp
                            ),

                        color =
                            Color.White.copy(
                                alpha = 0.65f
                            ),

                        fontSize =
                            12.sp
                    )
                }
            }
        }
    }
}

@Composable
private fun CameraPreview(
    selectedColorName: String?,
    selectedColorArgb: Int?,
    imageSimilarityEngine:
    ImageSimilarityEngine?,
    referenceEmbedding:
    Embedding?,
    onDetectionResult:
        (ColorDetectionResult) -> Unit,
    onVisualSimilarityCalculated:
        (Float?) -> Unit,
    modifier: Modifier = Modifier
) {

    val context =
        LocalContext.current

    val lifecycleOwner =
        context as LifecycleOwner

    val previewView =
        remember {

            PreviewView(
                context
            ).apply {

                scaleType =
                    PreviewView
                        .ScaleType
                        .FILL_CENTER

                implementationMode =
                    PreviewView
                        .ImplementationMode
                        .COMPATIBLE
            }
        }

    val cameraProviderFuture =
        remember {

            ProcessCameraProvider
                .getInstance(
                    context
                )
        }

    val imageAnalysis =
        remember {

            ImageAnalysis
                .Builder()

                .setOutputImageFormat(
                    ImageAnalysis
                        .OUTPUT_IMAGE_FORMAT_RGBA_8888
                )

                .setBackpressureStrategy(
                    ImageAnalysis
                        .STRATEGY_KEEP_ONLY_LATEST
                )

                .build()
        }

    AndroidView(
        factory = {

            previewView
        },

        modifier =
            modifier
    )

    /*
     * This effect restarts once when the AI
     * reference becomes ready. Its executor
     * is created inside the effect so a restarted
     * effect never reuses a shutdown executor.
     */
    DisposableEffect(
        lifecycleOwner,
        previewView,
        selectedColorName,
        selectedColorArgb,
        imageSimilarityEngine,
        referenceEmbedding
    ) {

        val mainExecutor =
            ContextCompat
                .getMainExecutor(
                    context
                )

        val cameraExecutor =
            Executors
                .newSingleThreadExecutor()

        imageAnalysis.setAnalyzer(
            cameraExecutor,

            FrameAnalyzer(
                selectedColorName =
                    selectedColorName,

                selectedColorArgb =
                    selectedColorArgb,

                imageSimilarityEngine =
                    imageSimilarityEngine,

                referenceEmbedding =
                    referenceEmbedding,

                onDetectionResult = { result ->

                    mainExecutor.execute {

                        val analysisBox =
                            result
                                .boundingBox

                        if (
                            analysisBox != null &&
                            previewView.width > 0 &&
                            previewView.height > 0
                        ) {

                            val previewBox =
                                RectF(
                                    analysisBox
                                )

                            val matrix =
                                createAnalysisToPreviewMatrix(
                                    cropRect =
                                        result.cropRect,

                                    rotationDegrees =
                                        result.rotationDegrees,

                                    previewWidth =
                                        previewView.width,

                                    previewHeight =
                                        previewView.height
                                )

                            matrix.mapRect(
                                previewBox
                            )

                            onDetectionResult(
                                result.copy(
                                    boundingBox =
                                        previewBox
                                )
                            )

                        } else {

                            onDetectionResult(
                                result
                            )
                        }
                    }
                },

                onVisualSimilarityCalculated = {
                        similarity ->

                    mainExecutor.execute {

                        onVisualSimilarityCalculated(
                            similarity
                        )
                    }
                }
            )
        )

        val listener =
            Runnable {

                try {

                    val cameraProvider =
                        cameraProviderFuture
                            .get()

                    previewView.post {

                        try {

                            val preview =
                                Preview
                                    .Builder()
                                    .build()
                                    .also {

                                        it.surfaceProvider =
                                            previewView
                                                .surfaceProvider
                                    }

                            val cameraSelector =
                                CameraSelector
                                    .DEFAULT_BACK_CAMERA

                            cameraProvider
                                .unbindAll()

                            val viewPort =
                                previewView
                                    .viewPort

                            if (
                                viewPort != null
                            ) {

                                val useCaseGroup =
                                    UseCaseGroup
                                        .Builder()

                                        .setViewPort(
                                            viewPort
                                        )

                                        .addUseCase(
                                            preview
                                        )

                                        .addUseCase(
                                            imageAnalysis
                                        )

                                        .build()

                                cameraProvider
                                    .bindToLifecycle(
                                        lifecycleOwner,
                                        cameraSelector,
                                        useCaseGroup
                                    )

                            } else {

                                cameraProvider
                                    .bindToLifecycle(
                                        lifecycleOwner,
                                        cameraSelector,
                                        preview,
                                        imageAnalysis
                                    )
                            }

                            Log.d(
                                CAMERA_TAG,
                                "Preview and ImageAnalysis started"
                            )

                        } catch (
                            exception: Exception
                        ) {

                            Log.e(
                                CAMERA_TAG,
                                "Camera binding failed",
                                exception
                            )
                        }
                    }

                } catch (
                    exception: Exception
                ) {

                    Log.e(
                        CAMERA_TAG,
                        "Camera provider failed",
                        exception
                    )
                }
            }

        cameraProviderFuture
            .addListener(
                listener,
                mainExecutor
            )

        onDispose {

            imageAnalysis
                .clearAnalyzer()

            if (
                cameraProviderFuture
                    .isDone
            ) {

                try {

                    cameraProviderFuture
                        .get()
                        .unbindAll()

                } catch (
                    _: Exception
                ) {
                    // Nothing to clean up.
                }
            }

            cameraExecutor
                .shutdown()
        }
    }
}

private fun createAnalysisToPreviewMatrix(
    cropRect: Rect,
    rotationDegrees: Int,
    previewWidth: Int,
    previewHeight: Int
): Matrix {

    val matrix =
        Matrix()

    val source =
        floatArrayOf(

            cropRect.left.toFloat(),
            cropRect.top.toFloat(),

            cropRect.right.toFloat(),
            cropRect.top.toFloat(),

            cropRect.right.toFloat(),
            cropRect.bottom.toFloat(),

            cropRect.left.toFloat(),
            cropRect.bottom.toFloat()
        )

    val destination =
        floatArrayOf(

            0f,
            0f,

            previewWidth.toFloat(),
            0f,

            previewWidth.toFloat(),
            previewHeight.toFloat(),

            0f,
            previewHeight.toFloat()
        )

    val normalizedRotation =
        (
                rotationDegrees % 360 +
                        360
                ) % 360

    val vertexSize =
        2

    val shiftOffset =
        normalizedRotation /
                90 *
                vertexSize

    val originalDestination =
        destination.clone()

    for (
    index in
    source.indices
    ) {

        val sourceIndex =
            (
                    index +
                            shiftOffset
                    ) %
                    source.size

        destination[
            index
        ] =
            originalDestination[
                sourceIndex
            ]
    }

    matrix.setPolyToPoly(
        source,
        0,
        destination,
        0,
        4
    )

    return matrix
}

private const val CAMERA_TAG =
    "LostLensCamera"

private const val AI_TAG =
    "LostLensAI"