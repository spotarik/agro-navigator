package ua.agronavigator.core

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

data class LatLon(val lat: Double, val lon: Double)

/**
 * Counts hectares while a field is being cut.
 *
 * Two independent results: [workedM2] is the ground passed over by the header, and [fieldM2] is
 * the area inside the first complete lap around the field.
 */
class WorkSession(val widthM: Double) {
    private val grid = CoverageGrid()
    /** Slightly wider than the header, so GPS drift leaves no false uncut strips between passes. */
    private val wideGrid = CoverageGrid()
    private var inside: CoverageGrid? = null
    private val events = ArrayList<Event>()

    private sealed interface Event
    private class Added(val lat: Double, val lon: Double, val timeMs: Long) : Event
    private object Paused : Event
    private object Resumed : Event

    /** Marks a moment that [copyUntil] can return to. */
    val eventCount: Int get() = events.size

    private var origin: LatLon? = null
    private var metresPerDegLon = 0.0

    /** The driven line, one list per stretch without a pause. */
    val stretches: List<List<LatLon>> get() = mutableStretches
    private val mutableStretches = ArrayList<MutableList<LatLon>>()

    private val lap = LapDetector(widthM)
    private var last: Point2? = null
    private var lastTimeMs = 0L
    private var lastDir: Point2? = null

    var workedM2 = 0.0
        private set
    var fieldM2: Double? = null
        private set
    /** Outer edge of the field, following the outside end of the header. */
    var boundary: List<LatLon>? = null
        private set
    var paused = false
        private set

    /** The same work as it was at an earlier [eventCount]. */
    fun copyUntil(count: Int): WorkSession {
        val copy = WorkSession(widthM)
        for (e in events.subList(0, count.coerceIn(0, events.size))) when (e) {
            is Added -> copy.add(e.lat, e.lon, e.timeMs)
            Paused -> copy.pause()
            Resumed -> copy.resume()
        }
        return copy
    }

    fun isCut(lat: Double, lon: Double): Boolean =
        origin != null && toMetres(lat, lon).let { grid.contains(it.x, it.y) }

    fun isInField(lat: Double, lon: Double): Boolean {
        val field = inside ?: return false
        return toMetres(lat, lon).let { field.contains(it.x, it.y) }
    }

    /** Uncut ground inside the field, or null before the first complete lap. */
    fun leftM2(): Double? = inside?.let { it.areaM2 * (1 - it.coveredBy(wideGrid)) }

    fun pause() {
        if (paused) return
        paused = true
        events += Paused
        breakLine()
    }

    fun resume() {
        if (!paused) return
        paused = false
        events += Resumed
    }

    /** Returns true when the position was added to the driven line. */
    fun add(lat: Double, lon: Double, timeMs: Long): Boolean {
        if (paused) return false
        if (origin == null) {
            origin = LatLon(lat, lon)
            metresPerDegLon = METRES_PER_DEG * cos(Math.toRadians(lat))
        }
        val p = toMetres(lat, lon)
        val from = last
        if (from != null) {
            val moved = hypot(p.x - from.x, p.y - from.y)
            // Very short steps would give a random direction because of the GPS error.
            if (moved < STEP_M) return false
            if (timeMs - lastTimeMs > MAX_GAP_MS && moved > MAX_GAP_M) breakLine()
        }
        val prev = last
        if (prev == null) mutableStretches += mutableListOf(LatLon(lat, lon))
        else {
            mutableStretches.last() += LatLon(lat, lon)
            cut(prev, p)
        }
        events += Added(lat, lon, timeMs)
        last = p
        lastTimeMs = timeMs
        if (fieldM2 == null) lap.add(p)?.let(::setField)
        return true
    }

    /** Joins the ends of a lap that is nearly complete, for when no more driving will follow. */
    fun closeLap() {
        if (fieldM2 == null) lap.closeNow()?.let(::setField)
    }

    private fun setField(found: LapDetector.Lap) {
        fieldM2 = found.areaM2
        boundary = found.boundary.map(::toLatLon)
        inside = CoverageGrid().apply { fill(found.boundary) }
    }

