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
    private var ideas: List<Insight> = emptyList()

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        board = DashBoard(this)
    }

    override fun onResume() {
        super.onResume()
        refresh()
        val app = applicationContext
        kotlin.concurrent.thread {
            val found = Hub.insights(app)
            runOnUiThread { if (!isDestroyed) { ideas = found; refresh() } }
        }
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

        // What is already in the 24 hour card is not listed or warned about again below
        val urgentIds = urgent.map { it.id }.toSet()
        val rest = tasks.filter { it.id !in urgentIds }

        // Classes
        val classes = db.slots().filter {
            it.day == nowCal.get(Calendar.DAY_OF_WEEK) && it.subjectId in subjects
        }.sortedBy { it.start }
        if (classes.isEmpty()) {
            board.card("CLASSES", "0", emptyList(), "No classes today", onClick = go(TimetableActivity::class.java))
        } else {
            board.custom(classesCard(classes, subjects, minutes), wide = true)
        }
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
        val tests = rest.filter { it.kind == "Test" && it.nextDue() < horizon }
        board.card(
            "TESTS", "${tests.size}", tests.map { Dash.line(it, now) },
            "No tests in the next 2 weeks", onClick = go(TasksActivity::class.java)
        )
        val exams = rest.filter { it.kind == "Exam" && it.nextDue() < now + 30 * Dash.DAY }
        board.card(
            "EXAMS", "${exams.size}", exams.map { Dash.line(it, now) },
            "No exams in the next month", onClick = go(TasksActivity::class.java)
        )
        val subs = rest.filter { it.kind == "Submission" && it.nextDue() < horizon }
        board.card(
            "SUBMISSIONS", "${subs.size}", subs.map { Dash.line(it, now) },
            "No submissions in the next 2 weeks", onClick = go(AssignmentsActivity::class.java)
        )

        // Other tasks: late or due today
        val other = rest.filter { it.kind.isEmpty() && (it.nextDue() < now || it.fallsOn(dayStart)) }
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
        if (ideas.isNotEmpty()) {
            board.card("SUGGESTIONS", "${ideas.size}", ideas.map { DashLine(it.text) }, "", wide = true, max = 5, onClick = {
                menuSheet("Suggestions", ideas.map { idea -> idea.text to { follow(idea) } })
            })
        }
        board.show()
    }

    /** Today's classes as a picture: blocks along the hours with the time now marked. */
    private fun classesCard(classes: List<Slot>, subjects: Map<Long, Subject>, minutes: Int): android.view.View {
        val dp = resources.displayMetrics.density
        val ink = com.google.android.material.color.MaterialColors.getColor(this, com.google.android.material.R.attr.colorOnSurface, android.graphics.Color.WHITE)
        val muted = com.google.android.material.color.MaterialColors.getColor(this, com.google.android.material.R.attr.colorOnSurfaceVariant, android.graphics.Color.GRAY)
        val strip = DayStripView(this).apply {
            showNow = true
            blocks = classes.map { WeekGridView.Block(it, subjects.getValue(it.subjectId)) }
            post { animateIn() }
        }
        val next = classes.firstOrNull { it.end > minutes }
        val footer = when {
            next == null -> "All classes are over for today"
            next.start <= minutes -> "Now: ${subjects.getValue(next.subjectId).name} until ${minutesLabel(next.end)}"
            else -> "Next: ${subjects.getValue(next.subjectId).name} at ${minutesLabel(next.start)}"
        }
        return android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.bg_rounded)
            setPadding((16 * dp).toInt(), (14 * dp).toInt(), (16 * dp).toInt(), (14 * dp).toInt())
            setOnClickListener { go(TimetableActivity::class.java)() }
            addView(android.widget.LinearLayout(context).apply {
                gravity = android.view.Gravity.CENTER_VERTICAL
                addView(android.widget.TextView(context).apply {
                    text = "CLASSES"; textSize = 13f; setTextColor(muted); typeface = android.graphics.Typeface.DEFAULT_BOLD
                }, android.widget.LinearLayout.LayoutParams(0, -2, 1f))
                addView(android.widget.TextView(context).apply {
                    text = "${classes.size}"; textSize = 26f; setTextColor(ink); typeface = android.graphics.Typeface.SERIF
                })
            })
            addView(android.widget.HorizontalScrollView(context).apply {
                isHorizontalScrollBarEnabled = false
                isFillViewport = true
                overScrollMode = android.view.View.OVER_SCROLL_NEVER
                addView(strip)
            }, android.widget.LinearLayout.LayoutParams(-1, -2).apply { topMargin = (8 * dp).toInt() })
            addView(android.widget.TextView(context).apply {
                text = footer; textSize = 13f; setTextColor(muted)
                setPadding(0, (6 * dp).toInt(), 0, 0)
            })
        }
    }
}