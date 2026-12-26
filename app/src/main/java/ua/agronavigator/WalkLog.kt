package ua.agronavigator

import android.content.Context
import ua.agronavigator.core.AreaWalk
import java.io.File

/** Keeps an unfinished walk around a field, so a restart of the app does not lose it. */
class WalkLog(context: Context) {
    private val file = File(context.filesDir, "walk.log")

    fun start() = file.writeText("")
    fun point(lat: Double, lon: Double) = file.appendText("$lat $lon\n")
    fun clear() { file.delete() }

    fun restore(): AreaWalk? {
        if (!file.exists()) return null
        val walk = AreaWalk()
        file.forEachLine { line ->
            // The last line may be cut short if the power went off while writing.
            val f = line.split(' ').mapNotNull { it.toDoubleOrNull() }
            if (f.size == 2) walk.add(f[0], f[1])
        }
        return walk
    }
}
