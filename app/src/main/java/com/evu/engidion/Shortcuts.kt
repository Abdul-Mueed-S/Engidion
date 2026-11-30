package com.evu.engidion

import android.content.Context
import android.content.Intent
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat

object Shortcuts {
    private const val CATEGORY = "com.evu.engidion.SUBJECT"
    private const val PREFIX = "subject_"

    fun subjectId(shortcutId: String?): Long? = shortcutId?.removePrefix(PREFIX)?.toLongOrNull()

    private fun info(context: Context, subject: Subject) =
        ShortcutInfoCompat.Builder(context, PREFIX + subject.id)
            .setShortLabel(subject.name)
            .setIcon(IconCompat.createWithResource(context, R.drawable.ic_logo))
            .setIntent(
                Intent(context, SubjectActivity::class.java)
                    .setAction(Intent.ACTION_VIEW)
                    .putExtra("id", subject.id)
            )
            .setCategories(setOf(CATEGORY))
            .setLongLived(true)
            .build()

    /** Recently opened subjects appear on the app icon, share sheet and widget. */
    fun publish(context: Context) {
        Widgets.refresh(context)
        val all = Db.get(context).subjects()
        val max = minOf(4, ShortcutManagerCompat.getMaxShortcutCountPerActivity(context))
        val recent = all.sortedByDescending { it.opened }.take(max)
        ShortcutManagerCompat.setDynamicShortcuts(context, recent.map { info(context, it) })
        ShortcutManagerCompat.updateShortcuts(context, all.map { info(context, it) })
    }

    fun pin(context: Context, subject: Subject) {
        if (ShortcutManagerCompat.isRequestPinShortcutSupported(context)) {
            ShortcutManagerCompat.requestPinShortcut(context, info(context, subject), null)
        } else {
            context.toast("Your launcher doesn't support pinning")
        }
    }

    fun remove(context: Context, id: Long) {
        val ids = listOf(PREFIX + id)
        ShortcutManagerCompat.disableShortcuts(context, ids, "Subject deleted")
        ShortcutManagerCompat.removeLongLivedShortcuts(context, ids)
    }
}