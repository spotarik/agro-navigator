package ua.agronavigator.core

import kotlin.math.cos
import kotlin.math.hypot
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AreaWalkTest {
    private val perLat = 111_195.08
    private val perLon = perLat * cos(Math.toRadians(49.0))
    private fun at(x: Double, y: Double) = LatLon(49.0 + y / perLat, 32.0 + x / perLon)

    private fun walk(vararg corners: Pair<Double, Double>) = AreaWalk().apply {
        var (x, y) = corners.first()
        for ((cx, cy) in corners) {
            val n = maxOf(1, (hypot(cx - x, cy - y) / 1.3).toInt())
            for (i in 1..n) at(x + (cx - x) * i / n, y + (cy - y) * i / n).let { add(it.lat, it.lon) }
            x = cx; y = cy
        }
    }

    @Test fun walkAroundAPlotClosesByItself() {
        val w = walk(0.0 to 0.0, 100.0 to 0.0, 100.0 to 60.0, 0.0 to 60.0, 0.0 to 0.0)
        assertTrue(w.closed)
        assertEquals(6000.0, w.areaM2, 60.0)
        assertEquals(5, assertNotNull(w.boundary()).size, "four corners and the last point")
    }

    @Test fun unfinishedWalkCountsTheStraightWayBack() {
        val w = walk(0.0 to 0.0, 100.0 to 0.0, 100.0 to 60.0, 0.0 to 60.0)
        assertFalse(w.closed)
        assertEquals(6000.0, w.areaM2, 60.0)
    }

    @Test fun thereAndBackIsNotClosed() = assertFalse(walk(0.0 to 0.0, 150.0 to 0.0, 0.0 to 0.0).closed)

    @Test fun straightLineHasNoBoundary() = assertNull(walk(0.0 to 0.0, 50.0 to 0.0).boundary())

    @Test fun pauseIgnoresPositions() {
        val w = walk(0.0 to 0.0, 50.0 to 0.0)
        w.paused = true
        val far = at(500.0, 500.0)
        assertFalse(w.add(far.lat, far.lon))
        assertEquals(50.0, w.lengthM, 3.0)
    }

    @Test fun labelIsInsideEvenABentField() {
        val square = listOf(at(0.0, 0.0), at(100.0, 0.0), at(100.0, 100.0), at(0.0, 100.0))
        val centre = labelPoint(square)
        assertEquals(at(50.0, 50.0).lat, centre.lat, 1e-7)
        assertEquals(at(50.0, 50.0).lon, centre.lon, 1e-7)
        // An open box: the centre of mass lies in the empty middle.
        val box = listOf(
            at(0.0, 0.0), at(100.0, 0.0), at(100.0, 100.0), at(90.0, 100.0),
            at(90.0, 10.0), at(10.0, 10.0), at(10.0, 100.0), at(0.0, 100.0),
        )
        val p = labelPoint(box)
        val x = (p.lon - 32.0) * perLon
        assertTrue(x in 0.0..10.0 || x in 90.0..100.0, "x = $x")
    }
}
