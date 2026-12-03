package com.supernova.launcher

import android.animation.ValueAnimator
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.view.ContextThemeWrapper
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.supernova.launcher.ui.LaunchAnimation
import com.supernova.launcher.ui.LaunchPrelude
import com.supernova.launcher.ui.settings.preview.LaunchStage
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/** Compare frames from the actual launch overlay with the settings renderer. */
@RunWith(AndroidJUnit4::class)
class LaunchAnimationParityTest {
    @Test
    fun adaptiveIconPreviewMatchesTheActualLift() = onMain {
        val context = ContextThemeWrapper(InstrumentationRegistry.getInstrumentation().targetContext, R.style.Theme_Supernova)
        val root = FrameLayout(context).apply { layout(0, 0, 600, 1000) }
        val side = (40 * context.resources.displayMetrics.density).toInt()
        val iconRect = Rect(50, 100, 50 + side, 100 + side)
        val icon = ImageView(context)
        root.addView(icon)
        icon.layout(iconRect.left, iconRect.top, iconRect.right, iconRect.bottom)
        val host = FrameLayout(context)
        val stage = LaunchStage(host, View(context), ImageView(context), Color.BLUE)
        host.measure(exact(600), exact(1000))
        host.layout(0, 0, 600, 1000)
        val prelude = LaunchPrelude(root)
        val bitmap = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
        try {
            prelude.liftIcon(icon, RectF(iconRect), bitmap, side.toFloat(), 1f) { }
            val animator = field(prelude, "animator") as ValueAnimator
            for (ms in listOf(0L, 30L, 50L, 70L)) {
                animator.currentPlayTime = ms
                stage.reset()
                stage.open(LaunchAnimation.ADAPTIVE_ICON, ms, iconRect)
                val actual = field(prelude, "floating") as Drawable
                val preview = field(stage, "lift") as ImageView
                assertEquals("lift alpha at ${ms}ms", actual.alpha / 255f, preview.alpha, 0.005f)
                val previewBounds = RectF(0f, 0f, preview.width.toFloat(), preview.height.toFloat())
                preview.matrix.mapRect(previewBounds)
                assertEquals("lift left at ${ms}ms", actual.bounds.left.toFloat(), previewBounds.left, 1f)
                assertEquals("lift top at ${ms}ms", actual.bounds.top.toFloat(), previewBounds.top, 1f)
                assertEquals("lift width at ${ms}ms", actual.bounds.width().toFloat(), previewBounds.width(), 2f)
            }
        } finally {
            prelude.clear()
            bitmap.recycle()
        }
    }

    @Test
    fun circlePreviewMatchesTheActualFill() = onMain {
        val context = ContextThemeWrapper(InstrumentationRegistry.getInstrumentation().targetContext, R.style.Theme_Supernova)
        val root = FrameLayout(context).apply { layout(0, 0, 600, 1000) }
        val host = FrameLayout(context)
        val stage = LaunchStage(host, View(context), ImageView(context), Color.BLUE)
        host.layout(0, 0, 600, 1000)
        val prelude = LaunchPrelude(root)
        try {
            prelude.circle(82f, 132f, Color.BLUE, 280L) { }
            val animator = field(prelude, "animator") as ValueAnimator
            for (ms in listOf(30L, 100L, 200L)) {
                animator.currentPlayTime = ms
                stage.reset()
                stage.open(LaunchAnimation.CIRCLE, ms, Rect(50, 100, 114, 164))
                val actual = field(field(prelude, "circle")!!, "progress") as Float
                val preview = field(field(stage, "circle")!!, "radius") as Float
                val reach = kotlin.math.hypot(518f, 868f)
                assertEquals("circle progress at ${ms}ms", actual, preview / reach, 0.001f)
            }
        } finally {
            prelude.clear()
        }
    }

    private fun field(owner: Any, name: String): Any? = owner.javaClass.getDeclaredField(name).apply {
        isAccessible = true
    }.get(owner)

    private fun exact(size: Int) = View.MeasureSpec.makeMeasureSpec(size, View.MeasureSpec.EXACTLY)
    private fun onMain(block: () -> Unit) = InstrumentationRegistry.getInstrumentation().runOnMainSync(block)
}
