package com.evu.engidion

import android.content.Intent
import android.os.Bundle
import android.text.format.DateFormat
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.appbar.MaterialToolbar
import java.util.Calendar
import java.util.Date

/** The day as a dashboard: one card for each kind of insight. Work due within 24 hours is highlighted. */
class TodayActivity : AppCompatActivity() {

    private lateinit var board: DashBoard

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        board = DashBoard(this)
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    private fun go(target: Class<*>): () -> Unit = { startActivity(Intent(this, target)) }

    private fun refresh() {
        val db = Db.get(this)
        val subjects = db.subjects().associateBy { it.id }
        val nowCal = Calendar.getInstance()
        val now = nowCal.timeInMillis
        val minutes = nowCal.get(Calendar.HOUR_OF_DAY) * 60 + nowCal.get(Calendar.MINUTE)
        val dayStart = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }.timeInMillis

        findViewById<MaterialToolbar>(R.id.toolbar).apply {
            title = "Today"
            subtitle = DateFormat.format("EEEE, d MMMM", Date()).toString() +
                    "  ·  Sem ${Semester.current(this@TodayActivity)}"
        }

        val tasks = TaskDb.get(this).all().filter { !it.done }.sortedBy { it.nextDue() }
        board.clear()

        // Everything that needs hands within the next 24 hours, whatever its type
        val urgent = tasks.filter { Dash.isHot(it.nextDue(), now) }
        board.card(
            "DUE WITHIN 24 HOURS", "${urgent.size}",
            urgent.map { Dash.line(it, now) }, "Nothing is due in the next 24 hours",
            wide = true, max = 5, onClick = go(TasksActivity::class.java)
        )

        // Classes
        val classes = db.slots().filter {
            it.day == nowCal.get(Calendar.DAY_OF_WEEK) && it.subjectId in subjects
        }.sortedBy { it.start }
        board.card(
            "CLASSES", "${classes.size}",
            classes.map {
                DashLine(subjects.getValue(it.subjectId).name, "${minutesLabel(it.start)} – ${minutesLabel(it.end)}")
            },
            "No classes today", onClick = go(TimetableActivity::class.java)
        )
        // Mark classes that are over but not registered
        val open = db.pending().count { it.subjectId in subjects }
        val low = subjects.values.filter { it.held > 0 && it.attended * 100 < Attendance.target(this) * it.held }
        board.card(
            "ATTENDANCE", if (open > 0) "$open open" else "${low.size} low",
            buildList {
                if (open > 0) add(DashLine("$open unregistered", "present or absent?", true))
                low.forEach { add(DashLine(it.name, Attendance.percent(it) + " · below target")) }
            },
            "All caught up", onClick = go(AttendanceActivity::class.java)
        )

        // Tests and submissions in the next 14 days, hot ones first by date
        val horizon = now + 14 * Dash.DAY
        val tests = tasks.filter { it.kind == "Test" && it.nextDue() < horizon }
        board.card(
            "TESTS", "${tests.size}", tests.map { Dash.line(it, now) },
            "No tests in the next 2 weeks", onClick = go(TasksActivity::class.java)
        )
        val subs = tasks.filter { it.kind == "Submission" && it.nextDue() < horizon }
        board.card(
            "SUBMISSIONS", "${subs.size}", subs.map { Dash.line(it, now) },
            "No submissions in the next 2 weeks", onClick = go(AssignmentsActivity::class.java)
        )

        // Other tasks: late or due today
        val other = tasks.filter { it.kind.isEmpty() && (it.nextDue() < now || it.fallsOn(dayStart)) }
        board.card(
            "TASKS", "${other.size}", other.map { Dash.line(it, now) },
            "No other tasks for today", onClick = go(TasksActivity::class.java)
        )

        // Study
        val studied = db.studySince(dayStart)
        val minutesToday = studied.sumOf { it.minutes }
        board.card(
            "STUDY", if (minutesToday >= 60) "${minutesToday / 60} h ${minutesToday % 60}" else "$minutesToday min",
            studied.groupBy { it.subjectId }.entries
                .sortedByDescending { e -> e.value.sumOf { it.minutes } }
                .mapNotNull { e -> subjects[e.key]?.let { DashLine(it.name, "${e.value.sumOf { s -> s.minutes }} min") } },
            "No study logged today", onClick = go(StudyActivity::class.java)
        )

        // Term work and exit survey
        val work = TermWork.all(db)
        val pending = work.filter { !it.signed || !it.survey }
        board.card(
            "TERM WORK AND SURVEY", "${work.count { it.signed && it.survey }}/${work.size}",
            pending.map {
                DashLine(
                    it.subject.name,
                    listOfNotNull("sign".takeIf { _ -> !it.signed }, "survey".takeIf { _ -> !it.survey }).joinToString(" + ")
                )
            },
            if (work.isEmpty()) "No subjects yet" else "All signed and filled",
            onClick = go(TermWorkActivity::class.java)
        )
        board.show()
    }
}