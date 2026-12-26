package ua.agronavigator

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.View
import ua.agronavigator.core.GuideLine
import kotlin.math.abs
import kotlin.math.min

/** Arrows on the side the machine has drifted to from the A–B line, with the distance between them. */
class DriftView(context: Context, attrs: AttributeSet?) : View(context, attrs) {
    private var level = 0
    private var toRight = false
    private var distance = ""
    private var side = ""

    private val dim = 0xFF4F7A5F.toInt()
    private val arrow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.DEFAULT_BOLD
    }
    private val path = Path()

    fun show(driftRightM: Double) {
        val newLevel = GuideLine.driftLevel(driftRightM)
        val newDistance = context.getString(R.string.metres, formatPercent(abs(driftRightM)))
        val newToRight = driftRightM > 0
        if (newLevel == level && newDistance == distance && newToRight == toRight && side.isNotEmpty()) return
        level = newLevel
        distance = newDistance
        toRight = newToRight
        side = context.getString(if (level == 0) R.string.drift_none else if (toRight) R.string.drift_right else R.string.drift_left)
        contentDescription = "$distance $side"
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val lit = context.getColor(
            when (level) {
                0 -> R.color.satellite_ok
                MAX_LEVEL -> R.color.battery_low
                else -> R.color.accent
            }
        )
        val step = min(w * 0.085f, h * 0.42f)
        val middle = min(w * 0.185f, h * 0.85f)
        arrow.strokeWidth = step * 0.36f
        for (n in 1..MAX_LEVEL) {
            // The arrow nearest to the figures lights first.
            val fromCentre = middle + step * n
            arrow.color = if (level >= n && !toRight) lit else dim
            drawArrow(canvas, w / 2 - fromCentre, h / 2, -step * 0.55f, h * 0.27f)
            arrow.color = if (level >= n && toRight) lit else dim
            drawArrow(canvas, w / 2 + fromCentre, h / 2, step * 0.55f, h * 0.27f)
        }
        text.color = lit
        drawFitted(canvas, distance, middle * 2, h * 0.5f, h * 0.55f)
        text.color = context.getColor(R.color.panel_text)
        drawFitted(canvas, side, middle * 2, h * 0.22f, h * 0.85f)
    }

    private fun drawArrow(canvas: Canvas, x: Float, y: Float, tip: Float, half: Float) {
        path.rewind()
        path.moveTo(x - tip / 2, y - half)
        path.lineTo(x + tip / 2, y)
        path.lineTo(x - tip / 2, y + half)
        canvas.drawPath(path, arrow)
    }

    private fun drawFitted(canvas: Canvas, value: String, maxWidth: Float, size: Float, baseline: Float) {
        text.textSize = size
        text.textSize = min(size, size * maxWidth / text.measureText(value))
        canvas.drawText(value, width / 2f, baseline, text)
    }

    private companion object {
        const val MAX_LEVEL = 3
    }
}
