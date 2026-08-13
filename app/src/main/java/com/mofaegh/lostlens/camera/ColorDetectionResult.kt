package com.mofaegh.lostlens.camera

import android.graphics.Rect
import android.graphics.RectF

data class ColorDetectionResult(
    val matchPercent: Float,
    val boundingBox: RectF?,
    val cropRect: Rect,
    val rotationDegrees: Int
)