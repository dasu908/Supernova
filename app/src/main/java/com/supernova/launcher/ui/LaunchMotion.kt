package com.supernova.launcher.ui

import android.graphics.Path
import android.graphics.RectF
import android.view.animation.DecelerateInterpolator
import android.view.animation.PathInterpolator

/** Launcher-owned motion, shared by the launch overlay and the settings preview. */
@Suppress("MagicNumber") // Bezier control points define the shared motion curves.
object LaunchMotion {
    const val CIRCLE_MS = 280L
    val circleCurve = DecelerateInterpolator(1.5f)
    private val aggressive = PathInterpolator(0.2f, 0f, 0f, 1f)
    private val exaggerated = PathInterpolator(
        Path().apply {
            moveTo(0f, 0f)
            cubicTo(0.05f, 0f, 0.133333f, 0.08f, 0.166666f, 0.4f)
            cubicTo(0.225f, 0.94f, 0.5f, 1f, 1f, 1f)
        }
    )

    fun liftBounds(lift: IconLift, icon: RectF, ms: Float): RectF {
        val scale = 1f + (lift.endScale - 1f) * exaggerated.getInterpolation(lift.scaleProgress(ms))
        val centerX = icon.centerX() + lift.dx * aggressive.getInterpolation(lift.xProgress(ms))
        val centerY = icon.centerY() + lift.dy * aggressive.getInterpolation(lift.yProgress(ms))
        val halfWidth = icon.width() * scale / 2f
        val halfHeight = icon.height() * scale / 2f
        return RectF(centerX - halfWidth, centerY - halfHeight, centerX + halfWidth, centerY + halfHeight)
    }
}
