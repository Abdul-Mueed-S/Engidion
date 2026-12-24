package com.evu.engidion

import android.content.ContentValues
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.text.TextUtils
import android.text.format.Formatter
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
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
    val marks: Boolean = true,
    /** Older versions of files. Subject packs leave these out. */
    val versions: Boolean = true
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
 * What can be exported or imported, laid out like the rest of the app: a title with a running
 * summary, what each subject carries, one card per semester, and the buttons at the bottom.
 * Nothing here is a stock check box.
 */
fun Context.selectDialog(
    title: String,
    groups: List<Group>,
    okLabel: String,
    replaceLabel: String? = null,
    onCancel: () -> Unit = {},
    onOk: (Selection, Boolean) -> Unit
) {
    val density = resources.displayMetrics.density
    fun dp(v: Int) = (v * density).toInt()
    fun color(attr: Int, fallback: Int) = MaterialColors.getColor(this, attr, fallback)
    val ink = color(com.google.android.material.R.attr.colorOnSurface, Color.WHITE)
    val muted = color(com.google.android.material.R.attr.colorOnSurfaceVariant, Color.GRAY)
    val accent = color(androidx.appcompat.R.attr.colorPrimary, Color.GREEN)
    val onAccent = color(com.google.android.material.R.attr.colorOnPrimary, Color.BLACK)
    val error = color(androidx.appcompat.R.attr.colorError, Color.RED)
    val panel = color(com.google.android.material.R.attr.colorSurfaceContainerHigh, Color.DKGRAY)
    val line = (muted and 0x00FFFFFF) or 0x33000000

    fun text(value: String, size: Float, tint: Int, bold: Boolean = false, serif: Boolean = false) =
        TextView(this).apply {
            this.text = value
            textSize = size
            setTextColor(tint)
            if (bold) typeface = android.graphics.Typeface.DEFAULT_BOLD
            if (serif) typeface = android.graphics.Typeface.SERIF
        }

    fun card() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = GradientDrawable().apply {
            cornerRadius = dp(16).toFloat()
            setColor(panel)
        }
    }

    fun heading(value: String) = text(value, 12f, muted, bold = true).apply {
        letterSpacing = 0.04f
        setPadding(dp(4), dp(18), 0, dp(8))
    }

    /** A round tick: filled when on, a dash when only some are on, an outline when off. */
    fun tick(on: Boolean, some: Boolean = false) = TextView(this).apply {
        gravity = Gravity.CENTER
        textSize = 13f
        typeface = android.graphics.Typeface.DEFAULT_BOLD
        background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            if (on || some) setColor(accent) else setStroke(dp(2), muted)
        }
        setTextColor(onAccent)
        text = if (on) "✓" else if (some) "–" else ""
    }

    fun slot(view: View, size: Int = 22) = LinearLayout.LayoutParams(dp(size), dp(size)).apply { marginEnd = dp(14) }.also {
        view.layoutParams = it
    }

    /** A small on/off switch of our own: a track with a round knob. */
    fun switch(on: Boolean, tint: Int = accent): View = FrameLayout(this).apply {
        background = GradientDrawable().apply {
            cornerRadius = dp(13).toFloat()
            if (on) setColor(tint) else setStroke(dp(2), muted)
        }
        addView(View(context).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(if (on) onAccent else muted)
            }
        }, FrameLayout.LayoutParams(dp(if (on) 18 else 14), dp(if (on) 18 else 14)).apply {
            gravity = (if (on) Gravity.END else Gravity.START) or Gravity.CENTER_VERTICAL
            marginStart = dp(5)
            marginEnd = dp(5)
        })
        layoutParams = LinearLayout.LayoutParams(dp(46), dp(26))
    }

    // What is ticked
    val ticked = LinkedHashMap<Choice, Boolean>()
    groups.forEach { g -> g.choices.forEach { ticked[it] = true } }
    var withFiles = true
    var withAttendance = true
    var withMarks = true
    var replace = false
    val redraw = mutableListOf<() -> Unit>()

    val summary = text("", 13f, muted).apply { setPadding(0, dp(4), 0, 0) }
    val ok = TextView(this)
    fun update() {
        val chosen = ticked.filter { it.value }.keys
        summary.text = listOfNotNull(
            "${chosen.count { it.kind == 's' }} subject(s)",
            if (withFiles) "${chosen.sumOf { it.items }} item(s)" else null,
            "${chosen.sumOf { it.tasks }} task(s)",
            if (withFiles) Formatter.formatShortFileSize(this, chosen.sumOf { it.bytes }) else null
        ).joinToString("  ·  ")
        ok.alpha = if (chosen.isEmpty()) 0.4f else 1f
        ok.isEnabled = chosen.isNotEmpty()
        redraw.forEach { it() }
    }

    val content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

    // ---- what each subject carries
    content.addView(heading("INCLUDE"))
    val include = card()
    fun includeRow(name: String, note: String, get: () -> Boolean, set: (Boolean) -> Unit, last: Boolean) {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(12))
        }
        val label = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(text(name, 15f, ink))
            addView(text(note, 12f, muted))
        }
        row.addView(label, LinearLayout.LayoutParams(0, -2, 1f))
        fun draw() {
            while (row.childCount > 1) row.removeViewAt(1)
            row.addView(switch(get()))
        }
        row.setOnClickListener {
            set(!get())
            update()
        }
        redraw.add(::draw)
        include.addView(row)
        if (!last) include.addView(View(this).apply { setBackgroundColor(line) }, LinearLayout.LayoutParams(-1, 1).apply {
            marginStart = dp(16)
        })
    }
    includeRow("Files and links", "Photos, PDFs, notes and web links", { withFiles }, { withFiles = it }, false)
    includeRow("Attendance", "Counts and the dated history", { withAttendance }, { withAttendance = it }, false)
    includeRow("Marks and study", "Marks, grades, term work, exit survey, study time", { withMarks }, { withMarks = it }, true)
    content.addView(include)

    // ---- one card per semester
    content.addView(heading("SUBJECTS"))
    val openAtStart = groups.size == 1
    groups.forEach { group ->
        val box = card()
        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = if (openAtStart) View.VISIBLE else View.GONE
        }
        var open = openAtStart
        val subjects = group.choices.count { it.kind == 's' }
        val tasks = group.choices.sumOf { it.tasks }
        val chevron = ImageView(this)
        val master = FrameLayout(this)
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(14), dp(14), dp(14))
            addView(master, LinearLayout.LayoutParams(dp(22), dp(22)).apply { marginEnd = dp(14) })
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(text(group.title, 16f, ink, bold = true))
                addView(text(listOfNotNull(
                    if (subjects > 0) "$subjects subject(s)" else null,
                    if (tasks > 0) "$tasks task(s)" else null
                ).joinToString("  ·  "), 12f, muted))
            }, LinearLayout.LayoutParams(0, -2, 1f))
            addView(chevron, LinearLayout.LayoutParams(dp(22), dp(22)))
        }
        fun drawChevron() = chevron.setImageDrawable(LineIcon(if (open) Icons.UP else Icons.DOWN, muted))
        drawChevron()
        fun drawMaster() {
            master.removeAllViews()
            val on = group.choices.count { ticked[it] == true }
            master.addView(tick(on == group.choices.size, on in 1 until group.choices.size),
                FrameLayout.LayoutParams(dp(22), dp(22)))
        }
        redraw.add(::drawMaster)
        master.setOnClickListener {
            val all = group.choices.all { ticked[it] == true }
            group.choices.forEach { ticked[it] = !all }
            update()
        }
        // The whole header opens and closes the semester; only the tick selects
        header.setOnClickListener {
            open = !open
            body.visibility = if (open) View.VISIBLE else View.GONE
            drawChevron()
        }
        box.addView(header)
        body.addView(View(this).apply { setBackgroundColor(line) }, LinearLayout.LayoutParams(-1, 1))
        group.choices.forEach { choice ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(16), dp(11), dp(16), dp(11))
            }
            val tickHolder = FrameLayout(this)
            row.addView(tickHolder, LinearLayout.LayoutParams(dp(22), dp(22)).apply { marginEnd = dp(14) })
            row.addView(text(choice.title, 15f, ink).apply {
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            }, LinearLayout.LayoutParams(0, -2, 1f))
            row.addView(text(if (choice.kind == 's') "${choice.items}" else "${choice.tasks}", 13f, muted))
            fun draw() {
                tickHolder.removeAllViews()
                tickHolder.addView(tick(ticked[choice] == true), FrameLayout.LayoutParams(dp(22), dp(22)))
                row.alpha = if (ticked[choice] == true) 1f else 0.55f
            }
            redraw.add(::draw)
            row.setOnClickListener {
                ticked[choice] = ticked[choice] != true
                update()
            }
            body.addView(row)
        }
        box.addView(body)
        content.addView(box, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) })
    }

    // ---- replacing everything, apart from the rest because it cannot be undone
    if (replaceLabel != null) {
        content.addView(heading("BEFORE IMPORTING"))
        val warn = card()
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(12))
        }
        val name = text(replaceLabel, 15f, ink)
        val note = text("", 12f, muted)
        row.addView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(name)
            addView(note)
        }, LinearLayout.LayoutParams(0, -2, 1f))
        fun draw() {
            while (row.childCount > 1) row.removeViewAt(1)
            row.addView(switch(replace, error))
            note.text = if (replace) "Everything in Engidion is deleted first. This cannot be undone." else "Off: what you tick is added to what you have."
            note.setTextColor(if (replace) error else muted)
        }
        redraw.add(::draw)
        row.setOnClickListener {
            replace = !replace
            update()
        }
        warn.addView(row)
        content.addView(warn)
    }

    // ---- title above, buttons below
    val root = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(20), dp(22), dp(20), dp(16))
    }
    root.addView(text(title, 22f, ink, serif = true))
    root.addView(summary)
    root.addView(ScrollView(this).apply {
        isVerticalScrollBarEnabled = false
        overScrollMode = View.OVER_SCROLL_NEVER
        addView(content)
    }, LinearLayout.LayoutParams(-1, 0, 1f))

    var dialog: android.app.Dialog? = null
    var finished = false
    val cancel = text("Cancel", 15f, muted, bold = true).apply {
        gravity = Gravity.CENTER
        setPadding(dp(20), dp(12), dp(20), dp(12))
        setOnClickListener { dialog?.cancel() }
    }
    ok.apply {
        text = okLabel
        textSize = 15f
        typeface = android.graphics.Typeface.DEFAULT_BOLD
        setTextColor(onAccent)
        gravity = Gravity.CENTER
        setPadding(dp(28), dp(12), dp(28), dp(12))
        background = GradientDrawable().apply {
            cornerRadius = dp(24).toFloat()
            setColor(accent)
        }
        setOnClickListener {
            if (!isEnabled) return@setOnClickListener
            finished = true
            dialog?.dismiss()
            val chosen = ticked.filter { it.value }.keys
            onOk(
                Selection(
                    chosen.filter { it.kind == 's' }.flatMap { it.ids }.toSet(),
                    chosen.filter { it.kind == 't' }.flatMap { it.ids }.toSet(),
                    withFiles, withAttendance, withMarks
                ),
                replace
            )
        }
    }
    root.addView(LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.END or Gravity.CENTER_VERTICAL
        setPadding(0, dp(14), 0, 0)
        addView(cancel)
        addView(ok)
    })

    dialog = MaterialAlertDialogBuilder(this)
        .setView(root)
        .setOnCancelListener { if (!finished) onCancel() }
        .show()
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