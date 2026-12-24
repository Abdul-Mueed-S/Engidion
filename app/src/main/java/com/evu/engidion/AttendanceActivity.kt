package com.evu.engidion

import android.os.Bundle
import android.view.View
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.enableEdgeToEdge
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.color.MaterialColors
import com.google.android.material.dialog.MaterialAlertDialogBuilder

object Attendance {
    fun target(context: android.content.Context) =
        context.getSharedPreferences("settings", android.content.Context.MODE_PRIVATE)
            .getInt("attendance_target", 75)

    fun percent(s: Subject) = if (s.held == 0) "–" else "${s.attended * 100 / s.held}%"

    fun afterPercent(s: Subject, attend: Int, skip: Int): Int {
        val held = s.held + attend + skip
        return (s.attended + attend) * 100 / held
    }

    private fun after(s: Subject, attend: Int, skip: Int): String {
        val held = s.held + attend + skip
        return "${(s.attended + attend) * 100 / held}%"
    }

    /** What the percentage becomes if the next classes are missed or attended. */
    fun prediction(s: Subject, perWeek: Int): String {
        if (s.held == 0) return "Mark a few classes to see predictions."
        val lines = mutableListOf(
            "Skip the next 1 / 3 / 5 classes:  ${after(s, 0, 1)} / ${after(s, 0, 3)} / ${after(s, 0, 5)}",
            "Attend the next 1 / 3 / 5 classes:  ${after(s, 1, 0)} / ${after(s, 3, 0)} / ${after(s, 5, 0)}"
        )
        if (perWeek > 0) {
            lines.add("Skip all $perWeek classes of a week:  ${after(s, 0, perWeek)}")
            lines.add("Attend all $perWeek classes of a week:  ${after(s, perWeek, 0)}")
        }
        return lines.joinToString("\n")
    }

    fun status(s: Subject, target: Int): String {
        if (s.held == 0) return "No classes yet"
        val count = "${s.attended}/${s.held}"
        return if (s.attended * 100 >= target * s.held) {
            "$count  ·  can miss ${s.attended * 100 / target - s.held}"
        } else {
            val rest = 100 - target
            "$count  ·  attend next ${(target * s.held - 100 * s.attended + rest - 1) / rest}"
        }
    }
}

class AttendanceActivity : ListActivity() {

    private val db by lazy { Db.get(this) }
    private val adapter = RowAdapter(::details, ::more)
    private var shown: List<Subject> = emptyList()
    private var open: List<Pending> = emptyList()
    private var unregistered = false
    private lateinit var cards: CardController

