package com.evu.engidion

import android.content.Context
import java.util.Calendar

/** One place that gathers what every feature knows about a subject, so all screens agree. */
class Summary(
    val subject: Subject, val attendance: String, val belowTarget: Boolean,
    val tasks: List<Task>, val important: List<Item>, val files: Int,
    val marks: List<Assessment>, val studyMinutes: Int, val lastStudied: Long, val nextExam: Task?
) {
    val weak get() = marks.filter { it.max > 0 && it.score / it.max < 0.6 }
}

class Insight(val text: String, val subjectId: Long, val key: String, val study: Boolean = false)

object Snooze {
    private fun prefs(c: Context) = c.getSharedPreferences("snooze", Context.MODE_PRIVATE)
    fun on(c: Context, i: Insight) = prefs(c).getLong("${i.subjectId}_${i.key}", 0L) > System.currentTimeMillis()
    fun set(c: Context, i: Insight, days: Int) = prefs(c).edit()
        .putLong("${i.subjectId}_${i.key}", System.currentTimeMillis() + days * 24L * 3600 * 1000).apply()
}

object Hub {
    private const val DAY = 24L * 3600 * 1000

    fun summary(c: Context, s: Subject): Summary {
        val db = Db.get(c)
        val now = System.currentTimeMillis()
        val tasks = TaskDb.get(c).forSubject(s).filter { !it.done }.sortedBy { it.nextDue() }
        val items = db.items(s.id)
        val study = db.studyFor(s.id)
        return Summary(
            s, Attendance.percent(s), below(c, s), tasks, items.filter { it.fav }, items.size,
            db.assessments(s.id), study.sumOf { it.minutes },
            study.maxOfOrNull { it.start } ?: 0L,
            tasks.firstOrNull { (it.kind == "Exam" || it.kind == "Test") && it.nextDue() > now }
        )
    }

    fun below(c: Context, s: Subject) = s.held > 0 && s.attended * 100 < Attendance.target(c) * s.held

    private fun minutesNow() = Calendar.getInstance().let { it.get(Calendar.HOUR_OF_DAY) * 60 + it.get(Calendar.MINUTE) }

    private fun todaySlots(c: Context): List<Pair<Slot, Subject>> {
        val db = Db.get(c)
        val subjects = db.subjects().associateBy { it.id }
        val today = Calendar.getInstance().get(Calendar.DAY_OF_WEEK)
        return db.slots().filter { it.day == today }.sortedBy { it.start }
            .mapNotNull { slot -> subjects[slot.subjectId]?.let { slot to it } }
    }

    fun currentClass(c: Context): Pair<Slot, Subject>? {
        val now = minutesNow()
        return todaySlots(c).firstOrNull { now >= it.first.start && now < it.first.end }
    }

    /** "Free until…" with the pending task that is due soonest. */
    fun gap(c: Context): Pair<String, Task>? {
        if (currentClass(c) != null) return null
        val next = todaySlots(c).firstOrNull { it.first.start > minutesNow() } ?: return null
        val free = next.first.start - minutesNow()
        if (free < 20) return null
        // The soonest task that fits the gap; one without an estimate is offered when none is known to fit
        val pending = TaskDb.get(c).all().filter { !it.done }.sortedBy { it.nextDue() }
        val task = pending.firstOrNull { Estimate.of(c, it.id) in 1..free }
            ?: pending.firstOrNull { Estimate.of(c, it.id) == 0 } ?: return null
        val takes = Estimate.of(c, task.id).let { if (it > 0) " (about $it min)" else "" }
        return "Free for $free min until ${next.second.name}: ${task.title}$takes" to task
    }

