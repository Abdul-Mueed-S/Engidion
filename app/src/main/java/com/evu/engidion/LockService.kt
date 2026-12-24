package com.evu.engidion

import android.accessibilityservice.AccessibilityService
import android.os.Build
import android.view.accessibility.AccessibilityEvent

/**
 * Lets the home screen lock the phone when you double-tap an empty spot.
 * It reads nothing from the screen; Android only offers the lock action to accessibility services.
 */
class LockService : AccessibilityService() {
    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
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