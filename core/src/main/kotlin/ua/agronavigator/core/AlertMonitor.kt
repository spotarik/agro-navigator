package ua.agronavigator.core

enum class Alert { PAUSED_MOVING, NO_SIGNAL, LOW_BATTERY }

/**
 * Decides when the driver must be warned with a loud sound. Call [update] about once a second;
 * it returns true each time the sound has to be played.
 */
class AlertMonitor {
    class Status(
        val working: Boolean,
        val paused: Boolean,
        /** The driver said the pause is for unloading, so driving during it is expected. */
        val unloading: Boolean,
        val moving: Boolean,
        val signal: Boolean,
        val batteryPercent: Int?,
        val charging: Boolean,
    )

    var active: Alert? = null
        private set
    /** True after the driver switched the sound of the active warning off. */
    val silenced: Boolean get() = active in silencedAlerts

    private val silencedAlerts = HashSet<Alert>()
    private var movingSinceMs: Long? = null
    private var lastMovingMs = 0L
    private var lostSinceMs: Long? = null
    private var hadSignal = false
    private var batteryLevel = Int.MAX_VALUE
    private var batteryWarning = false
    private var soundedAtMs = 0L
    private var sounded = 0

    fun update(nowMs: Long, s: Status): Boolean {
        val paused = pausedMoving(nowMs, s)
        val lost = noSignal(nowMs, s)
        val battery = lowBattery(s)
        val next = when {
            paused -> Alert.PAUSED_MOVING
            lost -> Alert.NO_SIGNAL
            battery -> Alert.LOW_BATTERY
            else -> null
        }
        if (next != active) {
            active = next
            sounded = 0
        }
        if (next == null || silenced) return false
        val limit = when (next) {
            Alert.PAUSED_MOVING -> Int.MAX_VALUE
            // A machine parked in a shed must not sound all night.
            Alert.NO_SIGNAL -> if (s.working && !s.paused) Int.MAX_VALUE else FEW
            Alert.LOW_BATTERY -> FEW
        }
        if (sounded >= limit || (sounded > 0 && nowMs - soundedAtMs < REPEAT_MS)) return false
        sounded++
        soundedAtMs = nowMs
        return true
    }

    /** Switches off the active warning until its reason goes away and comes back. */
    fun silence() {
        // Nothing can be mended about a low battery in the field, so the note goes away as well.
        if (active == Alert.LOW_BATTERY) batteryWarning = false
        else active?.let(silencedAlerts::add)
    }

    private fun pausedMoving(nowMs: Long, s: Status): Boolean {
        if (!s.working || !s.paused || s.unloading) {
            movingSinceMs = null
            silencedAlerts -= Alert.PAUSED_MOVING
            return false
        }
        if (s.moving) {
            lastMovingMs = nowMs
            if (movingSinceMs == null) movingSinceMs = nowMs
        } else if (nowMs - lastMovingMs > STOPPED_MS) movingSinceMs = null
        return movingSinceMs?.let { nowMs - it >= MOVING_MS } ?: false
    }

    private fun noSignal(nowMs: Long, s: Status): Boolean {
        if (s.signal) {
            hadSignal = true
            lostSinceMs = null
            silencedAlerts -= Alert.NO_SIGNAL
            return false
        }
        if (!hadSignal && !s.working) return false
        val since = lostSinceMs ?: nowMs.also { lostSinceMs = it }
        return nowMs - since >= LOST_MS
    }

    private fun lowBattery(s: Status): Boolean {
        val percent = s.batteryPercent ?: return false
        if (s.charging || percent > BATTERY_STEPS.first()) {
            batteryLevel = Int.MAX_VALUE
            batteryWarning = false
            return false
        }
        val step = BATTERY_STEPS.last { percent <= it }
        if (step < batteryLevel) {
            batteryLevel = step
            batteryWarning = true
            if (active == Alert.LOW_BATTERY) sounded = 0
        }
        return batteryWarning
    }

    private companion object {
        const val REPEAT_MS = 5_000L
        const val FEW = 3
        const val MOVING_MS = 4_000L
        const val STOPPED_MS = 5_000L
        const val LOST_MS = 5_000L
        val BATTERY_STEPS = listOf(20, 10, 5)
    }
}
