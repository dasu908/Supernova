package com.supernova.launcher

import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.RectF
import android.graphics.RenderNode
import android.os.Build
import android.util.Log
import android.graphics.drawable.ColorDrawable
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.PopupWindow
import androidx.core.graphics.createBitmap
import androidx.recyclerview.widget.RecyclerView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import com.supernova.launcher.data.ItemType
import com.supernova.launcher.data.LauncherItem
import com.supernova.launcher.ui.FolderGridMorph
import com.supernova.launcher.ui.FolderIconDrawable
import com.supernova.launcher.ui.FolderMemberAdapter
import com.supernova.launcher.ui.FolderMode
import com.supernova.launcher.ui.FolderPopup
import com.supernova.launcher.ui.FolderScroll
import com.supernova.launcher.ui.FolderPreviewPick
import com.supernova.launcher.ui.FolderPreviewStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class FolderGridMorphTest {
    private class CountedIcon(color: Int) : ColorDrawable(color) {
        var draws = 0
        override fun draw(canvas: Canvas) {
            draws++
            super.draw(canvas)
        }
    }

    @Test
    fun onlyOverflowMovesToTheVacantSlotAndClippedIconsStayOut() = checkMorph(FolderMode.WINDOW, FolderScroll.VERTICAL)

    @Test
    fun immersiveHorizontalFolderUsesTheSamePreviewDestinations() =
        checkMorph(FolderMode.IMMERSIVE, FolderScroll.HORIZONTAL)

    private fun checkMorph(mode: FolderMode, scroll: FolderScroll) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        context.startActivity(Intent(context, LauncherActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        var activity: LauncherActivity? = null
        val deadline = SystemClock.uptimeMillis() + 5000
        while (activity == null && SystemClock.uptimeMillis() < deadline) {
            instrumentation.runOnMainSync {
                activity = ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED)
                    .filterIsInstance<LauncherActivity>().firstOrNull()
            }
            if (activity == null) SystemClock.sleep(16)
        }
        assertNotNull(activity)
        val members = List(10) { LauncherItem("morph-$it", ItemType.APP, label = "App $it") }
        val colors = List(10) { Color.rgb(30 + it * 20, 220 - it * 15, 50 + it * 10) }
        val counted = colors.map(::CountedIcon)
        lateinit var source: ImageView
        lateinit var folder: FolderIconDrawable
        lateinit var adapter: FolderMemberAdapter
        lateinit var popup: PopupWindow
        instrumentation.runOnMainSync {
            val host = activity!!
            folder = FolderIconDrawable(colors.take(9).map(::ColorDrawable), 150)
            source = ImageView(host).apply { setImageDrawable(folder) }
            host.addContentView(source, FrameLayout.LayoutParams(150, 150).apply { leftMargin = 50; topMargin = 300 })
            source.measure(View.MeasureSpec.makeMeasureSpec(150, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(150, View.MeasureSpec.EXACTLY))
            source.layout(50, 300, 200, 450)
            adapter = FolderMemberAdapter(context.appGraph.catalog, true, onClick = {}, onLongPress = { _, _ -> }).apply {
                shortcutIcon = { counted[members.indexOf(it)] }
            }
            popup = FolderPopup(host).show(source, "Travel", members, adapter, columnsOverride = 4,
                mode = mode, scroll = scroll, animate = false, onRename = {})
        }
        try {
            instrumentation.waitForIdleSync()
            instrumentation.runOnMainSync {
                val root = popup.contentView as ViewGroup
                val grid = root.findViewById<RecyclerView>(R.id.folderGrid)
                assertEquals("ten apps leave two empty places in the third open row", 10, grid.childCount)
                val preview = FolderPreviewPick.shown(members, FolderPreviewStyle.GRID, false, 9, windowColumns = 4)
                val morph = FolderGridMorph.create(root, grid, source, preview.map { it.id }, adapter)
                assertNotNull("a grid preview must use individual icon motion", morph)
                val rootAt = IntArray(2).also(root::getLocationOnScreen)
                val sourceAt = IntArray(2).also(source::getLocationOnScreen)
                val slots = folder.gridMemberBounds()
                val bitmap = createBitmap(root.width, root.height)
                try {
                    // Travel's visible rows stay in place. Only Uber Eats
                    // (index 7) fills the vacant bottom-right preview slot.
                    for (position in listOf(0, 1, 2, 4, 5, 6, 8, 9, 7)) {
                        val tile = grid.findViewHolderForAdapterPosition(position)!!.itemView
                        val icon = tile.findViewById<ImageView>(R.id.icon)
                        val at = IntArray(2).also(icon::getLocationOnScreen)
                        val slotIndex = preview.indexOf(members[position])
                        val end = RectF(slots[slotIndex]).apply {
                            source.imageMatrix.mapRect(this)
                            offset((sourceAt[0] - rootAt[0]).toFloat(), (sourceAt[1] - rootAt[1]).toFloat())
                        }
                        if (position != 7) assertEquals(position / 4, slotIndex / 3)
                        else assertEquals(8, slotIndex)
                        for (expansion in listOf(1f, 0.75f, 0.5f, 0.25f)) {
                            morph!!.show(expansion)
                            bitmap.eraseColor(Color.TRANSPARENT)
                            morph.draw(Canvas(bitmap))
                            val cx = end.centerX() + (at[0] - rootAt[0] + icon.width / 2f - end.centerX()) * expansion
                            val cy = end.centerY() + (at[1] - rootAt[1] + icon.height / 2f - end.centerY()) * expansion
                            assertEquals("app $position at expansion $expansion follows its own slot",
                                colors[position], bitmap.getPixel(cx.toInt(), cy.toInt()))
                            assertEquals("the live icon must not also draw in the shrinking card", 0f, icon.alpha)
                        }
                    }
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        val node = RenderNode("folder-frame-test")
                        node.setPosition(0, 0, root.width, root.height)
                        // Warm recording caches, then measure steady motion.
                        var canvas = node.beginRecording()
                        morph!!.draw(canvas)
                        node.endRecording()
                        val before = counted.sumOf { it.draws }
                        val start = SystemClock.elapsedRealtimeNanos()
                        repeat(120) { index ->
                            morph.show(0.2f + index / 200f)
                            canvas = node.beginRecording()
                            morph.draw(canvas)
                            node.endRecording()
                        }
                        val elapsed = (SystemClock.elapsedRealtimeNanos() - start) / 1_000_000.0
                        val redraws = counted.sumOf { it.draws } - before
                        Log.i("FolderFrameCost", "120 frames: ${elapsed}ms; icon redraws=$redraws")
                        node.discardDisplayList()
                        assertEquals("steady animation must reuse icon display lists", 0, redraws)
                    }
                    morph!!.show(0.5f)
                    bitmap.eraseColor(Color.TRANSPARENT)
                    morph.draw(Canvas(bitmap))
                    val pixels = IntArray(bitmap.width * bitmap.height)
                    bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
                    assertTrue("clipped Hyatt must not fly into the preview", colors[3] !in pixels)
                    // Hyatt is not in the preview and is never hidden for an
                    // overlay flight. Repeated frames must not re-layout tiles.
                    val omitted = grid.findViewHolderForAdapterPosition(3)!!.itemView
                    assertEquals(1f, omitted.findViewById<View>(R.id.icon).alpha)
                    val beforeLeft = omitted.left
                    val beforeTop = omitted.top
                    repeat(100) { morph!!.show(it / 100f) }
                    assertEquals(beforeLeft, omitted.left)
                    assertEquals(beforeTop, omitted.top)
                    morph!!.show(0f)
                    bitmap.eraseColor(Color.TRANSPARENT)
                    morph.draw(Canvas(bitmap))
                    val expected = createBitmap(source.width, source.height)
                    source.draw(Canvas(expected))
                    for (y in 0 until source.height) for (x in 0 until source.width) {
                        assertEquals("closed endpoint must match the actual folder icon", expected.getPixel(x, y),
                            bitmap.getPixel(sourceAt[0] - rootAt[0] + x, sourceAt[1] - rootAt[1] + y))
                    }
                    expected.recycle()
                } finally {
                    morph!!.dispose()
                    bitmap.recycle()
                }
                for (i in 0 until grid.childCount) {
                    assertEquals(1f, grid.getChildAt(i).findViewById<View>(R.id.icon).alpha)
                }
            }
        } finally {
            instrumentation.runOnMainSync {
                popup.dismiss()
                assertTrue("animations disabled dismisses immediately", !popup.isShowing)
                assertEquals(View.VISIBLE, source.visibility)
                (source.parent as? ViewGroup)?.removeView(source)
            }
        }
    }
}
