package ua.agronavigator

import android.view.View
import android.widget.TextView
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.Style
import org.maplibre.android.style.layers.FillLayer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.LineString
import org.maplibre.geojson.Point
import org.maplibre.geojson.Polygon
import ua.agronavigator.core.LatLon
import ua.agronavigator.core.labelPoint

fun polygon(outline: List<LatLon>): Feature =
    Feature.fromGeometry(Polygon.fromLngLats(listOf((outline + outline.first()).map { Point.fromLngLat(it.lon, it.lat) })))

/** Paints the ground inside a closed outline, and the line of a walk around it. Goes under the cut ground. */
class AreaLayer(style: Style) {
    private val area = GeoJsonSource("area")
    private val walk = GeoJsonSource("walk")
    private var shownArea: List<LatLon>? = null
    private var shownPoints = 0

    init {
        style.addSource(area)
        style.addSource(walk)
        style.addLayer(
            FillLayer("area", "area")
                .withProperties(PropertyFactory.fillColor("#2FA84F"), PropertyFactory.fillOpacity(0.45f))
        )
        style.addLayer(
            LineLayer("walk", "walk").withProperties(
                PropertyFactory.lineColor("#C4161C"),
                PropertyFactory.lineWidth(5f),
                PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND),
                PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
            )
        )
    }

    fun update(outline: List<LatLon>?, path: List<LatLon>) {
        if (outline !== shownArea) {
            shownArea = outline
            area.setGeoJson(FeatureCollection.fromFeatures(listOfNotNull(outline?.let(::polygon))))
        }
        if (path.size != shownPoints) {
            shownPoints = path.size
            val line = if (path.size < 2) emptyList()
            else listOf(Feature.fromGeometry(LineString.fromLngLats(path.map { Point.fromLngLat(it.lon, it.lat) })))
            walk.setGeoJson(FeatureCollection.fromFeatures(line))
        }
    }
}

/** Writes the area in large letters in the middle of the field and keeps it there as the map moves. */
class AreaLabel(private val view: TextView, private val map: MapLibreMap) {
    private var outline: List<LatLon>? = null
    private var at: LatLng? = null

    fun show(outline: List<LatLon>?, text: String) {
        if (outline !== this.outline) {
            this.outline = outline
            at = outline?.let(::labelPoint)?.let { LatLng(it.lat, it.lon) }
        }
        view.text = text
        place()
    }

    fun place() {
        val point = at
        view.visibility = if (point == null) View.INVISIBLE else View.VISIBLE
        if (point == null) return
        val p = map.projection.toScreenLocation(point)
        view.x = p.x - view.width / 2f
        view.y = p.y - view.height / 2f
    }
}
