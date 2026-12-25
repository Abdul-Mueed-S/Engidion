package com.evu.engidion

import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.os.Build
import android.text.format.DateFormat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import java.util.Calendar

/** One step of a task's checklist. */
data class Step(val id: Long, val taskId: Long, val text: String, val done: Boolean)

data class Task(
    val id: Long, val title: String, val note: String, val subject: String,
    val due: Long, val lead: Int, val every: Int, val done: Boolean,
    val sem: Int = 0,   // 0 means "not set yet"
    val kind: String = ""   // "", "Submission" or "Test"
) {
    /** True when this task falls on the day that starts at [dayStart]. */
    fun fallsOn(dayStart: Long): Boolean {
        val end = dayStart + 24L * 3600 * 1000
        if (due in dayStart until end) return true
        if (every <= 0 || due >= end) return false
        val first = Calendar.getInstance().apply {
            timeInMillis = due
            set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        val days = Math.round((dayStart - first) / (24.0 * 3600 * 1000))
        return days >= 0 && days % every == 0L
    }

    /** First occurrence whose time minus [offset] is after [after]. */
    fun occurrence(after: Long, offset: Long = 0L): Long {
        val calendar = Calendar.getInstance().apply { timeInMillis = due }
        while (every > 0 && calendar.timeInMillis - offset <= after) {
            calendar.add(Calendar.DATE, every)
        }
        return calendar.timeInMillis
    }

    fun nextDue() = occurrence(System.currentTimeMillis())
}

fun formatWhen(time: Long) = DateFormat.format("EEE, d MMM · h:mm a", time).toString()

class TaskDb private constructor(private val context: Context) :
    SQLiteOpenHelper(context, "tasks.db", null, 6) {

    companion object {
        @Volatile private var instance: TaskDb? = null
        fun get(context: Context): TaskDb = instance ?: synchronized(this) {
            instance ?: TaskDb(context.applicationContext).also { instance = it }
        }
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE tasks(id INTEGER PRIMARY KEY AUTOINCREMENT, title TEXT, note TEXT, " +
                    "subject TEXT, due INTEGER, lead INTEGER, every INTEGER, done INTEGER)"
        )
        onUpgrade(db, 1, 6)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) db.execSQL("ALTER TABLE tasks ADD COLUMN sem INTEGER NOT NULL DEFAULT 1")
        if (oldVersion < 3) db.execSQL("ALTER TABLE tasks ADD COLUMN trashed INTEGER NOT NULL DEFAULT 0")
        if (oldVersion < 4) db.execSQL("ALTER TABLE tasks ADD COLUMN kind TEXT NOT NULL DEFAULT ''")
        if (oldVersion < 6) db.execSQL("ALTER TABLE tasks ADD COLUMN subject_id INTEGER NOT NULL DEFAULT 0")
        if (oldVersion < 5) {
            db.execSQL(
                "CREATE TABLE steps(id INTEGER PRIMARY KEY AUTOINCREMENT, task_id INTEGER NOT NULL, " +
                        "text TEXT NOT NULL, done INTEGER NOT NULL DEFAULT 0)"
            )
        }
    }

    // ---- Checklist steps ----------------------------------------------------------

    fun steps(taskId: Long): List<Step> = readableDatabase.rawQuery(
        "SELECT id, task_id, text, done FROM steps WHERE task_id=? ORDER BY id", arrayOf("$taskId")
    ).use { c ->
        buildList { while (c.moveToNext()) add(Step(c.getLong(0), c.getLong(1), c.getString(2), c.getInt(3) == 1)) }
    }

    /** Done and total steps for every task that has some. */
    fun stepCounts(): Map<Long, Pair<Int, Int>> = readableDatabase.rawQuery(
        "SELECT task_id, SUM(done), COUNT(*) FROM steps GROUP BY task_id", null
    ).use { c ->
        buildMap { while (c.moveToNext()) put(c.getLong(0), c.getInt(1) to c.getInt(2)) }
    }

    fun addStep(taskId: Long, text: String) {
        writableDatabase.insert("steps", null, ContentValues().apply {
            put("task_id", taskId)
            put("text", text)
        })
    }

    fun setStep(id: Long, done: Boolean) {
        writableDatabase.update(
            "steps", ContentValues().apply { put("done", if (done) 1 else 0) }, "id=?", arrayOf("$id")
        )
    }

    fun deleteStep(id: Long) {
        writableDatabase.delete("steps", "id=?", arrayOf("$id"))
    }

    fun <T> transaction(block: () -> T): T {
        val db = writableDatabase
        db.beginTransaction()
        try {
            val result = block()
            db.setTransactionSuccessful()
            return result
        } finally {
            db.endTransaction()
        }
    }

    fun clearAll() {
        writableDatabase.delete("steps", null, null)
        writableDatabase.delete("tasks", null, null)
    }

    fun renameSubject(id: Long, old: String, new: String, sem: Int) {
        writableDatabase.update(
            "tasks", ContentValues().apply { put("subject", new) },
            "subject_id=? OR (subject=? AND sem=?)", arrayOf("$id", old, "$sem")
        )
    }

    /** A subject's tasks by its id. Tasks saved before ids were stored are matched by name. */
    fun forSubject(subject: Subject): List<Task> {
        val ids = readableDatabase.rawQuery(
            "SELECT id FROM tasks WHERE trashed = 0 AND (subject_id=? OR (subject_id=0 AND subject=? AND sem=?))",
            arrayOf("${subject.id}", subject.name, "${subject.sem}")
        ).use { c -> buildSet { while (c.moveToNext()) add(c.getLong(0)) } }
        return everything().filter { it.id in ids }
    }

    /** Tasks of every semester. */
    fun everything(): List<Task> = readableDatabase.rawQuery(
        "SELECT id, title, note, subject, due, lead, every, done, sem, kind FROM tasks WHERE trashed = 0", null
    ).use { c ->
        buildList {
            while (c.moveToNext()) add(
                Task(
                    c.getLong(0), c.getString(1), c.getString(2), c.getString(3),
                    c.getLong(4), c.getInt(5), c.getInt(6), c.getInt(7) == 1, c.getInt(8),
                    c.getString(9)
                )
            )
        }
    }

    /** Tasks of the selected semester. */
    fun all(): List<Task> {
        val sem = Semester.current(context)
        return everything().filter { it.sem == sem }
    }

    fun get(id: Long) = everything().find { it.id == id }

    /** Inserts when the id is 0, otherwise updates. Returns the id. */
    fun save(task: Task): Long {
        val values = ContentValues().apply {
            put("title", task.title)
            put("note", task.note)
            put("subject", task.subject)
            put("due", task.due)
            put("lead", task.lead)
            put("every", task.every)
            put("done", if (task.done) 1 else 0)
            put("kind", task.kind)
            val sem = if (task.sem != 0) task.sem else Semester.current(context)
            put("subject_id", Db.get(context).allSubjects().find { it.sem == sem && it.name == task.subject }?.id ?: 0L)
            if (task.sem != 0) put("sem", task.sem)
        }
        if (task.id == 0L) {
            if (task.sem == 0) values.put("sem", Semester.current(context))
            return writableDatabase.insert("tasks", null, values)
        }
        writableDatabase.update("tasks", values, "id=?", arrayOf("${task.id}"))
        return task.id
    }

    fun delete(id: Long) {
        writableDatabase.delete("steps", "task_id=?", arrayOf("$id"))
        writableDatabase.delete("tasks", "id=?", arrayOf("$id"))
    }

    private fun stamp(id: Long, time: Long) {
        writableDatabase.update(
            "tasks", ContentValues().apply { put("trashed", time) }, "id=?", arrayOf("$id")
        )
    }

    fun trash(id: Long) = stamp(id, System.currentTimeMillis())
    fun restore(id: Long) = stamp(id, 0L)

    /** Deleted tasks with the time they were deleted. */
    fun trashed(): List<Pair<Task, Long>> = readableDatabase.rawQuery(
        "SELECT id, title, note, subject, due, lead, every, done, sem, kind, trashed FROM tasks " +
                "WHERE trashed > 0", null
    ).use { c ->
        buildList {
            while (c.moveToNext()) add(
                Task(
                    c.getLong(0), c.getString(1), c.getString(2), c.getString(3),
                    c.getLong(4), c.getInt(5), c.getInt(6), c.getInt(7) == 1, c.getInt(8),
                    c.getString(9)
                ) to c.getLong(10)
            )
        }
    }

    fun purgeTrash(cutoff: Long) {
        writableDatabase.delete(
            "steps", "task_id IN (SELECT id FROM tasks WHERE trashed > 0 AND trashed < ?)", arrayOf("$cutoff")
        )
        writableDatabase.delete("tasks", "trashed > 0 AND trashed < ?", arrayOf("$cutoff"))
    }
}

