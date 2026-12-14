package com.w10m.launcher

import android.app.Activity
import android.app.Application
import android.content.ComponentCallbacks
import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import android.os.Bundle

/**
 * Display scaling. W10M lays every screen out on a 360 epx wide canvas whatever the phone, so this app
 * does the same: by default the density of every screen is set so the narrow side of the display is 360 dp
 * (1 epx = 1 dp), and the user can make everything larger or smaller from Start settings (80–130 %).
 * With "fit to screen" off, the system density is used, scaled by the same percentage.
 */
object Scale {
    const val BASE_WIDTH = 360f

    fun apply(c: Context) {
        val prefs = Prefs(c)
        val sys = Resources.getSystem().displayMetrics
        val pct = prefs.uiScale / 100f
        val density = if (prefs.fitScreen) minOf(sys.widthPixels, sys.heightPixels) / BASE_WIDTH * pct else sys.density * pct
        val fontScale = c.resources.configuration.fontScale.takeIf { it > 0f } ?: 1f
        for (m in listOfNotNull(c.resources.displayMetrics, c.applicationContext?.resources?.displayMetrics)) {
            m.density = density
            m.scaledDensity = density * fontScale
            m.densityDpi = (density * 160).toInt()
        }
    }
}

class LauncherApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Scale.apply(this)
        registerActivityLifecycleCallbacks(object : ActivityLifecycleCallbacks {
            // Runs inside Activity.onCreate before the screen builds its views (API 29+ even earlier).
            override fun onActivityPreCreated(a: Activity, b: Bundle?) = Scale.apply(a)
            override fun onActivityCreated(a: Activity, b: Bundle?) = Scale.apply(a)
            override fun onActivityStarted(a: Activity) {}
            override fun onActivityResumed(a: Activity) {}
            override fun onActivityPaused(a: Activity) {}
            override fun onActivityStopped(a: Activity) {}
            override fun onActivitySaveInstanceState(a: Activity, b: Bundle) {}
            override fun onActivityDestroyed(a: Activity) {}
        })
        registerComponentCallbacks(object : ComponentCallbacks {
            override fun onConfigurationChanged(newConfig: Configuration) = Scale.apply(this@LauncherApp)
            override fun onLowMemory() {}
        })
    }
}
