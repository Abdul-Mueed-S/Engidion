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

    private val adapter = RowAdapter({}, {})

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setupList("Weekly review", adapter)
    }

    override fun onResume() {
        super.onResume()
        build()
    }

    private fun build() {
        val db = Db.get(this)
        val start = WeeklyReview.weekStart()
        val end = start + 7L * 24 * 3600 * 1000
        val now = System.currentTimeMillis()
        findViewById<MaterialToolbar>(R.id.toolbar).subtitle =
            "${android.text.format.DateFormat.format("d MMM", start)} – ${android.text.format.DateFormat.format("d MMM", end - 1)}"

        val rows = mutableListOf<Row>()
        fun add(title: String, detail: String, badge: String, section: String?, flag: Boolean = false) =
            rows.add(Row(title, detail, badge, grouped = true, section = section, trailing = Trailing.NONE, important = flag))

        // Attendance
        val target = Attendance.target(this)
        val subjects = db.subjects()
        var first = true
        subjects.forEach { s ->
            val week = db.log(s.id).filter { it.time in start until end }
            if (week.isNotEmpty() || (s.held > 0 && s.attended * 100 < target * s.held)) {
                val low = s.held > 0 && s.attended * 100 < target * s.held
                add(
                    s.name,
                    (if (week.isNotEmpty()) "${week.count { it.present }} of ${week.size} classes attended  ·  " else "") +
                            "overall ${Attendance.percent(s)}" + if (low) "  ·  below $target%" else "",
                    if (low) "!" else "✓", if (first) "Attendance" else null, low
                )
                first = false
            }
        }
        val open = db.pending().size
        if (open > 0) add("$open unregistered", "Classes waiting for present or absent", "?", if (first) "Attendance" else null, true)

        // Tasks
        val taskDb = TaskDb.get(this)
        val tasks = taskDb.all()
        val weekTasks = tasks.filter { it.due in start until end || (it.every > 0 && it.nextDue() in start until end) }
        val late = tasks.count { !it.done && it.every == 0 && it.due < now }
        add(
            "${weekTasks.count { it.done }} of ${weekTasks.size} finished",
            "Tasks due this week" + if (late > 0) "  ·  $late overdue" else "",
            "✓", "Tasks", late > 0
        )
        val ahead = tasks.filter { !it.done && it.kind.isNotEmpty() && it.nextDue() in end until end + 7L * 24 * 3600 * 1000 }
        if (ahead.isNotEmpty()) {
            add("Next week", ahead.sortedBy { it.nextDue() }.take(3).joinToString(" · ") { "${it.title} (${it.kind.lowercase()})" }, "→", null)
        }

        // Study
        val sessions = db.studySince(start)
        val total = sessions.sumOf { it.minutes }
        if (total > 0) {
            val best = sessions.groupBy { it.subjectId }.maxByOrNull { e -> e.value.sumOf { it.minutes } }
            val name = best?.let { db.subject(it.key)?.name }
            add("${total / 60} h ${total % 60} min studied", name?.let { "Most time: $it" } ?: "", "⏱", "Study")
        } else {
            add("No study time logged", "Try the study timer", "⏱", "Study")
        }

        // Library
        val added = db.everyItem().filter { it.added >= start }
        add("${added.size} file(s) added", added.map { it.subject }.distinct().take(3).joinToString(" · "), "+", "Library")

        adapter.submit(rows)
    }
}