object Reminders {
    const val FIRE = "com.evu.engidion.FIRE"
    const val DONE = "com.evu.engidion.DONE"
    private const val FLAGS = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE

    private fun broadcast(context: Context, action: String, id: Long, at: Long = 0L) =
        PendingIntent.getBroadcast(
            context, id.toInt(),
            Intent(context, ReminderReceiver::class.java)
                .setAction(action)
                .putExtra("id", id)
                .putExtra("at", at),
            FLAGS
        )

    private fun alarms(context: Context) =
        context.getSystemService(Context.ALARM_SERVICE) as AlarmManager

    fun canBeExact(context: Context) =
        Build.VERSION.SDK_INT < 31 || alarms(context).canScheduleExactAlarms()

    fun cancel(context: Context, id: Long) {
        alarms(context).cancel(broadcast(context, FIRE, id))
        NotificationManagerCompat.from(context).cancel(id.toInt())
    }

    fun schedule(context: Context, task: Task) {
        alarms(context).cancel(broadcast(context, FIRE, task.id))
        if (task.done) return
        val now = System.currentTimeMillis()
        val lead = task.lead * 60_000L
        val due = task.occurrence(now, lead)
        var trigger = due - lead
        // The early reminder time has passed: remind at the due time instead
        if (trigger <= now) trigger = due
        if (trigger <= now) return
        val pending = broadcast(context, FIRE, task.id, due)
        if (canBeExact(context)) {
            alarms(context).setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, trigger, pending)
        } else {
            alarms(context).setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, trigger, pending)
        }
    }

    /** Reminders ring for every semester, not only the selected one. */
    fun rescheduleAll(context: Context) {
        TaskDb.get(context).everything().forEach { schedule(context, it) }
        ClassAlerts.rescheduleAll(context)
        WeeklyReview.schedule(context)
        StudyTimer.reschedule(context)
    }

    @SuppressLint("MissingPermission")
    fun notify(context: Context, task: Task, due: Long) {
        val manager = NotificationManagerCompat.from(context)
        if (!manager.areNotificationsEnabled()) return
        if (Build.VERSION.SDK_INT >= 26) {
            manager.createNotificationChannel(
                NotificationChannel("reminders", "Reminders", NotificationManager.IMPORTANCE_HIGH)
            )
        }
        val open = PendingIntent.getActivity(
            context, 0, Intent(context, TasksActivity::class.java), FLAGS
        )
        val text = listOf(formatWhen(due), task.subject, task.note)
            .filter { it.isNotEmpty() }
            .joinToString(" · ")
        val builder = NotificationCompat.Builder(context, "reminders")
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle(task.title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(open)
            .setAutoCancel(true)
        if (Db.get(context).linked("task", task.id).isNotEmpty()) {
            builder.addAction(0, "Open files", PendingIntent.getActivity(
                context, task.id.toInt(), LinkActivity.intent(context, "task", task.id).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), FLAGS
            ))
        }
        if (task.every == 0) builder.addAction(0, "Mark done", broadcast(context, DONE, task.id))
        manager.notify(task.id.toInt(), builder.build())
    }
}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val db = TaskDb.get(context)
        val task = db.get(intent.getLongExtra("id", 0L)) ?: return
        if (intent.action == Reminders.DONE) {
            db.save(task.copy(done = true))
            Reminders.cancel(context, task.id)
        } else if (!task.done) {
            Reminders.notify(context, task, intent.getLongExtra("at", task.due))
            if (task.every > 0) Reminders.schedule(context, task)
        }
        Widgets.refresh(context)
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        Reminders.rescheduleAll(context)
        Widgets.refresh(context)
    }
}