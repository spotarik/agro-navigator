package ua.agronavigator

import android.content.Context
import android.location.Location
import android.os.SystemClock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import ua.agronavigator.core.AlertMonitor
import ua.agronavigator.core.AreaWalk
import ua.agronavigator.core.DistanceTracker
import ua.agronavigator.core.Fix
import ua.agronavigator.core.Geo
import ua.agronavigator.core.GuideLine
import ua.agronavigator.core.LatLon
import ua.agronavigator.core.Prompt
import ua.agronavigator.core.WorkAssistant
import ua.agronavigator.core.WorkSession
import kotlin.math.abs

data class TrackState(
    val odometerM: Double,
    val tripM: Double,
    val speedMps: Double = 0.0,
    val lat: Double? = null,
    val lon: Double? = null,
    val bearing: Float = 0f,
    /** Elapsed-realtime clock; 0 until the first usable reading. */
    val fixAtMs: Long = 0,
    val work: WorkState? = null,
    val walk: WalkState? = null,
) {
    fun hasSignal(nowMs: Long = SystemClock.elapsedRealtime()) =
        fixAtMs != 0L && nowMs - fixAtMs < SIGNAL_TIMEOUT_MS

    private companion object { const val SIGNAL_TIMEOUT_MS = 6_000L }
}

/** Measuring an area on foot. */
data class WalkState(val areaM2: Double, val lengthM: Double, val closed: Boolean, val paused: Boolean)

data class Battery(val percent: Int, val charging: Boolean)

data class WorkState(
    val workedM2: Double,
    val fieldM2: Double?,
    val paused: Boolean,
    val prompt: Prompt?,
)

/** Shared by the service and the screens. Main thread only. */
object Tracking {
    lateinit var prefs: Prefs
        private set
    private lateinit var tracker: DistanceTracker
    private lateinit var mutableState: MutableStateFlow<TrackState>
    val state: StateFlow<TrackState> get() = mutableState

    private lateinit var log: WorkLog
    private val assistant = WorkAssistant()
    private lateinit var appContext: Context
    lateinit var fields: FieldStore
        private set
    /** True while the main screen is visible and can show questions itself. */
    var screenVisible = false
    var session: WorkSession? = null
        private set

    /** A walk around a field being measured; never together with [session]. */
    var walk: AreaWalk? = null
        private set
    /** Walking must not count on the machine's odometer. */
    private var walkTracker = DistanceTracker()
    private lateinit var walkLog: WalkLog

    /** How many satellites give the position now; null while recording is off. */
    val satellites = MutableStateFlow<Int?>(null)

    /** Charge in percent and whether the charger is connected; null while recording is off. */
    val battery = MutableStateFlow<Battery?>(null)

    /** Work or a walk is being recorded, also when paused. */
    val busy get() = session != null || walk != null

    val alerts = AlertMonitor()
    /** The current pause is a trip to the truck, so moving during it is fine. */
    private var unloading = false

    /** Point A, also before B is set. */
    var guideA: LatLon? = null
        private set
    private var guideLine: GuideLine? = null

    private var savedOdometerM = 0.0
    private var bearingFrom: Location? = null

    fun init(context: Context) {
        prefs = Prefs(context)
        tracker = DistanceTracker(prefs.odometerM, prefs.tripM)
        savedOdometerM = tracker.odometerM
        appContext = context.applicationContext
        log = WorkLog(context)
        fields = FieldStore(context)
        walkLog = WalkLog(context)
        guideA = prefs.guideA
        importOldJobs()
        session = log.restore()
        walk = walkLog.restore()
        mutableState = MutableStateFlow(TrackState(tracker.odometerM, tracker.tripM, work = workState(), walk = walkState()))
    }

    fun onLocation(loc: Location) {
        val timeMs = loc.elapsedRealtimeNanos / 1_000_000
        val current = if (walk != null) walkTracker else tracker
        val used = current.update(
            Fix(
                loc.latitude, loc.longitude, timeMs,
                if (loc.hasAccuracy()) loc.accuracy else 0f,
                if (loc.hasSpeed()) loc.speed else null,
            )
        )
        if (!used) return
        val moving = current.speedMps > 0
        if (moving && walk?.add(loc.latitude, loc.longitude) == true) walkLog.point(loc.latitude, loc.longitude)
        if (moving && session?.add(loc.latitude, loc.longitude, timeMs) == true) {
            log.point(loc.latitude, loc.longitude, timeMs)
        }
        session?.let { assistant.update(it, loc.latitude, loc.longitude, tracker.speedMps, timeMs) }
        val old = mutableState.value
        mutableState.value = TrackState(
            tracker.odometerM, tracker.tripM, current.speedMps, loc.latitude, loc.longitude,
            // The bearing of a parked machine is random, so keep the last one from when it moved.
            if (moving) movingBearing(loc) ?: old.bearing else old.bearing,
            timeMs,
            workState(),
            walkState(),
        )
        if (abs(tracker.odometerM - savedOdometerM) >= SAVE_EVERY_M) save()
    }

