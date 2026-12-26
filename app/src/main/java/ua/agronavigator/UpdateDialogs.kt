package ua.agronavigator

import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** Offers a new version; one press downloads and installs it. */
fun ComponentActivity.offerUpdate(release: Release): AlertDialog =
    AlertDialog.Builder(this)
        .setTitle(getString(R.string.update_title, release.version))
        .setMessage(getString(R.string.update_message, BuildConfig.VERSION_NAME, release.bytes / 1_000_000))
        .setPositiveButton(R.string.update_now) { _, _ -> update(release) }
        .setNegativeButton(R.string.update_later) { _, _ -> Updater.postponed = release.version }
        .setOnCancelListener { Updater.postponed = release.version }
        .show()
        .apply { setCanceledOnTouchOutside(false) }

private fun ComponentActivity.update(release: Release) {
    if (!packageManager.canRequestPackageInstalls()) {
        askToAllowInstalling()
        return
    }
    val progress = AlertDialog.Builder(this)
        .setMessage(getString(R.string.downloading, 0))
        .setCancelable(false)
        .show()
    lifecycleScope.launch {
        try {
            val file = Updater.download(applicationContext, release) { percent ->
                runOnUiThread { progress.setMessage(getString(R.string.downloading, percent)) }
            }
            progress.setMessage(getString(R.string.update_installing))
            Tracking.save()
            Updater.install(applicationContext, file)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Updater.postponed = release.version
            Toast.makeText(this@update, R.string.update_failed, Toast.LENGTH_LONG).show()
        } finally {
            progress.dismiss()
        }
    }
}

/** Needed once. Some Android versions restart the app after this, so the offer is made again later. */
private fun ComponentActivity.askToAllowInstalling() {
    AlertDialog.Builder(this)
        .setMessage(R.string.update_allow)
        .setPositiveButton(R.string.update_open_settings) { _, _ ->
            startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.fromParts("package", packageName, null)))
        }
        .setNegativeButton(R.string.cancel, null)
        .show()
}
