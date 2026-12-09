package com.evu.engidion

import android.content.ContentValues
import android.content.Context
import android.content.DialogInterface
import android.graphics.Color
import android.net.Uri
import android.text.SpannableString
import android.text.TextUtils
import android.text.format.Formatter
import android.text.style.ForegroundColorSpan
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.color.MaterialColors
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.zip.ZipFile
import kotlin.concurrent.thread

/** What the user ticked. Keys are database ids when exporting and list positions when importing. */
class Selection(
    val subjects: Set<Long>,
    val tasks: Set<Long>,
    val files: Boolean,
    val attendance: Boolean,
    /** Marks, grades, term work, exit survey and study time. Subject packs leave these out. */
    val marks: Boolean = true
)

/** One tickable row: a subject, or all the tasks of a semester. */
class Choice(
    val kind: Char,
    val title: String,
    val detail: String,
    val ids: List<Long>,
    val items: Int = 0,
    val bytes: Long = 0L,
    val tasks: Int = 0
)

class Group(val title: String, val choices: List<Choice>)

class SubjectInfo(
    val key: Long, val name: String, val category: String, val sem: Int,
    val items: Int, val bytes: Long, val attended: Int, val held: Int
)

object Transfer {

    private fun groups(subjects: List<SubjectInfo>, tasks: List<Pair<Long, Int>>): List<Group> {
        val semesters = (subjects.map { it.sem } + tasks.map { it.second }).distinct().sorted()
        return semesters.map { sem ->
            val choices = subjects.filter { it.sem == sem }.sortedBy { it.name.lowercase() }.map {
                val detail = listOf(
                    it.category,
                    "${it.items} item(s)",
                    if (it.held > 0) "attendance ${it.attended}/${it.held}" else ""
                ).filter { text -> text.isNotEmpty() }.joinToString("  ·  ")
                Choice('s', it.name, detail, listOf(it.key), it.items, it.bytes)
            }.toMutableList()
            val mine = tasks.filter { it.second == sem }
            if (mine.isNotEmpty()) {
                choices.add(
                    Choice('t', "Tasks", "${mine.size} task(s)", mine.map { it.first }, tasks = mine.size)
                )
            }
            Group("Sem $sem", choices)
        }
    }

    /** Everything in the app, ready to tick for an export. */
    fun exportGroups(context: Context): List<Group> {
        val db = Db.get(context)
        val subjects = db.allSubjects().map { s ->
            val bytes = db.items(s.id).filter { it.type == "file" }.sumOf { File(it.value).length() }
            SubjectInfo(s.id, s.name, s.category, s.sem, s.count, bytes, s.attended, s.held)
        }
        val tasks = TaskDb.get(context).everything().map { it.id to it.sem }
        return groups(subjects, tasks)
    }

    /** Copies a backup into the cache and lists what is inside, without restoring anything. */
    fun read(context: Context, uri: Uri): Pair<List<Group>, File> {
        val file = File(context.cacheDir, "import.zip")
        val input = context.contentResolver.openInputStream(uri) ?: error("Cannot read")
        input.use { source -> file.outputStream().use { source.copyTo(it) } }
        ZipFile(file).use { zip ->
            fun text(name: String) = zip.getEntry(name)?.let {
                zip.getInputStream(it).readBytes().decodeToString()
            }
            val root = JSONObject(text("data.json") ?: error("Not an Engidion backup"))
            val array = root.getJSONArray("subjects")
            val subjects = (0 until array.length()).map { i ->
                val s = array.getJSONObject(i)
                val items = s.getJSONArray("items")
                var bytes = 0L
                for (j in 0 until items.length()) {
                    val entry = items.getJSONObject(j).optString("entry")
                    if (entry.isNotEmpty()) bytes += zip.getEntry(entry)?.size?.coerceAtLeast(0L) ?: 0L
                }
                SubjectInfo(
                    i.toLong(), s.getString("name"), s.optString("category"), s.optInt("sem", 1),
                    items.length(), bytes, s.optInt("attended"), s.optInt("held")
                )
            }
            val taskArray = text("tasks.json")?.let { JSONArray(it) }
            val tasks = if (taskArray == null) emptyList() else (0 until taskArray.length()).map {
                it.toLong() to taskArray.getJSONObject(it).optInt("sem", 1)
            }
            return groups(subjects, tasks) to file
        }
    }
}

