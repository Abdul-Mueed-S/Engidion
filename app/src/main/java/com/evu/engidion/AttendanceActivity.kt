package com.evu.engidion

import android.os.Bundle
import android.view.View
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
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

class AttendanceActivity : AppCompatActivity() {

    private val db by lazy { Db.get(this) }
    private val adapter = RowAdapter(::details, ::more)
    private var shown: List<Subject> = emptyList()

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setupList("Attendance", adapter)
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
        shown = db.subjects()
        adapter.submit(shown.map {
            Row(it.name, Attendance.status(it, target), Attendance.percent(it))
        })
        findViewById<View>(R.id.empty).visibility =
            if (shown.isEmpty()) View.VISIBLE else View.GONE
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
        val s = shown.getOrNull(position) ?: return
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
                        db.deleteSubject(s.id)
                        Shortcuts.remove(this, s.id)
                        Shortcuts.publish(this)
                        changed()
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