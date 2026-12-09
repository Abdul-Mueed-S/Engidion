package com.evu.engidion

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import java.util.Calendar

/** The running session is kept in preferences, so it survives leaving the app. */
object StudyTimer {
    private fun prefs(c: Context) = c.getSharedPreferences("study", Context.MODE_PRIVATE)

    fun subject(c: Context) = prefs(c).getLong("subject", 0L)
    fun start(c: Context) = prefs(c).getLong("start", 0L)
    fun planned(c: Context) = prefs(c).getInt("planned", 0)
    fun running(c: Context) = subject(c) != 0L

    private fun alarms(c: Context) = c.getSystemService(Context.ALARM_SERVICE) as AlarmManager

    private fun pending(c: Context) = PendingIntent.getBroadcast(
        c, 880_001, Intent(c, StudyReceiver::class.java),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    private const val LIVE_ID = 880_001
    const val STOP = "com.evu.engidion.STUDY_STOP"
    const val DISCARD = "com.evu.engidion.STUDY_DISCARD"

    fun liveEnabled(c: Context) =
        c.getSharedPreferences("settings", Context.MODE_PRIVATE).getBoolean("timer_notify", true)

    fun setLiveEnabled(c: Context, on: Boolean) {
        c.getSharedPreferences("settings", Context.MODE_PRIVATE).edit().putBoolean("timer_notify", on).apply()
        if (on) showLive(c) else NotificationManagerCompat.from(c).cancel(LIVE_ID)
    }

    private fun action(c: Context, name: String, code: Int) = PendingIntent.getBroadcast(
        c, code, Intent(c, StudyReceiver::class.java).setAction(name),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    /**
     * An ongoing notification that counts down (or up) on its own, with Stop and Discard buttons.
     * It shows on the lock screen. On phones with live updates it is requested as one, which
     * is what puts a running timer on the always-on display.
     */
    fun showLive(c: Context) {
        if (!running(c) || !liveEnabled(c)) return
        val manager = NotificationManagerCompat.from(c)
        if (!manager.areNotificationsEnabled()) return
        if (android.os.Build.VERSION.SDK_INT >= 26) {
            manager.createNotificationChannel(
                NotificationChannel("study_live", "Running study timer", NotificationManager.IMPORTANCE_LOW)
                    .apply { setShowBadge(false) }
            )
        }
        val planned = planned(c)
        val name = Db.get(c).subject(subject(c))?.name ?: "Studying"
        val open = PendingIntent.getActivity(
            c, 0, Intent(c, TimerActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val builder = NotificationCompat.Builder(c, "study_live")
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle(name)
            .setContentText(if (planned > 0) "Study session, time left" else "Stopwatch")
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_STOPWATCH)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setShowWhen(true)
            .setUsesChronometer(true)
            .addAction(0, "Stop and save", action(c, STOP, 880_002))
            .addAction(0, "Discard", action(c, DISCARD, 880_003))
            .addExtras(android.os.Bundle().apply { putBoolean("android.requestPromotedOngoing", true) })
        if (planned > 0) {
            builder.setWhen(start(c) + planned * 60_000L).setChronometerCountDown(true)
        } else {
            builder.setWhen(start(c))
        }
        @Suppress("MissingPermission")
        manager.notify(LIVE_ID, builder.build())
    }

    fun begin(c: Context, subject: Long, minutes: Int) {
        val now = System.currentTimeMillis()
        prefs(c).edit().putLong("subject", subject).putLong("start", now).putInt("planned", minutes).apply()
        if (minutes > 0) {
            val at = now + minutes * 60_000L
            if (Reminders.canBeExact(c)) alarms(c).setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending(c))
            else alarms(c).setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending(c))
        }
        showLive(c)
    }

    /** Ends the session. Saves the time studied unless [save] is false. Returns the minutes saved. */
    fun finish(c: Context, save: Boolean): Int {
        val id = subject(c)
        if (id == 0L) return 0
        val start = start(c)
        val planned = planned(c)
        var minutes = ((System.currentTimeMillis() - start) / 60_000L).toInt()
        if (planned > 0) minutes = minOf(minutes, planned)
        alarms(c).cancel(pending(c))
        prefs(c).edit().clear().apply()
        NotificationManagerCompat.from(c).cancel(880_001)
        if (save && minutes >= 1) {
            Db.get(c).addStudy(id, start, minutes)
            return minutes
        }
        return 0
    }
}

class StudyReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        // Buttons of the running notification
        if (intent.action == StudyTimer.STOP || intent.action == StudyTimer.DISCARD) {
            val saved = StudyTimer.finish(context, intent.action == StudyTimer.STOP)
            android.widget.Toast.makeText(
                context, if (saved > 0) "Saved $saved min" else "Session ended", android.widget.Toast.LENGTH_SHORT
            ).show()
            return
        }
        // The planned time is up: save the session and say so
        val finishedName = Db.get(context).subject(StudyTimer.subject(context))?.name
        StudyTimer.finish(context, true)
        val manager = NotificationManagerCompat.from(context)
        if (!manager.areNotificationsEnabled()) return
        if (android.os.Build.VERSION.SDK_INT >= 26) {
            manager.createNotificationChannel(
                NotificationChannel("study", "Study timer", NotificationManager.IMPORTANCE_HIGH)
            )
        }
        val name = finishedName ?: "your subject"
        val open = PendingIntent.getActivity(
            context, 0, Intent(context, StudyActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        @Suppress("MissingPermission")
        manager.notify(
            880_001,
            NotificationCompat.Builder(context, "study")
                .setSmallIcon(R.drawable.ic_stat)
                .setContentTitle("Session finished")
                .setContentText("Time is up for $name. Take a short break.")
                .setContentIntent(open)
                .setAutoCancel(true)
                .build()
        )
    }
}

class StudyActivity : AppCompatActivity() {

