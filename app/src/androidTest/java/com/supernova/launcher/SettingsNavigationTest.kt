package com.supernova.launcher

import android.animation.ValueAnimator
import android.view.View
import android.widget.FrameLayout
import androidx.activity.BackEventCompat
import androidx.activity.OnBackPressedCallback
import androidx.core.view.doOnPreDraw
import androidx.datastore.preferences.core.edit
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.supernova.launcher.data.DrawerGroup
import com.supernova.launcher.data.Pref
import com.supernova.launcher.data.supernovaStore
import com.supernova.launcher.ui.AnimationSpeed
import com.supernova.launcher.ui.LauncherViewModel
import com.supernova.launcher.ui.settings.SettingsPageMotion
import com.supernova.launcher.ui.settings.SettingsSection
import com.supernova.launcher.ui.settings.groups.DrawerGroupsPane
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Real settings navigation, driven through the same dispatcher as system gestures. */
@RunWith(AndroidJUnit4::class)
class SettingsNavigationTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext

    @Test
    fun pagesAnimateForwardAndBackWithoutLeavingTransforms() = withSettings { scenario ->
        nextFrame(scenario, { open(it, R.string.settings_section_home) }) { activity ->
            val motion = motion(activity)
            val animator = field(motion, "animator") as ValueAnimator
            animator.currentPlayTime = animator.duration / 2
            val page = activity.findViewById<View>(R.id.settingsPage)
            assertTrue("new page did not move in", page.translationX > 0f)
            assertTrue(page.alpha > 0f && page.alpha < 1f)
            animator.end()
            assertRestored(activity)
        }
        nextFrame(scenario, { it.findViewById<View>(R.id.backButton).performClick() }) { activity ->
            assertNotNull("toolbar Back did not animate", field(motion(activity), "animator"))
            motion(activity).settle()
            assertNull(section(activity))
            assertRestored(activity)
            assertFalse("root should allow Android's back-to-home animation", callback(activity).isEnabled)
        }
    }

    @Test
    fun predictiveBackPreviewsParentCancelsAndCommitsFromEitherEdge() = withSettings { scenario ->
        nextFrame(scenario, { open(it, R.string.settings_section_home) }) { motion(it).settle() }
        nextFrame(scenario, { open(it, R.string.desktop_search_bar) }) { motion(it).settle() }
        scenario.onActivity { activity ->
            val page = activity.findViewById<View>(R.id.settingsPage)
            val host = page.parent as FrameLayout
            val dispatcher = activity.onBackPressedDispatcher
            dispatcher.dispatchOnBackStarted(event(0f))
            dispatcher.dispatchOnBackProgressed(event(0.5f))
            assertEquals(R.string.desktop_search_bar, section(activity)?.title)
            assertTrue("gesture is not following the finger", page.translationX > 0f)
            assertEquals("parent preview is missing", 2, host.childCount)
            dispatcher.dispatchOnBackCancelled()
            (field(motion(activity), "animator") as ValueAnimator).end()
            assertEquals("cancel navigated away", R.string.desktop_search_bar, section(activity)?.title)
            assertEquals(1, host.childCount)
            assertRestored(activity)
        }
        nextFrame(scenario, { activity ->
            val dispatcher = activity.onBackPressedDispatcher
            dispatcher.dispatchOnBackStarted(event(0f, BackEventCompat.EDGE_RIGHT))
            dispatcher.dispatchOnBackProgressed(event(0.45f, BackEventCompat.EDGE_RIGHT))
            assertTrue(activity.findViewById<View>(R.id.settingsPage).translationX < 0f)
            dispatcher.onBackPressed()
        }) { activity ->
            motion(activity).settle()
            assertEquals("commit skipped the parent page", R.string.settings_section_home, section(activity)?.title)
            assertRestored(activity)
        }
    }

    @Test
    fun groupPagesParticipateInPredictiveBack() = withSettings { scenario ->
        val group = DrawerGroup(name = "Motion test", members = emptySet(), id = "#motion-test")
        runBlocking {
            val prefs = context.appGraph.preferences.snapshot()
            context.appGraph.preferences.set(Pref.drawerGroups, prefs.drawerGroups + group.encode())
        }
        instrumentation.waitForIdleSync()
        nextFrame(scenario, { open(it, R.string.drawer_groups) }) { motion(it).settle() }
        nextFrame(scenario, { activity ->
            (field(activity, "groupsPane") as DrawerGroupsPane).open(group)
        }) { motion(it).settle() }
        scenario.onActivity { activity ->
            val pane = field(activity, "groupsPane") as DrawerGroupsPane
            activity.onBackPressedDispatcher.dispatchOnBackStarted(event(0f))
            activity.onBackPressedDispatcher.dispatchOnBackProgressed(event(0.4f))
            assertEquals(group.id, pane.editing)
            activity.onBackPressedDispatcher.dispatchOnBackCancelled()
            (field(motion(activity), "animator") as ValueAnimator).end()
            assertEquals(group.id, pane.editing)
        }
        nextFrame(scenario, { activity ->
            activity.onBackPressedDispatcher.dispatchOnBackStarted(event(0f))
            activity.onBackPressedDispatcher.dispatchOnBackProgressed(event(0.4f))
            activity.onBackPressedDispatcher.onBackPressed()
        }) { activity ->
            motion(activity).settle()
            assertNull((field(activity, "groupsPane") as DrawerGroupsPane).editing)
            assertEquals(R.string.drawer_groups, section(activity)?.title)
            assertRestored(activity)
        }
    }

    @Test
    fun disableAnimationsKeepsPageNavigationImmediate() = withSettings(disabled = true) { scenario ->
        scenario.onActivity { activity ->
            open(activity, R.string.settings_section_home)
            assertRestored(activity)
            assertNull(field(motion(activity), "animator"))
            activity.onBackPressedDispatcher.dispatchOnBackStarted(event(0f))
            activity.onBackPressedDispatcher.dispatchOnBackProgressed(event(0.5f))
            assertRestored(activity)
            activity.onBackPressedDispatcher.onBackPressed()
            assertNull(section(activity))
            assertRestored(activity)
        }
    }

    private fun withSettings(disabled: Boolean = false, check: (ActivityScenario<SettingsActivity>) -> Unit) {
        val before = runBlocking { context.supernovaStore.data.first() }
        try {
            runBlocking {
                context.appGraph.preferences.set(Pref.disableAnimations, disabled)
                context.appGraph.preferences.set(Pref.animationSpeed, AnimationSpeed.RELAXED)
            }
            ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
                instrumentation.waitForIdleSync()
                // Let the activity's state collector receive the stored motion setting.
                val deadline = android.os.SystemClock.uptimeMillis() + 5_000
                var ready = false
                while (!ready && android.os.SystemClock.uptimeMillis() < deadline) {
                    scenario.onActivity {
                        val model = androidx.lifecycle.ViewModelProvider(it)[LauncherViewModel::class.java]
                        ready = model.state.value.prefs.disableAnimations == disabled
                    }
                    if (!ready) android.os.SystemClock.sleep(20)
                }
                assertTrue("motion preference did not arrive", ready)
                check(scenario)
            }
        } finally {
            runBlocking { context.supernovaStore.edit { it.clear(); it += before } }
        }
    }

    private fun nextFrame(
        scenario: ActivityScenario<SettingsActivity>,
        change: (SettingsActivity) -> Unit,
        check: (SettingsActivity) -> Unit
    ) {
        val drawn = CountDownLatch(1)
        var failure: Throwable? = null
        scenario.onActivity { activity ->
            change(activity)
            activity.findViewById<View>(R.id.settingsPage).doOnPreDraw {
                try { check(activity) } catch (error: Throwable) { failure = error } finally { drawn.countDown() }
            }
            activity.findViewById<View>(R.id.settingsPage).invalidate()
        }
        assertTrue("navigation never drew", drawn.await(5, TimeUnit.SECONDS))
        failure?.let { throw it }
    }

    private fun open(activity: SettingsActivity, title: Int) {
        SettingsActivity::class.java.getDeclaredMethod("navigateTo", Int::class.javaPrimitiveType,
            Int::class.javaPrimitiveType, Boolean::class.javaPrimitiveType).apply { isAccessible = true }
            .invoke(activity, title, 0, false)
    }

    private fun event(progress: Float, edge: Int = BackEventCompat.EDGE_LEFT) = BackEventCompat(0f, 100f, progress, edge)
    private fun motion(activity: SettingsActivity) = field(activity, "pageMotion") as SettingsPageMotion
    private fun section(activity: SettingsActivity) = field(activity, "currentSection") as? SettingsSection
    private fun callback(activity: SettingsActivity) = field(activity, "backCallback") as OnBackPressedCallback
    private fun field(target: Any, name: String): Any? = target.javaClass.getDeclaredField(name).apply {
        isAccessible = true
    }.get(target)

    private fun assertRestored(activity: SettingsActivity) {
        val page = activity.findViewById<View>(R.id.settingsPage)
        assertEquals(0f, page.translationX, 0f)
        assertEquals(1f, page.scaleX, 0f)
        assertEquals(1f, page.scaleY, 0f)
        assertEquals(1f, page.alpha, 0f)
    }
}
