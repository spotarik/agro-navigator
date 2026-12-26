package ua.agronavigator

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.view.ContextThemeWrapper
import android.widget.Button
import android.widget.LinearLayout
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.core.view.isVisible
import ua.agronavigator.databinding.ActivityFieldsBinding

class FieldsActivity : ComponentActivity() {
    private lateinit var ui: ActivityFieldsBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(SystemBarStyle.dark(Color.TRANSPARENT), SystemBarStyle.dark(Color.TRANSPARENT))
        super.onCreate(savedInstanceState)
        ui = ActivityFieldsBinding.inflate(layoutInflater)
        setContentView(ui.root)
        ui.root.padForSystemBars()
        ui.back.setOnClickListener { finish() }
    }

    override fun onStart() {
        super.onStart()
        show()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemBars()
    }

    private fun show() {
        val fields = Tracking.fields.list()
        ui.empty.isVisible = fields.isEmpty()
        ui.list.removeAllViews()
        for (field in fields) {
            val button = Button(ContextThemeWrapper(this, R.style.BigButton), null, 0, R.style.BigButton)
            button.text = getString(R.string.field_row, field.name, formatDate(field.id), areas(field))
            button.setOnClickListener {
                startActivity(Intent(this, FieldMapActivity::class.java).putExtra(FieldMapActivity.EXTRA_ID, field.id))
            }
            ui.list.addView(
                button,
                LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                    .apply { topMargin = (12 * resources.displayMetrics.density).toInt() }
            )
        }
    }

    private fun areas(field: FieldRecord): String {
        if (field.walked) return getString(R.string.row_walked, formatHa(field.fieldM2 ?: 0.0))
        val worked = getString(R.string.row_worked, formatHa(field.workedM2))
        return field.fieldM2?.let { getString(R.string.row_field, formatHa(it)) + " · " + worked } ?: worked
    }
}
