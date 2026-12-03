package com.supernova.launcher

import android.view.ContextThemeWrapper
import android.os.SystemClock
import android.view.View
import android.widget.LinearLayout
import android.widget.OverScroller
import androidx.coordinatorlayout.widget.CoordinatorLayout
import androidx.customview.widget.ViewDragHelper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.supernova.launcher.ui.DrawerSettleSpeed
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DrawerSettleSpeedTest {
    @Test
    fun nativeSheetSettles25PercentFasterWithTheSameEndpoints() {
        for (closing in listOf(true, false)) {
            for (top in listOf(100, 400, 800)) {
                val original = settle(top, closing, faster = false)
                val faster = settle(top, closing, faster = true)
                assertTrue("native sheet did not animate", original.duration > 0)
                // Measure the real scrollers; allow scheduling/polling jitter.
                assertEquals("duration at $top, closing=$closing",
                    original.duration / 1.25, faster.duration.toDouble(), 12.0)
                assertEquals(original.startY, faster.startY)
                assertEquals(original.finalY, faster.finalY)
                assertEquals(if (closing) SIZE else 0, faster.finalY)
            }
        }
    }

    private fun settle(top: Int, closing: Boolean, faster: Boolean): Motion {
        lateinit var scroller: OverScroller
        var startedAt = 0L
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            scroller = startSettle(top, closing, faster) { startedAt = SystemClock.uptimeMillis() }
        }
        while (scroller.computeScrollOffset()) SystemClock.sleep(1)
        return Motion(SystemClock.uptimeMillis() - startedAt, scroller.startY, scroller.finalY)
    }

    private fun startSettle(top: Int, closing: Boolean, faster: Boolean, onStart: () -> Unit): OverScroller {
        val context = ContextThemeWrapper(InstrumentationRegistry.getInstrumentation().targetContext,
            R.style.Theme_Supernova)
        val parent = CoordinatorLayout(context)
        val sheet = LinearLayout(context)
        val behavior = BottomSheetBehavior<LinearLayout>().apply {
            isHideable = true
            skipCollapsed = true
            peekHeight = 0
            state = if (closing) BottomSheetBehavior.STATE_EXPANDED else BottomSheetBehavior.STATE_HIDDEN
        }
        parent.addView(sheet, CoordinatorLayout.LayoutParams(SIZE, SIZE).apply { this.behavior = behavior })
        val exact = View.MeasureSpec.makeMeasureSpec(SIZE, View.MeasureSpec.EXACTLY)
        parent.measure(exact, exact)
        parent.layout(0, 0, SIZE, SIZE)
        if (faster) {
            assertTrue("could not configure the bundled Material behavior", DrawerSettleSpeed.attach(sheet, behavior))
            assertTrue("attachment must not compound the speed", DrawerSettleSpeed.attach(sheet, behavior))
        }
        sheet.offsetTopAndBottom(top - sheet.top)
        onStart()
        behavior.state = if (closing) BottomSheetBehavior.STATE_HIDDEN else BottomSheetBehavior.STATE_EXPANDED
        val helper = BottomSheetBehavior::class.java.getDeclaredField("viewDragHelper").apply {
            isAccessible = true
        }.get(behavior)
        return ViewDragHelper::class.java.getDeclaredField("mScroller").apply {
            isAccessible = true
        }.get(helper) as OverScroller
    }

    private data class Motion(val duration: Long, val startY: Int, val finalY: Int)

    private companion object {
        const val SIZE = 1000
    }
}
