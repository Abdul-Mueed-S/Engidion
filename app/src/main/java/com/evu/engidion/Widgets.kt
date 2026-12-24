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

object Widgets {
    private val ROWS = intArrayOf(R.id.row1, R.id.row2, R.id.row3, R.id.row4, R.id.row5)
    private val LEADS = intArrayOf(R.id.lead1, R.id.lead2, R.id.lead3, R.id.lead4, R.id.lead5)
    private val NAMES = intArrayOf(R.id.name1, R.id.name2, R.id.name3, R.id.name4, R.id.name5)
    private val TAGS = intArrayOf(R.id.tag1, R.id.tag2, R.id.tag3, R.id.tag4, R.id.tag5)

    private const val SOON = 0xFFFFB199.toInt()   // due within 24 hours
    private const val LATE = 0xFFFF8A80.toInt()   // already past
    private const val CALM = 0xFFFFFFFF.toInt()

    /** One line of a widget: a leading label, a name and a small tag. */
    private class Line(
        val lead: String, val name: String, val tag: String,
        val color: Int, val click: PendingIntent
    )

    fun refresh(context: Context) {
        val manager = AppWidgetManager.getInstance(context)
        val tasks = manager.getAppWidgetIds(ComponentName(context, TasksWidget::class.java))
        if (tasks.isNotEmpty()) manager.updateAppWidget(tasks, tasksViews(context))
        val today = manager.getAppWidgetIds(ComponentName(context, TodayWidget::class.java))
        if (today.isNotEmpty()) manager.updateAppWidget(today, todayViews(context))
        val subjects = manager.getAppWidgetIds(ComponentName(context, SubjectsWidget::class.java))
        if (subjects.isNotEmpty()) manager.updateAppWidget(subjects, subjectViews(context))
    }

    // The screen grows in from the widget when it is tapped (launchers may use their own animation instead)
    private fun open(context: Context, code: Int, intent: Intent) = PendingIntent.getActivity(
        context, code, intent,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        android.app.ActivityOptions.makeCustomAnimation(
            context, R.anim.screen_open_enter, R.anim.screen_open_exit
        ).toBundle()
    )

    private fun views(
        context: Context, title: String, count: String, empty: String, lines: List<Line>
    ): RemoteViews {
        val views = RemoteViews(context.packageName, R.layout.widget)
        views.setTextViewText(R.id.widget_title, title)
        views.setTextViewText(R.id.widget_count, count)
        views.setTextViewText(R.id.widget_empty, empty)
        views.setViewVisibility(R.id.widget_empty, if (lines.isEmpty()) View.VISIBLE else View.GONE)
        ROWS.forEachIndexed { i, row ->
            val line = lines.getOrNull(i)
            views.setViewVisibility(row, if (line == null) View.GONE else View.VISIBLE)
            if (line != null) {
                views.setTextViewText(LEADS[i], line.lead)
                views.setViewVisibility(LEADS[i], if (line.lead.isEmpty()) View.GONE else View.VISIBLE)
                views.setTextViewText(NAMES[i], line.name)
                views.setTextViewText(TAGS[i], line.tag)
                views.setTextColor(LEADS[i], line.color)
                views.setOnClickPendingIntent(row, line.click)
            }
        }
        return views
    }

    /** "Overdue", "In 5 h", "Today", "Tomorrow" or a date, plus a colour that flags what is close. */
    private fun whenLabel(due: Long): Pair<String, Int> {
        val now = System.currentTimeMillis()
        val diff = due - now
        return when {
            diff < 0 -> "Overdue" to LATE
            diff < 60 * 60_000L -> "In ${maxOf(1, diff / 60_000)} min" to SOON
            diff < 24 * 60 * 60_000L -> "In ${diff / (60 * 60_000L)} h" to SOON
            else -> DateFormat.format("d MMM", due).toString() to CALM
        }
    }

