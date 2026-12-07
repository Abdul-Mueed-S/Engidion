package com.evu.engidion

import android.content.Intent
import android.os.Bundle
import android.text.format.DateFormat
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.appbar.MaterialToolbar
import java.util.Calendar
import java.util.Date

/** A few lines about the day. Tap a line to go to the full screen. */
class TodayActivity : AppCompatActivity() {

    private val adapter = RowAdapter(::tap, ::tap)
    private val targets = mutableListOf<Class<*>>()

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setupList("Today", adapter)
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    private fun startOfDay(): Long = Calendar.getInstance().apply {
        set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    private fun refresh() {
        val db = Db.get(this)
        val taskDb = TaskDb.get(this)
        val subjects = db.subjects().associateBy { it.id }
        val now = Calendar.getInstance()
        val minutes = now.get(Calendar.HOUR_OF_DAY) * 60 + now.get(Calendar.MINUTE)
        val dayStart = startOfDay()
        val dayEnd = dayStart + 24L * 3600 * 1000

        findViewById<MaterialToolbar>(R.id.toolbar).apply {
            title = "Today"
            subtitle = DateFormat.format("EEEE, d MMMM", Date()).toString() +
                    "  ·  Sem ${Semester.current(this@TodayActivity)}"
        }

        val rows = mutableListOf<Row>()
        targets.clear()
        fun add(title: String, detail: String, badge: String, target: Class<*>) {
            rows.add(Row(title, detail, badge, grouped = true, trailing = Trailing.CHEVRON))
            targets.add(target)
        }

        // Classes
        val classes = db.slots().filter {
            it.day == now.get(Calendar.DAY_OF_WEEK) && it.subjectId in subjects
        }.sortedBy { it.start }
        if (classes.isNotEmpty()) {
            val next = classes.firstOrNull { it.start > minutes }
            val detail = when {
                next != null -> "Next: ${subjects.getValue(next.subjectId).name} at ${minutesLabel(next.start)}"
                else -> "All done for today"
            }
            add("${classes.size} class(es) today", detail, "${classes.size}", TimetableActivity::class.java)
        }

        val open = db.pending().count { it.subjectId in subjects }
        if (open > 0) {
            add("$open unregistered", "Classes waiting for present or absent", "?", AttendanceActivity::class.java)
        }

        // Tasks
        val tasks = taskDb.all().filter { !it.done }
        val late = tasks.count { it.nextDue() < now.timeInMillis && it.due < dayStart }
        val dueToday = tasks.count { it.fallsOn(dayStart) && it.nextDue() >= now.timeInMillis }
        if (late + dueToday > 0) {
            add(
                "$dueToday due today",
                if (late > 0) "$late overdue" else "Nothing overdue",
                "${late + dueToday}", TasksActivity::class.java
            )
        }

        // Tests and submissions in the next week
        fun upcoming(kind: String): String? {
            val soon = tasks.filter { it.kind == kind && it.nextDue() < dayEnd + 6L * 24 * 3600 * 1000 }
                .sortedBy { it.nextDue() }
            if (soon.isEmpty()) return null
            return soon.take(3).joinToString(" · ") {
                val days = ((startOfDayOf(it.nextDue()) - dayStart) / (24L * 3600 * 1000)).toInt()
                val when_ = when {
                    days <= 0 -> "today"
                    days == 1 -> "tomorrow"
                    else -> "in $days days"
                }
                "${it.title.take(18)} $when_"
            } + if (soon.size > 3) " · +${soon.size - 3}" else ""
        }
        upcoming("Test")?.let { add("Tests", it, "T", TasksActivity::class.java) }
        upcoming("Submission")?.let { add("Submissions", it, "S", AssignmentsActivity::class.java) }

        // Study
        val studied = db.studySince(dayStart).sumOf { it.minutes }
        if (studied > 0) add("Studied $studied min", "Logged today", "⏱", StudyActivity::class.java)

        if (rows.isEmpty()) {
            rows.add(Row("Nothing planned", "A clear day. Add classes or tasks to see them here", "", trailing = Trailing.NONE))
            targets.add(TodayActivity::class.java)
        }
        adapter.submit(rows)
    }

    private fun startOfDayOf(time: Long) = Calendar.getInstance().apply {
        timeInMillis = time
        set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    private fun tap(position: Int) {
        val target = targets.getOrNull(position) ?: return
        if (target != TodayActivity::class.java) startActivity(Intent(this, target))
    }
}