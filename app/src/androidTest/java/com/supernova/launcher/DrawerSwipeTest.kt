package com.supernova.launcher

import android.content.Intent
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import androidx.test.uiautomator.UiDevice
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.supernova.launcher.data.Pref
import com.supernova.launcher.data.LaunchableApp
import com.supernova.launcher.data.supernovaStore
import com.supernova.launcher.ui.DrawerController
import com.supernova.launcher.ui.DrawerTransition
import com.supernova.launcher.ui.DrawerStyle
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Send sparse, fast touch streams through the same dispatcher as real home-screen swipes. */
@RunWith(AndroidJUnit4::class)
class DrawerSwipeTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private lateinit var before: Preferences
    private lateinit var activity: LauncherActivity
    private lateinit var drawer: DrawerController

    @Before
    fun showHome() {
        runBlocking {
            before = context.supernovaStore.data.first()
            context.appGraph.preferences.set(Pref.drawerAutoKeyboard, false)
            context.appGraph.preferences.set(Pref.drawerTransition, DrawerTransition.SLIDE_UP)
            context.appGraph.preferences.set(Pref.gestureBindings, emptySet())
        }
        context.startActivity(Intent(context, LauncherActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        val deadline = SystemClock.uptimeMillis() + 3000
        while (!::activity.isInitialized && SystemClock.uptimeMillis() < deadline) {
            onMain {
                ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED)
                    .filterIsInstance<LauncherActivity>().firstOrNull()?.let { activity = it }
            }
            if (!::activity.isInitialized) SystemClock.sleep(16)
        }
        assertTrue("launcher did not resume", ::activity.isInitialized)
        UiDevice.getInstance(instrumentation).waitForIdle()
        instrumentation.runOnMainSync {
            drawer = LauncherActivity::class.java.getDeclaredField("drawer").apply {
                isAccessible = true
            }.get(activity) as DrawerController
            drawer.hide(instant = true)
        }
    }

    @After
    fun restoreSettings() {
        runBlocking { context.supernovaStore.edit { it.clear(); it += before } }
    }

    @Test
    fun aFastFlickWithOnlyOneMoveOpensTheDrawer() {
        swipe(listOf(0L to 0f, 8L to 90f, 16L to 180f))
        assertOpened()
    }

    @Test
    fun theFirstFlickDuringBackCloseReopensTheDrawer() {
        instrumentation.runOnMainSync { drawer.open() }
        awaitSettled(open = true)
        instrumentation.runOnMainSync {
            drawer.hide()
            swipe(listOf(0L to 0f, 8L to 90f, 16L to 180f))
        }
        assertOpened()
    }

    @Test
    fun repeatedDownwardDismissalsAcceptTheFirstFlickAfterClosing() {
        val device = UiDevice.getInstance(instrumentation)
        instrumentation.runOnMainSync { drawer.open() }
        awaitSettled(open = true)
        repeat(5) {
            device.swipe(device.displayWidth / 2, device.displayHeight / 3,
                device.displayWidth / 2, device.displayHeight * 9 / 10, 8)
            awaitSettled(open = false)
            // No idle delay between the drawer disappearing and the next flick.
            swipe(listOf(0L to 0f, 8L to 90f, 16L to 180f))
            assertOpened()
        }
    }

    @Test
    fun firstDownwardSwipeAfterFlingingALongListToTheTopClosesDrawer() =
        checkFirstSwipeAfterFling(DrawerStyle.VERTICAL_GRID)

    @Test
    fun firstDownwardSwipeAfterFlingingVerticalRowsToTheTopClosesDrawer() =
        checkFirstSwipeAfterFling(DrawerStyle.VERTICAL_LIST)

    private fun checkFirstSwipeAfterFling(style: DrawerStyle) {
        runBlocking { context.appGraph.preferences.set(Pref.drawerStyle, style) }
        UiDevice.getInstance(instrumentation).waitForIdle()
        onMain { drawer.open() }
        awaitSettled(open = true)
        lateinit var list: RecyclerView
        onMain {
            list = activity.findViewById(R.id.drawerRecycler)
            drawer.adapter.submit((0 until 200).map {
                LaunchableApp(context.packageName, "TestApp$it", "Test App %03d".format(it))
            }, replace = true)
            list.scrollToPosition(199)
        }
        UiDevice.getInstance(instrumentation).waitForIdle()
        onMain {
            assertTrue("fixture did not scroll down", list.canScrollVertically(-1))
            list.scrollBy(0, -100000)
            list.scrollBy(0, list.height)
            assertTrue("fling must start below the top", list.canScrollVertically(-1))
            list.fling(0, -20000)
        }
        val deadline = SystemClock.uptimeMillis() + 3000
        var atTop = false
        while (!atTop && SystemClock.uptimeMillis() < deadline) {
            onMain { atTop = !list.canScrollVertically(-1) && list.scrollState == RecyclerView.SCROLL_STATE_IDLE }
            if (!atTop) SystemClock.sleep(8)
        }
        assertTrue("list never reached its top", atTop)
        // Start the user's next swipe while the top-edge animation is still active.
        val device = UiDevice.getInstance(instrumentation)
        device.swipe(device.displayWidth / 2, device.displayHeight / 3,
            device.displayWidth / 2, device.displayHeight * 2 / 3, 8)
        awaitSettled(open = false)
    }

    @Test
    fun theFirstFlickOnHomeDuringDragDismissReopensTheDrawer() {
        instrumentation.runOnMainSync { drawer.open() }
        awaitSettled(open = true)
        val flicked = java.util.concurrent.CountDownLatch(1)
        val duringSettle = java.util.concurrent.atomic.AtomicBoolean()
        instrumentation.runOnMainSync {
            val sheet = activity.findViewById<View>(R.id.drawerSheet)
            val behavior = BottomSheetBehavior.from(sheet)
            behavior.addBottomSheetCallback(object : BottomSheetBehavior.BottomSheetCallback() {
                override fun onStateChanged(bottomSheet: View, newState: Int) = Unit

                override fun onSlide(bottomSheet: View, slideOffset: Float) {
                    // The next press is on the home screen already exposed above the closing sheet.
                    if (bottomSheet.top < bottomSheet.height * 0.75f) return
                    behavior.removeBottomSheetCallback(this)
                    bottomSheet.post {
                        duringSettle.set(behavior.state == BottomSheetBehavior.STATE_SETTLING)
                        swipe(listOf(0L to 0f, 8L to 90f, 16L to 180f))
                        flicked.countDown()
                    }
                }
            })
            // The same Material settling path used after a downward drag releases to HIDDEN.
            behavior.state = BottomSheetBehavior.STATE_HIDDEN
        }
        assertTrue("drag dismissal did not expose home", flicked.await(3, java.util.concurrent.TimeUnit.SECONDS))
        assertTrue("the test missed the closing animation", duringSettle.get())
        assertOpened()
    }

    @Test
    fun aFlickWhoseReleaseRepeatsTheLastPositionStillOpens() {
        swipe(listOf(0L to 0f, 8L to 90f, 16L to 90f))
        assertOpened()
    }

    @Test
    fun aFastFlickThatTravelsOnReleaseOpensTheDrawer() {
        swipe(listOf(0L to 0f, 100L to 10f, 116L to 100f))
        assertOpened()
    }

    @Test
    fun aFastFlickWithoutMoveEventsOpensTheDrawer() {
        swipe(listOf(0L to 0f, 16L to 16f))
        assertOpened()
    }

    @Test
    fun aFastFlickWithCloselySpacedSamplesOpensTheDrawer() {
        swipe(listOf(0L to 0f, 1L to 20f, 2L to 40f))
        assertOpened()
    }

    @Test
    fun aSlowDragPastHalfwayStillOpensTheDrawer() {
        val distance = context.resources.displayMetrics.heightPixels /
            context.resources.displayMetrics.density * 0.55f
        swipe(listOf(0L to 0f, 150L to 40f, 300L to distance, 450L to distance))
        assertOpened()
    }

    @Test
    fun aShortPullThatPausesBeforeReleaseStaysClosed() {
        swipe(listOf(0L to 0f, 16L to 40f, 250L to 40f))
        assertClosed()
    }

    @Test
    fun aCancelledFlickStaysClosed() {
        swipe(listOf(0L to 0f, 8L to 90f, 16L to 180f), cancelled = true)
        assertClosed()
    }

    @Test
    fun tapDriftDoesNotOpenTheDrawer() {
        swipe(listOf(0L to 0f, 16L to 4f))
        assertClosed()
    }

    @Test
    fun aSlowShortReleaseDoesNotBecomeAFlick() {
        swipe(listOf(0L to 0f, 300L to 16f))
        assertClosed()
    }

    @Test
    fun reversingDownwardBeforeReleaseClosesTheDrawer() {
        swipe(listOf(0L to 0f, 80L to 100f, 96L to 50f))
        assertClosed()
    }

    private fun swipe(points: List<Pair<Long, Float>>, cancelled: Boolean = false) = onMain {
        val root = activity.window.decorView
        val x = root.width * 0.5f
        val y = root.height * 0.7f
        val density = context.resources.displayMetrics.density
        val downTime = SystemClock.uptimeMillis() - points.last().first
        points.forEachIndexed { index, (time, distance) ->
            val action = when (index) {
                0 -> MotionEvent.ACTION_DOWN
                points.lastIndex -> if (cancelled) MotionEvent.ACTION_CANCEL else MotionEvent.ACTION_UP
                else -> MotionEvent.ACTION_MOVE
            }
            val event = MotionEvent.obtain(downTime, downTime + time, action, x, y - distance * density, 0)
            try {
                activity.dispatchTouchEvent(event)
            } finally {
                event.recycle()
            }
        }
    }

    private fun onMain(block: () -> Unit) {
        if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) block()
        else instrumentation.runOnMainSync(block)
    }

    private fun assertOpened() {
        instrumentation.runOnMainSync {
            assertTrue("the upward flick never started opening the drawer", drawer.isVisible)
            assertFalse("the fast upward flick was settled closed", drawer.isClosing)
        }
        awaitSettled(open = true)
    }

    private fun assertClosed() {
        instrumentation.runOnMainSync {
            assertTrue("a non-opening gesture opened the drawer", !drawer.isVisible || drawer.isClosing)
        }
        awaitSettled(open = false)
    }

    private fun awaitSettled(open: Boolean) {
        // Accessibility-idle can arrive while the RenderThread slide is still running.
        val deadline = SystemClock.uptimeMillis() + 3000
        var settled = false
        while (!settled && SystemClock.uptimeMillis() < deadline) {
            instrumentation.runOnMainSync {
                settled = if (open) drawer.isVisible && !drawer.isClosing &&
                    kotlin.math.abs(activity.findViewById<View>(R.id.drawerSheet).y) < 1f
                else !drawer.isVisible
            }
            if (!settled) SystemClock.sleep(16)
        }
        assertTrue("drawer did not settle ${if (open) "open" else "closed"}", settled)
    }
}
