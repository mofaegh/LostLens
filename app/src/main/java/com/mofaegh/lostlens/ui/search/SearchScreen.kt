package com.mofaegh.lostlens.ui.search

import android.util.Log
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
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
import androidx.compose.ui.graphics.Color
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

    var detectionResult by remember {
        mutableStateOf<ColorDetectionResult?>(null)
    }

    val colorMatchPercent =
        detectionResult?.matchPercent ?: 0f

    Box(
        modifier = Modifier.fillMaxSize()
    ) {

        CameraPreview(
            selectedColorName = selectedColorName,
            selectedColorArgb = selectedColorArgb,

            onDetectionResult = { result ->
                detectionResult = result
            },

            modifier = Modifier.fillMaxSize()
        )

        // Back button
        TextButton(
            onClick = onBack,
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(
                    start = 16.dp,
                    top = 18.dp
                )
                .background(
                    color = Color.Black.copy(alpha = 0.45f),
                    shape = RoundedCornerShape(18.dp)
                )
        ) {
            Text(
                text = "← Back",
                color = Color.White,
                fontSize = 15.sp
            )
        }

        // Search information panel
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(
                    horizontal = 20.dp,
                    vertical = 32.dp
                )
                .background(
                    color = Color.Black.copy(alpha = 0.62f),
                    shape = RoundedCornerShape(24.dp)
                )
                .padding(
                    horizontal = 22.dp,
                    vertical = 14.dp
                ),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {

            Text(
                text = if (selectedColorName != null) {
                    "Searching for $selectedColorName"
                } else {
                    "Searching..."
                },
                color = Color.White,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold
            )

            if (selectedColorArgb != null) {

                Text(
                    text = String.format(
                        Locale.US,
                        "Color match: %.1f%%",
                        colorMatchPercent
                    ),
                    modifier = Modifier.padding(top = 4.dp),
                    color = Color.White.copy(alpha = 0.85f),
                    fontSize = 13.sp
                )

                Text(
                    text = if (
                        detectionResult?.boundingBox != null
                    ) {
                        "Candidate region detected"
                    } else {
                        "Looking for a clear region..."
                    },
                    modifier = Modifier.padding(top = 3.dp),
                    color = Color.White.copy(alpha = 0.70f),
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
    onDetectionResult: (ColorDetectionResult) -> Unit,
    modifier: Modifier = Modifier
) {

    val context = LocalContext.current

    /*
     * MainActivity is a ComponentActivity,
     * so the current Activity context
     * is also a LifecycleOwner.
     */
    val lifecycleOwner =
        context as LifecycleOwner

    val previewView = remember {

        PreviewView(context).apply {

            scaleType =
                PreviewView.ScaleType.FILL_CENTER

            implementationMode =
                PreviewView.ImplementationMode.COMPATIBLE
        }
    }

    val cameraProviderFuture = remember {
        ProcessCameraProvider.getInstance(context)
    }

    val cameraExecutor = remember {
        Executors.newSingleThreadExecutor()
    }

    val imageAnalysis = remember {

        ImageAnalysis.Builder()

            .setOutputImageFormat(
                ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888
            )

            .setBackpressureStrategy(
                ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST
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
            ContextCompat.getMainExecutor(context)

        imageAnalysis.setAnalyzer(
            cameraExecutor,

            FrameAnalyzer(
                selectedColorName = selectedColorName,
                selectedColorArgb = selectedColorArgb,

                onDetectionResult = { result ->

                    /*
                     * FrameAnalyzer works on a background thread.
                     * Compose state must be updated on the main thread.
                     */
                    mainExecutor.execute {
                        onDetectionResult(result)
                    }
                }
            )
        )

        val listener = Runnable {

            try {

                val cameraProvider =
                    cameraProviderFuture.get()

                val preview =
                    Preview.Builder()
                        .build()
                        .also {

                            it.surfaceProvider =
                                previewView.surfaceProvider
                        }

                val cameraSelector =
                    CameraSelector.DEFAULT_BACK_CAMERA

                cameraProvider.unbindAll()

                cameraProvider.bindToLifecycle(
                    lifecycleOwner,
                    cameraSelector,
                    preview,
                    imageAnalysis
                )

                Log.d(
                    "LostLensCamera",
                    "Preview and ImageAnalysis started"
                )

            } catch (exception: Exception) {

                Log.e(
                    "LostLensCamera",
                    "Camera initialization failed",
                    exception
                )
            }
        }

        cameraProviderFuture.addListener(
            listener,
            mainExecutor
        )

        onDispose {

            imageAnalysis.clearAnalyzer()

            if (cameraProviderFuture.isDone) {

                try {

                    cameraProviderFuture
                        .get()
                        .unbindAll()

                } catch (_: Exception) {
                    // Nothing to clean up
                }
            }

            cameraExecutor.shutdown()
        }
    }
}