package com.supernova.launcher

import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.widget.ImageView
import com.supernova.launcher.ui.FolderIconDrawable
import android.os.SystemClock
import android.os.Build
import android.view.View
import android.view.LayoutInflater
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.widget.FrameLayout
import android.widget.PopupWindow
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import com.supernova.launcher.data.ItemType
import com.supernova.launcher.data.LauncherItem
import com.supernova.launcher.ui.FolderMemberAdapter
import com.supernova.launcher.ui.FolderPopup
import com.supernova.launcher.ui.FolderMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class FolderCloseAnimationTest {
    @Test
    fun iconsAndCardCollapseTogetherWithoutASecondWindowAnimation() = checkClose(1f, 300)

    @Test
    fun fastCloseKeepsIconsAndCardTogether() = checkClose(0.5f, 300)

    @Test
    fun closingDuringOpenKeepsIconsAndCardTogether() = checkClose(1f, 80)

    // Allow several rendered frames for lifecycle assertions on emulators.
    // Fast dismissal remains covered above and by directDismiss below; the
    // morph test checks intermediate icon positions without relying on time.
    @Test
    fun windowFolderReplacesAndRestoresItsSource() = checkClose(2f, 600, FolderMode.WINDOW)

    @Test
    fun immersiveFolderReplacesAndRestoresItsSource() = checkClose(2f, 600, FolderMode.IMMERSIVE)

    @Test
    fun gridClosingDuringOpenReversesItsCurrentFrame() = checkClose(2f, 80, FolderMode.WINDOW)

    @Test
    fun backRestoresTheFolderSource() = checkClose(1f, 300, FolderMode.WINDOW, back = true)

    @Test
    fun directDismissRestoresTheFolderSource() = checkClose(0.5f, 300, FolderMode.WINDOW, directDismiss = true)

    private fun checkClose(
        speed: Float,
        openTime: Long,
        mode: FolderMode? = null,
        directDismiss: Boolean = false,
        back: Boolean = false
    ) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        context.startActivity(Intent(context, LauncherActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        var activity: LauncherActivity? = null
        val deadline = SystemClock.uptimeMillis() + 3000
        while (activity == null && SystemClock.uptimeMillis() < deadline) {
            instrumentation.runOnMainSync {
                activity = ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED)
                    .filterIsInstance<LauncherActivity>().firstOrNull()
            }
            if (activity == null) SystemClock.sleep(16)
        }
        assertTrue("launcher did not resume", activity != null)
        lateinit var popup: PopupWindow
        var source: View? = null
        instrumentation.runOnMainSync {
            val host = activity!!
            if (mode != null) {
                source = LayoutInflater.from(host).inflate(R.layout.item_icon, null)
                source!!.findViewById<ImageView>(R.id.icon).setImageDrawable(
                    FolderIconDrawable(List(6) { ColorDrawable(Color.RED) }, 150)
                )
                host.addContentView(source, FrameLayout.LayoutParams(180, 220).apply { leftMargin = 40; topMargin = 400 })
                source!!.measure(View.MeasureSpec.makeMeasureSpec(180, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(220, View.MeasureSpec.EXACTLY))
                source!!.layout(40, 400, 220, 620)
            }
            val adapter = FolderMemberAdapter(context.appGraph.catalog, true, onClick = {}, onLongPress = { _, _ -> })
            popup = FolderPopup(host).show(source ?: host.findViewById(R.id.desktopSearchBar), "Test folder",
                (0..5).map { LauncherItem("test-$it", ItemType.APP, label = "App $it") },
                adapter, mode = mode ?: FolderMode.WINDOW, animate = true, speed = speed, onRename = {})
        }
        try {
            // A cold launcher can delay the popup's first layout; start the
            // timing check once its open animation has actually drawn.
            val firstFrameDeadline = SystemClock.uptimeMillis() + 3000
            var drawn = false
            while (!drawn && SystemClock.uptimeMillis() < firstFrameDeadline) {
                instrumentation.runOnMainSync { drawn = popup.contentView.alpha > 0f }
                if (!drawn) SystemClock.sleep(16)
            }
            assertTrue("folder did not draw", drawn)
            SystemClock.sleep(openTime)
            var initialScale = 1f
            var initialAlpha = 1f
            // (alpha, scale) of each frame drawn while closing.
            val samples = mutableListOf<Pair<Float, Float>>()
            var sampling = false
            instrumentation.runOnMainSync {
                source?.let { assertEquals("folder icon remained behind the open card", View.INVISIBLE, it.visibility) }
                val card = popup.contentView.findViewById<View>(R.id.folderCard)
                if (mode == FolderMode.IMMERSIVE) {
                    val dim = popup.contentView.findViewById<View>(R.id.folderDim)
                    assertEquals("opening must preserve the configured scrim opacity", 0xB3, dim.background.alpha)
                    assertEquals("dim must reach behind the status bar", 0, dim.top)
                    assertEquals("dim must reach behind the navigation bar", popup.contentView.height, dim.bottom)
                }
                initialScale = card.scaleX
                // The card and scrim fade; the window's root stays opaque.
                initialAlpha = card.alpha
                // Sample on the drawing thread. Polling from the test thread
                // can miss every frame of the 60ms fast-close animation.
                popup.contentView.viewTreeObserver.addOnPreDrawListener(object : ViewTreeObserver.OnPreDrawListener {
                    override fun onPreDraw(): Boolean {
                        if (sampling && popup.isShowing) samples += card.alpha to card.scaleX
                        return true
                    }
                })
                sampling = true
                if (directDismiss) {
                    popup.dismiss()
                    return@runOnMainSync
                }
                if (!back) popup.contentView.performClick()
                if (!back && Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
                    assertEquals(View.REQUESTED_FRAME_RATE_CATEGORY_HIGH, popup.contentView.requestedFrameRate)
                }
                assertEquals("collapse must not be followed by an independent window exit", 0, popup.animationStyle)
                assertTrue("card content must stay clipped while closing", card.clipToOutline)
            }
            if (back) UiDevice.getInstance(instrumentation).pressBack()
            var showing = true
            val closeDeadline = SystemClock.uptimeMillis() + 3000
            while (showing && SystemClock.uptimeMillis() < closeDeadline) {
                instrumentation.runOnMainSync {
                    showing = popup.isShowing
                }
                SystemClock.sleep(4)
            }
            assertTrue("folder did not finish closing", !showing)
            // One clock drives fade and scale: neither ever reverses, and
            // the card never fades while still at its open size.
            val intermediate = samples.filter { (alpha, scale) -> alpha > 0f && scale < initialScale - 0.005f }
            if (!directDismiss && !back) {
                assertTrue("no intermediate collapse frame was checked", intermediate.isNotEmpty())
            }
            samples.zipWithNext().forEach { (before, after) ->
                assertTrue("card fade reversed while closing: $samples", after.first <= before.first + 1e-4f)
                assertTrue("card scale reversed while closing: $samples", after.second <= before.second + 1e-4f)
            }
            samples.forEach { (alpha, scale) ->
                if (alpha < initialAlpha - 0.01f) {
                    assertTrue("icon scale and card fade diverged: $samples", scale < initialScale - 0.005f)
                }
            }
            instrumentation.runOnMainSync {
                source?.let { assertEquals("folder icon was not restored on close", View.VISIBLE, it.visibility) }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
                    assertEquals(View.REQUESTED_FRAME_RATE_CATEGORY_DEFAULT, popup.contentView.requestedFrameRate)
                }
            }
        } finally {
            instrumentation.runOnMainSync {
                popup.animationStyle = 0
                popup.dismiss()
                source?.let { (it.parent as? ViewGroup)?.removeView(it) }
            }
        }
    }
}
