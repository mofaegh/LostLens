package com.mofaegh.lostlens.camera

import android.graphics.Color
import android.util.Log
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy

class FrameAnalyzer(
    private val selectedColorName: String?,
    private val selectedColorArgb: Int?
) : ImageAnalysis.Analyzer {

    private var frameCount = 0

    private val selectedColorHsv: FloatArray? =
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

            if (frameCount % 30 == 0) {

                Log.d(
                    TAG,
                    """
                    Frame received
                    Width: ${image.width}
                    Height: ${image.height}
                    Rotation: ${image.imageInfo.rotationDegrees}°
                    Format: ${image.format}

                    Target color: ${selectedColorName ?: "None"}
                    Target Hue: ${selectedColorHsv?.get(0) ?: "None"}
                    Target Saturation: ${selectedColorHsv?.get(1) ?: "None"}
                    Target Value: ${selectedColorHsv?.get(2) ?: "None"}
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

    companion object {
        const val TAG = "LostLensFrame"
    }
}