    private val sorts = listOf(
        "Same as home", "Name A–Z", "Date created (ascending)", "Date created (descending)",
        "Lowest %", "Highest %", Sorting.MANUAL
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setupList("Attendance", adapter)
        chart = BarChartView(this).apply {
            format = { "${it.toInt()}%" }
            maxValue = 100f
            emptyText = "Mark a few classes to see your attendance"
        }
        addInsight(chart, 160)
        findViewById<View>(R.id.chip_scroll).visibility = View.VISIBLE
        cards = CardController(this, adapter, ::refresh, null, actions = ::actions)
        cards.dragEnabled = { !unregistered }
        // "My order" is shared with the home screen
        cards.enableDrag(
            "attendance", "order_subjects",
            allIds = { sorted(db.subjects()).map { it.id } }
        )
        addSortButton("attendance", sorts, ::refresh)
        findViewById<MaterialToolbar>(R.id.toolbar).menu.add("Plan skips until…")
            .setOnMenuItemClickListener {
                planSkips()
                true
            }
        findViewById<MaterialToolbar>(R.id.toolbar).menu.add("Set target %")
            .setOnMenuItemClickListener {
                setTarget()
                true
            }
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    private fun changed() {
        refresh()
        AttendanceWidget.refresh(this)
    }

    /** Classes that ended without an answer, newest first. */
    private fun refreshOpen() {
        val mine = db.subjects().map { it.id }.toSet()
        open = db.pending().filter { it.subjectId in mine }
        val labels = listOf("Subjects", "Unregistered" + if (open.isEmpty()) "" else " (${open.size})")
        findViewById<com.google.android.material.chip.ChipGroup>(R.id.chips)
            .show(labels, if (unregistered) labels[1] else labels[0]) {
                unregistered = it == labels[1]
                cards.selected.clear()
                refresh()
            }
        if (unregistered) {
            shown = emptyList()
            adapter.submit(
                if (open.isEmpty()) {
                    listOf(Row("All caught up", "Classes you answer \"Later\" appear here", "", trailing = Trailing.NONE))
                } else {
                    open.map { Row(it.subject, "Class ended ${formatWhen(it.time)}", "?") }
                }
            )
            cards.sync()
            findViewById<View>(R.id.empty).visibility = View.GONE
        }
    }

    private fun answer(entry: Pending) {
        menuSheet(
            entry.subject,
            listOf(
                "Mark present" to { register(entry, true) },
                "Mark absent" to { register(entry, false) },
                "Class cancelled" to {
                    db.deletePending(entry.id)
                    ClassAlerts.markCancelled(this, entry.subjectId, entry.time)
                    refresh()
                    undoBar("Class cancelled") {
                        db.addPending(entry.subjectId, entry.time)
                        refresh()
                    }
                },
                "Add another class as present" to { addAnother(entry, true) },
                "Add another class as absent" to { addAnother(entry, false) },
                "Delete entry" to {
                    db.deletePending(entry.id)
                    refresh()
                    undoBar("Entry deleted") {
                        db.addPending(entry.subjectId, entry.time)
                        refresh()
                    }
                }
            )
        )
    }

    /** A second class on the same day: counted on top, and this one stays to be answered. */
    private fun addAnother(entry: Pending, present: Boolean) {
        db.markAt(entry.subjectId, present, entry.time + 60_000L)
        changed()
        toast("Added another class as ${if (present) "present" else "absent"}")
    }

    private fun register(entry: Pending, present: Boolean) {
        db.markAt(entry.subjectId, present, entry.time)
        db.deletePending(entry.id)
        changed()
    }

    private lateinit var chart: BarChartView

    private fun refresh() {
        val target = Attendance.target(this)
        findViewById<MaterialToolbar>(R.id.toolbar).subtitle =
            "Sem ${Semester.current(this)}  ·  Target $target%"
        refreshOpen()
        chart.visibility = if (unregistered) View.GONE else View.VISIBLE
        if (unregistered) return
        shown = sorted(db.subjects())
        val error = com.google.android.material.color.MaterialColors.getColor(this, androidx.appcompat.R.attr.colorError, android.graphics.Color.RED)
        val counted = shown.filter { it.held > 0 }
        chart.title = "Attendance by subject"
        chart.subtitle = "below target: ${counted.count { it.attended * 100 < target * it.held }}"
        chart.target = target.toFloat()
        chart.targetLabel = "target $target%"
        chart.bars = counted.map {
            BarChartView.Bar(it.name.take(4), it.attended * 100f / it.held, if (it.attended * 100 < target * it.held) error else 0)
        }
        adapter.submit(shown.map {
            Row(
                it.name, Attendance.status(it, target), Attendance.percent(it),
                id = it.id, selected = it.id in cards.selected,
                color = it.color.takeIf { c -> c != 0 }, icon = Icons.SUBJECT[it.icon]
            )
        })
        cards.sync()
        findViewById<View>(R.id.empty).visibility =
            if (shown.isEmpty()) View.VISIBLE else View.GONE
    }

    private fun sorted(list: List<Subject>): List<Subject> {
        fun ratio(s: Subject, empty: Float) =
            if (s.held == 0) empty else s.attended.toFloat() / s.held
        return when (Sorting.choice(this, "attendance", sorts)) {
            "Name A–Z" -> list.sortedBy { it.name.lowercase() }
            "Date created (ascending)" -> list.sortedBy { it.id }
            "Date created (descending)" -> list.sortedByDescending { it.id }
            "Lowest %" -> list.sortedBy { ratio(it, 2f) }
            "Highest %" -> list.sortedByDescending { ratio(it, -1f) }
            Sorting.MANUAL -> Sorting.manual(this, "order_subjects", list) { it.id }
            else -> list
        }
    }

    private fun mark(ids: Set<Long>, present: Boolean) {
        ids.forEach { db.mark(it, present) }
        cards.selected.clear()
        changed()
    }

    private fun delete(ids: Set<Long>) {
        ids.forEach {
            db.trashSubject(it)
            Shortcuts.remove(this, it)
        }
        Shortcuts.publish(this)
        cards.selected.clear()
        changed()
        undoBar("Deleted ${ids.size} subject(s)") {
            ids.forEach { db.restoreSubject(it) }
            Shortcuts.publish(this)
            changed()
        }
    }

    private fun actions(ids: Set<Long>): List<Pair<String, () -> Unit>> = listOf(
        "Mark present" to { mark(ids, true) },
        "Mark absent" to { mark(ids, false) },
        "Delete subjects" to { delete(ids) }
    )

    private fun planSkips() {
        val today = java.util.Calendar.getInstance()
        android.app.DatePickerDialog(this, { _, year, month, day ->
            val until = java.util.Calendar.getInstance().apply { set(year, month, day) }.timeInMillis
            showPlan(until)
        }, today.get(java.util.Calendar.YEAR), today.get(java.util.Calendar.MONTH), today.get(java.util.Calendar.DAY_OF_MONTH))
            .apply { datePicker.minDate = System.currentTimeMillis() - 1000 }
            .show()
    }

    private fun showPlan(until: Long) {
        val slots = db.slots()
        val target = Attendance.target(this)
        val now = System.currentTimeMillis()
        val lines = db.subjects().mapNotNull { s ->
            val days = slots.filter { it.subjectId == s.id }.map { it.day }
            if (days.isEmpty()) return@mapNotNull null
            val plan = SkipPlanner.plan(
                s.attended, s.held, SkipPlanner.classesUntil(days, now, until), target
            )
            val result = plan.canSkip?.let { "can skip $it of ${plan.upcoming}" }
                ?: "attend all ${plan.upcoming}, reaches only ${plan.bestPercent}%"
            "${s.name}\n$result"
        }
        com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
            .setTitle("Until ${android.text.format.DateFormat.format("d MMM", until)}")
            .setMessage(
                if (lines.isEmpty()) "Add classes to your timetable first."
                else lines.joinToString("\n\n") +
                        "\n\nCounts from tomorrow at $target%. Holidays and cancelled classes are not known."
            )
            .setPositiveButton("Close", null)
            .show()
    }

    private fun setTarget() {
        askText("Target %", "1 to 99", "${Attendance.target(this)}") { text ->
            val value = text.toIntOrNull()
            if (value != null && value in 1..99) {
                getSharedPreferences("settings", MODE_PRIVATE).edit()
                    .putInt("attendance_target", value).apply()
                changed()
            } else {
                toast("Enter a number from 1 to 99")
            }
        }
    }

    private fun details(position: Int) {
        if (unregistered) {
            open.getOrNull(position)?.let { answer(it) }
            return
        }
        val s = shown.getOrNull(position) ?: return
        if (cards.selecting) {
            cards.toggle(s.id)
            return
        }
        val density = resources.displayMetrics.density
        fun dp(v: Int) = (v * density).toInt()
        fun color(attr: Int, fallback: Int) = MaterialColors.getColor(this, attr, fallback)
        val ink = color(com.google.android.material.R.attr.colorOnSurface, android.graphics.Color.WHITE)
        val muted = color(com.google.android.material.R.attr.colorOnSurfaceVariant, android.graphics.Color.GRAY)
        val accent = color(androidx.appcompat.R.attr.colorPrimary, android.graphics.Color.GREEN)
        val error = color(androidx.appcompat.R.attr.colorError, android.graphics.Color.RED)
        val target = Attendance.target(this)
        var dialog: android.app.Dialog? = null

        fun label(text: String, size: Float = 13f, tint: Int = muted, bold: Boolean = false) = TextView(this).apply {
            this.text = text
            textSize = size
            setTextColor(tint)
            if (bold) typeface = android.graphics.Typeface.DEFAULT_BOLD
        }

        fun heading(text: String, trailing: Pair<String, () -> Unit>? = null) = android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
            setPadding(0, dp(22), 0, dp(6))
            addView(label(text, 12f, muted, true).apply { letterSpacing = 0.04f }, android.widget.LinearLayout.LayoutParams(0, -2, 1f))
            if (trailing != null) addView(label(trailing.first, 13f, accent, true).apply {
                setPadding(dp(8), dp(4), 0, dp(4))
                setOnClickListener { dialog?.dismiss(); trailing.second() }
            })
        }

        val body = android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            setPadding(dp(24), dp(4), dp(24), dp(4))
        }

