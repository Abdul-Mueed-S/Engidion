package com.evu.engidion

import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.google.android.material.appbar.MaterialToolbar
import java.util.Calendar

/** Every Sunday at 18:00 Engidion shows how the week went. */
object WeeklyReview {
    private fun prefs(c: Context) = c.getSharedPreferences("settings", Context.MODE_PRIVATE)

    fun enabled(c: Context) = prefs(c).getBoolean("weekly_review", true)

    fun setEnabled(c: Context, on: Boolean) {
        prefs(c).edit().putBoolean("weekly_review", on).apply()
        schedule(c)
    }

    private fun pending(c: Context) = PendingIntent.getBroadcast(
        c, 880_002, Intent(c, WeeklyReceiver::class.java),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    /** Start of the week (Monday) that contains [time]. */
    fun weekStart(time: Long = System.currentTimeMillis()): Long = Calendar.getInstance().apply {
        timeInMillis = time
        firstDayOfWeek = Calendar.MONDAY
        set(Calendar.DAY_OF_WEEK, Calendar.MONDAY)
        set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        if (timeInMillis > time) add(Calendar.DATE, -7)
    }.timeInMillis

    fun schedule(c: Context) {
        val alarms = c.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        alarms.cancel(pending(c))
        if (!enabled(c)) return
        val next = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 18); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
            while (get(Calendar.DAY_OF_WEEK) != Calendar.SUNDAY || timeInMillis <= System.currentTimeMillis()) add(Calendar.DATE, 1)
        }.timeInMillis
        if (Reminders.canBeExact(c)) alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, pending(c))
        else alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, pending(c))
    }
}

class WeeklyReceiver : BroadcastReceiver() {
    @SuppressLint("MissingPermission")
    override fun onReceive(context: Context, intent: Intent) {
        WeeklyReview.schedule(context)
        val manager = NotificationManagerCompat.from(context)
        if (!manager.areNotificationsEnabled()) return
        if (android.os.Build.VERSION.SDK_INT >= 26) {
            manager.createNotificationChannel(
                NotificationChannel("weekly", "Weekly review", NotificationManager.IMPORTANCE_DEFAULT)
            )
        }
        val open = PendingIntent.getActivity(
            context, 0, Intent(context, WeeklyActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        manager.notify(
            880_002,
            NotificationCompat.Builder(context, "weekly")
                .setSmallIcon(R.drawable.ic_stat)
                .setContentTitle("Your week in Engidion")
                .setContentText("See attendance, tasks and study time")
                .setContentIntent(open)
                .setAutoCancel(true)
                .build()
        )
    }
}

class WeeklyActivity : AppCompatActivity() {

    private lateinit var board: DashBoard
    private var used: Map<String, Long> = emptyMap()

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        board = DashBoard(this)
    }

    override fun onResume() {
        super.onResume()
        build()
        val app = applicationContext
        kotlin.concurrent.thread {
            if (!ScreenTime.allowed(app)) return@thread
            val found = ScreenTime.usage(app, WeeklyReview.weekStart(), System.currentTimeMillis())
            runOnUiThread { if (!isDestroyed) { used = found; build() } }
        }
    }

    private fun go(target: Class<*>): () -> Unit = { startActivity(Intent(this, target)) }

    private fun build() {
        val db = Db.get(this)
        val start = WeeklyReview.weekStart()
        val end = start + 7L * Dash.DAY
        val now = System.currentTimeMillis()
        findViewById<MaterialToolbar>(R.id.toolbar).apply {
            title = "Weekly review"
            subtitle = "${android.text.format.DateFormat.format("d MMM", start)} – " +
                    android.text.format.DateFormat.format("d MMM", end - 1)
        }
        board.clear()

        // Attendance this week
        val target = Attendance.target(this)
        val subjects = db.subjects()
        val lines = subjects.mapNotNull { s ->
            val week = db.log(s.id).filter { it.time in start until end }
            val low = s.held > 0 && s.attended * 100 < target * s.held
            if (week.isEmpty() && !low) null
            else DashLine(
                s.name,
                (if (week.isNotEmpty()) "${week.count { it.present }}/${week.size}  ·  " else "") + Attendance.percent(s),
                low
            )
        }
        val open = db.pending().size
        board.card(
            "ATTENDANCE", "${lines.count { it.hot }} low",
            (if (open > 0) listOf(DashLine("$open unregistered", "present or absent?", true)) else emptyList()) + lines,
            "No classes marked this week", onClick = go(AttendanceActivity::class.java)
        )

        // Tasks this week
        val tasks = TaskDb.get(this).all()
        val weekTasks = tasks.filter { it.due in start until end || (it.every > 0 && it.nextDue() in start until end) }
        val late = tasks.filter { !it.done && it.every == 0 && it.due < now }
        board.card(
            "TASKS", "${weekTasks.count { it.done }}/${weekTasks.size}",
            late.map { DashLine(it.title, "Overdue", true) } +
                    weekTasks.filter { !it.done && it.due >= now }.map { Dash.line(it, now) },
            "No tasks this week", onClick = go(TasksActivity::class.java)
        )

        // Tests and submissions next week
        val next = end + 7L * Dash.DAY
        val ahead = tasks.filter { !it.done && it.kind.isNotEmpty() && it.nextDue() in now until next }
            .sortedBy { it.nextDue() }
        board.card(
            "COMING UP", "${ahead.size}",
            ahead.map { DashLine("${it.title} (${it.kind.lowercase()})", Dash.label(it.nextDue(), now), Dash.isHot(it.nextDue(), now)) },
            "No tests or submissions ahead", onClick = go(TasksActivity::class.java)
        )

        // Study
        val sessions = db.studySince(start)
        val total = sessions.sumOf { it.minutes }
        board.card(
            "STUDY", "${total / 60} h ${total % 60} m",
            sessions.groupBy { it.subjectId }.entries
                .sortedByDescending { e -> e.value.sumOf { it.minutes } }
                .mapNotNull { e -> db.subject(e.key)?.let { DashLine(it.name, "${e.value.sumOf { s -> s.minutes }} min") } },
            "No study time logged", onClick = go(StudyActivity::class.java)
        )

        // Screen time beside study time
        if (ScreenTime.allowed(this)) {
            board.card(
                "SCREEN TIME", ScreenTime.text(used.values.sum()),
                used.entries.sortedByDescending { it.value }
                    .map { DashLine(MyApps.entry(this, it.key)?.label ?: it.key, ScreenTime.text(it.value)) },
                "No screen time yet", onClick = go(ScreenTimeActivity::class.java)
            )
        }

        // Library
        val added = db.everyItem().filter { it.added >= start }
        board.card(
            "LIBRARY", "${added.size}",
            added.groupBy { it.subject }.entries.sortedByDescending { it.value.size }
                .map { DashLine(it.key, "${it.value.size} added") },
            "Nothing added this week"
        )

        // Term work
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