package com.supernova.launcher.ui.settings

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.graphics.Bitmap
import android.graphics.Canvas
import android.util.LruCache
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import androidx.core.graphics.createBitmap
import androidx.core.view.OneShotPreDrawListener
import androidx.core.view.doOnPreDraw
import androidx.interpolator.view.animation.FastOutSlowInInterpolator
import com.supernova.launcher.data.LauncherPrefs
import com.supernova.launcher.ui.Animations
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Whole-page motion, independent of row animations and navigation state.
 * Back previews never navigate: only a committed gesture runs [navigate]'s change.
 */
class SettingsPageMotion(
    private val host: FrameLayout,
    private val page: View,
    private val prefs: () -> LauncherPrefs
) {
    // Small, bounded previews rather than retaining full live settings pages.
    private val history = LruCache<Any, Bitmap>(HISTORY_SIZE)
    private var animator: ValueAnimator? = null
    private var pending: OneShotPreDrawListener? = null
    private var picture: ImageView? = null
    private var changing = false
    private var progress = 0f
    private var direction = 1f
    var predicting: Boolean = false
        private set

    fun navigate(from: Any, current: () -> Any, back: Boolean, change: () -> Unit) {
        if (changing) {
            change()
            return
        }
        val completing = predicting && back
        val start = if (completing) progress else 0f
        val side = if (completing) direction else if (page.layoutDirection == View.LAYOUT_DIRECTION_RTL) -1f else 1f
        settle()
        val before = snapshot()
        if (before != null) history.put(from, before)
        val outgoing = before?.takeIf { Animations.enabled(prefs()) }?.let { image(it, behind = false) }
        picture = outgoing
        changing = true
        try {
            change()
        } finally {
            changing = false
        }
        if (outgoing == null || from == current()) {
            settle()
            return
        }
        // Cover the reused views until their new header, preview and rows have
        // all laid out. There is never a frame containing half of each page.
        page.alpha = 0f
        pending = host.doOnPreDraw {
            pending = null
            animate(start, 1f, PAGE_MS) { value -> navigationFrame(value, outgoing, back, side) }
        }
    }

    fun startBack(destination: Any?, fromRight: Boolean) {
        settle()
        if (!Animations.enabled(prefs()) || page.width == 0) return
        direction = if (fromRight) -1f else 1f
        picture = destination?.let(history::get)?.let { image(it, behind = true) }
        predicting = true
        backFrame(0f)
    }

    fun progressBack(value: Float) {
        if (predicting) backFrame(value.coerceIn(0f, 1f))
    }

    fun cancelBack() {
        if (!predicting) return
        predicting = false
        animate(progress, 0f, CANCEL_MS, ::backFrame)
    }

    private fun backFrame(value: Float) {
        progress = value
        page.translationX = direction * page.width * value
        page.scaleX = 1f - BACK_SCALE * value
        page.scaleY = page.scaleX
        picture?.let {
            it.translationX = -direction * page.width * PARALLAX * (1f - value)
            it.alpha = PREVIEW_ALPHA + (1f - PREVIEW_ALPHA) * value
        }
    }

    private fun navigationFrame(value: Float, outgoing: View, back: Boolean, side: Float) {
        if (back) {
            outgoing.translationX = side * page.width * value
            outgoing.scaleX = 1f - BACK_SCALE * value
            outgoing.scaleY = outgoing.scaleX
            page.translationX = -side * page.width * PARALLAX * (1f - value)
            page.alpha = PREVIEW_ALPHA + (1f - PREVIEW_ALPHA) * value
        } else {
            outgoing.translationX = -side * page.width * PARALLAX * value
            outgoing.alpha = 1f - value
            page.translationX = side * page.width * PARALLAX * (1f - value)
            page.alpha = value
        }
    }

    private fun animate(from: Float, to: Float, baseMs: Long, frame: (Float) -> Unit) {
        frame(from)
        animator = ValueAnimator.ofFloat(from, to).apply {
            duration = Animations.duration(prefs(), (baseMs * kotlin.math.abs(to - from)).toLong())
            interpolator = FastOutSlowInInterpolator()
            addUpdateListener { frame(it.animatedValue as Float) }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) = settle()
            })
            start()
        }
    }

    private fun image(bitmap: Bitmap, behind: Boolean): ImageView = ImageView(host.context).apply {
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        scaleType = ImageView.ScaleType.FIT_XY
        setImageBitmap(bitmap)
        val params = FrameLayout.LayoutParams(page.width, page.height).apply {
            leftMargin = page.left - host.paddingLeft
            topMargin = page.top - host.paddingTop
        }
        host.addView(this, if (behind) 0 else host.childCount, params)
    }

    private fun snapshot(): Bitmap? {
        if (page.width == 0 || page.height == 0 || !Animations.enabled(prefs())) return null
        val scale = min(1f, SNAPSHOT_SIDE / max(page.width, page.height).toFloat())
        val bitmap = createBitmap((page.width * scale).roundToInt(), (page.height * scale).roundToInt())
        val canvas = Canvas(bitmap)
        canvas.scale(scale, scale)
        page.draw(canvas)
        return bitmap
    }

    // Also used for interrupted navigation and leaving the activity. Never
    // leave a half-transformed page or an invisible view accepting touches.
    fun settle(clearHistory: Boolean = false) {
        pending?.removeListener()
        pending = null
        animator?.let { running ->
            animator = null
            running.removeAllListeners()
            running.cancel()
        }
        picture?.let(host::removeView)
        picture = null
        page.translationX = 0f
        page.scaleX = 1f
        page.scaleY = 1f
        page.alpha = 1f
        progress = 0f
        predicting = false
        if (clearHistory) history.evictAll()
    }

    private companion object {
        const val HISTORY_SIZE = 6
        const val SNAPSHOT_SIDE = 1024f
        const val PAGE_MS = 260L
        const val CANCEL_MS = 180L
        const val PARALLAX = 0.14f
        const val BACK_SCALE = 0.04f
        const val PREVIEW_ALPHA = 0.7f
    }
}