        // The number first, then where it stands against the target
        val now = if (s.held == 0) null else s.attended * 100 / s.held
        body.addView(label(Attendance.percent(s), 44f, if (now != null && now < target) error else ink).apply {
            typeface = android.graphics.Typeface.SERIF
        })
        body.addView(label(Attendance.status(s, target), 14f, ink))
        body.addView(label("Target $target%", 12f))
        val track = android.widget.LinearLayout(this).apply {
            background = android.graphics.drawable.GradientDrawable().apply {
                cornerRadius = dp(4).toFloat()
                setColor((muted and 0x00FFFFFF) or 0x40000000)
            }
            val fill = (now ?: 0).coerceIn(0, 100)
            addView(View(context).apply {
                background = android.graphics.drawable.GradientDrawable().apply {
                    cornerRadius = dp(4).toFloat()
                    setColor(if (now != null && now < target) error else accent)
                }
            }, android.widget.LinearLayout.LayoutParams(0, -1, fill.toFloat()))
            addView(View(context), android.widget.LinearLayout.LayoutParams(0, -1, (100 - fill).toFloat()))
        }
        body.addView(track, android.widget.LinearLayout.LayoutParams(-1, dp(8)).apply { topMargin = dp(10) })

        // What happens next, as a small table
        body.addView(heading("WHAT IF"))
        if (s.held == 0) {
            body.addView(label("Mark a few classes to see predictions."))
        } else {
            val steps = listOf(1, 3, 5)
            fun row(first: String, cells: List<String>, tints: List<Int>, head: Boolean = false) =
                android.widget.LinearLayout(this).apply {
                    orientation = android.widget.LinearLayout.HORIZONTAL
                    setPadding(0, dp(5), 0, dp(5))
                    addView(label(first, 14f, if (head) muted else ink), android.widget.LinearLayout.LayoutParams(0, -2, 1.5f))
                    cells.forEachIndexed { i, text ->
                        addView(label(text, if (head) 12f else 15f, tints[i], !head).apply {
                            gravity = android.view.Gravity.CENTER
                        }, android.widget.LinearLayout.LayoutParams(0, -2, 1f))
                    }
                }
            body.addView(row("Next classes", steps.map { "$it" }, steps.map { muted }, head = true))
            fun forecast(name: String, attend: Boolean) {
                val values = steps.map { Attendance.afterPercent(s, if (attend) it else 0, if (attend) 0 else it) }
                body.addView(row(name, values.map { "$it%" }, values.map { if (it < target) error else ink }))
            }
            forecast("If you attend", true)
            forecast("If you skip", false)
            val perWeek = db.slots().count { it.subjectId == s.id }
            if (perWeek > 0) {
                val skip = Attendance.afterPercent(s, 0, perWeek)
                val attend = Attendance.afterPercent(s, perWeek, 0)
                body.addView(row("A whole week ($perWeek)", listOf("skip $skip%", "attend $attend%", ""), listOf(
                    if (skip < target) error else ink, if (attend < target) error else ink, ink
                )))
            }
        }

