package ua.agronavigator

import android.app.AlertDialog
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.Style
import ua.agronavigator.core.Geo
import ua.agronavigator.core.LatLon
import ua.agronavigator.databinding.ActivityFieldMapBinding

/** One finished field: where the machine drove, the edge of the field and the numbers. */
class FieldMapActivity : ComponentActivity() {
    private lateinit var ui: ActivityFieldMapBinding
    private lateinit var field: FieldRecord
    private val style = CompletableDeferred<Style>()

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(SystemBarStyle.dark(Color.TRANSPARENT), SystemBarStyle.dark(Color.TRANSPARENT))
        super.onCreate(savedInstanceState)
        ui = ActivityFieldMapBinding.inflate(layoutInflater)
        setContentView(ui.root)
        ui.root.padForSystemBars()
        val id = intent.getLongExtra(EXTRA_ID, 0)
        field = Tracking.fields.list().find { it.id == id } ?: return finish()

        ui.back.setOnClickListener { finish() }
        ui.rename.setOnClickListener {
            askFieldName(field, null) {
                field = Tracking.fields.list().find { it.id == id } ?: field
                ui.name.text = field.name
            }.show()
        }
        ui.delete.setOnClickListener { confirmDelete() }
        ui.satellite.setOnClickListener {
            Tracking.prefs.satelliteView = !Tracking.prefs.satelliteView
            ui.map.getMapAsync { it.style?.showSatellite(Tracking.prefs.satelliteView) }
            showNight(ui.map)
        }

        ui.map.onCreate(savedInstanceState)
        ui.map.getMapAsync(::loadStyle)
        ui.name.text = field.name
        ui.stats.text = stats(null)
        lifecycleScope.launch { showJob() }
    }

    private fun loadStyle(map: MapLibreMap) {
        map.uiSettings.isRotateGesturesEnabled = false
        map.uiSettings.isTiltGesturesEnabled = false
        val ready = Style.OnStyleLoaded { style.complete(it) }
        ui.map.addOnDidFailLoadingMapListener {
            if (map.style == null) map.setStyle(Style.Builder().fromJson(EMPTY_STYLE), ready)
        }
        map.setStyle(Style.Builder().fromUri(MAP_STYLE), ready)
    }

    private suspend fun showJob() {
        val job = withContext(Dispatchers.Default) { Tracking.finishedJob(field.id) }
        // A lap with a small gap was not closed by older versions of the app.
        if (field.fieldM2 == null && job?.session?.fieldM2 != null) {
            field = field.copy(fieldM2 = job.session.fieldM2, boundary = job.session.boundary)
            Tracking.fields.save(field)
        }
        ui.stats.text = stats(job)
        val loaded = style.await()
        val area = AreaLayer(loaded)
        loaded.addSatellite(Tracking.prefs.satelliteView, Tracking.prefs.imageryKey)
        val layer = WorkLayer(loaded, showPath = true)
        layer.update(job?.session)
        area.update(field.boundary, if (field.walked) field.boundary?.let { it + it.first() }.orEmpty() else emptyList())
        ui.map.getMapAsync { map ->
            val label = AreaLabel(ui.areaLabel, map)
            map.addOnCameraMoveListener(label::place)
            ui.areaLabel.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> label.place() }
            label.show(field.boundary, getString(R.string.hectares, formatHa(field.fieldM2 ?: 0.0)))
        }

        val points = field.boundary.orEmpty() + job?.session?.stretches.orEmpty().flatten()
        if (points.size < 2) return
        val bounds = LatLngBounds.Builder().includes(points.map { LatLng(it.lat, it.lon) }).build()
        val margin = (48 * resources.displayMetrics.density).toInt()
        ui.map.getMapAsync { map ->
            ui.map.post { map.moveCamera(CameraUpdateFactory.newLatLngBounds(bounds, margin)) }
        }
    }

    private fun stats(job: FinishedJob?): String = buildList {
        add(formatDate(field.id))
        if (field.walked) {
            add(getString(R.string.walked))
            add(getString(R.string.walk_area, formatHa(field.fieldM2 ?: 0.0), formatMetres(field.fieldM2 ?: 0.0)))
            add(getString(R.string.walk_perimeter, formatMetres(perimeter(field.boundary.orEmpty()))))
            return@buildList
        }
        field.fieldM2?.let { add(getString(R.string.summary_field, formatHa(it))) }
        add(getString(R.string.summary_worked, formatHa(field.workedM2)))
        field.fieldM2?.let {
            val difference = field.workedM2 - it
            add(getString(R.string.summary_difference, formatHa(difference), formatPercent(difference / it * 100)))
        }
        add(getString(R.string.width_combine, getString(R.string.metres, formatWidth(field.widthM))))
        if (job != null) {
            val driven = job.session.stretches.sumOf { line ->
                line.zipWithNext { a, b -> Geo.distance(a.lat, a.lon, b.lat, b.lon) }.sum()
            }
            add(getString(R.string.driven, formatKm(driven)))
            job.startedAt?.let {
                val minutes = (field.id - it) / 60_000
                add(getString(R.string.duration, minutes / 60, minutes % 60))
            }
        }
    }.joinToString("\n")

    private fun perimeter(outline: List<LatLon>) = outline.indices.sumOf { i ->
        val a = outline[i]
        val b = outline[(i + 1) % outline.size]
        Geo.distance(a.lat, a.lon, b.lat, b.lon)
    }

    private fun confirmDelete() {
        AlertDialog.Builder(this)
            .setMessage(getString(R.string.delete_question, field.name))
            .setPositiveButton(R.string.delete) { _, _ ->
                Tracking.deleteField(field.id)
                finish()
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    override fun onStart() { super.onStart(); ui.map.onStart() }
    override fun onResume() { super.onResume(); ui.map.onResume() }
    override fun onPause() { ui.map.onPause(); super.onPause() }
    override fun onStop() { ui.map.onStop(); super.onStop() }
    override fun onDestroy() { ui.map.onDestroy(); super.onDestroy() }
    override fun onLowMemory() { super.onLowMemory(); ui.map.onLowMemory() }
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemBars()
    }

    companion object { const val EXTRA_ID = "id" }
}
