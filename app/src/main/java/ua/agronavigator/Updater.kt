package ua.agronavigator

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.ConnectivityManager
import android.os.Build
import android.os.SystemClock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONObject
import ua.agronavigator.core.Versions
import java.io.File
import java.io.IOException
import java.security.MessageDigest

/** A published version newer than this one. */
class Release(val version: String, val url: String, val bytes: Long, val sha256: String?)

/** Looks for new versions among the GitHub releases, downloads and installs them. */
object Updater {
    /** The newest release, when it is newer than the app. */
    val available = MutableStateFlow<Release?>(null)
    /** The version put off by the driver; it is offered again the next time the app starts. */
    var postponed: String? = null
    private val downloading = Mutex()
    private var checkedAtMs: Long? = null

    /** Looks once in a while; without internet it tries again the next time. */
    suspend fun checkIfDue(context: Context) {
        val due = checkedAtMs?.let { SystemClock.elapsedRealtime() - it >= CHECK_EVERY_MS } ?: true
        if (due && check().isFailure) return
        // On Wi-Fi the file is fetched beforehand, so the update itself takes seconds.
        val release = available.value ?: return
        if (!context.getSystemService(ConnectivityManager::class.java).isActiveNetworkMetered) {
            runCatching { download(context, release) {} }
        }
    }

    suspend fun check(): Result<Release?> = withContext(Dispatchers.IO) {
        runCatching {
            val request = Request.Builder().url(BuildConfig.UPDATE_URL).header("Accept", "application/vnd.github+json").build()
            val release = App.http.newCall(request).execute().use { response ->
                when {
                    // Nothing has been released yet.
                    response.code == 404 -> null
                    !response.isSuccessful -> throw IOException("HTTP ${response.code}")
                    else -> parse(JSONObject(response.body!!.string()))
                }
            }
            available.value = release
            checkedAtMs = SystemClock.elapsedRealtime()
            release
        }
    }

    private fun parse(json: JSONObject): Release? {
        val version = json.getString("tag_name")
        if (!Versions.isNewer(version, BuildConfig.VERSION_NAME)) return null
        val assets = json.getJSONArray("assets")
        val apk = (0 until assets.length()).map(assets::getJSONObject).find { it.getString("name").endsWith(".apk") } ?: return null
        val sha256 = apk.optString("digest").takeIf { it.startsWith("sha256:") }?.removePrefix("sha256:")
        return Release(version.removePrefix("v"), apk.getString("browser_download_url"), apk.getLong("size"), sha256)
    }

    /** Returns the checked file, downloading it unless it is there already. */
    suspend fun download(context: Context, release: Release, onPercent: (Int) -> Unit): File = withContext(Dispatchers.IO) {
        downloading.withLock {
            val folder = folder(context).apply { mkdirs() }
            val file = File(folder, "${release.version}.apk")
            if (file.exists()) return@withLock file
            folder.listFiles()?.forEach(File::delete)
            val part = File(folder, "part")
            val digest = MessageDigest.getInstance("SHA-256")
            App.http.newCall(Request.Builder().url(release.url).build()).execute().use { response ->
                if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
                val buffer = ByteArray(64 * 1024)
                var done = 0L
                response.body!!.byteStream().use { input ->
                    part.outputStream().use { output ->
                        while (true) {
                            val n = input.read(buffer)
                            if (n < 0) break
                            output.write(buffer, 0, n)
                            digest.update(buffer, 0, n)
                            done += n
                            if (release.bytes > 0) onPercent((100 * done / release.bytes).toInt())
                        }
                    }
                }
            }
            val sha256 = digest.digest().joinToString("") { "%02x".format(it) }
            if (release.sha256 != null && release.sha256 != sha256) throw IOException("The file is damaged")
            val info = context.packageManager.getPackageArchiveInfo(part.path, 0)
            if (info?.packageName != context.packageName) throw IOException("Not this app")
            part.renameTo(file)
            file
        }
    }

    /** Hands the file to Android, which accepts it only with the same signature. The result comes to [UpdateReceiver]. */
    suspend fun install(context: Context, file: File) = withContext(Dispatchers.IO) {
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        params.setAppPackageName(context.packageName)
        if (Build.VERSION.SDK_INT >= 31) params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        val id = installer.createSession(params)
        installer.openSession(id).use { session ->
            session.openWrite("app", 0, file.length()).use { output ->
                file.inputStream().use { it.copyTo(output) }
                session.fsync(output)
            }
            val mutable = if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
            val result = PendingIntent.getBroadcast(
                context, id, Intent(context, UpdateReceiver::class.java).setAction(UpdateReceiver.ACTION_RESULT),
                PendingIntent.FLAG_UPDATE_CURRENT or mutable
            )
            session.commit(result.intentSender)
        }
    }

    fun clean(context: Context) {
        folder(context).deleteRecursively()
    }

    private fun folder(context: Context) = File(context.cacheDir, "update")

    private const val CHECK_EVERY_MS = 12 * 3600_000L
}
