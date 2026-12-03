package com.supernova.launcher.ui

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.widget.LinearLayout

// An icon followed by its label. The whole tile, including the label and
// padding, accepts touches. Keep its normal listeners so swipes, menus and
// drags receive the whole stream, including moves beyond the tile.
class IconTileLayout @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : LinearLayout(context, attrs) {

    private var pressCancelled = false
    private var pressProgress = 0f
    private var pressTarget = 0f
    private var pressAnimator: ValueAnimator? = null

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        val inside = event.x >= 0f && event.x < width && event.y >= 0f && event.y < height
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                pressCancelled = false
                if (!inside) return false
                // RecyclerView delays the normal pressed state while deciding
                // whether this is a scroll. Acknowledge the finger immediately.
                if (isEnabled && isClickable) animatePress(true)
            }
            MotionEvent.ACTION_MOVE, MotionEvent.ACTION_UP -> if (!inside && !pressCancelled) {
                // Cancel the click/long-press without cancelling a swipe or
                // drag listener's stream. A lift outside the tile cannot launch.
                val cancel = MotionEvent.obtain(event)
                cancel.action = MotionEvent.ACTION_CANCEL
                super.onTouchEvent(cancel)
                cancel.recycle()
                pressCancelled = true
            }
            MotionEvent.ACTION_CANCEL -> animatePress(false)
        }
        if (pressCancelled || event.actionMasked == MotionEvent.ACTION_UP) animatePress(false)
        return super.dispatchTouchEvent(event)
    }

    override fun setPressed(pressed: Boolean) {
        super.setPressed(pressed)
        animatePress(pressed && !pressCancelled)
    }

    private fun animatePress(pressed: Boolean) {
        val target = if (pressed) 1f else 0f
        if (pressTarget == target) return
        pressTarget = target
        pressAnimator?.cancel()
        pressAnimator = null
        if (!AnimationScale.touchFeedbackEnabled || !isAttachedToWindow) {
            pressProgress = target
            invalidate()
        } else if (pressProgress != target) {
            pressAnimator = ValueAnimator.ofFloat(pressProgress, target).apply {
                duration = if (pressed) PRESS_MS else RELEASE_MS
                interpolator = DecelerateInterpolator()
                addUpdateListener {
                    pressProgress = it.animatedValue as Float
                    invalidate()
                }
                start()
            }
        }
    }

    override fun drawChild(canvas: Canvas, child: View, drawingTime: Long): Boolean {
        if (child !== getChildAt(0) || pressProgress == 0f) return super.drawChild(canvas, child, drawingTime)
        // Compress just the artwork, keeping the label and touch bounds still.
        // Drawing rather than changing view scale also leaves launch snapshots
        // and drag geometry at their original size.
        val save = canvas.save()
        val scale = 1f - PRESS_COMPRESSION * pressProgress
        canvas.scale(scale, scale, (child.left + child.right) / 2f, (child.top + child.bottom) / 2f)
        val drawn = super.drawChild(canvas, child, drawingTime)
        canvas.restoreToCount(save)
        return drawn
    }

    override fun onDetachedFromWindow() {
        clearPress()
        super.onDetachedFromWindow()
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (visibility != View.VISIBLE) clearPress()
    }

    private fun clearPress() {
        pressAnimator?.cancel()
        pressAnimator = null
        pressProgress = 0f
        pressTarget = 0f
        invalidate()
    }

    private companion object {
        const val PRESS_COMPRESSION = 0.03f
        const val PRESS_MS = 70L
        const val RELEASE_MS = 140L
    }
}
