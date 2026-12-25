package com.evu.engidion

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.color.MaterialColors

private fun LinearLayout.line(text: String, size: Float, color: Int, onClick: (() -> Unit)? = null) {
    val pad = (4 * resources.displayMetrics.density).toInt()
    addView(TextView(context).apply {
        this.text = text
        textSize = size
        maxLines = 2
        ellipsize = android.text.TextUtils.TruncateAt.END
        setTextColor(color)
        setPadding(0, pad, 0, pad)
        if (onClick != null) setOnClickListener { onClick() }
    })
}

/** The launcher's "right now" block: the class on, a free gap, exam files, pins and one suggestion. */
class NowCard(context: Context) : LinearLayout(context) {
    init { orientation = VERTICAL }

    private class Entry(val text: String, val size: Float, val tap: () -> Unit)
    private var ticket = 0

    /** Reading several tables takes a moment, so it happens on another thread. */
    fun refresh(activity: AppCompatActivity) {
        val mine = ++ticket
        kotlin.concurrent.thread {
            val entries = try { gather(activity) } catch (e: Exception) { emptyList() }
            activity.runOnUiThread {
                if (mine != ticket || activity.isDestroyed) return@runOnUiThread
                removeAllViews()
                entries.forEach { line(it.text, it.size, Color.WHITE, it.tap) }
                for (i in 0 until childCount) (getChildAt(i) as TextView).setShadowLayer(8f, 0f, 2f, 0xAA000000.toInt())
            }
        }
    }

    private fun gather(activity: AppCompatActivity): List<Entry> {
        val out = mutableListOf<Entry>()
        fun add(text: String, size: Float = 13f, tap: () -> Unit) { out.add(Entry(text, size, tap)) }
        fun go(intent: Intent) = activity.startActivity(intent)
        fun subject(id: Long) = go(Intent(activity, SubjectActivity::class.java).putExtra("id", id))

        Hub.currentClass(activity)?.let { (slot, s) ->
            add("${s.name}  ·  until ${minutesLabel(slot.end)}", 17f) { subject(s.id) }
            add("Scan into ${s.name}  ▸") {
                go(Intent(activity, CaptureActivity::class.java).putExtra("mode", "scan").putExtra("subject", s.id))
            }
            add("Note for this class  ▸") { classNote(activity, slot, s) }
            Recent.item(activity, s.id)?.let { item ->
                add("Last file: ${item.title}") { activity.viewFound(Found(item, s.id, s.name, s.sem, 0L)) }
            }
            Hub.summary(activity, s).tasks.take(2).forEach { t ->
                add("Task: ${t.title}") { go(Intent(activity, TasksActivity::class.java)) }
            }
        }
        Hub.gap(activity)?.let { (text, task) ->
            add(text) { go(LinkActivity.intent(activity, "task", task.id)) }
        }
        val found = Db.get(activity).everyItem()
        Rules.homeSubjects(activity).forEach { id ->
            found.filter { it.subjectId == id && it.item.fav }.take(3).forEach { f ->
                add("IMP  ·  ${f.item.title}") { activity.viewFound(f) }
            }
        }
        val pins = Pins.ids(activity)
        found.filter { "${it.item.id}" in pins }.take(4).forEach { f ->
            add("📌 ${f.item.title}") { activity.viewFound(f) }
        }
        Hub.insights(activity).firstOrNull()?.let { insight ->
            add(insight.text) { activity.follow(insight) { refresh(activity) } }
        }
        return out
    }

    /** A note for today's lesson, saved in the subject and attached to the class. */
    private fun classNote(activity: AppCompatActivity, slot: Slot, s: Subject) {
        val title = "Class ${android.text.format.DateFormat.format("d MMM yyyy", System.currentTimeMillis())}"
        activity.formDialog(title, listOf(Field("Note", multiline = true))) { values ->
            val db = Db.get(activity)
            val text = "$title · ${s.name}\n${values[0]}"
            if (Storage.saveNote(activity, s.id, title, text)) {
                db.items(s.id).maxByOrNull { it.id }?.let { db.link("slot", slot.id, it.id, 0) }
                Ocr.sweep(activity)
                activity.toast("Note saved")
                refresh(activity)
            } else activity.toast("That note is already saved")
        }
    }
}

/** The blocks the user chose to see on top of a subject page, in their order. */
object Overview {
    val BLOCKS = listOf("Attendance", "Tasks", "Marks", "Study time", "Next exam", "Recent files")

    private fun prefs(c: Context) = c.getSharedPreferences("overview", Context.MODE_PRIVATE)
    fun chosen(c: Context): List<String> =
        prefs(c).getString("blocks", "").orEmpty().split(",").filter { it in BLOCKS }

