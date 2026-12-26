package ua.agronavigator.core

/** One GPS reading. [timeMs] must come from a monotonic clock. */
data class Fix(
    val lat: Double,
    val lon: Double,
    val timeMs: Long,
    val accuracyM: Float,
    val speedMps: Float? = null,
)

/**
 * Turns GPS readings into odometer and trip distance.
 *
 * A parked machine still "moves" a few metres in GPS readings, so distance is only added
 * while the receiver reports real movement.
 */
class DistanceTracker(odometerM: Double = 0.0, tripM: Double = 0.0) {
    var odometerM = odometerM
        private set
    var tripM = tripM
        private set
    var speedMps = 0.0
        private set

    private var anchor: Fix? = null
    private var rejectedInRow = 0

    fun resetTrip() {
        tripM = 0.0
    }

    /** The next reading starts a new line, so the way there is not counted. */
    fun breakLine() {
        anchor = null
        rejectedInRow = 0
        speedMps = 0.0
    }

    /** Returns false when the reading is too poor to use. */
    fun update(fix: Fix): Boolean {
        if (fix.accuracyM > MAX_ACCURACY_M) return false
        val from = anchor
        if (from == null) {
            accept(fix, fix.speedMps?.toDouble() ?: 0.0)
            return true
        }
        val dtS = (fix.timeMs - from.timeMs) / 1000.0
        if (dtS <= 0) return false

        val moved = Geo.distance(from.lat, from.lon, fix.lat, fix.lon)
        if (moved / dtS > MAX_SPEED_MPS) {
            // A jump. If the readings stay there, the previous position was the wrong one.
            if (++rejectedInRow >= MAX_REJECTED) accept(fix, fix.speedMps?.toDouble() ?: 0.0)
            return false
        }

        val reported = fix.speedMps?.toDouble()
        if (reported != null) {
            // After a gap the machine may have driven and stopped, so judge the gap by displacement.
            val drove = reported >= MIN_SPEED_MPS || (dtS > GAP_S && moved > GAP_MIN_MOVE_M)
            if (drove) add(moved)
            accept(fix, reported)
        } else if (moved > maxOf(fix.accuracyM.toDouble(), MIN_MOVE_M)) {
            add(moved)
            accept(fix, moved / dtS)
        } else if (dtS > GAP_S) {
            // Keep the anchor: slow movement is counted once it exceeds the GPS error.
            speedMps = 0.0
        }
        return true
    }

    private fun accept(fix: Fix, speed: Double) {
        anchor = fix
        rejectedInRow = 0
        speedMps = if (speed < MIN_SPEED_MPS) 0.0 else speed
    }

    private fun add(metres: Double) {
        odometerM += metres
        tripM += metres
    }

    companion object {
        const val MAX_ACCURACY_M = 30f
        const val MIN_SPEED_MPS = 0.4
        const val MAX_SPEED_MPS = 50.0
        private const val MIN_MOVE_M = 5.0
        private const val GAP_S = 10.0
        private const val GAP_MIN_MOVE_M = 50.0
        private const val MAX_REJECTED = 5
    }
}
