package ua.agronavigator

import org.maplibre.android.maps.Style
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.layers.RasterLayer
import org.maplibre.android.style.sources.RasterSource
import org.maplibre.android.style.sources.TileSet

const val MAP_STYLE = "${BuildConfig.TILE_HOST}/styles/liberty"

/** Used when there is neither internet nor a saved map. */
const val EMPTY_STYLE =
    """{"version":8,"sources":{},"layers":[{"id":"bg","type":"background","paint":{"background-color":"#E9E5D6"}}]}"""

private const val SATELLITE = "satellite"
const val MAPTILER_TILES = "${BuildConfig.MAPTILER_HOST}/tiles/satellite-v2"

/**
 * Satellite pictures under the roads and names of the ordinary map. With the driver's own MapTiler
 * [key] they show 1–2 m details. Without it the free 2017 mosaic with 10 m details is used, because
 * its licence (CC BY 4.0) allows any use; later years are for non-commercial use only.
 */
fun Style.addSatellite(visible: Boolean, key: String?) {
    removeLayer(SATELLITE)
    removeSource(SATELLITE)
    addSource(
        if (key != null) RasterSource(SATELLITE, detailed(key), 512)
        else RasterSource(SATELLITE, mosaic(), 256)
    )
    val layer = RasterLayer(SATELLITE, SATELLITE)
    // The pictures are dark, which is hard to see in sunlight.
    if (key == null) layer.setProperties(PropertyFactory.rasterBrightnessMin(0.12f), PropertyFactory.rasterSaturation(0.2f))
    else layer.setProperties(PropertyFactory.rasterBrightnessMin(0.08f))
    val firstRoad = layers.firstOrNull { it.id.startsWith("aeroway_runway") || it.id.startsWith("tunnel") || it.id.startsWith("road") }
        ?: layers.firstOrNull { it.id == "area" }
    if (firstRoad != null) addLayerBelow(layer, firstRoad.id) else addLayer(layer)
    showSatellite(visible)
}

private fun detailed(key: String) = TileSet("2.2.0", "$MAPTILER_TILES/{z}/{x}/{y}.jpg?key=$key").apply {
    // Closer pictures of Ukrainian fields are only enlarged ones and would waste the free requests.
    maxZoom = 17f
    attribution = "<a href=\"https://www.maptiler.com/copyright/\">© MapTiler</a> " +
        "<a href=\"https://www.openstreetmap.org/copyright\">© OpenStreetMap contributors</a>"
}

private fun mosaic() = TileSet(
    "2.2.0",
    "${BuildConfig.SATELLITE_HOST}/wmts/1.0.0/s2cloudless-2017_3857/default/GoogleMapsCompatible/{z}/{y}/{x}.jpg"
).apply {
    maxZoom = 14f
    attribution = "<a href=\"https://cloudless.eox.at\">EOxCloudless</a> by EOX IT Services GmbH " +
        "(Contains modified Copernicus Sentinel data 2017)"
}

/** A hidden layer loads nothing. */
fun Style.showSatellite(visible: Boolean) {
    getLayer(SATELLITE)?.setProperties(
        PropertyFactory.visibility(if (visible) Property.VISIBLE else Property.NONE)
    )
}
