package ua.agronavigator

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val UA = Locale.forLanguageTag("uk-UA")

fun formatKm(metres: Double): String = String.format(UA, "%,.1f", metres / 1000)

/** Small distances, for walking. */
fun formatKmExact(metres: Double): String = String.format(UA, "%,.2f", metres / 1000)

fun formatMetres(metres: Double): String = String.format(UA, "%,.0f", metres)

fun formatHa(m2: Double): String = String.format(UA, "%,.2f", m2 / 10_000)

fun formatWidth(metres: Double): String = String.format(UA, "%.2f", metres).trimEnd('0').trimEnd(',')

fun formatDate(epochMs: Long): String = SimpleDateFormat("dd.MM.yyyy HH:mm", UA).format(Date(epochMs))

fun formatPercent(value: Double): String = String.format(UA, "%.1f", value)

fun formatSpeed(mps: Double): String {
    val kmh = mps * 3.6
    return String.format(UA, if (kmh < 20) "%.1f" else "%.0f", kmh)
}
