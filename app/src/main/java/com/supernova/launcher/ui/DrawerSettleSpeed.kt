package com.supernova.launcher.ui

import android.content.Context
import android.view.View
import android.view.animation.Interpolator
import android.widget.OverScroller
import androidx.customview.widget.ViewDragHelper
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.supernova.launcher.runLogged

// Material exposes no duration control for its drag/nested-scroll settling.
// Keep its gesture decisions, endpoints and interpolator; scale only the
// duration passed to its scroller. These bundled-library fields are pinned
// by proguard-rules.pro and covered by an integration test. If a dependency
// changes the fields, keep the original scroller and log the failed install.
internal object DrawerSettleSpeed {
    fun attach(sheet: View, behavior: BottomSheetBehavior<*>): Boolean =
        runLogged("adjust drawer settle speed") {
            val helper = BottomSheetBehavior::class.java.getDeclaredField("viewDragHelper").apply {
                isAccessible = true
            }.get(behavior) as? ViewDragHelper ?: return@runLogged false
            val scrollerField = ViewDragHelper::class.java.getDeclaredField("mScroller").apply {
                isAccessible = true
            }
            val original = scrollerField.get(helper) as OverScroller
            if (original is FasterScroller) return@runLogged true
            if (!original.isFinished) return@runLogged false
            val curve = ViewDragHelper::class.java.getDeclaredField("mInterpolator").apply {
                isAccessible = true
            }.get(helper) as Interpolator
            scrollerField.set(helper, FasterScroller(sheet.context, curve))
            true
        }.getOrDefault(false)

    private class FasterScroller(context: Context, curve: Interpolator) : OverScroller(context, curve) {
        override fun startScroll(startX: Int, startY: Int, dx: Int, dy: Int, duration: Int) {
            super.startScroll(startX, startY, dx, dy, (duration * DrawerOpenCurve.DURATION_SCALE).toInt())
        }
    }
}
