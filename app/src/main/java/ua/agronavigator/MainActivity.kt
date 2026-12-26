package ua.agronavigator

import android.Manifest
import android.app.AlertDialog
import android.os.SystemClock
import android.content.Intent
import android.content.pm.PackageManager
import android.location.LocationManager
import android.net.Uri
import android.os.Build
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.PointF
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.view.isVisible
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.Style
import ua.agronavigator.core.Alert
import ua.agronavigator.core.Geo
import ua.agronavigator.core.GuideLine
import ua.agronavigator.core.LatLon
import ua.agronavigator.core.Prompt
import ua.agronavigator.databinding.ActivityMainBinding
import kotlin.math.abs

class MainActivity : ComponentActivity() {
    private lateinit var ui: ActivityMainBinding
    private var map: MapLibreMap? = null
    private var workLayer: WorkLayer? = null
    private var guideLayer: GuideLayer? = null
    private var areaLayer: AreaLayer? = null
    private var areaLabel: AreaLabel? = null
    /** The outline is worked out once, when the walk closes. */
    private var walkOutline: List<LatLon>? = null
    private var markerIcon = 0
    private var mapKey: String? = null
    private var following = true
    private var drawnFixAtMs = 0L
    private var nextZoom: Double? = null
    private var shownPrompt: Prompt? = null
    private var askedPermission = false
    /** Until then the buttons at the side stay, after a touch. */
    private var buttonsUntilMs = 0L
    private var stillSinceMs = 0L

    private val pickVehicle = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {}
    private val askPermissions =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { startTracking() }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(SystemBarStyle.dark(Color.TRANSPARENT), SystemBarStyle.dark(Color.TRANSPARENT))
        super.onCreate(savedInstanceState)
        ui = ActivityMainBinding.inflate(layoutInflater)
        setContentView(ui.root)
        ui.root.padForSystemBars()

