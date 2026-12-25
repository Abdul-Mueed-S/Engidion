package com.evu.engidion

import android.accessibilityservice.AccessibilityService
import android.os.Build
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent

/** The switch for leaving Shorts and Reels. */
object Shorts {
    private fun prefs(c: android.content.Context) = c.getSharedPreferences("focus", android.content.Context.MODE_PRIVATE)
    fun on(c: android.content.Context) = prefs(c).getBoolean("shorts", false)
    fun set(c: android.content.Context, value: Boolean) = prefs(c).edit().putBoolean("shorts", value).apply()
}

/**
 * Locks the phone on a double-tap of the home screen and backs out of Shorts and Reels. Nothing it sees is stored or sent anywhere.
 */
class LockService : AccessibilityService() {
    private var lastAction = 0L

    /** Screen ids of the short video players. An app update can rename these. */
    private val players = mapOf(
        "com.google.android.youtube" to listOf("com.google.android.youtube:id/reel_recycler"),
        "com.instagram.android" to listOf("com.instagram.android:id/clips_viewer_view_pager")
    )

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val pkg = event?.packageName?.toString() ?: return
        if (SystemClock.elapsedRealtime() - lastAction < 1200) return
        val ids = players[pkg] ?: return
        if (!Shorts.on(this)) return
        val root = rootInActiveWindow ?: return
        if (ids.any { id -> root.findAccessibilityNodeInfosByViewId(id).any { it.isVisibleToUser } }) {
            act(GLOBAL_ACTION_BACK)
        }
    }

    private fun act(action: Int) {
        lastAction = SystemClock.elapsedRealtime()
        performGlobalAction(action)
    }

    override fun onInterrupt() {}
    override fun onServiceConnected() { super.onServiceConnected(); instance = this }
    override fun onUnbind(intent: android.content.Intent?): Boolean { instance = null; return super.onUnbind(intent) }

    companion object {
        var instance: LockService? = null
        fun supported() = Build.VERSION.SDK_INT >= 28
        fun ready() = instance != null
        fun lock(): Boolean =
            if (Build.VERSION.SDK_INT >= 28) instance?.performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN) ?: false else false
    }
}