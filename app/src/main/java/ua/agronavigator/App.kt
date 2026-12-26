package ua.agronavigator

import android.app.Activity
import android.app.Application
import android.os.Bundle
import android.view.WindowManager
import okhttp3.OkHttpClient
import org.maplibre.android.MapLibre
import org.maplibre.android.module.http.HttpRequestUtil
import org.maplibre.android.offline.OfflineManager

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        Tracking.init(this)
        OwnPictures.import(this)
        // Kept in the settings, so an update built without a key goes on using it.
        if (Tracking.prefs.mapKey == null && BuildConfig.MAP_KEY.isNotEmpty()) Tracking.prefs.mapKey = BuildConfig.MAP_KEY
        registerActivityLifecycleCallbacks(EveryPage)
        MapLibre.getInstance(this)
        // OpenFreeMap asks apps that save map areas to identify themselves.
        HttpRequestUtil.setOkHttpClient(http)
        // Keeps the satellite pictures of places seen before for work without internet.
        OfflineManager.getInstance(this).setMaximumAmbientCacheSize(CACHE_BYTES, null)
    }

    /** On every page the screen stays on and follows the night setting. */
    private object EveryPage : ActivityLifecycleCallbacks {
        override fun onActivityCreated(activity: Activity, state: Bundle?) =
            activity.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        override fun onActivityStarted(activity: Activity) = activity.showNight(activity.findViewById(R.id.map))
        override fun onActivityResumed(activity: Activity) = Unit
        override fun onActivityPaused(activity: Activity) = Unit
        override fun onActivityStopped(activity: Activity) = Unit
        override fun onActivitySaveInstanceState(activity: Activity, state: Bundle) = Unit
        override fun onActivityDestroyed(activity: Activity) = Unit
    }

    companion object {
        private const val CACHE_BYTES = 300L * 1024 * 1024

        val http: OkHttpClient by lazy {
            OkHttpClient.Builder().addNetworkInterceptor { chain ->
                chain.proceed(
                    chain.request().newBuilder()
                        .header("User-Agent", "AgroNavigator/${BuildConfig.VERSION_NAME} (Android)")
                        .build()
                )
            }.build()
        }
    }
}
