package com.supernova.launcher

import android.content.Context
import android.content.Intent
import android.app.Dialog
import android.os.SystemClock
import android.view.ContextThemeWrapper
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.supernova.launcher.ui.FrequentAppsRowView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

// Inflate the tiles shared by apps and folders: the whole cell must launch,
// including visible labels, label gaps and padding, with gestures intact.
@RunWith(AndroidJUnit4::class)
class IconTileTouchTest {

    @Test
    fun iconAndPaddingLaunchWithOrWithoutLabels() = onTiles { tile, icon ->
        tap(tile, icon.x + icon.width / 2f, icon.y + icon.height / 2f)
        tap(tile, icon.left - 1f, icon.y + icon.height / 2f)
        tap(tile, 1f, 1f)
        tap(tile, tile.width - 1f, tile.height - 1f)
    }

    @Test
    fun visibleLabelsAndGapsLaunch() = onTiles { tile, icon ->
        val label = tile.getChildAt(1)?.takeIf { it.visibility == View.VISIBLE }
        if (label != null) {
            tap(tile, label.x + label.width / 2f, label.y + label.height / 2f)
            // Covers both vertical grids and horizontal drawer rows.
            tap(tile, (icon.right + label.left) / 2f, (icon.bottom + label.top) / 2f)
            tap(tile, label.x + label.width / 2f, label.bottom + 1f)
        }
    }

    @Test
    fun pressingAnIconHasNoTileBackground() = onTiles { tile, icon ->
        onMain {
            down(tile, icon.x + icon.width / 2f, icon.y + icon.height / 2f)
            assertNull("tile draws a press background", tile.background)
            assertNull("tile draws a press foreground", tile.foreground)
            cancel(tile)
        }
    }

    @Test
    fun accessibilityCanStillClickTheTile() = onTiles { tile, _ ->
        onMain {
            var clicked = false
            tile.setOnClickListener { clicked = true }
            tile.performClick()
            assertTrue(clicked)
        }
    }

    @Test
    fun movingOutsideTheTileCancelsThePressButKeepsTheSwipeStream() = onTiles { tile, icon ->
        onMain {
            var lastAction = -1
            tile.setOnTouchListener { _, event -> lastAction = event.actionMasked; false }
            down(tile, icon.x + icon.width / 2f, icon.y + icon.height / 2f)
            assertTrue(tile.isPressed)
            val now = SystemClock.uptimeMillis()
            val move = MotionEvent.obtain(now, now, MotionEvent.ACTION_MOVE, icon.x, tile.height + 100f, 0)
            tile.dispatchTouchEvent(move)
            move.recycle()
            assertFalse("leaving the tile kept its press active", tile.isPressed)
            assertTrue("swipe listener lost its move", lastAction == MotionEvent.ACTION_MOVE)
            cancel(tile)
        }
    }

    @Test
    fun cancelledLabelTapDoesNotLaunch() = onTiles { tile, _ ->
        onMain {
            var clicked = false
            tile.setOnClickListener { clicked = true }
            assertTrue(down(tile, tile.width / 2f, tile.height - 1f))
            cancel(tile)
            assertFalse(clicked)
            assertFalse(tile.isPressed)
        }
    }

    private fun onTiles(check: (ViewGroup, View) -> Unit) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val activity = instrumentation.startActivitySync(
            Intent(instrumentation.targetContext, LauncherActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
        try {
            val tiles = onMain {
                val context: Context = ContextThemeWrapper(activity, R.style.Theme_Supernova)
                listOf(R.layout.item_icon, R.layout.item_drawer_app, R.layout.item_drawer_app_row).flatMap { layout ->
                    listOf(false, true).map { labeled ->
                        (LayoutInflater.from(context).inflate(layout, null) as ViewGroup).apply {
                            (getChildAt(1) as TextView).apply {
                                text = "App or folder"
                                visibility = if (labeled) View.VISIBLE else View.GONE
                            }
                        }
                    }
                } + listOf(false, true).map { labeled ->
                    val row = FrequentAppsRowView(context)
                    val entries = listOf(FrequentAppsRowView.Entry("App", null) { })
                    if (labeled) row.bindLabeled(entries, android.graphics.Color.WHITE) else row.bind(entries)
                    row.getChildAt(0) as ViewGroup
                }
            }
            for (tile in tiles) {
                val dialog = onMain {
                    // Attach to a window so View's posted click runs normally.
                    Dialog(tile.context).apply {
                        (tile.parent as? ViewGroup)?.removeView(tile)
                        tile.setOnClickListener { }
                        val width = (160 * tile.resources.displayMetrics.density).toInt()
                        val height = (140 * tile.resources.displayMetrics.density).toInt()
                        setContentView(tile, ViewGroup.LayoutParams(width, height))
                        show()
                    }
                }
                try {
                    instrumentation.waitForIdleSync()
                    check(tile, tile.getChildAt(0))
                } finally {
                    onMain { dialog.dismiss() }
                }
            }
        } finally {
            onMain { activity.finish() }
        }
    }

    private fun tap(tile: View, x: Float, y: Float) {
        var clicks = 0
        onMain {
            tile.setOnClickListener { clicks++ }
            assertTrue("tile rejected touch at ($x, $y)", down(tile, x, y))
            val now = SystemClock.uptimeMillis()
            val up = MotionEvent.obtain(now, now, MotionEvent.ACTION_UP, x, y, 0)
            tile.dispatchTouchEvent(up)
            up.recycle()
        }
        InstrumentationRegistry.getInstrumentation().waitForIdleSync()
        assertEquals("tap at ($x, $y) did not launch exactly once", 1, clicks)
    }

    private fun <T> onMain(block: () -> T): T {
        var result: Result<T>? = null
        InstrumentationRegistry.getInstrumentation().runOnMainSync { result = runCatching(block) }
        return result!!.getOrThrow()
    }

    private fun down(tile: View, x: Float, y: Float): Boolean {
        val now = SystemClock.uptimeMillis()
        val event = MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, x, y, 0)
        return try {
            tile.dispatchTouchEvent(event)
        } finally {
            event.recycle()
        }
    }

    private fun cancel(tile: View) {
        val now = SystemClock.uptimeMillis()
        val event = MotionEvent.obtain(now, now, MotionEvent.ACTION_CANCEL, 0f, 0f, 0)
        tile.dispatchTouchEvent(event)
        event.recycle()
    }
}
