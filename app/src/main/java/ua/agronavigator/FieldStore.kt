package ua.agronavigator

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import ua.agronavigator.core.LatLon
import ua.agronavigator.core.WorkSession
import java.io.File

/** One finished job. [id] is the finish time in epoch milliseconds. */
data class FieldRecord(
    val id: Long,
    val name: String,
    val workedM2: Double,
    val fieldM2: Double?,
    val widthM: Double,
    val boundary: List<LatLon>?,
) {
    /** Measured on foot, so nothing was worked. */
    val walked: Boolean get() = widthM == 0.0
}

/** Finished fields, one small file each. */
class FieldStore(context: Context) {
    private val dir = File(context.filesDir, "fields").apply { mkdirs() }

    fun list(): List<FieldRecord> = dir.listFiles { f -> f.extension == "json" }.orEmpty()
        .mapNotNull { f -> runCatching { parse(f) }.getOrNull() }
        .sortedByDescending { it.id }

    fun add(id: Long, name: String, work: WorkSession) =
        FieldRecord(id, name, work.workedM2, work.fieldM2, work.widthM, work.boundary).also(::save)

    fun save(field: FieldRecord) {
        val json = JSONObject()
            .put("id", field.id)
            .put("name", field.name)
            .put("workedM2", field.workedM2)
            .put("fieldM2", field.fieldM2 ?: JSONObject.NULL)
            .put("widthM", field.widthM)
        field.boundary?.let { points ->
            json.put("boundary", JSONArray(points.map { JSONArray(listOf(it.lat, it.lon)) }))
        }
        file(field.id).writeText(json.toString())
    }

    fun delete(id: Long) { file(id).delete() }

    fun has(id: Long) = file(id).exists()

    private fun file(id: Long) = File(dir, "$id.json")

    private fun parse(f: File): FieldRecord {
        val o = JSONObject(f.readText())
        val points = o.optJSONArray("boundary")
        return FieldRecord(
            o.getLong("id"), o.getString("name"), o.getDouble("workedM2"),
            if (o.isNull("fieldM2")) null else o.getDouble("fieldM2"), o.getDouble("widthM"),
            points?.let { a -> List(a.length()) { i -> a.getJSONArray(i).let { LatLon(it.getDouble(0), it.getDouble(1)) } } },
        )
    }
}
