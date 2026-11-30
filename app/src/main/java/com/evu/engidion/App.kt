package com.evu.engidion

import android.app.Activity
import android.app.Application
import android.content.res.Resources
import android.os.Bundle
import android.util.TypedValue
import androidx.core.graphics.ColorUtils
import androidx.core.view.WindowCompat

/** Applies the chosen theme to every screen before its layout is inflated. */
class App : Application() {

    private val versions = HashMap<Activity, Int>()

    override fun onCreate() {
        super.onCreate()
        registerActivityLifecycleCallbacks(object : ActivityLifecycleCallbacks {
            override fun onActivityCreated(activity: Activity, state: Bundle?) {
                if (activity is ShareActivity || activity.javaClass.`package`?.name != packageName) return
                apply(activity)
                versions[activity] = AppPrefs.version(activity)
            }

            override fun onActivityResumed(activity: Activity) {
                val version = versions[activity] ?: return
                if (version != AppPrefs.version(activity)) {
                    activity.recreate()
                    return
                }
                // Dark status bar icons on light backgrounds, and the reverse
                val value = TypedValue()
                activity.theme.resolveAttribute(android.R.attr.colorBackground, value, true)
                val light = ColorUtils.calculateLuminance(value.data) > 0.5
                WindowCompat.getInsetsController(activity.window, activity.window.decorView).apply {
                    isAppearanceLightStatusBars = light
                    isAppearanceLightNavigationBars = light
                }
            }

            override fun onActivityDestroyed(activity: Activity) {
                versions.remove(activity)
            }

            override fun onActivityStarted(activity: Activity) = Unit
            override fun onActivityPaused(activity: Activity) = Unit
            override fun onActivityStopped(activity: Activity) = Unit
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
        })
    }

    @Suppress("DEPRECATION")
    private fun apply(activity: Activity) {
        val name = AppPrefs.themeName(activity)
        activity.setTheme(AppPrefs.LIGHT[name] ?: AppPrefs.DARK[name] ?: R.style.App_Snow)

        val theme = activity.theme
        when (AppPrefs.get(activity, "corners", "Soft")) {
            "Sharp" -> theme.applyStyle(R.style.Ovr_Sharp, true)
            "Round" -> theme.applyStyle(R.style.Ovr_Round, true)
        }
        if (AppPrefs.get(activity, "compact", "off") == "on") theme.applyStyle(R.style.Ovr_Compact, true)
        AppPrefs.ROLES.forEach { role ->
            val chosen = AppPrefs.get(activity, "role_${role.key}", "")
            role.choices.find { it.name == chosen }?.let { theme.applyStyle(it.style, true) }
        }

        val scale = AppPrefs.TEXT_SIZES[AppPrefs.get(activity, "text_size", "Normal")] ?: 1f
        val resources = activity.resources
        val config = resources.configuration
        config.fontScale = Resources.getSystem().configuration.fontScale * scale
        resources.updateConfiguration(config, resources.displayMetrics)
    }
}