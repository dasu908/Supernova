package com.supernova.launcher

import android.graphics.Rect
import android.os.Bundle
import android.os.SystemClock
import android.view.View
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.supernova.launcher.data.Pref
import com.supernova.launcher.ui.LaunchAnimation
import com.supernova.launcher.ui.LauncherViewModel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Exercise the real launch entry point, stopping before another app starts. */
@RunWith(AndroidJUnit4::class)
class LaunchSelectionTest {
    @Test
    fun everySelectionReachesIconAndAnchorlessLaunches() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val preferences = context.appGraph.preferences
        val before = runBlocking { preferences.snapshot() }
        val method = LauncherActivity::class.java.getDeclaredMethod(
            "launchWithAnimation", View::class.java, Function2::class.java
        ).apply { isAccessible = true }
        try {
            runBlocking { preferences.set(Pref.disableAnimations, false) }
            ActivityScenario.launch(LauncherActivity::class.java).use { scenario ->
                for (style in LaunchAnimation.entries) {
                    runBlocking { preferences.set(Pref.launchAnimation, style) }
                    val deadline = SystemClock.uptimeMillis() + 5_000
                    var ready = false
                    while (!ready && SystemClock.uptimeMillis() < deadline) {
                        scenario.onActivity {
                            val prefs = ViewModelProvider(it)[LauncherViewModel::class.java].state.value.prefs
                            ready = prefs.launchAnimation == style && !prefs.disableAnimations
                        }
                        if (!ready) SystemClock.sleep(20)
                    }
                    assertTrue("$style preference did not reach the launcher", ready)
                    for (withIcon in listOf(false, true)) {
                        val completed = CountDownLatch(1)
                        var requested: Bundle? = null
                        var sourceBounds: Rect? = null
                        scenario.onActivity { activity ->
                            val icon = if (withIcon) View(activity).apply { layout(0, 0, 64, 64) } else null
                            val capture: (Rect?, Bundle?) -> Boolean = { bounds, options ->
                                sourceBounds = bounds
                                requested = options
                                completed.countDown()
                                false // A failed start also must release the launch overlay.
                            }
                            method.invoke(activity, icon, capture)
                        }
                        assertTrue("$style did not launch (icon=$withIcon)", completed.await(3, TimeUnit.SECONDS))
                        if (withIcon) assertNotNull(sourceBounds) else assertNull(sourceBounds)
                        if (style == LaunchAnimation.SYSTEM) {
                            assertNull("System must leave the transition to Android", requested)
                        } else {
                            assertNotNull("$style was dropped (icon=$withIcon)", requested)
                        }
                        val expectedEnter = when (style) {
                            LaunchAnimation.CIRCLE -> R.anim.launch_fade_enter
                            LaunchAnimation.SLIDE_UP -> R.anim.launch_slide_up_enter
                            LaunchAnimation.BLINK -> R.anim.launch_blink_enter
                            LaunchAnimation.SLIDE_LEFT -> R.anim.launch_slide_left_enter
                            else -> null
                        }
                        expectedEnter?.let {
                            assertEquals("$style requested the wrong resource", it, requested!!.getInt("android:activity.animEnterRes"))
                        }
                    }
                }
            }
        } finally {
            runBlocking {
                preferences.set(Pref.launchAnimation, before.launchAnimation)
                preferences.set(Pref.disableAnimations, before.disableAnimations)
            }
        }
    }
}
