package com.evu.engidion

import android.app.Activity
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.google.android.material.floatingactionbutton.ExtendedFloatingActionButton

/** The user's own "When this happens, do that" rules. */
object Rules {
    class Rule(val trigger: String, val action: String, val on: Boolean)

    val TRIGGERS = linkedMapOf(
        "class_start" to "A class starts", "class_end" to "A class ends",
        "study_start" to "I start studying", "study_end" to "I stop studying",
        "exam_week" to "An exam is within 7 days"
    )
    val ACTIONS = linkedMapOf(
        "note" to "Open the scratchpad", "scan" to "Scan a document", "subject" to "Open the subject",
        "last_file" to "Open the last file", "imp_home" to "Show IMP files on the home screen"
    )

    private fun prefs(c: Context) = c.getSharedPreferences("rules", Context.MODE_PRIVATE)

    fun raw(c: Context) = prefs(c).getString("list", "").orEmpty()

    fun all(c: Context): List<Rule> = parse(raw(c))

    fun parse(text: String): List<Rule> = text.split("\n").mapNotNull {
        val p = it.split("|")
        if (p.size == 3 && p[0] in TRIGGERS && p[1] in ACTIONS) Rule(p[0], p[1], p[2] == "1") else null
    }

    fun save(c: Context, rules: List<Rule>) = prefs(c).edit()
        .putString("list", rules.joinToString("\n") { "${it.trigger}|${it.action}|${if (it.on) 1 else 0}" }).apply()

    fun usesClass(c: Context) = all(c).any { it.on && it.trigger.startsWith("class") }

    /** Subjects whose IMP files a rule has put on the home screen. */
    fun homeSubjects(c: Context): List<Long> = prefs(c).all.filter {
        it.key.startsWith("home_") && (it.value as? Long ?: 0L) > System.currentTimeMillis()
    }.mapNotNull { it.key.removePrefix("home_").toLongOrNull() }

    fun run(c: Context, trigger: String, subjectId: Long) {
        val subject = Db.get(c).subject(subjectId) ?: return
        all(c).filter { it.on && it.trigger == trigger }.forEach { rule ->
            val intent = when (rule.action) {
                "note" -> Intent(c, NotesActivity::class.java).putExtra("id", subjectId)
                "scan" -> Intent(c, CaptureActivity::class.java).putExtra("mode", "scan").putExtra("subject", subjectId)
                "subject" -> Intent(c, SubjectActivity::class.java).putExtra("id", subjectId)
                "last_file" -> Intent(c, LinkActivity::class.java).putExtra("run", "last_file").putExtra("subject", subjectId)
                else -> null
            }
            if (intent == null) {
                val days = if (trigger == "exam_week") 7L else 1L
                prefs(c).edit().putLong("home_$subjectId", System.currentTimeMillis() + days * 24 * 3600 * 1000).apply()
            } else if (c is Activity) {
                c.startActivity(intent)
            } else {
                // Android does not let an app open screens from the background, so it offers instead
                notify(c, "${ACTIONS[rule.action]}?", subject.name, intent, "$trigger${rule.action}".hashCode())
            }
        }
    }

    /** Called when the launcher shows; each exam fires its rules once. */
    fun checkExams(c: Context) {
        if (all(c).none { it.on && it.trigger == "exam_week" }) return
        val now = System.currentTimeMillis()
        Db.get(c).subjects().forEach { s ->
            val exam = Hub.summary(c, s).nextExam ?: return@forEach
            val key = "fired_${exam.id}_${exam.nextDue()}"
            if (exam.nextDue() - now < 7L * 24 * 3600 * 1000 && !prefs(c).getBoolean(key, false)) {
                prefs(c).edit().putBoolean(key, true).apply()
                run(c.applicationContext, "exam_week", s.id)
            }
        }
    }

    private fun notify(c: Context, title: String, text: String, intent: Intent, code: Int) {
        val manager = NotificationManagerCompat.from(c)
        if (!manager.areNotificationsEnabled()) return
        if (android.os.Build.VERSION.SDK_INT >= 26) {
            manager.createNotificationChannel(NotificationChannel("rules", "My rules", NotificationManager.IMPORTANCE_DEFAULT))
        }
        val open = PendingIntent.getActivity(
            c, code, intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        @Suppress("MissingPermission")
        manager.notify(code, NotificationCompat.Builder(c, "rules").setSmallIcon(R.drawable.ic_stat)
            .setContentTitle(title).setContentText(text).setContentIntent(open).setAutoCancel(true).build())
    }
}

class RulesActivity : AppCompatActivity() {
    private val adapter = RowAdapter(::tap, ::tap)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setupList("My rules", adapter)
        findViewById<ExtendedFloatingActionButton>(R.id.fab).apply {
            visibility = android.view.View.VISIBLE
            text = "New rule"
            setOnClickListener { add() }
        }
        refresh()
    }

    private fun refresh() {
        val rules = Rules.all(this)
        adapter.submit(
            if (rules.isEmpty()) listOf(Row("No rules yet", "Tap New rule: when something happens, do something", "", trailing = Trailing.NONE))
            else rules.map {
                Row("When ${Rules.TRIGGERS.getValue(it.trigger).replaceFirstChar { ch -> ch.lowercase() }}",
                    Rules.ACTIONS.getValue(it.action), "", trailing = Trailing.SWITCH, checked = it.on, grouped = true)
            }
        )
    }

    private fun tap(position: Int) {
        val rules = Rules.all(this)
        val rule = rules.getOrNull(position) ?: return
        menuSheet(Rules.ACTIONS.getValue(rule.action), listOf<Pair<String, () -> Unit>>(
            (if (rule.on) "Turn off" else "Turn on") to {
                Rules.save(this, rules.mapIndexed { i, r -> if (i == position) Rules.Rule(r.trigger, r.action, !r.on) else r })
                ClassAlerts.rescheduleAll(this)
                refresh()
            },
            "Change" to { add(position) },
            "Delete" to {
                Rules.save(this, rules.filterIndexed { i, _ -> i != position })
                ClassAlerts.rescheduleAll(this)
                refresh()
            }
        ))
    }

    private fun add(replace: Int = -1) {
        menuSheet("When", Rules.TRIGGERS.map { (trigger, label) ->
            label to {
                menuSheet("Then", Rules.ACTIONS.map { (action, name) ->
                    name to {
                        val rules = Rules.all(this)
                        val rule = Rules.Rule(trigger, action, true)
                        Rules.save(this, if (replace in rules.indices) rules.mapIndexed { i, r -> if (i == replace) rule else r } else rules + rule)
                        ClassAlerts.rescheduleAll(this)
                        refresh()
                    }
                })
            }
        })
    }
}