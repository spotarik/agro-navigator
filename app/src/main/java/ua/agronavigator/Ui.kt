package ua.agronavigator

import android.app.Activity
import android.content.Context
import android.view.View
import android.view.ViewGroup
import androidx.core.view.ViewCompat
import androidx.core.view.children
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.core.view.updatePadding
import ua.agronavigator.core.Alert
import ua.agronavigator.core.Prompt

/** Keeps content clear of the system bars and the camera cutout. */
fun View.padForSystemBars() {
    ViewCompat.setOnApplyWindowInsetsListener(this) { v, insets ->
        val bars = insets.getInsets(
            WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
        )
        v.updatePadding(bars.left, bars.top, bars.right, bars.bottom)
        insets
    }
}

/** Darkens the whole page at night, and the map, which is the brightest part, once more. */
fun Activity.showNight(map: View? = null) {
    val page = findViewById<ViewGroup>(android.R.id.content)
    shade(page, page.childCount, NIGHT_PAGE)
    val frame = map?.parent as? ViewGroup ?: return
    // Satellite pictures are much darker than the drawn map.
    shade(frame, frame.indexOfChild(map) + 1, if (Tracking.prefs.satelliteView) NIGHT_SATELLITE else NIGHT_MAP)
}

/** Lays a dark layer that lets touches through at a place among the children of [parent]. */
private fun shade(parent: ViewGroup, index: Int, color: Int) {
    val old = parent.children.find { it.tag == SHADE }
    if (!Tracking.prefs.night) {
        old?.let(parent::removeView)
        return
    }
    if (old != null) old.setBackgroundColor(color)
    else parent.addView(
        View(parent.context).apply { tag = SHADE; setBackgroundColor(color) }, index,
        ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
    )
}

private const val SHADE = "night"
private const val NIGHT_PAGE = 0x59000000
private const val NIGHT_MAP = 0xA0000000.toInt()
private const val NIGHT_SATELLITE = 0x66000000

/** The whole screen for the app; a swipe from the edge shows the system bars for a moment. */
fun Activity.hideSystemBars() {
    WindowCompat.getInsetsController(window, window.decorView).apply {
        systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        hide(WindowInsetsCompat.Type.systemBars())
    }
}

fun Context.alertText(alert: Alert): String = when (alert) {
    Alert.PAUSED_MOVING -> getString(R.string.alert_paused)
    Alert.NO_SIGNAL -> getString(R.string.alert_signal)
    Alert.LOW_BATTERY -> getString(R.string.alert_battery, Tracking.battery.value?.percent ?: 0)
}

val Prompt.question: Int
    get() = when (this) {
        Prompt.UNLOAD -> R.string.unload_question
        Prompt.RESUME -> R.string.resume_question
        Prompt.FINISH -> R.string.field_done_question
    }
