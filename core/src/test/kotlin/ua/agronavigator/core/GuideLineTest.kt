package ua.agronavigator.core

import kotlin.test.Test
import kotlin.test.assertEquals

class GuideLineTest {
    private val perDeg = 111_195.08
    private val perDegLon = perDeg * Math.cos(Math.toRadians(49.0))
    private fun at(x: Double, y: Double) = LatLon(49.0 + y / perDeg, 32.0 + x / perDegLon)
    /** From A to the north. */
    private val line = GuideLine(at(0.0, 0.0), at(0.0, 100.0), 6.0)

    @Test fun findsTheNearestPass() {
        val p = at(13.0, 40.0)
        val found = line.locate(p.lat, p.lon)
        assertEquals(2, found.pass)
        assertEquals(1.0, found.rightM, 0.01)
        assertEquals(40.0, found.alongM, 0.01)
    }

    @Test fun driftSideFollowsTheDirectionOfTravel() {
        val p = at(1.0, 40.0)
        val found = line.locate(p.lat, p.lon)
        assertEquals(1.0, line.driftRightM(found, 0f), 0.01)
        assertEquals(-1.0, line.driftRightM(found, 180f), 0.01)
    }

    @Test fun lightsMoreArrowsForABiggerDrift() {
        assertEquals(listOf(0, 0, 1, 1, 2, 2, 3), listOf(0.0, 0.29, 0.3, -0.9, 1.0, -1.9, -2.5).map(GuideLine::driftLevel))
    }

    @Test fun passPointsLieOnThePass() {
        val slanted = GuideLine(at(0.0, 0.0), at(70.0, 40.0), 7.0)
        val p = slanted.point(-3, 250.0)
        val found = slanted.locate(p.lat, p.lon)
        assertEquals(-3, found.pass)
        assertEquals(0.0, found.rightM, 0.01)
        assertEquals(250.0, found.alongM, 0.01)
    }

    @Test fun movesToTheMachine() {
        val p = at(14.5, 60.0)
        val moved = GuideLine(at(0.0, 0.0), at(70.0, 40.0), 7.0).through(p.lat, p.lon)
        val found = moved.locate(p.lat, p.lon)
        assertEquals(0, found.pass)
        assertEquals(0.0, found.rightM, 0.01)
        assertEquals(80.6, moved.lengthM, 0.1)
    }
}