        // The latest entries, newest first
        val entries = db.log(s.id)
        body.addView(heading("HISTORY", if (entries.isNotEmpty()) "Calendar" to { attendanceCalendar(s) } else null))
        if (entries.isEmpty()) {
            body.addView(label("No dated entries yet"))
        } else {
            entries.take(6).forEach { entry ->
                body.addView(android.widget.LinearLayout(this).apply {
                    orientation = android.widget.LinearLayout.HORIZONTAL
                    gravity = android.view.Gravity.CENTER_VERTICAL
                    setPadding(0, dp(5), 0, dp(5))
                    addView(View(context).apply {
                        background = android.graphics.drawable.GradientDrawable().apply {
                            shape = android.graphics.drawable.GradientDrawable.OVAL
                            setColor(if (entry.present) accent else error)
                        }
                    }, android.widget.LinearLayout.LayoutParams(dp(10), dp(10)).apply { marginEnd = dp(12) })
                    addView(label(if (entry.present) "Present" else "Absent", 14f, ink), android.widget.LinearLayout.LayoutParams(0, -2, 1f))
                    addView(label(formatWhen(entry.time), 13f))
                })
            }
            if (entries.size > 6) body.addView(label("+ ${entries.size - 6} earlier, in the calendar").apply { setPadding(0, dp(6), 0, 0) })
        }

