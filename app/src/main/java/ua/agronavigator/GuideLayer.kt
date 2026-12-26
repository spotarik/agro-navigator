package ua.agronavigator

import org.maplibre.android.maps.Style
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.LineString
import org.maplibre.geojson.Point
import ua.agronavigator.core.GuideLine
import ua.agronavigator.core.LatLon

/** Draws points A and B and the parallel passes near the machine. */
class GuideLayer(style: Style) {
    private val passes = GeoJsonSource("guide-passes")
    private val current = GeoJsonSource("guide-current")
    private val points = GeoJsonSource("guide-points")
    private var shown: List<Any?>? = null

    init {
        listOf(passes, current, points).forEach(style::addSource)
        style.addLayer(
            LineLayer("guide-passes", "guide-passes")
                .withProperties(PropertyFactory.lineColor("#1F6FD1"), PropertyFactory.lineWidth(1.5f))
        )
        style.addLayer(
            LineLayer("guide-current", "guide-current")
                .withProperties(PropertyFactory.lineColor("#0A47A0"), PropertyFactory.lineWidth(5f))
        )
        style.addLayer(
            CircleLayer("guide-points", "guide-points").withProperties(
                PropertyFactory.circleColor("#0A47A0"),
                PropertyFactory.circleRadius(8f),
                PropertyFactory.circleStrokeColor("#FFFFFF"),
                PropertyFactory.circleStrokeWidth(3f),
            )
        )
    }

    fun update(a: LatLon?, line: GuideLine?, at: GuideLine.Position?) {
        val block = at?.let { (it.alongM / BLOCK_M).toInt() }
        val state = listOf(a, line, at?.pass, block)
        if (state == shown) return
        shown = state
        points.setGeoJson(FeatureCollection.fromFeatures(listOfNotNull(a, line?.b).map { Feature.fromGeometry(it.point()) }))
        val pass = at?.pass ?: 0
        val middle = (block ?: 0) * BLOCK_M
        fun draw(n: Int) = Feature.fromGeometry(
            LineString.fromLngLats(listOf(line!!.point(n, middle - REACH_M).point(), line.point(n, middle + REACH_M).point()))
        )
        val near = if (line == null) emptyList() else (pass - SIDE..pass + SIDE).filter { it != pass }.map(::draw)
        passes.setGeoJson(FeatureCollection.fromFeatures(near))
        current.setGeoJson(FeatureCollection.fromFeatures(listOfNotNull(line?.let { draw(pass) })))
    }

    private fun LatLon.point() = Point.fromLngLat(lon, lat)

    private companion object {
        const val SIDE = 15
        const val BLOCK_M = 500.0
        const val REACH_M = 1500.0
    }
}