        ui.map.onCreate(savedInstanceState)
        ui.map.getMapAsync(::onMapReady)
        ui.center.setOnClickListener {
            following = true
            drawnFixAtMs = 0
            render(Tracking.state.value)
        }
        ui.settings.setOnClickListener { startActivity(Intent(this, SettingsActivity::class.java)) }
        ui.warning.setOnClickListener { fixGps() }
        ui.work.setOnClickListener { startWork() }
        ui.walk.setOnClickListener { startWalk() }
        ui.pause.setOnClickListener { if (Tracking.walk != null) Tracking.toggleWalkPause() else Tracking.togglePause() }
        ui.finish.setOnClickListener { if (Tracking.walk != null) confirmFinishWalk() else confirmFinish() }
        ui.satellite.setOnClickListener {
            Tracking.prefs.satelliteView = !Tracking.prefs.satelliteView
            map?.style?.showSatellite(Tracking.prefs.satelliteView)
            showNight(ui.map)
            showImageryOwner()
        }
        ui.sound.setOnClickListener {
            Tracking.prefs.soundsOn = !Tracking.prefs.soundsOn
            if (!Tracking.prefs.soundsOn) silence()
            showSound()
            Toast.makeText(this, if (Tracking.prefs.soundsOn) R.string.sounds_on else R.string.sounds_off, Toast.LENGTH_SHORT).show()
        }
        ui.night.setOnClickListener {
            Tracking.prefs.night = !Tracking.prefs.night
            showNight(ui.map)
            showNightButton()
        }
        showNightButton()
        ui.silence.setOnClickListener { silence() }
        ui.guideButton.setOnClickListener { onGuideButton() }
        showSound()
        ui.togglePanel.setOnClickListener {
            Tracking.prefs.panelHidden = !Tracking.prefs.panelHidden
            showPanel()
        }
        ui.map.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> ui.map.post(::placeMarker) }
        ui.areaLabel.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> areaLabel?.place() }
        showPanel()
        ui.promptYes.setOnClickListener { answerYes() }
        ui.promptUnload.setOnClickListener { Tracking.unload() }
        ui.promptNo.setOnClickListener { Tracking.dismissPrompt() }

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch { Tracking.state.collect(::render) }
                launch { Tracking.battery.collect { showBattery(it) } }
                launch { Tracking.satellites.collect { render(Tracking.state.value) } }
                launch {
                    while (isActive) {
                        Updater.checkIfDue(applicationContext)
                        delay(UPDATE_EVERY_MS)
                    }
                }
                // Notices a lost signal, when no new readings arrive.
                while (isActive) {
                    render(Tracking.state.value)
                    delay(1000)
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        ui.map.onStart()
        updateMarkerIcon()
        workLayer?.showFields(Tracking.fields.list())
        showImageryOwner()
        if (mapKey != Tracking.prefs.imageryKey) map?.style?.let(::showImagery)
        Tracking.screenVisible = true
    }

    override fun onResume() {
        super.onResume()
        ui.map.onResume()
        when {
            Tracking.prefs.vehicle == null -> pickVehicle.launch(Intent(this, VehicleActivity::class.java))
            TrackingService.canStart(this) -> TrackingService.start(this)
            !askedPermission -> {
                askedPermission = true
                askPermissions.launch(buildList {
                    add(Manifest.permission.ACCESS_FINE_LOCATION)
                    add(Manifest.permission.ACCESS_COARSE_LOCATION)
                    if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
                }.toTypedArray())
            }
        }
    }

    override fun onUserInteraction() {
        super.onUserInteraction()
        buttonsUntilMs = SystemClock.elapsedRealtime() + BUTTONS_MS
        ui.sideButtons.isVisible = true
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemBars()
    }

    override fun onPause() { ui.map.onPause(); super.onPause() }
    override fun onStop() {
        Tracking.screenVisible = false
        ui.map.onStop()
        super.onStop()
    }
    override fun onDestroy() { ui.map.onDestroy(); super.onDestroy() }
    override fun onLowMemory() { super.onLowMemory(); ui.map.onLowMemory() }
    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        ui.map.onSaveInstanceState(outState)
    }

    private fun showPanel() {
        val hidden = Tracking.prefs.panelHidden
        ui.panel.isVisible = !hidden
        ui.miniStats.isVisible = hidden
        // The panel has its own clock only on wide screens.
        ui.mapClock.isVisible = hidden || ui.panelClock == null
        ui.togglePanel.setImageResource(if (hidden) R.drawable.ic_panel_show else R.drawable.ic_panel_hide)
        ui.togglePanel.contentDescription = getString(if (hidden) R.string.show_panel else R.string.hide_panel)
    }

    private fun startTracking() {
        if (TrackingService.canStart(this)) TrackingService.start(this)
    }

    private fun onMapReady(m: MapLibreMap) {
        map = m
        areaLabel = AreaLabel(ui.areaLabel, m)
        m.uiSettings.isRotateGesturesEnabled = false
        m.uiSettings.isTiltGesturesEnabled = false
        val lat = Tracking.prefs.lastLat
        val lon = Tracking.prefs.lastLon
        m.moveCamera(
            if (lat != null && lon != null) CameraUpdateFactory.newLatLngZoom(LatLng(lat, lon), FOLLOW_ZOOM)
            else CameraUpdateFactory.newLatLngZoom(LatLng(49.0, 31.4), 5.0)
        )
        m.addOnCameraMoveStartedListener { reason ->
            if (reason == MapLibreMap.OnCameraMoveStartedListener.REASON_API_GESTURE) {
                following = false
                ui.center.visibility = View.VISIBLE
            }
        }
        // With no internet and no saved map, still show the machine on an empty background.
        ui.map.addOnDidFailLoadingMapListener {
            if (m.style == null) m.setStyle(Style.Builder().fromJson(EMPTY_STYLE), ::onStyleReady)
        }
        m.addOnCameraMoveListener(::placeMarker)
        m.addOnCameraMoveListener { areaLabel?.place() }
        m.setStyle(Style.Builder().fromUri(MAP_STYLE), ::onStyleReady)
        render(Tracking.state.value)
    }

    private fun onStyleReady(style: Style) {
        areaLayer = AreaLayer(style)
        showImagery(style)
        workLayer = WorkLayer(style).also {
            it.showFields(Tracking.fields.list())
            it.update(Tracking.session)
        }
        guideLayer = GuideLayer(style)
        showGuide(Tracking.state.value)
    }

    private fun showImagery(style: Style) {
        mapKey = Tracking.prefs.imageryKey
        style.addSatellite(Tracking.prefs.satelliteView, mapKey)
    }

    private fun showImageryOwner() {
        ui.imageryOwner.isVisible = Tracking.prefs.satelliteView && Tracking.prefs.imageryKey != null
    }

    private fun silence() {
        if (Tracking.alerts.active != null) TrackingService.silence(this)
        ui.silence.isVisible = false
    }

    private fun showNightButton() =
        ui.night.setImageResource(if (Tracking.prefs.night) R.drawable.ic_day else R.drawable.ic_night)

    private fun showSound() =
        ui.sound.setImageResource(if (Tracking.prefs.soundsOn) R.drawable.ic_bell else R.drawable.ic_bell_off)

    private fun showBattery(battery: Battery?) {
        ui.battery.isVisible = battery != null
        if (battery == null) return
        ui.battery.text = getString(R.string.percent, battery.percent)
        val color = when {
            battery.charging -> R.color.satellite_ok
            battery.percent <= 10 -> R.color.battery_low
            battery.percent <= 20 -> R.color.accent
            else -> R.color.panel_text
        }
        ui.battery.compoundDrawableTintList = ColorStateList.valueOf(getColor(color))
    }

    /** First press sets A, the second B; after that the button opens the line's menu. */
    private fun onGuideButton() {
        if (Tracking.prefs.widthM == null) {
            askWidth(::onGuideButton)
            return
        }
        val s = Tracking.state.value
        val here = if (s.hasSignal() && s.lat != null && s.lon != null) LatLon(s.lat, s.lon) else null
        val a = Tracking.guideA
        val line = Tracking.guide()
        when {
            line != null -> guideMenu(line, here)
            here == null -> Toast.makeText(this, R.string.download_needs_gps, Toast.LENGTH_LONG).show()
            a == null -> {
                Tracking.setGuide(here, null)
                Toast.makeText(this, R.string.guide_a_set, Toast.LENGTH_LONG).show()
            }
            Geo.distance(a.lat, a.lon, here.lat, here.lon) < GuideLine.MIN_LENGTH_M ->
                AlertDialog.Builder(this)
                    .setMessage(getString(R.string.guide_too_near, GuideLine.MIN_LENGTH_M.toInt()))
                    .setPositiveButton(R.string.guide_go_on, null)
                    .setNegativeButton(R.string.guide_cancel_a) { _, _ -> changeGuide(null, null) }
                    .show()
            else -> Tracking.setGuide(a, here)
        }
        showGuide(Tracking.state.value)
    }

    private fun guideMenu(line: GuideLine, here: LatLon?) {
        AlertDialog.Builder(this)
            .setTitle(R.string.guide_title)
            .setItems(arrayOf(getString(R.string.guide_shift), getString(R.string.guide_remove))) { _, item ->
                if (item == 1) changeGuide(null, null)
                else if (here != null) line.through(here.lat, here.lon).let { changeGuide(it.a, it.b) }
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun changeGuide(a: LatLon?, b: LatLon?) {
        Tracking.setGuide(a, b)
        showGuide(Tracking.state.value)
    }

    private fun showGuide(s: TrackState) {
        val a = Tracking.guideA
        val line = Tracking.guide()
        val position = if (line != null && s.lat != null && s.lon != null) line.locate(s.lat, s.lon) else null
        guideLayer?.update(a, line, position)
        ui.guideButton.setText(if (line != null) R.string.guide_ab else if (a != null) R.string.guide_b else R.string.guide_a)
        ui.guideButton.setTextColor(getColor(if (a != null) R.color.accent else R.color.panel_text))
        // A line left from a distant field is of no use.
        val drift = if (position != null && s.hasSignal() && abs(position.alongM) < FAR_M && abs(position.pass * line!!.widthM) < FAR_M)
            line.driftRightM(position, s.bearing) else null
        ui.guide.isVisible = drift != null
        if (drift != null) ui.guide.show(drift)
        // Driving along the line needs a clear view; a touch brings the buttons back.
        ui.sideButtons.isVisible = drift == null || s.speedMps < DRIVING_MPS || SystemClock.elapsedRealtime() < buttonsUntilMs
    }

    /** A new version is offered when nothing is recorded and the machine has stood for a while. */
    private fun offerNewVersion(s: TrackState) {
        val now = SystemClock.elapsedRealtime()
        if (Tracking.busy || s.speedMps >= DRIVING_MPS || stillSinceMs == 0L) {
            stillSinceMs = now
            return
        }
        val release = Updater.available.value ?: return
        if (now - stillSinceMs < STILL_MS || release.version == Updater.postponed || !hasWindowFocus()) return
        offerUpdate(release)
    }

    private fun startWork() {
        val width = Tracking.prefs.widthM
        if (width == null) {
            askWidth(::startWork)
            return
        }
        Tracking.startWork(width)
        following = true
        nextZoom = WORK_ZOOM
        drawnFixAtMs = 0
        render(Tracking.state.value)
    }

    private fun startWalk() {
        Tracking.startWalk()
        following = true
        nextZoom = WALK_ZOOM
        drawnFixAtMs = 0
        render(Tracking.state.value)
        Toast.makeText(this, R.string.walk_hint, Toast.LENGTH_LONG).show()
    }

    private fun confirmFinishWalk() {
        AlertDialog.Builder(this)
            .setMessage(R.string.walk_finish_question)
            .setPositiveButton(R.string.finish) { _, _ -> finishWalk() }
            .setNeutralButton(R.string.walk_discard) { _, _ -> Tracking.finishWalk(keep = false) }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun finishWalk() {
        val length = Tracking.walk?.lengthM ?: 0.0
        val field = Tracking.finishWalk(keep = true)
        if (field == null) {
            Toast.makeText(this, R.string.walk_empty, Toast.LENGTH_LONG).show()
            return
        }
        workLayer?.showFields(Tracking.fields.list())
        val area = field.fieldM2 ?: 0.0
        val text = getString(R.string.walk_area, formatHa(area), formatMetres(area)) + "\n" +
            getString(R.string.walk_length, formatMetres(length))
        askFieldName(field, text) {}.show()
    }

    private fun confirmFinish() {
        AlertDialog.Builder(this)
            .setMessage(R.string.finish_question)
            .setPositiveButton(R.string.finish) { _, _ -> finishWork() }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun finishWork() {
        val field = Tracking.finishWork() ?: return
        workLayer?.showFields(Tracking.fields.list())
        val text = StringBuilder(getString(R.string.summary_worked, formatHa(field.workedM2)))
        if (field.fieldM2 == null) text.append("\n\n").append(getString(R.string.summary_no_lap))
        else {
            val difference = field.workedM2 - field.fieldM2
            text.append('\n').append(getString(R.string.summary_field, formatHa(field.fieldM2)))
            text.append('\n').append(
                getString(R.string.summary_difference, formatHa(difference), formatPercent(difference / field.fieldM2 * 100))
            )
        }
        askFieldName(field, text.toString()) {}.show()
    }

    private fun showPrompt(prompt: Prompt?) {
        ui.prompt.isVisible = prompt != null
        if (prompt == null || prompt == shownPrompt) {
            shownPrompt = prompt
            return
        }
        shownPrompt = prompt
        ui.promptText.setText(prompt.question)
        ui.promptUnload.isVisible = prompt == Prompt.FINISH
        ui.promptYes.setText(
            when (prompt) {
                Prompt.UNLOAD -> R.string.unload_yes
                Prompt.RESUME -> R.string.resume
                Prompt.FINISH -> R.string.finish
            }
        )
        ui.promptNo.setText(if (prompt == Prompt.UNLOAD) R.string.unload_no else R.string.not_yet)
    }

    private fun answerYes() {
        when (Tracking.state.value.work?.prompt) {
            Prompt.UNLOAD -> Tracking.unload()
            Prompt.RESUME -> Tracking.togglePause()
            Prompt.FINISH -> finishWork()
            null -> Unit
        }
    }

    private fun updateMarkerIcon() {
        val icon = if (Tracking.walk != null) R.drawable.walker else Tracking.prefs.vehicle?.marker ?: return
        if (icon == markerIcon) return
        markerIcon = icon
        OwnPictures.show(ui.marker, icon)
    }

    /**
     * The machine is a view above the map. While the map follows it, it stays in the centre and the
     * map glides underneath.
     */
    private fun placeMarker() {
        val m = map ?: return
        val s = Tracking.state.value
        val lat = s.lat ?: return
        val lon = s.lon ?: return
        val at = if (following) PointF(ui.map.width / 2f, ui.map.height / 2f)
        else m.projection.toScreenLocation(LatLng(lat, lon))
        ui.marker.x = at.x - ui.marker.width / 2f
        ui.marker.y = at.y - ui.marker.height / 2f
        ui.marker.rotation = s.bearing
        ui.marker.visibility = View.VISIBLE
    }

    private fun render(s: TrackState) {
        val signal = s.hasSignal()
        ui.speed.text = if (signal) formatSpeed(s.speedMps) else "—"
        ui.odometer.text = formatKm(s.odometerM)
        ui.trip.text = s.walk?.let { formatKmExact(it.lengthM) } ?: formatKm(s.tripM)
        val work = s.work
        val walk = s.walk
        updateMarkerIcon()
        ui.satellites.text = (Tracking.satellites.value ?: 0).toString()
        ui.satellites.compoundDrawableTintList =
            ColorStateList.valueOf(getColor(if (signal) R.color.satellite_ok else R.color.accent))
        ui.miniStats.text = listOfNotNull(
            getString(R.string.mini_speed, ui.speed.text),
            (work?.workedM2 ?: walk?.areaM2)?.let { getString(R.string.mini_worked, formatHa(it)) },
        ).joinToString("  ·  ")
        ui.worked.text = work?.let { formatHa(it.workedM2) } ?: "—"
        ui.field.text = (walk?.areaM2 ?: work?.fieldM2)?.let(::formatHa) ?: "—"
        val busy = work != null || walk != null
        val paused = work?.paused == true || walk?.paused == true
        ui.work.isVisible = !busy
        ui.walk.isVisible = !busy
        ui.pause.isVisible = busy && walk?.closed != true
        ui.finish.isVisible = busy
        ui.pause.setText(if (paused) R.string.resume else R.string.pause)
        ui.pause.setCompoundDrawablesRelativeWithIntrinsicBounds(
            0, if (paused) R.drawable.ic_play else R.drawable.ic_pause, 0, 0
        )
        workLayer?.update(Tracking.session)
        showArea(s)
        showPrompt(work?.prompt)

        val alert = Tracking.alerts.active
        // A missing permission or a switched off GPS says more than "no signal", and a tap mends it.
        val problem = gpsProblem(signal)?.takeIf { alert == null || (alert == Alert.NO_SIGNAL && it != R.string.searching_gps) }
        val text = problem?.let(::getString) ?: alert?.let(::alertText)
            ?: if (work?.paused == true) getString(R.string.paused_note)
            else if (walk?.paused == true) getString(R.string.walk_paused_note) else null
        ui.warningBar.isVisible = text != null
        ui.warning.text = text
        ui.silence.isVisible = alert != null && !Tracking.alerts.silenced && Tracking.prefs.soundsOn
        showGuide(s)
        offerNewVersion(s)
        ui.center.visibility = if (following) View.GONE else View.VISIBLE

        val lat = s.lat ?: return
        val lon = s.lon ?: return
        if (following && s.fixAtMs != drawnFixAtMs) map?.let {
            drawnFixAtMs = s.fixAtMs
            // Asked for by the app once; after that the driver's own zoom is kept.
            val zoom = nextZoom ?: if (it.cameraPosition.zoom < 10) FOLLOW_ZOOM else it.cameraPosition.zoom
            // Linear and as long as the GPS interval, so the map moves evenly.
            it.easeCamera(CameraUpdateFactory.newLatLngZoom(LatLng(lat, lon), zoom), 1000, false)
            if (abs(it.cameraPosition.zoom - zoom) < 0.1) nextZoom = null
        }
        placeMarker()
    }

    /** A closed outline is painted and gets its area written in the middle. */
    private fun showArea(s: TrackState) {
        walkOutline = if (s.walk?.closed == true) walkOutline ?: Tracking.walk?.boundary() else null
        val outline = walkOutline ?: Tracking.session?.boundary
        val area = if (walkOutline != null) s.walk?.areaM2 else s.work?.fieldM2
        areaLayer?.update(outline, Tracking.walk?.path.orEmpty())
        areaLabel?.show(outline, getString(R.string.hectares, formatHa(area ?: 0.0)))
    }

    private fun gpsProblem(signal: Boolean): Int? = when {
        !packageManager.hasSystemFeature(PackageManager.FEATURE_LOCATION_GPS) -> R.string.no_gps_module
        !TrackingService.canStart(this) -> R.string.need_permission
        !getSystemService(LocationManager::class.java).isProviderEnabled(LocationManager.GPS_PROVIDER) ->
            R.string.gps_off
        !signal -> R.string.searching_gps
        else -> null
    }

    private fun fixGps() {
        when (gpsProblem(true)) {
            R.string.need_permission -> startActivity(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null))
            )
            R.string.gps_off -> startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
        }
    }

    private companion object {
        const val FOLLOW_ZOOM = 16.0
        const val WORK_ZOOM = 17.5
        const val WALK_ZOOM = 18.0
        const val FAR_M = 5_000.0
        const val DRIVING_MPS = 0.5
        const val BUTTONS_MS = 8_000L
        const val STILL_MS = 5_000L
        const val UPDATE_EVERY_MS = 3600_000L
    }
}