/**
 * Tick boxes for everything that can be exported or imported.
 * Semesters fold away, rows are one line, and the options sit in one strip at the bottom.
 */
fun Context.selectDialog(
    title: String,
    groups: List<Group>,
    okLabel: String,
    replaceLabel: String? = null,
    onCancel: () -> Unit = {},
    onOk: (Selection, Boolean) -> Unit
) {
    fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    val muted = MaterialColors.getColor(
        this, com.google.android.material.R.attr.colorOnSurfaceVariant, Color.GRAY
    )

    val column = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(16), 0, dp(16), dp(4))
    }
    val summary = TextView(this).apply {
        setTextColor(muted)
        textSize = 13f
        setPadding(dp(4), 0, 0, dp(6))
    }
    val files = CheckBox(this).apply {
        text = "Files and links"
        isChecked = true
    }
    val attendance = CheckBox(this).apply {
        text = "Attendance"
        isChecked = true
    }
    val marks = CheckBox(this).apply {
        text = "Marks and study"
        isChecked = true
    }
    column.addView(summary)

    val boxes = LinkedHashMap<CheckBox, Choice>()
    var positive: Button? = null

    fun update() {
        val chosen = boxes.filter { it.key.isChecked }.values
        val withFiles = files.isChecked
        summary.text = listOfNotNull(
            "${chosen.count { it.kind == 's' }} subject(s)",
            if (withFiles) "${chosen.sumOf { it.items }} item(s)" else null,
            "${chosen.sumOf { it.tasks }} task(s)",
            if (withFiles) Formatter.formatShortFileSize(this, chosen.sumOf { it.bytes }) else null
        ).joinToString("  ·  ")
        positive?.isEnabled = chosen.isNotEmpty()
    }
    files.setOnCheckedChangeListener { _, _ -> update() }
    attendance.setOnCheckedChangeListener { _, _ -> update() }
    marks.setOnCheckedChangeListener { _, _ -> update() }

    val openAtStart = groups.size == 1
    groups.forEach { group ->
        val mine = mutableListOf<CheckBox>()
        var bulk = false
        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = if (openAtStart) View.VISIBLE else View.GONE
        }
        val master = CheckBox(this).apply { isChecked = true }
        val arrow = TextView(this).apply {
            text = if (openAtStart) "⌃" else "⌄"
            textSize = 18f
            setTextColor(muted)
        }
        val count = group.choices.count { it.kind == 's' }
        val tasks = group.choices.sumOf { it.tasks }
        val label = TextView(this).apply {
            text = group.title + "   " + listOfNotNull(
                if (count > 0) "$count subject(s)" else null,
                if (tasks > 0) "$tasks task(s)" else null
            ).joinToString(" · ")
            textSize = 15f
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(master)
            addView(label)
            addView(arrow)
            setPadding(0, 0, dp(6), 0)
            setOnClickListener {
                val open = body.visibility != View.VISIBLE
                body.visibility = if (open) View.VISIBLE else View.GONE
                arrow.text = if (open) "⌃" else "⌄"
            }
        }
        master.setOnCheckedChangeListener { _, on ->
            if (!bulk) {
                bulk = true
                mine.forEach { it.isChecked = on }
                bulk = false
                update()
            }
        }
        group.choices.forEach { choice ->
            val short = if (choice.kind == 's') "${choice.items}" else "${choice.tasks}"
            val text = SpannableString("${choice.title}   $short")
            text.setSpan(
                ForegroundColorSpan(muted), choice.title.length, text.length, 0
            )
            val box = CheckBox(this).apply {
                this.text = text
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                textSize = 14f
                isChecked = true
                setPadding(dp(4), 0, 0, 0)
                setOnCheckedChangeListener { _, _ ->
                    if (!bulk) {
                        bulk = true
                        master.isChecked = mine.all { it.isChecked }
                        bulk = false
                    }
                    update()
                }
            }
            boxes[box] = choice
            mine.add(box)
            body.addView(box, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { marginStart = dp(28) })
        }
        column.addView(header)
        column.addView(body)
    }

    // One strip for what each subject carries
    column.addView(View(this).apply {
        setBackgroundColor(muted)
        alpha = 0.25f
    }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1).apply {
        topMargin = dp(8)
        bottomMargin = dp(2)
    })
    column.addView(LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        addView(files, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        addView(attendance, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
    })
    column.addView(marks)

    val replace = replaceLabel?.let { text ->
        CheckBox(this).apply { this.text = text }.also { column.addView(it) }
    }

    val dialog = MaterialAlertDialogBuilder(this)
        .setTitle(title)
        .setView(ScrollView(this).apply { isVerticalScrollBarEnabled = false; addView(column) })
        .setPositiveButton(okLabel) { _, _ ->
            val chosen = boxes.filter { it.key.isChecked }.values
            onOk(
                Selection(
                    chosen.filter { it.kind == 's' }.flatMap { it.ids }.toSet(),
                    chosen.filter { it.kind == 't' }.flatMap { it.ids }.toSet(),
                    files.isChecked,
                    attendance.isChecked,
                    marks.isChecked
                ),
                replace?.isChecked == true
            )
        }
        .setNegativeButton("Cancel") { _, _ -> onCancel() }
        .setOnCancelListener { onCancel() }
        .show()
    positive = dialog.getButton(DialogInterface.BUTTON_POSITIVE)
    update()
}