    private val adapter = RowAdapter(::tap, ::tap)
    private val handler = Handler(Looper.getMainLooper())
    private var actions: List<() -> Unit> = emptyList()

    private val tick = object : Runnable {
        override fun run() {
            refresh()
            if (StudyTimer.running(this@StudyActivity)) handler.postDelayed(this, 1000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setupList("Study timer", adapter)
        // A session already running opens on its own full screen
        if (StudyTimer.running(this) && !expired()) startActivity(Intent(this, TimerActivity::class.java))
    }

    private fun expired(): Boolean {
        val planned = StudyTimer.planned(this)
        return planned > 0 && System.currentTimeMillis() >= StudyTimer.start(this) + planned * 60_000L
    }

    override fun onResume() {
        super.onResume()
        // A countdown that ended while the app was closed is saved now
        val planned = StudyTimer.planned(this)
        if (StudyTimer.running(this) && planned > 0 &&
            System.currentTimeMillis() >= StudyTimer.start(this) + planned * 60_000L
        ) {
            toast("Saved ${StudyTimer.finish(this, true)} min")
        }
        handler.post(tick)
    }

    override fun onPause() {
        super.onPause()
        handler.removeCallbacks(tick)
    }

    private fun clock(ms: Long): String {
        val s = (ms / 1000).coerceAtLeast(0)
        return "%d:%02d".format(s / 60, s % 60)
    }

    private fun refresh() {
        val db = Db.get(this)
        val subjects = db.subjects()
        val rows = mutableListOf<Row>()
        val todo = mutableListOf<() -> Unit>()

        if (StudyTimer.running(this)) {
            val s = db.subject(StudyTimer.subject(this))
            val elapsed = System.currentTimeMillis() - StudyTimer.start(this)
            val planned = StudyTimer.planned(this)
            val shown = if (planned > 0) "${clock(planned * 60_000L - elapsed)} left" else "${clock(elapsed)} elapsed"
            rows.add(
                Row(
                    s?.name ?: "Studying", shown, "⏱", section = "Running",
                    trailing = Trailing.CHEVRON
                )
            )
            todo.add { startActivity(Intent(this, TimerActivity::class.java)) }
        } else {
            subjects.forEachIndexed { i, s ->
                rows.add(
                    Row(
                        s.name, "Tap to start", s.name.take(2).uppercase(),
                        section = if (i == 0) "Start a session" else null, trailing = Trailing.CHEVRON,
                        color = s.color.takeIf { it != 0 }, icon = Icons.SUBJECT[s.icon]
                    )
                )
                todo.add {
                    menuSheet(
                        "${s.name} for",
                        listOf("25 minutes" to 25, "45 minutes" to 45, "60 minutes" to 60, "Stopwatch" to 0)
                            .map { (label, minutes) ->
                                label to {
                                    StudyTimer.begin(this, s.id, minutes)
                                    startActivity(Intent(this, TimerActivity::class.java))
                                }
                            },
                        icon = { Icons.TIMER }
                    )
                }
            }
        }

        // This week, per subject
        val week = Calendar.getInstance().apply {
            set(Calendar.DAY_OF_WEEK, Calendar.MONDAY)
            set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0)
            if (timeInMillis > System.currentTimeMillis()) add(Calendar.DATE, -7)
        }.timeInMillis
        val studied = db.studySince(week).groupBy { it.subjectId }
        val total = studied.values.sumOf { list -> list.sumOf { it.minutes } }
        subjects.filter { it.id in studied }.sortedByDescending { s -> studied.getValue(s.id).sumOf { it.minutes } }
            .forEachIndexed { i, s ->
                val minutes = studied.getValue(s.id).sumOf { it.minutes }
                rows.add(
                    Row(
                        s.name, "${minutes / 60} h ${minutes % 60} min", s.name.take(2).uppercase(),
                        trailing = Trailing.NONE,
                        section = if (i == 0) "This week  ·  ${total / 60} h ${total % 60} min" else null
                    )
                )
                todo.add {}
            }
        if (subjects.isEmpty()) {
            rows.add(Row("No subjects", "Add a subject first", "", trailing = Trailing.NONE))
            todo.add {}
        }
        actions = todo
        adapter.submit(rows)
    }

    private fun tap(position: Int) {
        actions.getOrNull(position)?.invoke()
    }
}