    /** Things worth doing, drawn from marks, study time, attendance, exams and screen time. */
    fun insights(c: Context): List<Insight> {
        val now = System.currentTimeMillis()
        val out = mutableListOf<Insight>()
        Db.get(c).subjects().forEach { s ->
            val sum = summary(c, s)
            val exam = sum.nextExam?.takeIf { it.nextDue() - now < 7 * DAY }
            val idle = if (sum.lastStudied == 0L) -1 else ((now - sum.lastStudied) / DAY).toInt()
            val weak = sum.weak.firstOrNull()
            if (weak != null && (idle < 0 || idle >= 7)) {
                val since = if (idle < 0) "no study logged" else "no study in $idle days"
                out.add(Insight("${s.name}: ${(weak.score * 100 / weak.max).toInt()}% in ${weak.name}, $since", s.id, "weak", study = true))
            }
            if (sum.belowTarget) out.add(Insight("${s.name}: attendance ${sum.attendance}, don't skip", s.id, "attendance"))
            if (exam != null) {
                out.add(Insight("${s.name} ${exam.kind.lowercase()}: ${Dash.label(exam.nextDue(), now)}, ${sum.important.size} IMP files", s.id, "exam"))
            }
        }
        if (ScreenTime.allowed(c) && out.any { it.text.contains(" exam:") || it.text.contains(" test:") }) {
            val top = ScreenTime.usage(c, ScreenTime.dayStart(0), now).filterKeys { it != c.packageName }
                .maxByOrNull { it.value }
            if (top != null && top.value > 3_600_000L) {
                val name = MyApps.entry(c, top.key)?.label ?: top.key
                out.add(Insight("Test ahead: $name has taken ${ScreenTime.text(top.value)} today", 0L, "screen"))
            }
        }
        return out.filter { !Snooze.on(c, it) }
    }
}

/** The file of each subject that was opened last. */
object Recent {
    private fun prefs(c: Context) = c.getSharedPreferences("recent", Context.MODE_PRIVATE)
    fun set(c: Context, subject: Long, item: Long) = prefs(c).edit().putLong("s_$subject", item).apply()
    fun item(c: Context, subject: Long): Item? {
        val items = Db.get(c).items(subject)
        val last = prefs(c).getLong("s_$subject", 0L)
        return items.find { it.id == last } ?: items.maxByOrNull { it.id }
    }
}

/** Items the user sent to the home screen. */
object Pins {
    private fun prefs(c: Context) = c.getSharedPreferences("pins", Context.MODE_PRIVATE)
    fun ids(c: Context): Set<String> = prefs(c).getStringSet("items", emptySet()).orEmpty().toSet()
    fun toggle(c: Context, id: Long) =
        prefs(c).edit().putStringSet("items", ids(c).let { if ("$id" in it) it - "$id" else it + "$id" }).apply()
}

/** What tapping a suggestion does: act on it, or put it aside for a while. */
fun androidx.appcompat.app.AppCompatActivity.follow(insight: Insight, onSnooze: () -> Unit = {}) {
    fun open(target: Class<*>) = startActivity(android.content.Intent(this, target).putExtra("id", insight.subjectId))
    val items = mutableListOf<Pair<String, () -> Unit>>()
    if (insight.study && !StudyTimer.running(this)) items.add("Start Pomodoro 25 / 5" to {
        Pomodoro.start(this, insight.subjectId, 25, 5)
        open(TimerActivity::class.java)
    })
    items.add("Open" to { open(if (insight.subjectId == 0L) ScreenTimeActivity::class.java else SubjectActivity::class.java) })
    listOf("Hide for a day" to 1, "Hide for a week" to 7).forEach { (label, days) ->
        items.add(label to { Snooze.set(this, insight, days); onSnooze() })
    }
    menuSheet(insight.text, items)
}

/** About how many minutes a task takes; 0 when not said. */
object Estimate {
    private fun prefs(c: Context) = c.getSharedPreferences("estimates", Context.MODE_PRIVATE)
    fun of(c: Context, task: Long) = prefs(c).getInt("t_$task", 0)
    fun set(c: Context, task: Long, minutes: Int) = prefs(c).edit().putInt("t_$task", minutes).apply()
}