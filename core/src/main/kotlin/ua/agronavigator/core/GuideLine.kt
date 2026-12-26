package ua.agronavigator.core

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

/** Parallel passes one header width apart, along the line from [a] to [b]. */
class GuideLine(val a: LatLon, val b: LatLon, val widthM: Double) {
    /** [pass] is the number of the nearest pass; the A–B line itself is 0, positive to its right. */
    class Position(val pass: Int, val alongM: Double, val rightM: Double)

    private val perDegLon = METRES_PER_DEG * cos(Math.toRadians(a.lat))
    private val dx: Double
    private val dy: Double
    val lengthM: Double

    init {
        val x = (b.lon - a.lon) * perDegLon
        val y = (b.lat - a.lat) * METRES_PER_DEG
        lengthM = hypot(x, y)
        require(lengthM > 0) { "A and B are the same point" }
        dx = x / lengthM
        dy = y / lengthM
    }

    /** [Position.rightM] is how far the machine is to the right of the nearest pass, looking from A to B. */
    fun locate(lat: Double, lon: Double): Position {
        val x = (lon - a.lon) * perDegLon
        val y = (lat - a.lat) * METRES_PER_DEG
        val right = x * dy - y * dx
        val pass = (right / widthM).roundToInt()
        return Position(pass, x * dx + y * dy, right - pass * widthM)
    }

    /** How far the machine has drifted to the driver's right of the pass (negative: to the left) when heading [bearing]. */
    fun driftRightM(position: Position, bearing: Float): Double {
        val b = Math.toRadians(bearing.toDouble())
        val sameWay = sin(b) * dx + cos(b) * dy >= 0
        return if (sameWay) position.rightM else -position.rightM
    }

    /** The point on a pass at a distance along it. */
    fun point(pass: Int, alongM: Double): LatLon {
        val right = pass * widthM
        val x = dx * alongM + dy * right
        val y = dy * alongM - dx * right
        return LatLon(a.lat + y / METRES_PER_DEG, a.lon + x / perDegLon)
    }

    /** The same direction, moved so that a pass goes through the given point. */
    fun through(lat: Double, lon: Double): GuideLine {
        val position = locate(lat, lon)
        val right = position.pass * widthM + position.rightM
        val dLat = -dx * right / METRES_PER_DEG
        val dLon = dy * right / perDegLon
        return GuideLine(LatLon(a.lat + dLat, a.lon + dLon), LatLon(b.lat + dLat, b.lon + dLon), widthM)
    }

    companion object {
        private const val METRES_PER_DEG = 111_195.08
        /** With closer points the GPS error would turn the line noticeably. */
        const val MIN_LENGTH_M = 20.0
        private val DRIFT_STEPS_M = doubleArrayOf(0.3, 1.0, 2.0)

        /** How many arrows to light for a drift: 0 on the line, up to 3 far from it. */
        fun driftLevel(driftM: Double): Int = DRIFT_STEPS_M.count { abs(driftM) >= it }
    }
}
