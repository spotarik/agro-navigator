package ua.agronavigator

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.util.Log

/** A loud warning on the alarm channel, which works even when the media volume is off. */
class AlertSound(private val context: Context) {
    private val audio = context.getSystemService(AudioManager::class.java)
    private var player: MediaPlayer? = null
    private var userVolume: Int? = null

    fun play() {
        stop()
        val attributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ALARM)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        player = MediaPlayer.create(context, R.raw.alert, attributes, AudioManager.AUDIO_SESSION_ID_GENERATE)?.apply {
            setOnCompletionListener { this@AlertSound.stop() }
            setVolume(audio.getStreamMaxVolume(AudioManager.STREAM_ALARM))
            start()
        }
    }

    /** Also gives the driver's own alarm volume back. */
    fun stop() {
        player?.release()
        player = null
        userVolume?.let(::changeVolume)
        userVolume = null
    }

    private fun setVolume(level: Int) {
        userVolume = audio.getStreamVolume(AudioManager.STREAM_ALARM)
        changeVolume(level)
    }

    private fun changeVolume(level: Int) {
        try {
            audio.setStreamVolume(AudioManager.STREAM_ALARM, level, 0)
        } catch (e: SecurityException) {
            // Not allowed in "do not disturb"; the sound then plays at the current volume.
            Log.w("AlertSound", "Cannot change the volume", e)
        }
    }
}
