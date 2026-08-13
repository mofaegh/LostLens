package com.mofaegh.lostlens.ui.search

import android.graphics.Matrix
import android.graphics.Rect
import android.graphics.RectF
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
import com.mofaegh.lostlens.camera.ColorDetectionResult
import com.mofaegh.lostlens.camera.FrameAnalyzer
import java.util.Locale
import java.util.concurrent.Executors

@Composable
fun SearchScreen(
    selectedColorName: String?,
    selectedColorArgb: Int?,
    onBack: () -> Unit
) {

    /*
     * The bounding box stored here has already
     * been mapped into PreviewView coordinates.
     */
    var detectionResult by remember {
        mutableStateOf<ColorDetectionResult?>(null)
    }

    val colorMatchPercent =
        detectionResult?.matchPercent
            ?: 0f

    Box(
        modifier = Modifier.fillMaxSize()
    ) {

        /*
         * Camera preview is drawn first.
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
         * Candidate bounding-box overlay.
         *
         * Because this Canvas and PreviewView
         * both fill the same parent Box, their
         * coordinate origins line up.
         */
        val boundingBox =
            detectionResult?.boundingBox

        if (boundingBox != null) {

            Canvas(
                modifier =
                    Modifier.fillMaxSize()
            ) {

                drawRoundRect(
                    color = Color.White,

                    topLeft = Offset(
                        x = boundingBox.left,
                        y = boundingBox.top
                    ),

                    size = Size(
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

                    style = Stroke(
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
            onClick = onBack,

            modifier = Modifier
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
         * Search status panel.
         */
        Column(
            modifier = Modifier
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
                    if (
                        selectedColorName != null
                    ) {

                        "Searching for $selectedColorName"

                    } else {

                        "Searching..."
                    },

                color = Color.White,

                fontSize = 15.sp,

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

                    fontSize = 13.sp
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

                    fontSize = 12.sp
                )
            }
        }
    }
}

@Composable
private fun CameraPreview(
    selectedColorName: String?,
    selectedColorArgb: Int?,
    onDetectionResult:
        (ColorDetectionResult) -> Unit,
    modifier: Modifier = Modifier
) {

    val context =
        LocalContext.current

    val lifecycleOwner =
        context as LifecycleOwner

    /*
     * PreviewView automatically handles the
     * preview's visual rotation/scaling.
     */
    val previewView = remember {

        PreviewView(context).apply {

            scaleType =
                PreviewView.ScaleType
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
                .getInstance(context)
        }

    val cameraExecutor =
        remember {

            Executors
                .newSingleThreadExecutor()
        }

    /*
     * Request RGBA frames so FrameAnalyzer
     * can access RGB channels directly.
     */
    val imageAnalysis =
        remember {

            ImageAnalysis.Builder()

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

        modifier = modifier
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
         * Receive raw ImageAnalysis coordinates,
         * then map them into PreviewView coordinates
         * before updating Compose.
         */
        imageAnalysis.setAnalyzer(
            cameraExecutor,

            FrameAnalyzer(
                selectedColorName =
                    selectedColorName,

                selectedColorArgb =
                    selectedColorArgb,

                onDetectionResult = { result ->

                    mainExecutor.execute {

                        val analysisBox =
                            result.boundingBox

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
         * When ProcessCameraProvider is ready,
         * wait until PreviewView has been laid out
         * before asking it for a ViewPort.
         */
        val listener =
            Runnable {

                try {

                    val cameraProvider =
                        cameraProviderFuture
                            .get()

                    previewView.post {

                        try {

                            val preview =
                                Preview.Builder()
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

                            /*
                             * PreviewView.getViewPort()
                             * returns null before layout.
                             *
                             * post{} normally means the
                             * view is already measured,
                             * but we keep a safe fallback.
                             */
                            val viewPort =
                                previewView.viewPort

                            if (
                                viewPort != null
                            ) {

                                val useCaseGroup =
                                    UseCaseGroup.Builder()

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
                                 *
                                 * Camera still works even
                                 * if ViewPort was not ready.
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

        cameraProviderFuture.addListener(
            listener,
            mainExecutor
        )

        onDispose {

            imageAnalysis
                .clearAnalyzer()

            if (
                cameraProviderFuture.isDone
            ) {

                try {

                    cameraProviderFuture
                        .get()
                        .unbindAll()

                } catch (
                    _: Exception
                ) {
                    // Nothing to clean up
                }
            }

            cameraExecutor
                .shutdown()
        }
    }
}

/*
 * Maps coordinates from ImageAnalysis's
 * ImageProxy coordinate system to the
 * PreviewView coordinate system.
 *
 * This follows CameraX's documented
 * ImageAnalysis -> PreviewView mapping.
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
     * Crop rectangle corners in the
     * ImageAnalysis buffer.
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
     * ImageProxy.rotationDegrees is the
     * clockwise rotation needed for the
     * image to appear upright.
     *
     * CameraX's documented approach is
     * to rotate the destination vertices
     * by one corner for every 90 degrees.
     */
    val vertexSize =
        2

    val shiftOffset =
        (
                (
                        rotationDegrees % 360 +
                                360
                        ) % 360
                ) / 90 * vertexSize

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