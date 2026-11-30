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
    private val LINES = intArrayOf(R.id.line1, R.id.line2, R.id.line3, R.id.line4)

    fun refresh(context: Context) {
        val manager = AppWidgetManager.getInstance(context)
        val tasks = manager.getAppWidgetIds(ComponentName(context, TasksWidget::class.java))
        if (tasks.isNotEmpty()) manager.updateAppWidget(tasks, tasksViews(context))
        val subjects = manager.getAppWidgetIds(ComponentName(context, SubjectsWidget::class.java))
        if (subjects.isNotEmpty()) manager.updateAppWidget(subjects, subjectViews(context))
    }

    private fun open(context: Context, code: Int, intent: Intent) = PendingIntent.getActivity(
        context, code, intent,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    private fun views(
        context: Context, title: String, empty: String, rows: List<Pair<String, PendingIntent>>
    ): RemoteViews {
        val views = RemoteViews(context.packageName, R.layout.widget)
        views.setTextViewText(R.id.widget_title, title)
        LINES.forEachIndexed { index, line ->
            val row = rows.getOrNull(index)
            val text = row?.first ?: if (index == 0) empty else null
            views.setViewVisibility(line, if (text == null) View.GONE else View.VISIBLE)
            if (text != null) views.setTextViewText(line, text)
            if (row != null) views.setOnClickPendingIntent(line, row.second)
        }
        return views
    }

    private fun tasksViews(context: Context): RemoteViews {
        val openTasks = open(context, 0, Intent(context, TasksActivity::class.java))
        val rows = TaskDb.get(context).all()
            .filter { !it.done }
            .sortedBy { it.nextDue() }
            .take(LINES.size)
            .map { "${DateFormat.format("d MMM", it.nextDue())}  ${it.title}" to openTasks }
        return views(context, "Upcoming tasks", "Nothing due", rows).apply {
            setOnClickPendingIntent(R.id.widget_root, openTasks)
        }
    }

    private fun subjectViews(context: Context): RemoteViews {
        val rows = Db.get(context).subjects()
            .sortedByDescending { it.opened }
            .take(LINES.size)
            .map {
                val intent = Intent(context, SubjectActivity::class.java)
                    .setAction(Intent.ACTION_VIEW)
                    .setData(Uri.parse("engidion://subject/${it.id}"))
                    .putExtra("id", it.id)
                "${it.name}  (${it.count})" to open(context, it.id.toInt(), intent)
            }
        return views(context, "Subjects", "No subjects yet", rows).apply {
            setOnClickPendingIntent(
                R.id.widget_title, open(context, 0, Intent(context, MainActivity::class.java))
            )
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