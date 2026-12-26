package ua.agronavigator

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.location.GnssStatus
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.media.RingtoneManager
import android.os.BatteryManager
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import ua.agronavigator.core.Alert
import ua.agronavigator.core.Prompt

/** Keeps the odometer running while the screen is off or another app is open. */
class TrackingService : Service(), LocationListener {
    private val locationManager by lazy { getSystemService(LocationManager::class.java) }
    private val notifications by lazy { getSystemService(NotificationManager::class.java) }
    private var wakeLock: PowerManager.WakeLock? = null
    private var notifiedAtMs = 0L
    private var announced: Prompt? = null

    private val satellites = object : GnssStatus.Callback() {
        override fun onSatelliteStatusChanged(status: GnssStatus) {
            Tracking.satellites.value = (0 until status.satelliteCount).count(status::usedInFix)
        }
    }

    private val handler = Handler(Looper.getMainLooper())
    private val alertSound by lazy { AlertSound(this) }
    private var shownAlert: Alert? = null

    private val watch = object : Runnable {
        override fun run() {
            if (Tracking.checkAlerts(SystemClock.elapsedRealtime())) alertSound.play()
            showAlert()
            handler.postDelayed(this, 1000)
        }
    }

    private val batteryReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
            val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
            if (level < 0 || scale <= 0) return
            Tracking.battery.value =
                Battery(level * 100 / scale, intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    @SuppressLint("MissingPermission") // A refused permission is caught below.
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        when (intent?.action) {
            ACTION_UNLOAD -> Tracking.unload()
            ACTION_RESUME -> if (Tracking.session?.paused == true) Tracking.togglePause()
            ACTION_DISMISS -> Tracking.dismissPrompt()
            ACTION_SILENCE -> silence()
        }
        if (intent?.action != null) announcePrompt()
        if (wakeLock != null) return START_STICKY
        try {
            notifications.createNotificationChannel(
                NotificationChannel(CHANNEL, getString(R.string.channel_tracking), NotificationManager.IMPORTANCE_LOW)
            )
            notifications.createNotificationChannel(
                NotificationChannel(CHANNEL_PROMPT, getString(R.string.channel_prompt), NotificationManager.IMPORTANCE_HIGH)
            )
            ServiceCompat.startForeground(
                this, NOTIFICATION_ID, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
            )
            locationManager.requestLocationUpdates(
                LocationManager.GPS_PROVIDER, 1000L, 0f, this, Looper.getMainLooper()
            )
            locationManager.registerGnssStatusCallback(satellites, handler)
        } catch (e: RuntimeException) {
            // Android may restart the service in the background, where location is not allowed,
            // and a device without a GPS module has no such provider.
            Log.w("TrackingService", "Cannot start tracking", e)
            stopSelf()
            return START_NOT_STICKY
        }
        wakeLock = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "AgroNavigator:tracking")
            .apply { acquire() }
        ContextCompat.registerReceiver(
            this, batteryReceiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED), ContextCompat.RECEIVER_NOT_EXPORTED
        )
        handler.post(watch)
        return START_STICKY
    }

    private fun silence() {
        Tracking.alerts.silence()
        alertSound.stop()
        showAlert()
    }

    /** With another app open the warning also comes as a notification. */
    private fun showAlert() {
        val alert = Tracking.alerts.active.takeIf { !Tracking.alerts.silenced && !Tracking.screenVisible }
        if (alert == shownAlert) return
        shownAlert = alert
        if (alert == null) {
            notifications.cancel(ALERT_ID)
            return
        }
        notifications.notify(
            ALERT_ID,
            NotificationCompat.Builder(this, CHANNEL_PROMPT)
                .setSmallIcon(R.drawable.ic_bell)
                .setContentTitle(alertText(alert))
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setContentIntent(openApp())
                .addAction(0, getString(R.string.silence), command(ACTION_SILENCE, 5))
                .build()
        )
    }

    override fun onLocationChanged(location: Location) {
        val wasClosed = isClosed()
        Tracking.onLocation(location)
        if (!wasClosed && isClosed()) chime()
        announcePrompt()
        val now = SystemClock.elapsedRealtime()
        if (now - notifiedAtMs >= NOTIFY_EVERY_MS) {
            notifiedAtMs = now
            notifications.notify(NOTIFICATION_ID, notification())
        }
    }

    /** True once the edge of the field is complete, driven or walked. */
    private fun isClosed(): Boolean {
        val s = Tracking.state.value
        return s.work?.fieldM2 != null || s.walk?.closed == true
    }

    private fun chime() {
        RingtoneManager.getRingtone(this, RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION))?.play()
    }

    /** The question is on the screen when the app is open; otherwise it comes as a notification. */
    private fun announcePrompt() {
        val prompt = Tracking.state.value.work?.prompt
        if (prompt == announced) return
        announced = prompt
        notifications.cancel(PROMPT_ID)
        if (prompt == null) return
        if (Tracking.screenVisible) {
            chime()
            return
        }
        val builder = NotificationCompat.Builder(this, CHANNEL_PROMPT)
            .setSmallIcon(R.drawable.ic_speed)
            .setContentTitle(getString(prompt.question))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(openApp())
            .setAutoCancel(true)
        when (prompt) {
            Prompt.UNLOAD -> builder
                .addAction(0, getString(R.string.unload_yes), command(ACTION_UNLOAD, 2))
                .addAction(0, getString(R.string.unload_no), command(ACTION_DISMISS, 3))
            Prompt.RESUME -> builder
                .addAction(0, getString(R.string.resume), command(ACTION_RESUME, 4))
                .addAction(0, getString(R.string.not_yet), command(ACTION_DISMISS, 3))
            Prompt.FINISH -> builder
                .addAction(0, getString(R.string.unload_action), command(ACTION_UNLOAD, 2))
                .addAction(0, getString(R.string.not_yet), command(ACTION_DISMISS, 3))
        }
        notifications.notify(PROMPT_ID, builder.build())
    }

    private fun openApp() = PendingIntent.getActivity(
        this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
    )

    private fun command(action: String, code: Int) = PendingIntent.getService(
        this, code, Intent(this, TrackingService::class.java).setAction(action), PendingIntent.FLAG_IMMUTABLE
    )

    // Android before 11 calls these without default implementations.
    override fun onProviderEnabled(provider: String) = Unit
    override fun onProviderDisabled(provider: String) = Unit
    @Deprecated("Required on Android 10 and older")
    override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit

    override fun onDestroy() {
        locationManager.removeUpdates(this)
        locationManager.unregisterGnssStatusCallback(satellites)
        Tracking.satellites.value = null
        handler.removeCallbacks(watch)
        alertSound.stop()
        if (wakeLock != null) unregisterReceiver(batteryReceiver)
        Tracking.battery.value = null
        wakeLock?.release()
        notifications.cancel(PROMPT_ID)
        notifications.cancel(ALERT_ID)
        Tracking.save()
        super.onDestroy()
    }

    private fun notification(): Notification {
        val s = Tracking.state.value
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_speed)
            .setContentTitle(getString(R.string.tracking_title))
            .setContentText(
                if (s.work != null) getString(R.string.working_text, formatSpeed(s.speedMps), formatHa(s.work.workedM2))
                else getString(R.string.tracking_text, formatSpeed(s.speedMps), formatKm(s.odometerM))
            )
            .setContentIntent(openApp())
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .addAction(0, getString(R.string.stop_tracking), command(ACTION_STOP, 1))
            .build()
    }

    companion object {
        private const val CHANNEL = "tracking"
        private const val CHANNEL_PROMPT = "prompt"
        private const val NOTIFICATION_ID = 1
        private const val PROMPT_ID = 2
        private const val ALERT_ID = 3
        private const val NOTIFY_EVERY_MS = 5_000L
        private const val ACTION_STOP = "stop"
        private const val ACTION_UNLOAD = "unload"
        private const val ACTION_RESUME = "resume"
        private const val ACTION_DISMISS = "dismiss"
        private const val ACTION_SILENCE = "silence"

        fun canStart(context: Context) = ContextCompat.checkSelfPermission(
            context, Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED

        fun silence(context: Context) {
            context.startService(Intent(context, TrackingService::class.java).setAction(ACTION_SILENCE))
        }

        fun start(context: Context) =
            ContextCompat.startForegroundService(context, Intent(context, TrackingService::class.java))
    }
}
