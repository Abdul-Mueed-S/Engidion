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
    const val START = "com.evu.engidion.CLASS_START"
    const val CANCEL = "com.evu.engidion.CLASS_CANCEL"
    const val ADD = "com.evu.engidion.CLASS_ADD"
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
        BASE + slot.toInt() * 8 + when {
            action == END -> 0
            action == LATER -> 3
            action == START -> 4
            action == CANCEL -> 5
            action == ADD -> if (present) 6 else 7
            present -> 1
            else -> 2
        },
        Intent(c, ClassReceiver::class.java).setAction(action)
            .putExtra("slot", slot).putExtra("subject", subject)
            .putExtra("present", present).putExtra("time", time),
        FLAGS
    )

    /** The next time a class of [slot] ends, after [after]. */
    fun nextEnd(slot: Slot, after: Long) = nextAt(slot, slot.end, after)

    /** The next time the clock shows [minutes] after midnight on the day of [slot], after [after]. */
    fun nextAt(slot: Slot, minutes: Int, after: Long): Long {
        val c = Calendar.getInstance().apply {
            timeInMillis = after
            set(Calendar.HOUR_OF_DAY, minutes / 60)
            set(Calendar.MINUTE, minutes % 60)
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
        known.mapNotNull { it.toLongOrNull() }.forEach {
            alarms(context).cancel(pending(context, END, it)); alarms(context).cancel(pending(context, START, it))
        }
        val slots = db.slots()
        slots.forEach { alarms(context).cancel(pending(context, END, it.id)); alarms(context).cancel(pending(context, START, it.id)) }
        val chosen = if (enabled(context) || FocusHome.auto(context) || Rules.usesClass(context)) {
            val subjects = db.subjects().map { it.id }.toSet()
            slots.filter { it.subjectId in subjects }
        } else {
            emptyList()
        }
        val now = System.currentTimeMillis()
        chosen.forEach { slot ->
            fun set(kind: String, at: Long) {
                val intent = pending(context, kind, slot.id, slot.subjectId, time = at)
                if (Reminders.canBeExact(context)) {
                    alarms(context).setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, intent)
                } else {
                    alarms(context).setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, intent)
                }
            }
            set(END, nextEnd(slot, now))
            set(START, nextAt(slot, slot.start, now))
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
            .setContentText("Your class has just ended. Swipe away to answer later under Unregistered.")
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(open)
            .setAutoCancel(true)
            .addAction(0, "Present", pending(context, MARK, slot, subject.id, true, time))
            .addAction(0, "Absent", pending(context, MARK, slot, subject.id, false, time))
            .addAction(0, "Cancelled", pending(context, CANCEL, slot, subject.id, false, time))
            .build()
        manager.notify(BASE + slot.toInt(), notification)
    }

    // ---- classes that did not happen. Remembered by subject and day so the end-of-class question skips them.
    private fun dayKey(subject: Long, time: Long): String {
        val c = Calendar.getInstance().apply { timeInMillis = time }
        return "$subject:${c.get(Calendar.YEAR)}:${c.get(Calendar.DAY_OF_YEAR)}"
    }

    fun markCancelled(c: Context, subject: Long, time: Long) {
        val set = prefs(c).getStringSet("class_cancelled", emptySet()).orEmpty().toMutableSet()
        if (set.size > 60) set.clear()
        set.add(dayKey(subject, time))
        prefs(c).edit().putStringSet("class_cancelled", set).apply()
    }

    fun isCancelled(c: Context, subject: Long, time: Long) =
        dayKey(subject, time) in prefs(c).getStringSet("class_cancelled", emptySet()).orEmpty()

    private fun channel(context: Context): NotificationManagerCompat? {
        val manager = NotificationManagerCompat.from(context)
        if (!manager.areNotificationsEnabled()) return null
        if (Build.VERSION.SDK_INT >= 26) {
            manager.createNotificationChannel(NotificationChannel("classes", "Class attendance", NotificationManager.IMPORTANCE_HIGH))
        }
        return manager
    }

    /** When a class starts: present, absent or cancelled. Unanswered classes wait under Unregistered. */
    @SuppressLint("MissingPermission")
    fun askStart(context: Context, subject: Subject, slot: Long, time: Long) {
        val manager = channel(context) ?: return
        val open = PendingIntent.getActivity(context, 0, Intent(context, AttendanceActivity::class.java), FLAGS)
        val notification = NotificationCompat.Builder(context, "classes")
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle("${subject.name} is starting")
            .setContentText("Are you attending? Unanswered classes wait under Unregistered.")
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(open)
            .setAutoCancel(true)
            .addAction(0, "Present", pending(context, MARK, slot, subject.id, true, time))
            .addAction(0, "Absent", pending(context, MARK, slot, subject.id, false, time))
            .addAction(0, "Cancelled", pending(context, CANCEL, slot, subject.id, false, time))
            .build()
        manager.notify(BASE + slot.toInt(), notification)
    }

    /** Offered right after an answer, for a day with two classes of the same subject. */
    @SuppressLint("MissingPermission")
    fun askMore(context: Context, subject: Subject, slot: Long, present: Boolean) {
        val manager = channel(context) ?: return
        val notification = NotificationCompat.Builder(context, "classes")
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle("Marked ${if (present) "present" else "absent"} for ${subject.name}")
            .setContentText("Two classes today? Add another.")
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setTimeoutAfter(120_000)
            .setAutoCancel(true)
            .addAction(0, "+ Present", pending(context, ADD, slot, subject.id, true))
            .addAction(0, "+ Absent", pending(context, ADD, slot, subject.id, false))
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
            ClassAlerts.START -> {
                val at = intent.getLongExtra("time", 0L).takeIf { it > 0 } ?: System.currentTimeMillis()
                val subject = db.subjects().find { it.id == intent.getLongExtra("subject", 0L) }
                val s = db.slots().find { it.id == slot }
                if (subject != null) {
                    Rules.run(context, "class_start", subject.id)
                    if (s != null) FocusHome.begin(context, "class", at + (s.end - s.start) * 60_000L)
                    if (ClassAlerts.enabled(context)) {
                        db.addPending(subject.id, at)
                        ClassAlerts.askStart(context, subject, slot, at)
                    }
                }
                ClassAlerts.rescheduleAll(context)
            }
            ClassAlerts.END -> {
                val end = intent.getLongExtra("time", 0L).takeIf { it > 0 } ?: System.currentTimeMillis()
                val subject = db.subjects().find { it.id == intent.getLongExtra("subject", 0L) }
                val s = db.slots().find { it.id == slot }
                FocusHome.finish(context, "class")
                if (subject != null) Rules.run(context, "class_end", subject.id)
                if (subject != null && s != null && ClassAlerts.enabled(context)) {
                    val length = (s.end - s.start) * 60_000L
                    val from = end - length - 5 * 60_000L
                    val open = db.pending().firstOrNull { it.subjectId == subject.id && it.time >= from }
                    when {
                        // Still unanswered: ask again
                        open != null -> ClassAlerts.ask(context, subject, slot, open.time)
                        // Never asked at the start, and not cancelled or answered: ask now
                        !ClassAlerts.isCancelled(context, subject.id, end) && db.log(subject.id).none { it.time >= from } -> {
                            db.addPending(subject.id, end - length)
                            ClassAlerts.ask(context, subject, slot, end - length)
                        }
                    }
                }
                ClassAlerts.rescheduleAll(context)
            }
            ClassAlerts.MARK -> {
                val id = intent.getLongExtra("subject", 0L)
                val time = intent.getLongExtra("time", 0L)
                val present = intent.getBooleanExtra("present", false)
                val subject = db.subject(id)
                if (subject != null) {
                    db.markAt(id, present, if (time > 0) time else System.currentTimeMillis())
                    db.deletePendingFor(id, time)
                    AttendanceWidget.refresh(context)
                    ClassAlerts.askMore(context, subject, slot, present)
                } else ClassAlerts.stop(context, slot)
            }
            ClassAlerts.ADD -> {
                val id = intent.getLongExtra("subject", 0L)
                if (db.subject(id) != null) {
                    db.markAt(id, intent.getBooleanExtra("present", false), System.currentTimeMillis())
                    AttendanceWidget.refresh(context)
                }
                ClassAlerts.stop(context, slot)
            }
            ClassAlerts.CANCEL -> {
                val id = intent.getLongExtra("subject", 0L)
                val time = intent.getLongExtra("time", 0L)
                db.deletePendingFor(id, time)
                ClassAlerts.markCancelled(context, id, if (time > 0) time else System.currentTimeMillis())
                ClassAlerts.stop(context, slot)
            }
            ClassAlerts.LATER -> ClassAlerts.stop(context, slot)
        }
    }
}