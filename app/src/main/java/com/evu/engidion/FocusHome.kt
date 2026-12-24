package com.evu.engidion

import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat

/**
 * Switches the Engidion home screen on for class and study time and off again afterwards.
 * Android only lets the user pick the default home app, so "on" means Engidion is offered as a
 * home app and a notification takes you to it; "off" removes it so your usual launcher comes back.
 */
object FocusHome {
    private fun prefs(c: Context) = c.getSharedPreferences("launcher", Context.MODE_PRIVATE)
    private const val NOTE = 880_050

    fun auto(c: Context) = prefs(c).getBoolean("auto", false)

    fun setAuto(c: Context, on: Boolean) {
        prefs(c).edit().putBoolean("auto", on).apply()
        ClassAlerts.rescheduleAll(c)
        if (!on) release(c)
    }

    private fun active(c: Context): Boolean =
        prefs(c).getLong("class_until", 0L) > System.currentTimeMillis() || prefs(c).getBoolean("study", false)

    /** Called when a class starts ("class", with the time it ends) or a study session starts ("study"). */
    @SuppressLint("MissingPermission")
    fun begin(c: Context, kind: String, until: Long) {
        if (!auto(c)) return
        prefs(c).edit().apply { if (kind == "study") putBoolean("study", true) else putLong("class_until", until) }.apply()
        if (HomeScreen.enabled(c)) return
        HomeScreen.setEnabled(c, true)
        prefs(c).edit().putBoolean("by_focus", true).apply()
        val manager = NotificationManagerCompat.from(c)
        if (!manager.areNotificationsEnabled()) return
        if (Build.VERSION.SDK_INT >= 26) {
            manager.createNotificationChannel(NotificationChannel("focus", "Focus home screen", NotificationManager.IMPORTANCE_LOW))
        }
        val home = PendingIntent.getActivity(
            c, 0, Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        manager.notify(NOTE, NotificationCompat.Builder(c, "focus")
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle(if (kind == "study") "Study time" else "Class time")
            .setContentText("Engidion home screen is on. Tap to open it.")
            .setContentIntent(home)
            .setOngoing(true)
            .build())
    }

    /** Called when the class or the study session is over. */
    fun finish(c: Context, kind: String) {
        prefs(c).edit().apply { if (kind == "study") remove("study") else remove("class_until") }.apply()
        if (!active(c)) release(c)
    }

    private fun release(c: Context) {
        if (prefs(c).getBoolean("by_focus", false)) {
            HomeScreen.setEnabled(c, false)
            prefs(c).edit().putBoolean("by_focus", false).apply()
        }
        NotificationManagerCompat.from(c).cancel(NOTE)
    }

    /** The control panel tile and the Settings switch use these. */
    fun toggleNow(c: Context): Boolean {
        val on = !HomeScreen.enabled(c)
        prefs(c).edit().putBoolean("by_focus", false).apply()
        HomeScreen.setEnabled(c, on)
        if (!on) NotificationManagerCompat.from(c).cancel(NOTE)
        return on
    }
}

/** A tile for the control panel that turns the Engidion home screen on and off. */
class LauncherTileService : TileService() {
    override fun onStartListening() { paint() }

    override fun onClick() {
        val on = FocusHome.toggleNow(this)
        paint()
        if (on) {
            // The home screen is offered to Android now; opening Home lets you pick it
            val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            try {
                if (Build.VERSION.SDK_INT >= 34) {
                    startActivityAndCollapse(PendingIntent.getActivity(this, 0, home, PendingIntent.FLAG_IMMUTABLE))
                } else {
                    @Suppress("DEPRECATION")
                    startActivityAndCollapse(home)
                }
            } catch (e: Exception) { }
        }
    }

    private fun paint() {
        val tile = qsTile ?: return
        tile.state = if (HomeScreen.enabled(this)) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.label = "Engidion home"
        if (Build.VERSION.SDK_INT >= 29) tile.subtitle = if (tile.state == Tile.STATE_ACTIVE) "On" else "Off"
        tile.updateTile()
    }
}