package ua.agronavigator.core

/** A point well inside the outline, for writing the area there; the centre when it lies inside. */
fun labelPoint(outline: List<LatLon>): LatLon {
    val o = outline.first()
    var cross = 0.0
    var x = 0.0
    var y = 0.0
    for (i in outline.indices) {
        val a = outline[i]
        val b = outline[(i + 1) % outline.size]
        val c = (a.lon - o.lon) * (b.lat - o.lat) - (b.lon - o.lon) * (a.lat - o.lat)
        cross += c
        x += c * (a.lon + b.lon - 2 * o.lon)
        y += c * (a.lat + b.lat - 2 * o.lat)
    }
    if (cross == 0.0) return o
    val centre = LatLon(o.lat + y / (3 * cross), o.lon + x / (3 * cross))
    val crossings = outline.indices.mapNotNull { i ->
        val a = outline[i]
        val b = outline[(i + 1) % outline.size]
        if ((a.lat <= centre.lat) == (b.lat <= centre.lat)) null
        else a.lon + (centre.lat - a.lat) / (b.lat - a.lat) * (b.lon - a.lon)
    }.sorted()
    val spans = crossings.chunked(2).filter { it.size == 2 }
    if (spans.any { centre.lon in it[0]..it[1] }) return centre
    // A bent field may not contain its centre: take the widest part at that latitude.
    val widest = spans.maxByOrNull { it[1] - it[0] } ?: return centre
    return LatLon(centre.lat, (widest[0] + widest[1]) / 2)
}
