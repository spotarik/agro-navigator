package ua.agronavigator

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import ua.agronavigator.core.LatLon

enum class Vehicle(val title: Int, val picture: Int, val marker: Int) {
    COMBINE(R.string.combine, R.drawable.combine_side, R.drawable.combine_top),
    TRACTOR(R.string.tractor, R.drawable.tractor_side, R.drawable.tractor_top),
}

class Prefs(context: Context) {
    private val sp: SharedPreferences = context.getSharedPreferences("agro", Context.MODE_PRIVATE)

    var vehicle: Vehicle?
        get() = sp.getString("vehicle", null)?.let { name -> Vehicle.entries.find { it.name == name } }
        set(value) = sp.edit { putString("vehicle", value?.name) }

    var satelliteView: Boolean
        get() = sp.getBoolean("satelliteView", imageryKey != null)
        set(value) = sp.edit { putBoolean("satelliteView", value) }

    /** Loud warnings; the driver can switch them all off. */
    var soundsOn: Boolean
        get() = sp.getBoolean("soundsOn", true)
        set(value) = sp.edit { putBoolean("soundsOn", value) }

    /** The driver's own MapTiler key for detailed satellite pictures. */
    var mapKey: String?
        get() = sp.getString("mapKey", null)
        set(value) = sp.edit { putString("mapKey", value) }

    /** The driver's key, or the one the app was built with. */
    val imageryKey: String? get() = mapKey ?: BuildConfig.MAP_KEY.ifEmpty { null }

    var guideA: LatLon?
        get() = point("guideA")
        set(value) = savePoint("guideA", value)

    var guideB: LatLon?
        get() = point("guideB")
        set(value) = savePoint("guideB", value)

    private fun point(key: String): LatLon? {
        val lat = double("${key}Lat") ?: return null
        val lon = double("${key}Lon") ?: return null
        return LatLon(lat, lon)
    }

    private fun savePoint(key: String, p: LatLon?) = sp.edit {
        if (p == null) remove("${key}Lat").remove("${key}Lon")
        else putLong("${key}Lat", p.lat.toRawBits()).putLong("${key}Lon", p.lon.toRawBits())
    }

    /** A dark layer over everything, for work after sunset. */
    var night: Boolean
        get() = sp.getBoolean("night", false)
        set(value) = sp.edit { putBoolean("night", value) }

    var panelHidden: Boolean
        get() = sp.getBoolean("panelHidden", false)
        set(value) = sp.edit { putBoolean("panelHidden", value) }

    var jobsImported: Boolean
        get() = sp.getBoolean("jobsImported", false)
        set(value) = sp.edit { putBoolean("jobsImported", value) }

    /** Header width, kept separately for the combine and the tractor. */
    var widthM: Double?
        get() = double("width_${vehicle?.name}")
        set(value) = sp.edit { value?.let { putLong("width_${vehicle?.name}", it.toRawBits()) } }

    val odometerM get() = double("odometer") ?: 0.0
    val tripM get() = double("trip") ?: 0.0
    val lastLat get() = double("lat")
    val lastLon get() = double("lon")

    fun saveDistance(odometerM: Double, tripM: Double) = sp.edit {
        putLong("odometer", odometerM.toRawBits())
        putLong("trip", tripM.toRawBits())
    }

    fun savePosition(lat: Double, lon: Double) = sp.edit {
        putLong("lat", lat.toRawBits())
        putLong("lon", lon.toRawBits())
    }

    private fun double(key: String): Double? =
        if (sp.contains(key)) Double.fromBits(sp.getLong(key, 0)) else null
}
