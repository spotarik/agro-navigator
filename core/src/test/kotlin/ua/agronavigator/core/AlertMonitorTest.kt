package ua.agronavigator.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AlertMonitorTest {
    private val monitor = AlertMonitor()
    private var now = 0L

    /** Runs for some seconds and returns how many times the sound was played. */
    private fun run(
        seconds: Int, working: Boolean = true, paused: Boolean = false, unloading: Boolean = false,
        moving: Boolean = true, signal: Boolean = true, battery: Int? = 80, charging: Boolean = false,
    ): Int = (1..seconds).count {
        now += 1000
        monitor.update(now, AlertMonitor.Status(working, paused, unloading, moving, signal, battery, charging))
    }

    @Test fun normalWorkIsQuiet() = assertEquals(0, run(600))

    @Test fun drivingWhilePausedSoundsUntilResumed() {
        assertEquals(0, run(60, paused = true, moving = false))
        assertTrue(run(30, paused = true) in 5..6)
        assertEquals(Alert.PAUSED_MOVING, monitor.active)
        run(1)
        assertNull(monitor.active)
    }

    @Test fun unloadingTripIsQuiet() = assertEquals(0, run(300, paused = true, unloading = true))

    @Test fun silencedUntilTheNextPause() {
        run(10, paused = true)
        monitor.silence()
        assertEquals(0, run(30, paused = true))
        assertTrue(monitor.silenced)
        run(5)
        assertTrue(run(10, paused = true) > 0)
        assertFalse(monitor.silenced)
    }

    @Test fun lostSignalSoundsAllTheTimeAtWorkButBrieflyOtherwise() {
        run(5)
        assertTrue(run(60, signal = false) >= 10)
        run(5)
        assertEquals(3, run(600, working = false, signal = false))
    }

    @Test fun searchingAfterStartIsQuiet() = assertEquals(0, run(60, working = false, signal = false))

    @Test fun batteryWarnsAtEachStep() {
        assertEquals(3, run(60, battery = 20))
        assertEquals(0, run(60, battery = 15))
        assertEquals(3, run(60, battery = 10))
        assertEquals(0, run(60, battery = 9, charging = true))
        assertNull(monitor.active)
    }

    @Test fun silencedBatteryNoteReturnsAtTheNextStep() {
        run(10, battery = 18)
        monitor.silence()
        assertEquals(0, run(10, battery = 17))
        assertNull(monitor.active)
        assertEquals(3, run(60, battery = 10))
    }
}
