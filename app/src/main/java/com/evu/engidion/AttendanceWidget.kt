package com.evu.engidion

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.text.format.DateFormat
import android.view.View
import android.widget.RemoteViews

/** Each widget remembers its own subject, so you can place one per subject. */
class AttendanceWidget : AppWidgetProvider() {

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        ids.forEach { render(context, manager, it) }
    }

    override fun onDeleted(context: Context, ids: IntArray) {
        val editor = prefs(context).edit()
        ids.forEach { editor.remove("subject_$it").remove("last_$it").remove("flip_$it") }
        editor.apply()
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        val action = intent.action ?: return
        if (action !in listOf(PREVIOUS, NEXT, PRESENT, ABSENT, UNDO)) return
        val widget = intent.getIntExtra("widget", 0)
        val id = intent.getLongExtra("subject", 0L)
        val db = Db.get(context)
        val subjects = db.subjects()
        val index = subjects.indexOfFirst { it.id == id }

        when (action) {
            PREVIOUS, NEXT -> if (subjects.isNotEmpty()) {
                val step = if (action == NEXT) 1 else -1
                val next = subjects[(index + step + subjects.size) % subjects.size]
                prefs(context).edit().putLong("subject_$widget", next.id).apply()
            }
            PRESENT, ABSENT -> if (db.subject(id) != null) db.mark(id, action == PRESENT)
            UNDO -> db.log(id).firstOrNull()?.let { db.undoMark(id, it) }
        }
        refresh(context)
    }

    companion object {
        private const val PREVIOUS = "com.evu.engidion.ATT_PREVIOUS"
        private const val NEXT = "com.evu.engidion.ATT_NEXT"
        private const val PRESENT = "com.evu.engidion.ATT_PRESENT"
        private const val ABSENT = "com.evu.engidion.ATT_ABSENT"
        private const val UNDO = "com.evu.engidion.ATT_UNDO"
        private const val UNDO_WINDOW = 10 * 60_000L

        private fun prefs(c: Context) = c.getSharedPreferences("widgets", Context.MODE_PRIVATE)

        fun refresh(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            manager.getAppWidgetIds(ComponentName(context, AttendanceWidget::class.java))
                .forEach { render(context, manager, it) }
        }

        private fun button(context: Context, action: String, widget: Int, subject: Long) =
            PendingIntent.getBroadcast(
                context, widget,
                Intent(context, AttendanceWidget::class.java)
                    .setAction(action)
                    .setData(Uri.parse("engidion://widget/$widget"))
                    .putExtra("widget", widget)
                    .putExtra("subject", subject),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

        private fun render(context: Context, manager: AppWidgetManager, widget: Int) {
            val views = RemoteViews(context.packageName, R.layout.widget_attendance)
            val db = Db.get(context)
            val subjects = db.subjects()
            val saved = prefs(context).getLong("subject_$widget", 0L)
            val subject = subjects.find { it.id == saved } ?: subjects.firstOrNull()

            if (subject == null) {
                views.setTextViewText(R.id.att_name, "No subjects")
                views.setTextViewText(R.id.att_status, "Add one in Engidion")
                views.setOnClickPendingIntent(
                    R.id.att_status,
                    PendingIntent.getActivity(
                        context, 0, Intent(context, MainActivity::class.java),
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                    )
                )
                views.setViewVisibility(R.id.att_buttons, View.GONE)
                views.setViewVisibility(R.id.att_undo_flip, View.GONE)
                manager.updateAppWidget(widget, views)
                return
            }
            prefs(context).edit().putLong("subject_$widget", subject.id).apply()

            // The name fades into the next subject, using the two names inside the flipper
            val changed = prefs(context).getLong("last_$widget", 0L) != subject.id
            val shownChild = prefs(context).getInt("flip_$widget", 0)
            val target = if (changed) 1 - shownChild else shownChild
            val nameId = if (target == 0) R.id.att_name else R.id.att_name_b
            views.setTextViewText(nameId, subject.name)
            views.setDisplayedChild(R.id.att_flip, target)
            prefs(context).edit().putLong("last_$widget", subject.id).putInt("flip_$widget", target).apply()
            val openAttendance = PendingIntent.getActivity(
                context, 0, Intent(context, AttendanceActivity::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.att_name, openAttendance)
            views.setOnClickPendingIntent(R.id.att_name_b, openAttendance)
            views.setOnClickPendingIntent(R.id.att_status, openAttendance)
            val status = Attendance.status(subject, Attendance.target(context))
            views.setTextViewText(R.id.att_status, "${Attendance.percent(subject)}  ·  $status")
            views.setViewVisibility(R.id.att_buttons, View.VISIBLE)

            mapOf(
                R.id.att_prev to PREVIOUS, R.id.att_next to NEXT,
                R.id.att_present to PRESENT, R.id.att_absent to ABSENT, R.id.att_undo to UNDO
            ).forEach { (view, action) ->
                views.setOnClickPendingIntent(view, button(context, action, widget, subject.id))
            }

            // Offer undo for a short while after a mark
            val last = db.log(subject.id).firstOrNull()
            val recent = last != null && System.currentTimeMillis() - last.time < UNDO_WINDOW
            views.setViewVisibility(R.id.att_undo_flip, View.VISIBLE)
            views.setDisplayedChild(R.id.att_undo_flip, if (recent) 1 else 0)
            if (last != null && recent) {
                val result = if (last.present) "Present" else "Absent"
                val time = DateFormat.getTimeFormat(context).format(last.time)
                views.setTextViewText(R.id.att_undo, "$result at $time  ·  Undo")
            }
            manager.updateAppWidget(widget, views)
        }
    }
}