    private fun breakLine() {
        last = null
        lastDir = null
    }

    private fun cut(a: Point2, b: Point2) {
        val len = hypot(b.x - a.x, b.y - a.y)
        val dir = Point2((b.x - a.x) / len, (b.y - a.y) / len)
        val before = lastDir
        // Joining to the previous header position leaves no wedge on the outside of a turn.
        val startDir = if (before != null && before.x * dir.x + before.y * dir.y > 0.5) before else dir
        fun swath(h: Double) = listOf(
            Point2(a.x - startDir.y * h, a.y + startDir.x * h),
            Point2(a.x + startDir.y * h, a.y - startDir.x * h),
            Point2(b.x + dir.y * h, b.y - dir.x * h),
            Point2(b.x - dir.y * h, b.y + dir.x * h),
        )
        val fresh = grid.fill(swath(widthM / 2))
        wideGrid.fill(swath(widthM / 2 + minOf(DRIFT_GAP_M, widthM / 4)))
        val full = len * widthM
        // GPS drift makes neighbouring passes seem to overlap, which would lose hectares on every
        // pass. A narrow overlap on otherwise uncut ground is therefore still counted.
        workedM2 += if (fresh > full / 2) max(fresh, minOf(full, fresh + len * DRIFT_OVERLAP_M)) else fresh
        lastDir = dir
    }

    private fun toMetres(lat: Double, lon: Double) =
        Point2((lon - origin!!.lon) * metresPerDegLon, (lat - origin!!.lat) * METRES_PER_DEG)

    private fun toLatLon(p: Point2) =
        LatLon(origin!!.lat + p.y / METRES_PER_DEG, origin!!.lon + p.x / metresPerDegLon)

    private companion object {
        const val METRES_PER_DEG = 111_195.08
        const val STEP_M = 2.0
        const val DRIFT_OVERLAP_M = 0.5
        const val DRIFT_GAP_M = 1.5
        const val MAX_GAP_MS = 30_000L
        const val MAX_GAP_M = 30.0
    }
}

internal class LapDetector(private val widthM: Double) {
    class Lap(val areaM2: Double, val boundary: List<Point2>)

    private val points = ArrayList<Point2>()
    private val length = ArrayList<Double>()
    /** Running shoelace sum, so the area of any loop is known without walking it again. */
    private val cross = ArrayList<Double>()

    /** Returns the lap once the line comes back to a place it has already been. */
    fun add(p: Point2): Lap? {
        val prev = points.lastOrNull()
        points += p
        length += if (prev == null) 0.0 else length.last() + hypot(p.x - prev.x, p.y - prev.y)
        cross += if (prev == null) 0.0 else cross.last() + prev.x * p.y - p.x * prev.y

        val back = pointBack(AIM_M) ?: return null
        return find { q, d, lapLength -> d <= reach || (d <= gap(lapLength) && isAhead(back, p, q)) }
    }

    /** The same for a line that has ended: a small gap is enough, wherever it is. */
    fun closeNow(): Lap? = find { _, d, lapLength -> d <= gap(lapLength) }

    private val reach = max(1.5 * widthM, 12.0)

    private val farthest = max(reach, MAX_GAP_M)

    /** How much of the lap may be missing. */
    private fun gap(lapLength: Double) = max(reach, min(max(3 * widthM, lapLength * 0.05), MAX_GAP_M))

    private fun find(joins: (Point2, Double, Double) -> Boolean): Lap? {
        val end = points.lastIndex
        if (end < 0) return null
        val p = points[end]
        for (i in 0 until end) {
            val lapLength = length[end] - length[i]
            if (lapLength < MIN_LAP_M) break
            val q = points[i]
            // Most points are far away; this check is much faster than the distance.
            if (abs(q.x - p.x) > farthest || abs(q.y - p.y) > farthest) continue
            val d = hypot(q.x - p.x, q.y - p.y)
            if (!joins(q, d, lapLength)) continue
            val area = abs(cross[end] - cross[i] + p.x * q.y - q.x * p.y) / 2
            // Going there and back on a near pass also returns to the start, but encloses only a strip.
            val strip = if (lapLength < SMALL_LAP_M) max(widthM, 7.0) else 1.5 * widthM
            if (area > strip * lapLength) return build(nearestStart(i, p, max(reach, d)), end)
        }
        return null
    }

