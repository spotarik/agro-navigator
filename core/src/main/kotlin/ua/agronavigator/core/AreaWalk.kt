package ua.agronavigator.core

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max

/** Measures ground by walking around its edge. The area always counts the straight way back to the start. */
class AreaWalk {
    private val metres = ArrayList<Point2>()
    private val mutablePath = ArrayList<LatLon>()
    private var metresPerDegLon = 0.0
    /** Running shoelace sum of the walked line. */
    private var cross = 0.0
    private var farthestM = 0.0

    val path: List<LatLon> get() = mutablePath
    var lengthM = 0.0
        private set
    /** True once the walk has come back to its start; later positions are ignored. */
    var closed = false
        private set
    var paused = false

    /** The line starts at the origin, so the closing side adds nothing to the sum. */
    val areaM2: Double get() = abs(cross) / 2

    /** Returns true when the position was added. */
    fun add(lat: Double, lon: Double): Boolean {
        if (paused || closed) return false
        if (mutablePath.isEmpty()) metresPerDegLon = METRES_PER_DEG * cos(Math.toRadians(lat))
        val start = mutablePath.firstOrNull() ?: LatLon(lat, lon)
        val p = Point2((lon - start.lon) * metresPerDegLon, (lat - start.lat) * METRES_PER_DEG)
        val last = metres.lastOrNull()
        if (last != null) {
            val step = hypot(p.x - last.x, p.y - last.y)
            if (step < STEP_M) return false
            lengthM += step
            cross += last.x * p.y - p.x * last.y
        }
        metres += p
        mutablePath += LatLon(lat, lon)
        val fromStart = hypot(p.x, p.y)
        farthestM = max(farthestM, fromStart)
        // Turning back along the same line also returns to the start, but encloses almost nothing.
        closed = fromStart <= CLOSE_M && farthestM > 2 * CLOSE_M && areaM2 > lengthM * MIN_WIDTH_M
        return true
    }

    /** The edge without needless points, or null when it encloses nothing. */
    fun boundary(): List<LatLon>? {
        val line = simplify(metres, 0.7)
        if (line.size < 3) return null
        val start = mutablePath.first()
        return line.map { LatLon(start.lat + it.y / METRES_PER_DEG, start.lon + it.x / metresPerDegLon) }
    }

    private companion object {
        const val METRES_PER_DEG = 111_195.08
        const val STEP_M = 2.0
        const val CLOSE_M = 8.0
        const val MIN_WIDTH_M = 1.5
    }
}
