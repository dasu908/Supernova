package com.supernova.launcher.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WeeklyLaunchesTest {
    private val now = 2 * WeeklyLaunches.WINDOW_MILLIS
    private val camera = "0/camera/Main"
    private val workCamera = "10/camera/Main"

    @Test
    fun onlyLaunchesInsideTheLastSevenDaysCount() {
        val history = mapOf(camera to listOf(
            now - WeeklyLaunches.WINDOW_MILLIS - 1,
            now - WeeklyLaunches.WINDOW_MILLIS,
            now - WeeklyLaunches.WINDOW_MILLIS + 1,
            now,
            now + 1
        ))
        assertEquals(mapOf(camera to 2), WeeklyLaunches.counts(history, now))
    }

    @Test
    fun recordingPreservesRepeatedLaunchesAndProfileIdentity() {
        val first = WeeklyLaunches.record(emptySet(), camera, now)
        val second = WeeklyLaunches.record(first, camera, now)
        val third = WeeklyLaunches.record(second, workCamera, now)
        assertEquals(mapOf(camera to 2, workCamera to 1), WeeklyLaunches.counts(WeeklyLaunches.decode(third), now))
    }

    @Test
    fun recordingPrunesExpiredHistoryForEveryApp() {
        val entries = setOf("$camera=${now - WeeklyLaunches.WINDOW_MILLIS}", "$workCamera=${now - 1}")
        val saved = WeeklyLaunches.record(entries, workCamera, now)
        assertEquals(mapOf(workCamera to listOf(now - 1, now)), WeeklyLaunches.decode(saved))
    }

    @Test
    fun launchesExpireWithoutAnotherLaunch() {
        val history = mapOf(camera to listOf(now - 10, now))
        val firstExpiry = now - 10 + WeeklyLaunches.WINDOW_MILLIS
        assertEquals(firstExpiry, WeeklyLaunches.nextExpiry(history, now))
        assertEquals(mapOf(camera to 1), WeeklyLaunches.counts(history, firstExpiry))
        assertEquals(now + WeeklyLaunches.WINDOW_MILLIS, WeeklyLaunches.nextExpiry(history, firstExpiry))
        assertEquals(emptyMap<String, Int>(), WeeklyLaunches.counts(history, now + WeeklyLaunches.WINDOW_MILLIS))
        assertNull(WeeklyLaunches.nextExpiry(history, now + WeeklyLaunches.WINDOW_MILLIS))
    }

    @Test
    fun emptyOrMalformedHistoryDoesNotInventUsage() {
        val history = WeeklyLaunches.decode(setOf("invalid", "$camera=invalid"))
        assertEquals(emptyMap<String, Int>(), WeeklyLaunches.counts(history, now))
        assertNull(WeeklyLaunches.nextExpiry(history, now))
    }
}
