package ua.agronavigator

import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.layers.FillLayer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.LineString
import org.maplibre.geojson.Point
import ua.agronavigator.core.LatLon
import ua.agronavigator.core.WorkSession
import kotlin.math.cos
import kotlin.math.pow

/** Draws the cut ground and the field edge. */
class WorkLayer(style: Style, showPath: Boolean = false) {
    // Finished pieces are sent to the map rarely; only the short live end changes all the time.
    private val doneSource = GeoJsonSource("cut-done")
    private val liveSource = GeoJsonSource("cut-live")
    private val edgeSource = GeoJsonSource("edge")
    private val fieldsSource = GeoJsonSource("fields")
    private val done = ArrayList<Feature>()
    private var shown: WorkSession? = null
    private var stretch = 0
    private var from = 0
    private var edgeShown = false

    private val lines = listOf(LineLayer("cut-done", "cut-done"), LineLayer("cut-live", "cut-live"))

    init {
        style.addSource(fieldsSource)
        style.addLayer(
            FillLayer("fields-fill", "fields")
                .withProperties(PropertyFactory.fillColor("#2FA84F"), PropertyFactory.fillOpacity(0.3f))
        )
        style.addLayer(
            LineLayer("fields", "fields").withProperties(
                PropertyFactory.lineColor("#2C6E3F"),
                PropertyFactory.lineWidth(2f),
            )
        )
        listOf(doneSource, liveSource, edgeSource).forEach(style::addSource)
        lines.forEach {
            it.setProperties(
                PropertyFactory.lineColor("#E8C65A"),
                PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND),
            )
            style.addLayer(it)
        }
        if (showPath) for (source in listOf("cut-done", "cut-live")) {
            style.addLayer(
                LineLayer("path-$source", source).withProperties(
                    PropertyFactory.lineColor("#3A2E12"),
                    PropertyFactory.lineWidth(1.5f),
                )
            )
        }
        style.addLayer(
            LineLayer("edge", "edge").withProperties(
                PropertyFactory.lineColor("#C4161C"),
                PropertyFactory.lineWidth(3f),
            )
        )
        style.addLayer(
            SymbolLayer("fields-area", "fields").withProperties(
                PropertyFactory.textField(Expression.get("area")),
                PropertyFactory.textFont(arrayOf("Noto Sans Bold")),
                PropertyFactory.textSize(24f),
                PropertyFactory.textColor("#FFFFFF"),
                PropertyFactory.textHaloColor("#17251C"),
                PropertyFactory.textHaloWidth(2f),
            )
        )
    }

    /** Draws the fields finished earlier with their area. */
    fun showFields(fields: List<FieldRecord>) {
        val edges = fields.mapNotNull { f ->
            f.boundary?.let { outline ->
                polygon(outline).apply { addStringProperty("area", f.fieldM2?.let(::formatHa).orEmpty() + " га") }
            }
        }
        fieldsSource.setGeoJson(FeatureCollection.fromFeatures(edges))
    }

    fun update(session: WorkSession?) {
        if (session !== shown) {
            shown = session
            stretch = 0
            from = 0
            edgeShown = false
            done.clear()
            listOf(doneSource, liveSource, edgeSource).forEach { it.setGeoJson(empty()) }
        }
        val s = session ?: return
        val start = s.stretches.firstOrNull()?.first() ?: return
        if (done.isEmpty() && from == 0) setWidth(s.widthM, start.lat)

        val doneBefore = done.size
        while (true) {
            val points = s.stretches[stretch]
            val isLast = stretch == s.stretches.lastIndex
            if (points.size - from > PIECE || (!isLast && points.size - from > 1)) {
                val to = minOf(from + PIECE, points.lastIndex)
                done += line(points.subList(from, to + 1))
                from = to
            } else if (!isLast) {
                stretch++
                from = 0
            } else break
        }
        if (done.size != doneBefore) doneSource.setGeoJson(FeatureCollection.fromFeatures(done.toList()))
        val tail = s.stretches[stretch].let { it.subList(from, it.size) }
        if (tail.size > 1) liveSource.setGeoJson(line(tail)) else liveSource.setGeoJson(empty())

        if (!edgeShown) s.boundary?.let {
            edgeShown = true
            edgeSource.setGeoJson(line(it + it.first()))
        }
    }

    /** The line is as wide on the ground as the header at every zoom. */
    private fun setWidth(widthM: Double, lat: Double) {
        val atZoom0 = widthM / (METRES_PER_DP_ZOOM_0 * cos(Math.toRadians(lat)))
        val width = Expression.interpolate(
            Expression.exponential(2f), Expression.zoom(),
            Expression.stop(0f, atZoom0.toFloat()),
            Expression.stop(24f, (atZoom0 * 2.0.pow(24)).toFloat()),
        )
        lines.forEach { it.setProperties(PropertyFactory.lineWidth(width)) }
    }

    private fun line(points: List<LatLon>) =
        Feature.fromGeometry(LineString.fromLngLats(points.map { Point.fromLngLat(it.lon, it.lat) }))

    private fun empty() = FeatureCollection.fromFeatures(emptyList<Feature>())

    private companion object {
        const val PIECE = 100
        const val METRES_PER_DP_ZOOM_0 = 78_271.517
    }
}
