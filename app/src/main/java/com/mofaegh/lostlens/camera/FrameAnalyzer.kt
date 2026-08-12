package com.mofaegh.lostlens.camera

import android.util.Log
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy

class FrameAnalyzer : ImageAnalysis.Analyzer {

    private var frameCount = 0

    override fun analyze(image: ImageProxy) {

        try {
            frameCount++

            // Log only once every 30 frames
            // so Logcat does not get flooded.
            if (frameCount % 30 == 0) {

                Log.d(
                    TAG,
                    """
                    Frame received
                    Width: ${image.width}
                    Height: ${image.height}
                    Rotation: ${image.imageInfo.rotationDegrees}°
                    Format: ${image.format}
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

            // Every ImageProxy must be closed.
            image.close()
        }
    }

    companion object {
        const val TAG = "LostLensFrame"
    }
}