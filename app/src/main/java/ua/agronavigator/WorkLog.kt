package ua.agronavigator

import android.content.Context
import ua.agronavigator.core.WorkSession
import java.io.File

/** A finished field with everything that was driven. [startedAt] is in epoch milliseconds. */
class FinishedJob(val session: WorkSession, val startedAt: Long?)

/**
 * Stores the work in progress as a list of events, so hectares survive a flat battery or a restart.
 * Finished work stays in the same folder under its finish time.
 */
class WorkLog(context: Context) {
    private val dir = File(context.filesDir, "work").apply { mkdirs() }
    private val current = File(dir, "current.log")

    fun start(widthM: Double) = current.writeText("W $widthM ${System.currentTimeMillis()}\n")
    fun point(lat: Double, lon: Double, timeMs: Long) = current.appendText("P $lat $lon $timeMs\n")
    fun pause() = current.appendText("S\n")
    fun resume() = current.appendText("R\n")

    /** Work after this many events was a trip, not harvesting. */
    fun undo(eventCount: Int) = current.appendText("U $eventCount\n")

    /** Returns the finish time, which names the finished job. */
    fun finish(session: WorkSession): Long {
        val now = System.currentTimeMillis()
        current.appendText("F ${session.workedM2} ${session.fieldM2 ?: "-"} $now\n")
        current.renameTo(File(dir, "$now.log"))
        return now
    }

    fun restore(): WorkSession? {
        if (!current.exists()) return null
        val session = read(current)
        // Whatever was driven while the app was closed is unknown, so do not join the line across it.
        if (session != null && !session.paused) {
            current.appendText("\n")
            session.pause(); pause()
            session.resume(); resume()
        }
        return session
    }

    /** Jobs finished by finish time, including those from versions that had no list of fields. */
    fun finished(): Map<Long, File> = dir.listFiles().orEmpty()
        .mapNotNull { f -> f.nameWithoutExtension.toLongOrNull()?.let { it to f } }.toMap()

    fun delete(id: Long) { File(dir, "$id.log").delete() }

    fun job(id: Long): FinishedJob? {
        val file = File(dir, "$id.log").takeIf { it.exists() } ?: return null
        val session = read(file) ?: return null
        val startedAt = file.useLines { it.firstOrNull() }?.split(' ')?.getOrNull(2)?.toLongOrNull()
        return FinishedJob(session, startedAt)
    }

    fun read(file: File): WorkSession? {
        var session: WorkSession? = null
        file.forEachLine { line ->
            // The last line may be cut short if the power went off while writing.
            runCatching {
                val f = line.split(' ')
                when (f[0]) {
                    "W" -> session = WorkSession(f[1].toDouble())
                    "P" -> session?.add(f[1].toDouble(), f[2].toDouble(), f[3].toLong())
                    "S" -> session?.pause()
                    "R" -> session?.resume()
                    "F" -> session?.closeLap()
                    "U" -> session = session?.copyUntil(f[1].toInt())
                }
            }
        }
        return session
    }
}
