package ua.agronavigator.core

import kotlin.math.abs
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DistanceTrackerTest {
    private val lat0 = 49.0
    private val metresPerDegLat = 111_195.08

    private fun fix(northM: Double, sec: Int, speed: Float? = null, acc: Float = 4f) =
        Fix(lat0 + northM / metresPerDegLat, 32.0, sec * 1000L, acc, speed)

    @Test fun knownDistance() {
        // One degree of longitude at 49° N.
        assertEquals(72_948.0, Geo.distance(49.0, 32.0, 49.0, 33.0), 20.0)
    }

    @Test fun bearings() {
        assertEquals(0f, Geo.bearing(49.0, 32.0, 49.001, 32.0), 0.1f)
        assertEquals(90f, Geo.bearing(49.0, 32.0, 49.0, 32.001), 0.1f)
        assertEquals(180f, Geo.bearing(49.0, 32.0, 48.999, 32.0), 0.1f)
        assertEquals(270f, Geo.bearing(49.0, 32.0, 49.0, 31.999), 0.1f)
    }

    @Test fun straightDriveIsCounted() {
        val t = DistanceTracker()
        for (s in 0..1000) t.update(fix(s * 2.0, s, 2f))
        assertEquals(2000.0, t.odometerM, 1.0)
        assertEquals(2.0, t.speedMps, 0.01)
    }

    @Test fun parkedJitterAddsNothing() {
        val t = DistanceTracker()
        val r = Random(1)
        for (s in 0..3600) t.update(fix(r.nextDouble(-4.0, 4.0), s, r.nextDouble(0.0, 0.3).toFloat()))
        assertEquals(0.0, t.odometerM)
        assertEquals(0.0, t.speedMps)
    }

    @Test fun noisyHarvestingStaysWithinTwoPercent() {
        val t = DistanceTracker()
        val r = Random(2)
        for (s in 0..3600) t.update(fix(s * 1.5 + r.nextDouble(-0.3, 0.3), s, 1.5f))
        assertTrue(abs(t.odometerM - 5400) < 108, "got ${t.odometerM}")
    }

    @Test fun singleJumpIsIgnored() {
        val t = DistanceTracker()
        for (s in 0..100) t.update(fix(if (s == 50) 900.0 else s * 2.0, s, 2f))
        assertEquals(200.0, t.odometerM, 1.0)
    }

    @Test fun recoversWhenFirstPositionWasWrong() {
        val t = DistanceTracker()
        t.update(fix(50_000.0, 0, 2f))
        for (s in 1..100) t.update(fix(s * 2.0, s, 2f))
        assertEquals(190.0, t.odometerM, 2.0)
    }

    @Test fun signalGapCountsStraightLine() {
        val t = DistanceTracker()
        t.update(fix(0.0, 0, 5f))
        t.update(fix(500.0, 100, 0f))
        assertEquals(500.0, t.odometerM, 1.0)
    }

    @Test fun poorAccuracyIsRejected() {
        val t = DistanceTracker()
        assertFalse(t.update(fix(0.0, 0, 5f, acc = 80f)))
    }

    @Test fun worksWithoutReportedSpeed() {
        val t = DistanceTracker()
        for (s in 0..500) t.update(fix(s * 2.0, s))
        assertEquals(1000.0, t.odometerM, 8.0)
    }

    @Test fun tripResetKeepsOdometer() {
        val t = DistanceTracker(odometerM = 1000.0, tripM = 300.0)
        t.resetTrip()
        t.update(fix(0.0, 0, 2f)); t.update(fix(2.0, 1, 2f))
        assertEquals(1002.0, t.odometerM, 0.1)
        assertEquals(2.0, t.tripM, 0.1)
    }
}