    private fun pointBack(distance: Double): Point2? {
        val end = points.lastIndex
        for (i in end - 1 downTo 0) if (length[end] - length[i] >= distance) return points[i]
        return null
    }

    /** True when the machine drives almost straight towards [q]. */
    private fun isAhead(from: Point2, p: Point2, q: Point2): Boolean {
        val hx = p.x - from.x
        val hy = p.y - from.y
        val gx = q.x - p.x
        val gy = q.y - p.y
        return hx * gx + hy * gy > 0.87 * hypot(hx, hy) * hypot(gx, gy)
    }

    /** The first point in reach may lie before the closest one. */
    private fun nearestStart(first: Int, p: Point2, reach: Double): Int {
        var best = first
        var bestDistance = Double.MAX_VALUE
        var i = first
        while (i < points.size && length[i] - length[first] < 2 * reach) {
            val d = hypot(points[i].x - p.x, points[i].y - p.y)
            if (d < bestDistance) { bestDistance = d; best = i }
            i++
        }
        return best
    }

    private fun build(from: Int, to: Int): Lap {
        val line = simplify(points.subList(from, to + 1), 1.0).toMutableList()
        if (line.size > 3 && hypot(line[0].x - line.last().x, line[0].y - line.last().y) < 2.0) line.removeAt(line.lastIndex)
        var signed = 0.0
        var perimeter = 0.0
        for (i in line.indices) {
            val a = line[i]
            val b = line[(i + 1) % line.size]
            signed += a.x * b.y - b.x * a.y
            perimeter += hypot(b.x - a.x, b.y - a.y)
        }
        // The combine drives half a header inside the field edge.
        val d = widthM / 2
        val area = abs(signed) / 2 + perimeter * d + PI * d * d
        return Lap(area, outset(line, if (signed > 0) d else -d))
    }

    private fun outset(line: List<Point2>, d: Double): List<Point2> = line.indices.map { i ->
        val a = line[(i + line.size - 1) % line.size]
        val b = line[i]
        val c = line[(i + 1) % line.size]
        val l1 = hypot(b.x - a.x, b.y - a.y)
        val l2 = hypot(c.x - b.x, c.y - b.y)
        val n1 = Point2((b.y - a.y) / l1, -(b.x - a.x) / l1)
        val n2 = Point2((c.y - b.y) / l2, -(c.x - b.x) / l2)
        // Limited, or a sharp corner would stick out far beyond the field.
        val k = d / max(0.5, 1 + n1.x * n2.x + n1.y * n2.y)
        Point2(b.x + (n1.x + n2.x) * k, b.y + (n1.y + n2.y) * k)
    }

    private companion object {
        const val MIN_LAP_M = 120.0
        const val SMALL_LAP_M = 400.0
        const val AIM_M = 8.0
        const val MAX_GAP_M = 40.0
    }
}

/** Douglas–Peucker line simplification. */
internal fun simplify(line: List<Point2>, tolerance: Double): List<Point2> {
    if (line.size < 3) return line
    val keep = BooleanArray(line.size)
    keep[0] = true
    keep[line.lastIndex] = true
    val stack = ArrayDeque(listOf(0 to line.lastIndex))
    while (stack.isNotEmpty()) {
        val (s, e) = stack.removeLast()
        val a = line[s]
        val b = line[e]
        val len = hypot(b.x - a.x, b.y - a.y)
        var worst = tolerance
        var at = -1
        for (i in s + 1 until e) {
            val p = line[i]
            val d = if (len < 1e-6) hypot(p.x - a.x, p.y - a.y)
            else abs((b.x - a.x) * (a.y - p.y) - (a.x - p.x) * (b.y - a.y)) / len
            if (d > worst) { worst = d; at = i }
        }
        if (at >= 0) {
            keep[at] = true
            stack.addLast(s to at)
            stack.addLast(at to e)
        }
    }
    return line.filterIndexed { i, _ -> keep[i] }
}