    private fun flag(c: Context, key: String) = prefs(c).getBoolean(key, false)
    private fun flip(c: Context, key: String) = prefs(c).edit().putBoolean(key, !flag(c, key)).apply()

    /** Pick the blocks, then drag them into order. */
    fun choose(activity: AppCompatActivity, onDone: () -> Unit) {
        val now = chosen(activity)
        fun save(blocks: List<String>) {
            prefs(activity).edit().putString("blocks", blocks.joinToString(",")).apply()
            onDone()
        }
        activity.menuSheet("Subject page blocks", BLOCKS.map { name ->
            (if (name in now) "✓  $name" else name) to {
                save(if (name in now) now - name else now + name)
                choose(activity, onDone)
            }
        } + listOf<Pair<String, () -> Unit>>(
            (if (flag(activity, "files_hidden")) "Show the file list" else "Hide the file list") to {
                flip(activity, "files_hidden"); onDone()
            },
            (if (flag(activity, "below")) "Put blocks above the files" else "Put blocks below the files") to {
                flip(activity, "below"); onDone()
            }
        ) + listOf<Pair<String, () -> Unit>>("Arrange the chosen blocks…" to {
            activity.reorderDialog("Drag to arrange", now.map { it to it }) { save(it) }
        }))
    }

    fun fill(activity: AppCompatActivity, box: LinearLayout, subject: Subject) {
        box.removeAllViews()
        val blocks = chosen(activity)
        box.visibility = if (blocks.isEmpty()) android.view.View.GONE else android.view.View.VISIBLE
        // The list is only hidden when there are blocks to show in its place
        val list = activity.findViewById<android.view.View>(R.id.list)
        list.visibility = if (blocks.isNotEmpty() && flag(activity, "files_hidden")) android.view.View.GONE else android.view.View.VISIBLE
        val parent = list.parent as android.view.ViewGroup
        parent.removeView(box)
        parent.addView(box, parent.indexOfChild(list) + if (flag(activity, "below")) 1 else 0)
        if (blocks.isEmpty()) return
        val ink = MaterialColors.getColor(activity, com.google.android.material.R.attr.colorOnSurface, Color.GRAY)
        val sum = Hub.summary(activity, subject)
        fun open(target: Class<*>) = activity.startActivity(Intent(activity, target).putExtra("id", subject.id))
        blocks.forEach { block ->
            when (block) {
                "Recent files" -> Db.get(activity).items(subject.id).sortedByDescending { it.id }.take(3).forEach { item ->
                    box.line(item.title, 14f, ink) { activity.viewFound(Found(item, subject.id, subject.name, subject.sem, 0L)) }
                }
                "Attendance" -> box.line("Attendance  ${sum.attendance}" + if (sum.belowTarget) "  ·  don't skip" else "", 14f, ink) { open(AttendanceActivity::class.java) }
                "Tasks" -> box.line("Tasks  ${sum.tasks.size}" + (sum.tasks.firstOrNull()?.let { "  ·  ${it.title}" } ?: ""), 14f, ink) { open(TasksActivity::class.java) }
                "Marks" -> box.line("Marks  ${sum.marks.size}" + if (sum.weak.isEmpty()) "" else "  ·  ${sum.weak.size} below 60%", 14f, ink) { open(SubjectMarksActivity::class.java) }
                "Study time" -> box.line("Studied  ${sum.studyMinutes} min", 14f, ink) { open(StudyActivity::class.java) }
                "Next exam" -> box.line("Next exam  " + (sum.nextExam?.let { "${it.title}, ${formatWhen(it.nextDue())}" } ?: "none"), 14f, ink) { open(ExamActivity::class.java) }
            }
        }
    }

    fun box(activity: AppCompatActivity): LinearLayout {
        val d = activity.resources.displayMetrics.density
        val box = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((16 * d).toInt(), (10 * d).toInt(), (16 * d).toInt(), (10 * d).toInt())
            background = GradientDrawable().apply {
                cornerRadius = 18 * d
                setColor(MaterialColors.getColor(activity, com.google.android.material.R.attr.colorSurfaceContainer, Color.DKGRAY))
            }
        }
        val list = activity.findViewById<android.view.View>(R.id.list)
        val parent = list.parent as android.view.ViewGroup
        parent.addView(box, parent.indexOfChild(list), LinearLayout.LayoutParams(-1, -2).apply {
            setMargins((16 * d).toInt(), (4 * d).toInt(), (16 * d).toInt(), (8 * d).toInt())
        })
        return box
    }
}