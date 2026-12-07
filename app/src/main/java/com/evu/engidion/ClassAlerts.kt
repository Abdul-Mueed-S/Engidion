package com.evu.engidion

import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import java.util.Calendar

/** Asks "Did you attend?" when a class from the timetable ends. */
object ClassAlerts {
    const val END = "com.evu.engidion.CLASS_END"
    const val MARK = "com.evu.engidion.CLASS_MARK"
    const val LATER = "com.evu.engidion.CLASS_LATER"
    const val WEEKLY = "com.evu.engidion.WEEKLY"
    private const val BASE = 700_000
    private const val FLAGS = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE

    private fun prefs(c: Context) = c.getSharedPreferences("settings", Context.MODE_PRIVATE)

    fun enabled(c: Context) = prefs(c).getBoolean("class_alerts", true)

    fun setEnabled(c: Context, on: Boolean) {
        prefs(c).edit().putBoolean("class_alerts", on).apply()
        rescheduleAll(c)
    }

    private fun alarms(c: Context) = c.getSystemService(Context.ALARM_SERVICE) as AlarmManager

    private fun pending(
        c: Context, action: String, slot: Long, subject: Long = 0L,
        present: Boolean = false, time: Long = 0L
    ) = PendingIntent.getBroadcast(
        c,
        BASE + slot.toInt() * 4 + when {
            action == END -> 0
            action == LATER -> 3
            present -> 1
            else -> 2
        },
        Intent(c, ClassReceiver::class.java).setAction(action)
            .putExtra("slot", slot).putExtra("subject", subject)
            .putExtra("present", present).putExtra("time", time),
        FLAGS
    )

    /** The next time a class of [slot] ends, after [after]. */
    fun nextEnd(slot: Slot, after: Long): Long {
        val c = Calendar.getInstance().apply {
            timeInMillis = after
            set(Calendar.HOUR_OF_DAY, slot.end / 60)
            set(Calendar.MINUTE, slot.end % 60)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        var guard = 0
        while ((c.get(Calendar.DAY_OF_WEEK) != slot.day || c.timeInMillis <= after) && guard++ < 8) {
            c.add(Calendar.DATE, 1)
        }
        return c.timeInMillis
    }

    /** Sets one alarm per class of the current semester. Old alarms are cleared first. */
    fun rescheduleAll(context: Context) {
        val db = Db.get(context)
        val known = prefs(context).getStringSet("class_alarm_ids", emptySet()).orEmpty()
        known.mapNotNull { it.toLongOrNull() }.forEach { alarms(context).cancel(pending(context, END, it)) }
        val slots = db.slots()
        slots.forEach { alarms(context).cancel(pending(context, END, it.id)) }
        val chosen = if (enabled(context)) {
            val subjects = db.subjects().map { it.id }.toSet()
            slots.filter { it.subjectId in subjects }
        } else {
            emptyList()
        }
        val now = System.currentTimeMillis()
        chosen.forEach { slot ->
            val at = nextEnd(slot, now)
            val intent = pending(context, END, slot.id, slot.subjectId)
            if (Reminders.canBeExact(context)) {
                alarms(context).setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, intent)
            } else {
                alarms(context).setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, intent)
            }
        }
        prefs(context).edit()
            .putStringSet("class_alarm_ids", chosen.map { "${it.id}" }.toSet()).apply()
    }

    @SuppressLint("MissingPermission")
    fun ask(context: Context, subject: Subject, slot: Long, time: Long) {
        val manager = NotificationManagerCompat.from(context)
        if (!manager.areNotificationsEnabled()) return
        if (Build.VERSION.SDK_INT >= 26) {
            manager.createNotificationChannel(
                NotificationChannel("classes", "Class attendance", NotificationManager.IMPORTANCE_HIGH)
            )
        }
        val open = PendingIntent.getActivity(
            context, 0, Intent(context, AttendanceActivity::class.java), FLAGS
        )
        val notification = NotificationCompat.Builder(context, "classes")
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle("Did you attend ${subject.name}?")
            .setContentText("Your class has just ended. Later keeps it under Unregistered.")
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(open)
            .setAutoCancel(true)
            .addAction(0, "Present", pending(context, MARK, slot, subject.id, true, time))
            .addAction(0, "Absent", pending(context, MARK, slot, subject.id, false, time))
            .addAction(0, "Later", pending(context, LATER, slot, subject.id, false, time))
            .build()
        manager.notify(BASE + slot.toInt(), notification)
    }

    fun stop(context: Context, slot: Long) {
        NotificationManagerCompat.from(context).cancel(BASE + slot.toInt())
    }
}

class ClassReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val slot = intent.getLongExtra("slot", 0L)
        val db = Db.get(context)
        when (intent.action) {
            ClassAlerts.END -> {
                val now = System.currentTimeMillis()
                db.subjects().find { it.id == intent.getLongExtra("subject", 0L) }?.let {
                    // Stays under Unregistered until the user answers
                    db.addPending(it.id, now)
                    ClassAlerts.ask(context, it, slot, now)
                }
                // Sets next week's alarm
                ClassAlerts.rescheduleAll(context)
            }
            ClassAlerts.MARK -> {
                val id = intent.getLongExtra("subject", 0L)
                val time = intent.getLongExtra("time", 0L)
                if (db.subject(id) != null) {
                    db.markAt(
                        id, intent.getBooleanExtra("present", false),
                        if (time > 0) time else System.currentTimeMillis()
                    )
                    db.deletePendingFor(id, time)
                    AttendanceWidget.refresh(context)
                }
                ClassAlerts.stop(context, slot)
            }
            ClassAlerts.LATER -> ClassAlerts.stop(context, slot)
        }
    }
}