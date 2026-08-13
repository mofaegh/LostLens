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

    /*
     * Camera / color detection result.
     */
    var detectionResult by remember {
        mutableStateOf<ColorDetectionResult?>(null)
    }

    val colorMatchPercent =
        detectionResult?.matchPercent ?: 0f

    /*
     * AI reference-photo state.
     *
     * It resets automatically whenever
     * the selected reference photo changes.
     */
    var aiStatus by remember(
        selectedPhotoUri
    ) {

        mutableStateOf(
            if (selectedPhotoUri != null) {
                "Preparing AI reference..."
            } else {
                null
            }
        )
    }

    /*
     * This is our first actual AI inference.
     *
     * The selected reference image is sent
     * through MobileNetV3 via MediaPipe and
     * converted into an embedding vector.
     */
    LaunchedEffect(
        selectedPhotoUri
    ) {

        if (selectedPhotoUri == null) {

            aiStatus = null

            return@LaunchedEffect
        }

        aiStatus =
            "Preparing AI reference..."

        try {

            val embeddingSize =
                withContext(
                    Dispatchers.Default
                ) {

                    val engine =
                        ImageSimilarityEngine(
                            context
                        )

                    try {

                        val embedding =
                            engine.createEmbeddingFromUri(
                                Uri.parse(
                                    selectedPhotoUri
                                )
                            )

                        embedding
                            .floatEmbedding()
                            .size

                    } finally {

                        engine.close()
                    }
                }

            aiStatus =
                "AI reference ready"

            Log.d(
                AI_TAG,
                """
                Reference embedding created successfully.
                Dimensions: $embeddingSize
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

    Box(
        modifier =
            Modifier.fillMaxSize()
    ) {

        /*
         * Camera preview.
         */
        CameraPreview(
            selectedColorName =
                selectedColorName,

            selectedColorArgb =
                selectedColorArgb,

            onDetectionResult = { result ->

                detectionResult =
                    result
            },

            modifier =
                Modifier.fillMaxSize()
        )

        /*
         * Candidate Bounding Box.
         *
         * detectionResult.boundingBox has already
         * been converted into PreviewView coordinates.
         */
        val boundingBox =
            detectionResult?.boundingBox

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
                            x = boundingBox.left,
                            y = boundingBox.top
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

        /*
         * Back button.
         */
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
                text = "← Back",
                color = Color.White,
                fontSize = 15.sp
            )
        }

        /*
         * Bottom search status panel.
         */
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

            /*
             * Main search title.
             */
            Text(
                text =
                    when {

                        selectedColorName != null &&
                                selectedPhotoUri != null -> {

                            "Searching for $selectedColorName"
                        }

                        selectedColorName != null -> {

                            "Searching for $selectedColorName"
                        }

                        selectedPhotoUri != null -> {

                            "Searching with reference photo"
                        }

                        else -> {

                            "Searching..."
                        }
                    },

                color =
                    Color.White,

                fontSize =
                    15.sp,

                fontWeight =
                    FontWeight.SemiBold
            )

            /*
             * Classic CV / HSV status.
             */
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

            /*
             * AI reference-photo status.
             */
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
                        when (
                            aiStatus
                        ) {

                            "AI reference ready" ->
                                Color.White

                            "AI reference failed" ->
                                Color.White.copy(
                                    alpha = 0.90f
                                )

                            else ->
                                Color.White.copy(
                                    alpha = 0.70f
                                )
                        },

                    fontSize =
                        12.sp
                )
            }
        }
    }
}

@Composable
private fun CameraPreview(
    selectedColorName: String?,
    selectedColorArgb: Int?,
    onDetectionResult: (ColorDetectionResult) -> Unit,
    modifier: Modifier = Modifier
) {

    val context =
        LocalContext.current

    val lifecycleOwner =
        context as LifecycleOwner

    /*
     * Camera preview surface.
     */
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

    /*
     * CameraX provider.
     */
    val cameraProviderFuture =
        remember {

            ProcessCameraProvider
                .getInstance(
                    context
                )
        }

    /*
     * Dedicated analyzer thread.
     */
    val cameraExecutor =
        remember {

            Executors
                .newSingleThreadExecutor()
        }

    /*
     * CameraX ImageAnalysis.
     *
     * We request RGBA frames because
     * FrameAnalyzer directly reads RGB values.
     */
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

    /*
     * Native CameraX PreviewView
     * inside Jetpack Compose.
     */
    AndroidView(
        factory = {

            previewView
        },

        modifier =
            modifier
    )

    DisposableEffect(
        lifecycleOwner,
        previewView,
        selectedColorName,
        selectedColorArgb
    ) {

        val mainExecutor =
            ContextCompat
                .getMainExecutor(
                    context
                )

        /*
         * Attach our custom computer-vision analyzer.
         */
        imageAnalysis.setAnalyzer(
            cameraExecutor,

            FrameAnalyzer(
                selectedColorName =
                    selectedColorName,

                selectedColorArgb =
                    selectedColorArgb,

                onDetectionResult = { result ->

                    /*
                     * FrameAnalyzer runs on the
                     * background camera executor.
                     *
                     * UI updates must happen
                     * on the main thread.
                     */
                    mainExecutor.execute {

                        val analysisBox =
                            result.boundingBox

                        /*
                         * Convert ImageAnalysis
                         * bounding-box coordinates
                         * into PreviewView coordinates.
                         */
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
                }
            )
        )

        /*
         * Camera initialization.
         */
        val listener =
            Runnable {

                try {

                    val cameraProvider =
                        cameraProviderFuture
                            .get()

                    /*
                     * Wait until PreviewView
                     * has real dimensions.
                     */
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

                            /*
                             * Remove old use cases before
                             * binding the new pipeline.
                             */
                            cameraProvider
                                .unbindAll()

                            /*
                             * PreviewView ViewPort helps
                             * Preview and ImageAnalysis
                             * use matching sensor regions.
                             */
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

                                /*
                                 * Safe fallback.
                                 */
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

        /*
         * Cleanup when leaving SearchScreen.
         */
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

/*
 * Convert coordinates from ImageAnalysis
 * into PreviewView coordinates.
 */
private fun createAnalysisToPreviewMatrix(
    cropRect: Rect,
    rotationDegrees: Int,
    previewWidth: Int,
    previewHeight: Int
): Matrix {

    val matrix =
        Matrix()

    /*
     * Source:
     * ImageAnalysis crop corners.
     */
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

    /*
     * Destination:
     * PreviewView corners.
     */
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

    /*
     * Normalize rotation.
     */
    val normalizedRotation =
        (
                rotationDegrees % 360 +
                        360
                ) % 360

    /*
     * Each vertex contains x + y,
     * therefore one 90-degree corner
     * shift equals two array entries.
     */
    val vertexSize =
        2

    val shiftOffset =
        normalizedRotation /
                90 *
                vertexSize

    val originalDestination =
        destination.clone()

    for (
    index in source.indices
    ) {

        val sourceIndex =
            (
                    index +
                            shiftOffset
                    ) %
                    source.size

        destination[index] =
            originalDestination[
                sourceIndex
            ]
    }

    /*
     * Build perspective transform.
     */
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