package com.evu.engidion

import android.os.Bundle
import android.view.View
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.enableEdgeToEdge
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.dialog.MaterialAlertDialogBuilder

object Attendance {
    fun target(context: android.content.Context) =
        context.getSharedPreferences("settings", android.content.Context.MODE_PRIVATE)
            .getInt("attendance_target", 75)

    fun percent(s: Subject) = if (s.held == 0) "–" else "${s.attended * 100 / s.held}%"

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
    private lateinit var cards: CardController

    private val sorts = listOf(
        "Name A–Z", "Date created (ascending)", "Date created (descending)",
        "Lowest %", "Highest %", Sorting.MANUAL
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setupList("Attendance", adapter)
        cards = CardController(this, adapter, ::refresh, null, actions = ::actions)
        // "My order" is shared with the home screen
        cards.enableDrag(
            "attendance", "order_subjects",
            allIds = { sorted(db.subjects()).map { it.id } }
        )
        addSortButton("attendance", sorts, ::refresh)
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

    private fun refresh() {
        val target = Attendance.target(this)
        findViewById<MaterialToolbar>(R.id.toolbar).subtitle =
            "Sem ${Semester.current(this)}  ·  Target $target%"
        shown = sorted(db.subjects())
        adapter.submit(shown.map {
            Row(
                it.name, Attendance.status(it, target), Attendance.percent(it),
                id = it.id, selected = it.id in cards.selected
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
            db.deleteSubject(it)
            Shortcuts.remove(this, it)
        }
        Shortcuts.publish(this)
        cards.selected.clear()
        changed()
    }

    private fun actions(ids: Set<Long>): List<Pair<String, () -> Unit>> = listOf(
        "Mark present" to { mark(ids, true) },
        "Mark absent" to { mark(ids, false) },
        "Delete subjects" to {
            confirm("Delete ${ids.size} subject(s)? Their files and attendance are removed too.") {
                delete(ids)
            }
        }
    )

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
        val s = shown.getOrNull(position) ?: return
        if (cards.selecting) {
            cards.toggle(s.id)
            return
        }
        val history = db.log(s.id).joinToString("\n") {
            val result = if (it.present) "✓ Present" else "✗ Absent"
            "$result   ${formatWhen(it.time)}"
        }.ifEmpty { "No dated entries yet" }

        val text = TextView(this).apply {
            val pad = (24 * resources.displayMetrics.density).toInt()
            setPadding(pad, pad / 2, pad, 0)
            setLineSpacing(0f, 1.4f)
            this.text = "${Attendance.percent(s)}  ·  " +
                    "${Attendance.status(s, Attendance.target(context))}\n\nHistory\n$history"
        }
        MaterialAlertDialogBuilder(this)
            .setTitle(s.name)
            .setView(ScrollView(this).apply { addView(text) })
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

    private fun more(position: Int) {
        val s = shown.getOrNull(position) ?: return
        if (cards.selecting) {
            cards.toggle(s.id)
            return
        }
        val choices = arrayOf("Undo last entry", "Edit counts", "Delete subject")
        MaterialAlertDialogBuilder(this)
            .setTitle(s.name)
            .setItems(choices) { _, which ->
                when (which) {
                    0 -> {
                        val last = db.log(s.id).firstOrNull()
                        if (last == null) {
                            toast("Nothing to undo")
                        } else {
                            db.undoMark(s.id, last)
                            changed()
                        }
                    }
                    1 -> editCounts(s)
                    2 -> confirm("Delete \"${s.name}\"? Its files and attendance are removed too.") {
                        delete(setOf(s.id))
                    }
                }
            }
            .show()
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