        // Clean-up tools, apart from the rest
        body.addView(heading("CLEAN UP"))
        body.addView(android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.HORIZONTAL
            fun tool(text: String, action: () -> Unit) = label(text, 14f, error, true).apply {
                setPadding(0, dp(6), dp(24), dp(6))
                setOnClickListener {
                    dialog?.dismiss()
                    action()
                }
            }
            addView(tool("Delete history") { deleteHistory(s) })
            addView(tool("Reset") { resetAttendance(s) })
        })
        val tools = body
        dialog = MaterialAlertDialogBuilder(this)
            .setTitle(s.name)
            .setView(ScrollView(this).apply {
                isVerticalScrollBarEnabled = false
                addView(tools)
            })
            .setPositiveButton("Present") { _, _ ->
                db.mark(s.id, true)
                changed()
            }
            .setNegativeButton("Absent") { _, _ ->
                db.mark(s.id, false)
                changed()
            }
            .setNeutralButton("More") { _, _ -> more(position) }
            .show()
    }

    /** Sets attended and held back to zero and forgets the history, with an undo. */
    private fun resetAttendance(s: Subject) {
        MaterialAlertDialogBuilder(this)
            .setTitle("Reset ${s.name}?")
            .setMessage("Attended, held and the whole history of this subject go back to zero.")
            .setPositiveButton("Reset") { _, _ ->
                val before = db.log(s.id)
                db.resetAttendance(s.id)
                changed()
                undoBar("Attendance reset") {
                    before.reversed().forEach { db.addLog(s.id, it.time, it.present) }
                    db.setAttendance(s.id, s.attended, s.held)
                    changed()
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    /** Removes the dated entries only; the percentage stays as it is. */
    private fun deleteHistory(s: Subject) {
        val before = db.log(s.id)
        if (before.isEmpty()) {
            toast("No dated entries to delete")
            return
        }
        MaterialAlertDialogBuilder(this)
            .setTitle("Delete history of ${s.name}?")
            .setMessage("The ${before.size} dated entries are removed. Attended and held counts stay the same.")
            .setPositiveButton("Delete") { _, _ ->
                db.clearLog(s.id)
                changed()
                undoBar("History deleted") {
                    before.reversed().forEach { db.addLog(s.id, it.time, it.present) }
                    changed()
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    /** Pick single entries to remove; each one also takes itself out of the counts. */
    private fun deleteEntries(s: Subject) {
        val entries = db.log(s.id)
        if (entries.isEmpty()) {
            toast("No dated entries to delete")
            return
        }
        menuSheet(
            "Delete an entry",
            entries.map { mark ->
                "${if (mark.present) "✓ Present" else "✗ Absent"}   ${formatWhen(mark.time)}" to {
                    db.undoMark(s.id, mark)
                    changed()
                    undoBar("Entry deleted") {
                        db.markAt(s.id, mark.present, mark.time)
                        changed()
                    }
                }
            }
        )
    }

    private fun more(position: Int) {
        if (unregistered) {
            open.getOrNull(position)?.let { answer(it) }
            return
        }
        val s = shown.getOrNull(position) ?: return
        if (cards.selecting) {
            cards.toggle(s.id)
            return
        }
        menuSheet(
            s.name,
            listOf(
                "§Two classes today" to {},
                "Add another present" to { db.markAt(s.id, true, System.currentTimeMillis()); changed() },
                "Add another absent" to { db.markAt(s.id, false, System.currentTimeMillis()); changed() },
                "§Look back" to {},
                "History calendar" to { attendanceCalendar(s) },
                "§Fix a mistake" to {},
                "Undo last entry" to {
                    val last = db.log(s.id).firstOrNull()
                    if (last == null) {
                        toast("Nothing to undo")
                    } else {
                        db.undoMark(s.id, last)
                        changed()
                    }
                },
                "Delete an entry" to { deleteEntries(s) },
                "Edit counts" to { editCounts(s) },
                "§Clear" to {},
                "Delete history" to { deleteHistory(s) },
                "Reset attendance" to { resetAttendance(s) },
                "§Remove" to {},
                "Delete subject" to { delete(setOf(s.id)) }
            )
        )
    }

    private fun editCounts(s: Subject) {
        askText("Attended / held", "e.g. 18/24", "${s.attended}/${s.held}") { text ->
            val parts = text.split("/").map { it.trim().toIntOrNull() }
            val attended = parts.getOrNull(0)
            val held = parts.getOrNull(1)
            if (parts.size == 2 && attended != null && held != null &&
                held in 0..10000 && attended in 0..held
            ) {
                db.setAttendance(s.id, attended, held)
                changed()
            } else {
                toast("Use the form 18/24")
            }
        }
    }
}