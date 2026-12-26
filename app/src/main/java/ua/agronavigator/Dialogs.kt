package ua.agronavigator

import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.text.InputType
import android.text.method.DigitsKeyListener
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

/** Asks for the header width in metres and stores it for the chosen machine. */
fun Context.askWidth(onSaved: () -> Unit) {
    val prefs = Tracking.prefs
    val input = EditText(this).apply {
        keyListener = DigitsKeyListener.getInstance("0123456789.,")
        setText(prefs.widthM?.let(::formatWidth) ?: "")
        textSize = 32f
        setSelectAllOnFocus(true)
    }
    AlertDialog.Builder(this)
        .setTitle(if (prefs.vehicle == Vehicle.TRACTOR) R.string.width_tractor_title else R.string.width_combine_title)
        .setView(padded(input))
        .setPositiveButton(R.string.save) { _, _ ->
            val width = input.text.toString().replace(',', '.').toDoubleOrNull()
            if (width != null && width in 1.0..40.0) {
                prefs.widthM = width
                onSaved()
            } else Toast.makeText(this, R.string.width_wrong, Toast.LENGTH_LONG).show()
        }
        .setNegativeButton(R.string.cancel, null)
        .show()
    input.requestFocus()
}

/** Explains how to get detailed satellite pictures and asks for the key. */
fun Context.askMapKey(onEntered: (String?) -> Unit) {
    val input = EditText(this).apply {
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
        setText(Tracking.prefs.mapKey ?: "")
        setHint(R.string.map_key_hint)
        textSize = 20f
    }
    val help = TextView(this).apply { setText(R.string.map_key_help); textSize = 18f }
    AlertDialog.Builder(this)
        .setTitle(R.string.detailed_satellite)
        .setView(padded(help, input))
        .setPositiveButton(R.string.save) { _, _ -> onEntered(input.text.toString().trim().ifEmpty { null }) }
        .setNeutralButton(R.string.open_site) { _, _ ->
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://cloud.maptiler.com/account/keys/")))
        }
        .setNegativeButton(R.string.cancel, null)
        .show()
}

/** Shows [text] above a name box. The caller may add a button before showing the dialog. */
fun Context.askFieldName(field: FieldRecord, text: String?, onSaved: () -> Unit): AlertDialog.Builder {
    val input = EditText(this).apply {
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        setText(field.name)
        textSize = 24f
    }
    val views = buildList<View> {
        text?.let { add(TextView(this@askFieldName).apply { this.text = it; textSize = 22f }) }
        add(TextView(this@askFieldName).apply { setText(R.string.field_name); textSize = 16f; setPadding(0, 24, 0, 0) })
        add(input)
    }
    return AlertDialog.Builder(this)
        .setTitle(if (text == null) R.string.edit_field else R.string.summary_title)
        .setView(padded(*views.toTypedArray()))
        .setPositiveButton(R.string.save) { _, _ ->
            val name = input.text.toString().trim()
            if (name.isNotEmpty()) Tracking.fields.save(field.copy(name = name))
            onSaved()
        }
}

private fun Context.padded(vararg views: View) = LinearLayout(this).apply {
    orientation = LinearLayout.VERTICAL
    val pad = (24 * resources.displayMetrics.density).toInt()
    setPadding(pad, pad / 2, pad, 0)
    views.forEach(::addView)
}