    /** The next class, then everything due within the next 24 hours. */
    private fun todayViews(context: Context): RemoteViews {
        val db = Db.get(context)
        val names = db.subjects().associateBy { it.id }
        val now = java.util.Calendar.getInstance()
        val nowMin = now.get(java.util.Calendar.HOUR_OF_DAY) * 60 + now.get(java.util.Calendar.MINUTE)
        val today = now.get(java.util.Calendar.DAY_OF_WEEK)
        val slots = db.slots().filter { it.subjectId in names }
        // Today's class that is on or still to come, else the first one on the next day that has any
        var next = slots.filter { it.day == today && it.end > nowMin }.minByOrNull { it.start }
        var nextAhead = 0
        if (next == null) {
            for (ahead in 1..7) {
                val day = (today - 1 + ahead) % 7 + 1
                next = slots.filter { it.day == day }.minByOrNull { it.start }
                if (next != null) {
                    nextAhead = ahead
                    break
                }
            }
        }
        val openTimetable = open(context, 1, Intent(context, TimetableActivity::class.java))
        val openTasks = open(context, 0, Intent(context, TasksActivity::class.java))
        val lines = mutableListOf<Line>()
        if (next != null) {
            val subject = names.getValue(next.subjectId)
            val live = nextAhead == 0 && next.start <= nowMin
            val lead = when {
                live -> "Now"
                nextAhead == 0 -> minutesLabel(next.start)
                nextAhead == 1 -> "Tmrw"
                else -> java.text.DateFormatSymbols.getInstance().shortWeekdays[next.day]
            }
            lines.add(Line(
                lead, subject.name,
                if (nextAhead <= 1) "${minutesLabel(next.start)}–${minutesLabel(next.end)}" else minutesLabel(next.start),
                if (live) SOON else CALM, openTimetable
            ))
        }
        val limit = System.currentTimeMillis() + 24 * 60 * 60_000L
        val due = TaskDb.get(context).all().filter { !it.done && it.nextDue() < limit }.sortedBy { it.nextDue() }
        due.take(ROWS.size - lines.size).forEach {
            val (label, color) = whenLabel(it.nextDue())
            lines.add(Line(label, it.title, when (it.kind) {
                "Submission" -> "SUBMIT"
                "Test" -> "TEST"
                "Exam" -> "EXAM"
                else -> it.subject.take(6).uppercase()
            }, color, openTasks))
        }
        val count = if (due.isEmpty()) "" else "${due.size} due in 24 h"
        return views(context, "Today", count, "No classes or deadlines coming up", lines).apply {
            setOnClickPendingIntent(R.id.widget_head, open(context, 2, Intent(context, TodayActivity::class.java)))
        }
    }

    private fun tasksViews(context: Context): RemoteViews {
        val openTasks = open(context, 0, Intent(context, TasksActivity::class.java))
        val pending = TaskDb.get(context).all().filter { !it.done }.sortedBy { it.nextDue() }
        val lines = pending.take(ROWS.size).map {
            val (label, color) = whenLabel(it.nextDue())
            Line(
                label, it.title,
                when (it.kind) {
                    "Submission" -> "SUBMIT"
                    "Test" -> "TEST"
                    "Exam" -> "EXAM"
                    else -> it.subject.take(6).uppercase()
                },
                color, openTasks
            )
        }
        val soon = pending.count { it.nextDue() - System.currentTimeMillis() < 24 * 60 * 60_000L }
        val count = when {
            pending.isEmpty() -> ""
            soon > 0 -> "$soon due soon"
            else -> "${pending.size} pending"
        }
        return views(context, "Tasks", count, "Nothing due. Enjoy the free time", lines).apply {
            setOnClickPendingIntent(R.id.widget_root, openTasks)
            setOnClickPendingIntent(R.id.widget_head, openTasks)
        }
    }

    private fun subjectViews(context: Context): RemoteViews {
        val all = Db.get(context).subjects()
        val lines = all.sortedByDescending { it.opened }.take(ROWS.size).map {
            val intent = Intent(context, SubjectActivity::class.java)
                .setAction(Intent.ACTION_VIEW)
                .setData(Uri.parse("engidion://subject/${it.id}"))
                .putExtra("id", it.id)
            Line(
                "", it.name,
                "${it.count} item${if (it.count == 1) "" else "s"}",
                if (it.color != 0) it.color or 0xFF000000.toInt() else CALM,
                open(context, it.id.toInt(), intent)
            )
        }
        val openApp = open(context, 0, Intent(context, MainActivity::class.java))
        return views(context, "Subjects", if (all.isEmpty()) "" else "${all.size} total", "No subjects yet", lines).apply {
            setOnClickPendingIntent(R.id.widget_head, openApp)
            setOnClickPendingIntent(R.id.widget_empty, openApp)
        }
    }
}

class TasksWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) =
        Widgets.refresh(context)
}

class SubjectsWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) =
        Widgets.refresh(context)
}

class TodayWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) =
        Widgets.refresh(context)
}