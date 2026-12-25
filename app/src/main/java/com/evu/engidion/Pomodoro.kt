package com.evu.engidion

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat

/**
 * Work and break rounds on top of the study timer. Each work round is saved against its subject.
 * Every fourth break is three times longer.
 */
object Pomodoro {
    const val NEXT = "com.evu.engidion.POMODORO_NEXT"
    const val END = "com.evu.engidion.POMODORO_END"
    private const val NOTE = 880_004

    private fun prefs(c: Context) = c.getSharedPreferences("pomodoro", Context.MODE_PRIVATE)

    class State(val subject: Long, val work: Int, val rest: Int, val round: Int, val breakUntil: Long)

    fun state(c: Context): State? {
        val p = prefs(c)
        val subject = p.getLong("subject", 0L)
        return if (subject == 0L) null
        else State(subject, p.getInt("work", 25), p.getInt("rest", 5), p.getInt("round", 1), p.getLong("break_until", 0L))
    }

    fun onBreak(c: Context) = (state(c)?.breakUntil ?: 0L) > 0L

    fun start(c: Context, subject: Long, work: Int, rest: Int, round: Int = 1) {
        StudyTimer.begin(c, subject, work)
        prefs(c).edit().putLong("subject", subject).putInt("work", work).putInt("rest", rest)
            .putInt("round", round).putLong("break_until", 0L).apply()
    }

    private fun pending(c: Context, action: String, code: Int) = PendingIntent.getBroadcast(
        c, code, Intent(c, StudyReceiver::class.java).setAction(action),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    fun clear(c: Context) {
        (c.getSystemService(Context.ALARM_SERVICE) as AlarmManager).cancel(pending(c, NEXT, 880_004))
        prefs(c).edit().clear().apply()
        NotificationManagerCompat.from(c).cancel(NOTE)
    }

    /** Called once a work round has been saved. */
    fun rest(c: Context, state: State) {
        val minutes = if (state.round % 4 == 0) state.rest * 3 else state.rest
        val until = System.currentTimeMillis() + minutes * 60_000L
        prefs(c).edit().putLong("subject", state.subject).putInt("work", state.work).putInt("rest", state.rest)
            .putInt("round", state.round).putLong("break_until", until).apply()
        alarm(c, until)
        notify(c, "Break: $minutes min", "Round ${state.round} saved", until)
    }

    /** The break is over: the next work round starts. */
    fun next(c: Context) {
        val s = state(c) ?: return
        if (s.breakUntil == 0L || Db.get(c).subject(s.subject) == null) return
        start(c, s.subject, s.work, s.rest, s.round + 1)
        notify(c, "Back to work", "Round ${s.round + 1}", 0L)
    }

    /** After a restart. A break that ran out long ago is simply dropped. */
    fun reschedule(c: Context) {
        val s = state(c) ?: return
        if (s.breakUntil == 0L) return
        if (s.breakUntil > System.currentTimeMillis()) alarm(c, s.breakUntil) else clear(c)
    }

    private fun alarm(c: Context, at: Long) {
        val alarms = c.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val intent = pending(c, NEXT, 880_004)
        if (Reminders.canBeExact(c)) alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, intent)
        else alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, intent)
    }

    private fun notify(c: Context, title: String, text: String, countTo: Long) {
        val manager = NotificationManagerCompat.from(c)
        if (!manager.areNotificationsEnabled()) return
        if (android.os.Build.VERSION.SDK_INT >= 26) {
            manager.createNotificationChannel(NotificationChannel("study", "Study timer", NotificationManager.IMPORTANCE_HIGH))
        }
        val builder = NotificationCompat.Builder(c, "study")
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle(title)
            .setContentText(text)
            .addAction(0, "End Pomodoro", pending(c, END, 880_005))
        if (countTo > 0) builder.setWhen(countTo).setUsesChronometer(true).setChronometerCountDown(true).setOngoing(true)
        else builder.setAutoCancel(true)
        @Suppress("MissingPermission")
        manager.notify(NOTE, builder.build())
    }
}