    /** Some receivers give no bearing, or a constant zero, at harvesting speed. */
    private fun movingBearing(loc: Location): Float? {
        val from = bearingFrom ?: loc.also { bearingFrom = it }
        val moved = Geo.distance(from.latitude, from.longitude, loc.latitude, loc.longitude)
        val measured = if (moved >= BEARING_STEP_M) {
            bearingFrom = loc
            Geo.bearing(from.latitude, from.longitude, loc.latitude, loc.longitude)
        } else null
        return if (loc.hasBearing() && loc.bearing != 0f) loc.bearing else measured
    }

    private fun workState() = session?.let { WorkState(it.workedM2, it.fieldM2, it.paused, assistant.prompt) }

    private fun walkState() = walk?.let { WalkState(it.areaM2, it.lengthM, it.closed, it.paused) }

    private fun publishWork() {
        mutableState.value = mutableState.value.copy(work = workState(), walk = walkState())
    }

    fun startWalk() {
        if (session != null || walk != null) return
        walkLog.start()
        walkTracker = DistanceTracker()
        walk = AreaWalk()
        publishWork()
    }

    fun toggleWalkPause() {
        val w = walk ?: return
        w.paused = !w.paused
        publishWork()
    }

    /** Ends the walk. Returns the saved field, or null when it is not wanted or encloses nothing. */
    fun finishWalk(keep: Boolean): FieldRecord? {
        val w = walk ?: return null
        val outline = w.boundary()
        walk = null
        walkLog.clear()
        // Otherwise the way walked would be added to the odometer as one jump.
        tracker.breakLine()
        publishWork()
        if (!keep || outline == null) return null
        return FieldRecord(System.currentTimeMillis(), newFieldName(), 0.0, w.areaM2, 0.0, outline).also(fields::save)
    }

    fun startWork(widthM: Double) {
        if (session != null || walk != null) return
        log.start(widthM)
        session = WorkSession(widthM)
        unloading = false
        assistant.reset()
        publishWork()
    }

    fun togglePause() {
        val s = session ?: return
        unloading = false
        if (s.paused) { s.resume(); log.resume() } else { s.pause(); log.pause() }
        assistant.reset()
        publishWork()
    }

    /** Pauses the work from the moment the machine stopped, even if the answer came later. */
    fun unload() {
        val s = session ?: return
        if (s.paused) return
        if (assistant.mark < s.eventCount) {
            log.undo(assistant.mark)
            session = s.copyUntil(assistant.mark)
        }
        session?.pause()
        log.pause()
        unloading = true
        assistant.reset()
        publishWork()
    }

    fun dismissPrompt() {
        session?.let(assistant::dismiss)
        publishWork()
    }

    /** Returns to transport mode and gives the saved field for the summary. */
    fun finishWork(): FieldRecord? {
        val s = session ?: return null
        s.closeLap()
        val id = log.finish(s)
        session = null
        assistant.reset()
        publishWork()
        return fields.add(id, newFieldName(), s)
    }

    /** Called about once a second. Returns true when a warning must sound now. */
    fun checkAlerts(nowMs: Long): Boolean {
        val s = mutableState.value
        val signal = s.hasSignal(nowMs)
        val sound = alerts.update(
            nowMs,
            AlertMonitor.Status(
                working = s.work != null || s.walk?.closed == false,
                paused = s.work?.paused == true,
                // Back on uncut ground, the pause has been forgotten.
                unloading = unloading && s.work?.prompt != Prompt.RESUME,
                moving = signal && s.speedMps > 0,
                signal = signal,
                batteryPercent = battery.value?.percent,
                charging = battery.value?.charging == true,
            )
        )
        return sound && prefs.soundsOn
    }

    /** The A–B line for the present header width, or null when it is not set. */
    fun guide(): GuideLine? {
        val a = guideA ?: return null
        val b = prefs.guideB ?: return null
        val width = prefs.widthM ?: return null
        return guideLine?.takeIf { it.a == a && it.b == b && it.widthM == width }
            ?: GuideLine(a, b, width).also { guideLine = it }
    }

    fun setGuide(a: LatLon?, b: LatLon?) {
        guideA = a
        prefs.guideA = a
        prefs.guideB = b
        guideLine = null
    }

    /** Reads the whole job again, so call it off the main thread. */
    fun finishedJob(id: Long): FinishedJob? = log.job(id)

    fun deleteField(id: Long) {
        fields.delete(id)
        log.delete(id)
    }

    private fun newFieldName(): String {
        val used = fields.list().map { it.name }.toSet()
        return generateSequence(1) { it + 1 }.map { appContext.getString(R.string.field_number, it) }.first { it !in used }
    }

    private fun importOldJobs() {
        if (prefs.jobsImported) return
        for ((id, file) in log.finished().toSortedMap()) {
            if (!fields.has(id)) log.read(file)?.let { fields.add(id, newFieldName(), it) }
        }
        prefs.jobsImported = true
    }

    fun resetTrip() {
        tracker.resetTrip()
        mutableState.value = mutableState.value.copy(tripM = 0.0)
        save()
    }

    fun save() {
        prefs.saveDistance(tracker.odometerM, tracker.tripM)
        savedOdometerM = tracker.odometerM
        val s = mutableState.value
        if (s.lat != null && s.lon != null) prefs.savePosition(s.lat, s.lon)
    }

    private const val SAVE_EVERY_M = 20.0
    private const val BEARING_STEP_M = 5.0
}
