package ua.agronavigator

import android.app.AlertDialog
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import ua.agronavigator.databinding.ActivitySettingsBinding

class SettingsActivity : ComponentActivity() {
    private lateinit var ui: ActivitySettingsBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(SystemBarStyle.dark(Color.TRANSPARENT), SystemBarStyle.dark(Color.TRANSPARENT))
        super.onCreate(savedInstanceState)
        ui = ActivitySettingsBinding.inflate(layoutInflater)
        setContentView(ui.root)
        ui.root.padForSystemBars()

        ui.back.setOnClickListener { finish() }
        ui.fields.setOnClickListener { startActivity(Intent(this, FieldsActivity::class.java)) }
        ui.vehicle.setOnClickListener { startActivity(Intent(this, VehicleActivity::class.java)) }
        ui.width.setOnClickListener { askWidth(::showWidth) }
        ui.resetTrip.setOnClickListener {
            AlertDialog.Builder(this)
                .setMessage(R.string.reset_trip_question)
                .setPositiveButton(R.string.reset) { _, _ -> Tracking.resetTrip() }
                .setNegativeButton(R.string.cancel, null)
                .show()
        }
        ui.battery.setOnClickListener {
            startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        }
        ui.mapKey.setOnClickListener { askMapKey(::saveMapKey) }
        ui.downloadMap.text = getString(R.string.download_map, OfflineMap.RADIUS_KM)
        ui.downloadMap.setOnClickListener { downloadMap() }
        ui.update.text = getString(R.string.update_check, BuildConfig.VERSION_NAME)
        ui.update.setOnClickListener { checkUpdate() }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemBars()
    }

    override fun onResume() {
        super.onResume()
        showWidth()
        showMapKey()
    }

    private fun saveMapKey(key: String?) {
        if (key == null) {
            Tracking.prefs.mapKey = null
            showMapKey()
            return
        }
        ui.mapKey.setText(R.string.map_key_checking)
        lifecycleScope.launch {
            val code = withContext(Dispatchers.IO) {
                val url = "$MAPTILER_TILES/tiles.json".toHttpUrl().newBuilder().addQueryParameter("key", key).build()
                runCatching { App.http.newCall(Request.Builder().url(url).build()).execute().use { it.code } }.getOrNull()
            }
            val message = when (code) {
                200 -> R.string.map_key_ok
                null -> R.string.map_key_offline
                else -> R.string.map_key_wrong
            }
            if (code == 200) {
                Tracking.prefs.mapKey = key
                Tracking.prefs.satelliteView = true
            }
            Toast.makeText(this@SettingsActivity, message, Toast.LENGTH_LONG).show()
            showMapKey()
        }
    }

    private fun checkUpdate() {
        ui.update.isEnabled = false
        ui.update.setText(R.string.update_checking)
        lifecycleScope.launch {
            val result = Updater.check()
            ui.update.isEnabled = true
            ui.update.text = getString(R.string.update_check, BuildConfig.VERSION_NAME)
            val release = result.getOrNull()
            when {
                result.isFailure -> toast(R.string.update_offline)
                release == null -> toast(R.string.update_none)
                Tracking.busy -> toast(R.string.update_busy)
                else -> offerUpdate(release)
            }
        }
    }

    private fun toast(text: Int) = Toast.makeText(this, text, Toast.LENGTH_LONG).show()

    private fun showMapKey() = ui.mapKey.setText(
        if (Tracking.prefs.imageryKey == null) R.string.detailed_satellite else R.string.detailed_satellite_on
    )

    private fun showWidth() {
        val width = Tracking.prefs.widthM?.let { getString(R.string.metres, formatWidth(it)) } ?: getString(R.string.not_set)
        val label = if (Tracking.prefs.vehicle == Vehicle.TRACTOR) R.string.width_tractor else R.string.width_combine
        ui.width.text = getString(label, width)
    }

    private fun downloadMap() {
        val s = Tracking.state.value
        val lat = s.lat ?: Tracking.prefs.lastLat
        val lon = s.lon ?: Tracking.prefs.lastLon
        if (lat == null || lon == null) {
            ui.downloadMap.setText(R.string.download_needs_gps)
            return
        }
        ui.downloadMap.isEnabled = false
        ui.downloadMap.text = getString(R.string.downloading, 0)
        OfflineMap(applicationContext).download(lat, lon) { percent, done, failed ->
            runOnUiThread {
                ui.downloadMap.text = when {
                    failed -> getString(R.string.download_failed)
                    done -> getString(R.string.download_done)
                    else -> getString(R.string.downloading, percent)
                }
                ui.downloadMap.isEnabled = failed
            }
        }
    }
}
