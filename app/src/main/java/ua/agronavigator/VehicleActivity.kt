package ua.agronavigator

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import ua.agronavigator.databinding.ActivityVehicleBinding

class VehicleActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(SystemBarStyle.dark(Color.TRANSPARENT), SystemBarStyle.dark(Color.TRANSPARENT))
        super.onCreate(savedInstanceState)
        val ui = ActivityVehicleBinding.inflate(layoutInflater)
        setContentView(ui.root)
        ui.root.padForSystemBars()
        OwnPictures.show(ui.combinePicture, Vehicle.COMBINE.picture)
        OwnPictures.show(ui.tractorPicture, Vehicle.TRACTOR.picture)
        ui.combine.setOnClickListener { choose(Vehicle.COMBINE) }
        ui.tractor.setOnClickListener { choose(Vehicle.TRACTOR) }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemBars()
    }

    private fun choose(vehicle: Vehicle) {
        Tracking.prefs.vehicle = vehicle
        setResult(RESULT_OK)
        finish()
    }
}