/** Reads a backup, shows what is in it, and imports only what the user ticks. */
fun AppCompatActivity.startImport(
    uri: Uri, source: String, onDone: () -> Unit = {}, onCancel: () -> Unit = {}
) {
    toast("Reading...")
    val app = applicationContext
    thread {
        val read = try {
            Transfer.read(app, uri)
        } catch (e: Exception) {
            null
        }
        runOnUiThread {
            if (read == null) {
                toast("That is not an Engidion backup")
                onCancel()
                return@runOnUiThread
            }
            val (groups, file) = read
            selectDialog(
                "Import $source", groups, "Import", "Replace all current data first", onCancel
            ) { selection, replace ->
                if (replace) {
                    MaterialAlertDialogBuilder(this)
                        .setMessage(
                            "Delete everything in Engidion first, then import only what you " +
                                    "ticked? This cannot be undone."
                        )
                        .setPositiveButton("Replace") { _, _ ->
                            runImport(file, selection, true, onDone)
                        }
                        .setNegativeButton("Cancel", null)
                        .show()
                } else {
                    runImport(file, selection, false, onDone)
                }
            }
        }
    }
}

private fun AppCompatActivity.runImport(
    file: File, selection: Selection, replace: Boolean, onDone: () -> Unit
) {
    toast("Importing...")
    val app = applicationContext
    thread {
        val message = try {
            val count = Backup.restore(app, Uri.fromFile(file), replace, selection)
            Shortcuts.publish(app)
            "Imported $count item(s)"
        } catch (e: Exception) {
            "Import failed. Your data was not changed."
        }
        file.delete()
        runOnUiThread {
            toast(message)
            onDone()
        }
    }
}

/** What "Move data here" keeps on the moved subjects. Unticked parts are reset. */
class Carry(
    val categories: Boolean,
    val fileCategories: Boolean,
    val important: Boolean,
    val attendance: Boolean,
    val tasks: Boolean
)

fun Db.carry(ids: Set<Long>, to: Int, carry: Carry) = transaction {
    ids.forEach { id ->
        val values = ContentValues().apply {
            put("sem", to)
            if (!carry.categories) put("category", "")
            if (!carry.attendance) {
                put("attended", 0)
                put("held", 0)
            }
        }
        writableDatabase.update("subjects", values, "id=?", arrayOf("$id"))
        if (!carry.fileCategories) {
            writableDatabase.execSQL("UPDATE items SET unit='' WHERE subject_id=?", arrayOf<Any>(id))
        }
        if (!carry.important) {
            writableDatabase.execSQL("UPDATE items SET fav=0 WHERE subject_id=?", arrayOf<Any>(id))
        }
        if (!carry.attendance) {
            writableDatabase.delete("attendance_log", "subject_id=?", arrayOf("$id"))
        }
    }
}