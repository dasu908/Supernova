package com.supernova.launcher

import android.content.Intent
import android.graphics.Insets
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsAnimation
import android.widget.EditText
import androidx.datastore.preferences.core.edit
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import androidx.test.uiautomator.UiDevice
import com.supernova.launcher.data.Pref
import com.supernova.launcher.data.supernovaStore
import com.supernova.launcher.ui.DrawerController
import com.supernova.launcher.ui.DrawerSearchBarConfig
import com.supernova.launcher.ui.SearchBarConfig
import com.supernova.launcher.ui.dp
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Replays Android's end-insets-before-animation ordering through the real drawer. */
@RunWith(AndroidJUnit4::class)
@SdkSuppress(minSdkVersion = 30)
class DrawerKeyboardAnimationTest {
    @Test
    fun bottomSearchFollowsKeyboardFramesInBothDirections() = checkKeyboardFrames(withResults = false)

    @Test
    fun appsStayVisibleWhenKeyboardReopens() = checkKeyboardFrames(withResults = true)

    private fun checkKeyboardFrames(withResults: Boolean) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val before = runBlocking { context.supernovaStore.data.first() }
        try {
            runBlocking {
                context.appGraph.preferences.set(Pref.drawerAutoKeyboard, false)
                context.appGraph.preferences.set(Pref.searchBarConfig,
                    SearchBarConfig(drawer = DrawerSearchBarConfig(placement = "BOTTOM")).encode())
                if (withResults) {
                    val prefs = context.appGraph.preferences.snapshot()
                    context.appGraph.preferences.writeAll(prefs.copy(
                        searchAppsOneRow = false, searchShortcuts = false, searchContacts = false,
                        searchCards = false, searchFolders = false, searchCalculator = false,
                        searchChips = "GOOGLE", hiddenApps = emptySet()
                    ))
                }
            }
            context.startActivity(Intent(context, LauncherActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            UiDevice.getInstance(instrumentation).waitForIdle()
            instrumentation.runOnMainSync {
                val activity = ActivityLifecycleMonitorRegistry.getInstance()
                    .getActivitiesInStage(Stage.RESUMED).filterIsInstance<LauncherActivity>().single()
                val drawer = LauncherActivity::class.java.getDeclaredField("drawer").apply {
                    isAccessible = true
                }.get(activity) as DrawerController
                drawer.open()
                if (withResults) activity.findViewById<EditText>(R.id.drawerSearch).setText("c")
            }
            UiDevice.getInstance(instrumentation).waitForIdle()
            instrumentation.runOnMainSync {
                val activity = ActivityLifecycleMonitorRegistry.getInstance()
                    .getActivitiesInStage(Stage.RESUMED).filterIsInstance<LauncherActivity>().single()
                val drawer = LauncherActivity::class.java.getDeclaredField("drawer").apply {
                    isAccessible = true
                }.get(activity) as DrawerController
                val sheet = activity.findViewById<View>(R.id.drawerSheet)
                val row = activity.findViewById<View>(R.id.drawerSearchRow)
                val results = activity.findViewById<androidx.recyclerview.widget.RecyclerView>(R.id.drawerSearchResults)
                val base = sheet.rootWindowInsets
                fun insets(height: Int) = WindowInsets.Builder(base)
                    .setInsets(WindowInsets.Type.ime(), Insets.of(0, 0, 0, height))
                    .setVisible(WindowInsets.Type.ime(), height > 0).build()
                fun layout() {
                    sheet.measure(View.MeasureSpec.makeMeasureSpec(sheet.width, View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.makeMeasureSpec(sheet.height, View.MeasureSpec.EXACTLY))
                    sheet.layout(sheet.left, sheet.top, sheet.right, sheet.bottom)
                }
                sheet.dispatchApplyWindowInsets(insets(0))
                layout()
                val raised = if (withResults) results.height - context.dp(180) else 600
                if (withResults) assertTrue("query did not produce app results", (results.adapter?.itemCount ?: 0) >= 2)
                for ((start, end) in listOf(0 to raised, raised to 0, 0 to raised, raised to 0)) {
                    val animation = WindowInsetsAnimation(WindowInsets.Type.ime(), null, 250)
                    val initialTop = row.top
                    if (end == 0) {
                        drawer.hideKeyboardIfShowing()
                        layout()
                        assertEquals("dismiss request moved search before the keyboard", initialTop, row.top)
                    }
                    sheet.dispatchWindowInsetsAnimationPrepare(animation)
                    // The platform delivers the destination before drawing its first animated frame.
                    sheet.dispatchApplyWindowInsets(insets(end))
                    layout()
                    assertEquals("search jumped before the keyboard started", initialTop, row.top)
                    sheet.dispatchWindowInsetsAnimationStart(animation,
                        WindowInsetsAnimation.Bounds(Insets.NONE, Insets.of(0, 0, 0, raised)))
                    for (step in 0..4) {
                        val height = start + (end - start) * step / 4
                        animation.fraction = step / 4f
                        sheet.dispatchWindowInsetsAnimationProgress(insets(height), listOf(animation))
                        layout()
                        assertEquals("search does not follow keyboard at frame $step ($start -> $end)",
                            height, sheet.paddingBottom)
                        assertEquals("search row is not above the animated keyboard",
                            sheet.height - height, row.bottom)
                        if (withResults) {
                            assertFalse("Apps scrolled out of view at keyboard frame $step ($start -> $end)",
                                results.canScrollVertically(-1))
                        }
                    }
                    sheet.dispatchWindowInsetsAnimationEnd(animation)
                    assertEquals(end, sheet.paddingBottom)
                }
                // Disabled animations and insets delivered without an animation still settle immediately.
                sheet.dispatchApplyWindowInsets(insets(raised))
                layout()
                assertEquals(raised, sheet.paddingBottom)
                sheet.dispatchApplyWindowInsets(insets(0))
                layout()
                assertEquals(0, sheet.paddingBottom)
            }
        } finally {
            runBlocking {
                context.supernovaStore.edit { it.clear(); it += before }
            }
        }
    }
}
