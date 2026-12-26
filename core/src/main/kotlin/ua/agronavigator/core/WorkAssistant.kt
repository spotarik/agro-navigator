package ua.agronavigator.core

import kotlin.math.max

enum class Prompt { UNLOAD, RESUME, FINISH }

/**
 * Watches the machine during work and decides when to ask the driver something.
 * It only asks; hectares change when the driver answers.
 */
class WorkAssistant {
    var prompt: Prompt? = null
        private set

    /** Where the work stood when the machine stopped; an answer given later still counts from there. */
    var mark = 0
        private set

    private class Place(val lat: Double, val lon: Double, val timeMs: Long, val events: Int)

    private var stop: Place? = null
    private var asked = false
    private var movedOnAtMs = 0L
    private var lastWorkedM2 = 0.0
    private var lastCutAtMs = 0L
    /** Uncut area when the driver last refused to finish. */
    private var refusedFinishAt = Double.MAX_VALUE

    private var pausedAt: Place? = null
    private var left = false
    private var uncutInRow = 0
    private var elsewhereInRow = 0
    private var refusedResume = false

    fun reset() {
        prompt = null
        stop = null
        asked = false
        movedOnAtMs = 0
        lastCutAtMs = 0
        lastWorkedM2 = 0.0
        refusedFinishAt = Double.MAX_VALUE
        clearPause()
    }

    /** The driver answered no. */
    fun dismiss(session: WorkSession) {
        when (prompt) {
            Prompt.FINISH -> refusedFinishAt = session.leftM2() ?: Double.MAX_VALUE
            Prompt.RESUME -> refusedResume = true
            else -> Unit
        }
        prompt = null
    }

    fun update(session: WorkSession, lat: Double, lon: Double, speedMps: Double, timeMs: Long) {
        if (session.paused) {
            stop = null
            asked = false
            lastCutAtMs = 0
            watchReturn(session, lat, lon, speedMps, timeMs)
        } else {
            clearPause()
            if (prompt == Prompt.RESUME) prompt = null
            watchStop(session, lat, lon, speedMps, timeMs)
        }
    }

    private fun watchStop(session: WorkSession, lat: Double, lon: Double, speedMps: Double, timeMs: Long) {
        if (session.workedM2 > lastWorkedM2 + 5 || lastCutAtMs == 0L) {
            lastWorkedM2 = session.workedM2
            lastCutAtMs = timeMs
        }
        val s = stop
        if (s == null) {
            if (speedMps == 0.0) stop = Place(lat, lon, timeMs, session.eventCount)
        } else if (Geo.distance(s.lat, s.lon, lat, lon) > LEFT_STOP_M) {
            // The question stays for a while: the driver may answer on the way to the truck.
            if (movedOnAtMs == 0L) movedOnAtMs = timeMs
            if (prompt == null || timeMs - movedOnAtMs > ANSWER_WAIT_MS) {
                if (prompt == Prompt.UNLOAD) prompt = null
                stop = null
                asked = false
                movedOnAtMs = 0
            }
        } else {
            movedOnAtMs = 0
            // Nothing cut yet means the machine is only waiting to start.
            if (!asked && speedMps == 0.0 && timeMs - s.timeMs >= STOP_MS && session.workedM2 > 0) {
                asked = true
                mark = s.events
                prompt = if (isDone(session)) Prompt.FINISH else Prompt.UNLOAD
            }
        }
        if (prompt == null && timeMs - lastCutAtMs > NOT_CUTTING_MS) {
            lastCutAtMs = timeMs
            if (isDone(session)) {
                mark = session.eventCount
                prompt = Prompt.FINISH
            }
        }
    }

    private fun isDone(session: WorkSession): Boolean {
        val left = session.leftM2() ?: return false
        val field = session.fieldM2 ?: return false
        // Corners and drift always leave something; on a small field they are a larger share.
        return left <= max(field * LEFT_SHARE, session.widthM * LEFT_LENGTH_M) &&
            left < refusedFinishAt - session.widthM * 5
    }

    private fun watchReturn(session: WorkSession, lat: Double, lon: Double, speedMps: Double, timeMs: Long) {
        val from = pausedAt ?: Place(lat, lon, timeMs, session.eventCount).also {
            pausedAt = it
            prompt = null
        }
        val distance = Geo.distance(from.lat, from.lon, lat, lon)
        if (distance > 25) left = true
        if (speedMps == 0.0) return
        val back = left && distance < max(2 * session.widthM, 15.0)
        if (!session.isCut(lat, lon) && (back || session.isInField(lat, lon))) {
            elsewhereInRow = 0
            if (++uncutInRow >= 3 && !refusedResume) prompt = Prompt.RESUME
        } else {
            uncutInRow = 0
            if (++elsewhereInRow >= 10) {
                refusedResume = false
                if (prompt == Prompt.RESUME) prompt = null
            }
        }
    }

    private fun clearPause() {
        pausedAt = null
        left = false
        uncutInRow = 0
        elsewhereInRow = 0
        refusedResume = false
    }

    private companion object {
        const val STOP_MS = 8_000L
        const val LEFT_STOP_M = 10.0
        const val ANSWER_WAIT_MS = 120_000L
        const val NOT_CUTTING_MS = 60_000L
        const val LEFT_SHARE = 0.0035
        const val LEFT_LENGTH_M = 12.0
    }
}
