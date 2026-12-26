package ua.agronavigator.core

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class WorkSessionTest {
    private val perLat = 111_195.08
    private val perLon = perLat * cos(Math.toRadians(49.0))

    /** Drives through the corners at 1.5 m/s, with a slowly drifting GPS error. */
    private inner class Driver(val s: WorkSession, val drift: Double = 0.0, seed: Int = 1) {
        val r = java.util.Random(seed.toLong())
        var t = 0L; var ex = 0.0; var ey = 0.0
        var x = Double.NaN; var y = 0.0
        fun go(vararg pts: Pair<Double, Double>) {
            for ((px, py) in pts) {
                if (x.isNaN()) { x = px; y = py; emit(); continue }
                val x0 = x; val y0 = y
                val n = ceil(hypot(px - x0, py - y0) / 1.5).toInt()
                for (i in 1..n) { x = x0 + (px - x0) * i / n; y = y0 + (py - y0) * i / n; emit() }
            }
        }
        private fun emit() {
            // Error wanders with a memory of about 5 minutes; [drift] is its typical size per axis.
            val a = 1.0 / 300
            ex = ex * (1 - a) + r.nextGaussian() * drift * kotlin.math.sqrt(2 * a)
            ey = ey * (1 - a) + r.nextGaussian() * drift * kotlin.math.sqrt(2 * a)
            t += 1000
            s.add(49.0 + (y + ey) / perLat, 32.0 + (x + ex) / perLon, t)
        }
    }

    private fun lap(w: Double, h: Double, d: Double) =
        arrayOf(d to d, w - d to d, w - d to h - d, d to h - d, d to d)

    private fun harvest(drift: Double, seed: Int, pass: Double = 6.0): WorkSession {
        // 402 m x 252 m = 10.13 ha with a 6 m header: one lap, then back and forth.
        val s = WorkSession(6.0)
        val d = Driver(s, drift, seed)
        d.go(*lap(402.0, 252.0, 3.0))
        var y = 9.0; var right = true
        while (y < 246) {
            if (right) d.go(6.0 to y, 396.0 to y) else d.go(396.0 to y, 6.0 to y)
            right = !right; y += pass
        }
        return s
    }

    @Test fun straightPass() {
        val s = WorkSession(6.0)
        Driver(s).go(0.0 to 0.0, 300.0 to 0.0)
        assertEquals(1800.0, s.workedM2, 20.0)
        assertNull(s.fieldM2)
    }

    @Test fun diagonalPass() {
        val s = WorkSession(5.0)
        Driver(s).go(0.0 to 0.0, 300.0 to 400.0)
        assertEquals(2500.0, s.workedM2, 25.0)
    }

    @Test fun drivingOverCutGroundAddsNothing() {
        val s = WorkSession(6.0)
        val d = Driver(s)
        d.go(0.0 to 0.0, 300.0 to 0.0)
        val before = s.workedM2
        d.go(0.0 to 0.0)
        assertTrue(s.workedM2 - before < 20, "added ${s.workedM2 - before}")
    }

    @Test fun pauseAddsNothing() {
        val s = WorkSession(6.0)
        val d = Driver(s)
        d.go(0.0 to 0.0, 100.0 to 0.0)
        s.pause()
        val before = s.workedM2
        d.go(100.0 to 300.0, 100.0 to 0.0)
        assertEquals(before, s.workedM2)
        s.resume()
        d.go(200.0 to 0.0)
        assertEquals(1200.0, s.workedM2, 25.0)
    }

    @Test fun wholeFieldWithPerfectGps() {
        val s = harvest(0.0, 1)
        assertEquals(101_304.0, assertNotNull(s.fieldM2), 600.0)
        assertEquals(101_304.0, s.workedM2, 1500.0)
        assertNotNull(s.boundary)
    }

    @Test fun wholeFieldWithDriftingGps() {
        for (drift in listOf(0.5, 1.0, 1.5)) {
            val runs = (1..10).map { harvest(drift, it) }
            val field = runs.map { (assertNotNull(it.fieldM2) / 101_304 - 1) * 100 }
            val worked = runs.map { (it.workedM2 / 101_304 - 1) * 100 }
            println("drift $drift m: field avg %.1f%% worst %.1f%%, worked avg %.1f%% worst %.1f%%".format(
                field.average(), field.maxOf(::abs), worked.average(), worked.maxOf(::abs)))
            if (drift == 1.0) {
                assertTrue(field.maxOf(::abs) < 3)
                assertTrue(worked.maxOf(::abs) < 6)
            }
        }
    }

    @Test fun realOverlapBetweenPasses() {
        // The driver overlaps passes by 0.3 m, on top of the GPS drift.
        val worked = (1..10).map { (harvest(1.0, it, pass = 5.7).workedM2 / 101_304 - 1) * 100 }
        println("drift overlap 0.3 m: worked avg %.1f%% worst %.1f%%".format(worked.average(), worked.maxOf(::abs)))
        assertTrue(worked.maxOf(::abs) < 6)
    }

    @Test fun backAndForthIsNotALap() {
        val s = WorkSession(6.0)
        Driver(s, 0.5).go(0.0 to 0.0, 500.0 to 0.0, 500.0 to 6.0, 0.0 to 6.0, 0.0 to 12.0, 500.0 to 12.0, 500.0 to 18.0, 0.0 to 18.0)
        assertNull(s.fieldM2)
    }

    @Test fun lapAfterDrivingIntoTheField() {
        val s = WorkSession(6.0)
        val d = Driver(s)
        d.go(-60.0 to 100.0)
        d.go(3.0 to 100.0, 3.0 to 249.0, 399.0 to 249.0, 399.0 to 3.0, 3.0 to 3.0, 3.0 to 100.0)
        assertEquals(101_304.0, assertNotNull(s.fieldM2), 1500.0)
    }

    @Test fun lShapedField() {
        val s = WorkSession(6.0)
        // Outer edge: 300 x 300 without a 150 x 150 corner = 6.75 ha.
        Driver(s).go(3.0 to 3.0, 297.0 to 3.0, 297.0 to 147.0, 147.0 to 147.0, 147.0 to 297.0, 3.0 to 297.0, 3.0 to 3.0)
        assertEquals(67_500.0, assertNotNull(s.fieldM2), 700.0)
    }

    @Test fun lapInterruptedByUnloading() {
        val s = WorkSession(6.0)
        val d = Driver(s)
        d.go(3.0 to 3.0, 399.0 to 3.0, 399.0 to 100.0)
        s.pause(); d.go(700.0 to 100.0, 399.0 to 100.0); s.resume()
        d.go(399.0 to 249.0, 3.0 to 249.0, 3.0 to 3.0)
        assertEquals(101_304.0, assertNotNull(s.fieldM2), 700.0)
    }

    @Test fun longDayIsFastEnough() {
        val s = WorkSession(6.0)
        val start = System.nanoTime()
        val d = Driver(s)
        for (i in 0 until 100) d.go(0.0 to i * 6.0, 500.0 to i * 6.0)
        assertTrue((System.nanoTime() - start) / 1e9 < 10)
    }

    @Test fun lapClosesByItselfWhenTheStartIsNearAndAhead() {
        val s = WorkSession(6.0)
        // The last 25 m of a 1,284 m lap are missing.
        Driver(s).go(3.0 to 3.0, 399.0 to 3.0, 399.0 to 249.0, 3.0 to 249.0, 3.0 to 28.0)
        assertEquals(402.0 * 252.0, assertNotNull(s.fieldM2), 1200.0)
    }

    @Test fun smallLapWithAGapIsClosedAtTheEnd() {
        val s = WorkSession(7.0)
        // Turns away 17 m before the start.
        Driver(s).go(0.0 to 0.0, 55.0 to 0.0, 55.0 to 45.0, -12.0 to 45.0, -12.0 to 12.0)
        assertNull(s.fieldM2)
        s.closeLap()
        assertNotNull(s.fieldM2)
    }

    @Test fun halfALapStaysOpen() {
        val s = WorkSession(6.0)
        Driver(s).go(3.0 to 3.0, 399.0 to 3.0, 399.0 to 249.0, 3.0 to 249.0, 3.0 to 80.0)
        s.closeLap()
        assertNull(s.fieldM2)
    }

    @Test fun goingBackOnANearPassIsNotALap() {
        for (width in listOf(4.0, 6.0, 7.0, 9.0)) for (side in listOf(1, 2)) for (length in listOf(90.0, 150.0, 600.0)) {
            val s = WorkSession(width)
            val y = side * width
            Driver(s, 1.0, 3).go(0.0 to 0.0, length to 0.0, length to y, 0.0 to y)
            s.closeLap()
            assertNull(s.fieldM2, "width $width, every $side pass, length $length")
        }
    }
}
