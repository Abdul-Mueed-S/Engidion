package com.evu.engidion

import android.app.ActivityOptions
import android.app.Notification
import android.content.ComponentName
import android.content.Context
import android.graphics.Color
import android.media.MediaMetadata
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.app.NotificationManagerCompat

/** Reads notifications for the launcher, only after the user allows it. Nothing is stored. */
class NotifyService : NotificationListenerService() {
    override fun onListenerConnected() { instance = this; changed() }
    override fun onListenerDisconnected() { instance = null; changed() }
    override fun onNotificationPosted(sbn: StatusBarNotification?) = changed()
    override fun onNotificationRemoved(sbn: StatusBarNotification?) = changed()

    private fun changed() { Handler(Looper.getMainLooper()).post { listener?.invoke() } }

    class Item(val sbn: StatusBarNotification, val title: String, val text: String)

    companion object {
        private var instance: NotifyService? = null
        var listener: (() -> Unit)? = null

        fun allowed(c: Context) = c.packageName in NotificationManagerCompat.getEnabledListenerPackages(c)

        fun items(c: Context): List<Item> {
            val all = try { instance?.activeNotifications.orEmpty() } catch (e: Exception) { emptyArray() }
            return all.filter {
                !it.isOngoing && it.packageName != c.packageName &&
                        it.notification.flags and Notification.FLAG_GROUP_SUMMARY == 0
            }.sortedByDescending { it.postTime }.mapNotNull {
                val extras = it.notification.extras
                val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString() ?: return@mapNotNull null
                Item(it, title, extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty())
            }
        }

        fun open(c: Context, item: Item) {
            val intent = item.sbn.notification.contentIntent
            try {
                if (Build.VERSION.SDK_INT >= 34) {
                    intent?.send(ActivityOptions.makeBasic().setPendingIntentBackgroundActivityStartMode(
                        ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED
                    ).toBundle())
                } else intent?.send()
            } catch (e: Exception) {
                MyApps.open(c, item.sbn.packageName)
            }
        }
    }
}

/** What is playing, then the three newest notifications. Empty until access is given. */
class NotificationFeed(context: Context) : LinearLayout(context) {
    init { orientation = VERTICAL }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun line(text: String, size: Float, onClick: (() -> Unit)? = null) = TextView(context).apply {
        this.text = text
        textSize = size
        maxLines = 1
        ellipsize = android.text.TextUtils.TruncateAt.END
        setTextColor(Color.WHITE)
        setShadowLayer(8f, 0f, 2f, 0xAA000000.toInt())
        setPadding(0, dp(4), 0, dp(4))
        if (onClick != null) setOnClickListener { onClick() }
    }

    fun refresh() {
        removeAllViews()
        if (!NotifyService.allowed(context)) return
        media()
        NotifyService.items(context).take(3).forEach { item ->
            addView(line("${item.title}  ·  ${item.text}", 13f) { NotifyService.open(context, item) })
        }
    }

    private fun media() {
        val player = try {
            (context.getSystemService(Context.MEDIA_SESSION_SERVICE) as MediaSessionManager)
                .getActiveSessions(ComponentName(context, NotifyService::class.java)).firstOrNull()
        } catch (e: SecurityException) {
            null
        } ?: return
        val title = player.metadata?.getString(MediaMetadata.METADATA_KEY_TITLE) ?: return
        val playing = player.playbackState?.state == PlaybackState.STATE_PLAYING
        addView(line(title, 14f))
        addView(LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            listOf<Pair<String, () -> Unit>>(
                "⏮" to { player.transportControls.skipToPrevious() },
                (if (playing) "⏸" else "▶") to {
                    if (playing) player.transportControls.pause() else player.transportControls.play()
                    postDelayed({ this@NotificationFeed.refresh() }, 400)
                },
                "⏭" to { player.transportControls.skipToNext() }
            ).forEach { (symbol, action) ->
                addView(line(symbol, 20f, action).apply { gravity = Gravity.CENTER }, LayoutParams(dp(56), dp(44)))
            }
        })
    }
}