package ua.agronavigator.core

import kotlin.math.ceil
import kotlin.math.floor

data class Point2(val x: Double, val y: Double)

/** Remembers which 0.5 m squares of the field are already cut, so ground is never counted twice. */
class CoverageGrid {
    private val chunks = HashMap<Long, LongArray>()
    private var cells = 0L

    val areaM2: Double get() = cells * CELL_M * CELL_M

    /** Marks a polygon as cut and returns the newly cut area in square metres. */
    fun fill(polygon: List<Point2>): Double {
        val before = cells
        val firstRow = ceil(polygon.minOf { it.y } / CELL_M - 0.5).toInt()
        val lastRow = floor(polygon.maxOf { it.y } / CELL_M - 0.5).toInt()
        for (row in firstRow..lastRow) {
            val y = (row + 0.5) * CELL_M
            val crossings = ArrayList<Double>(4)
            for (i in polygon.indices) {
                val a = polygon[i]
                val b = polygon[(i + 1) % polygon.size]
                if ((a.y <= y) != (b.y <= y)) crossings += a.x + (y - a.y) / (b.y - a.y) * (b.x - a.x)
            }
            crossings.sort()
            for (i in 0 until crossings.size - 1 step 2) {
                val from = ceil(crossings[i] / CELL_M - 0.5).toInt()
                val to = ceil(crossings[i + 1] / CELL_M - 0.5).toInt()
                for (col in from until to) mark(col, row)
            }
        }
        return (cells - before) * CELL_M * CELL_M
    }

    fun contains(x: Double, y: Double): Boolean {
        val col = floor(x / CELL_M).toInt()
        val row = floor(y / CELL_M).toInt()
        val chunk = chunks[key(col, row)] ?: return false
        return chunk[row and 63] and (1L shl (col and 63)) != 0L
    }

    /** The share of this grid that [other] covers too, from 0 to 1. */
    fun coveredBy(other: CoverageGrid): Double {
        if (cells == 0L) return 0.0
        var common = 0L
        for ((key, mine) in chunks) {
            val theirs = other.chunks[key] ?: continue
            for (i in mine.indices) common += (mine[i] and theirs[i]).countOneBits()
        }
        return common.toDouble() / cells
    }

    private fun key(col: Int, row: Int) = ((col shr 6).toLong() shl 32) or ((row shr 6).toLong() and 0xffffffffL)

    private fun mark(col: Int, row: Int) {
        val chunk = chunks.getOrPut(key(col, row)) { LongArray(64) }
        val bit = 1L shl (col and 63)
        if (chunk[row and 63] and bit == 0L) {
            chunk[row and 63] = chunk[row and 63] or bit
            cells++
        }
    }

    private companion object { const val CELL_M = 0.5 }
}
