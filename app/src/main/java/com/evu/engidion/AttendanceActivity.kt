package com.evu.engidion

import android.os.Bundle
import android.view.View
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.dialog.MaterialAlertDialogBuilder

class AttendanceActivity : AppCompatActivity() {

    private val db by lazy { Db.get(this) }
    private val adapter = RowAdapter(::mark, ::mark)
    private val prefs by lazy { getSharedPreferences("settings", MODE_PRIVATE) }
    private var shown: List<Subject> = emptyList()

    private val target get() = prefs.getInt("attendance_target", 75)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_list)
        findViewById<View>(R.id.root).padForSystemBars()
        listOf(R.id.search, R.id.chip_scroll, R.id.fab).forEach {
            findViewById<View>(it).visibility = View.GONE
        }
        findViewById<MaterialToolbar>(R.id.toolbar).apply {
            title = "Attendance"
            menu.add("Set target %").setOnMenuItemClickListener {
                askText("Target %", "1 to 99", "$target") { text ->
                    val value = text.toIntOrNull()
                    if (value != null && value in 1..99) {
                        prefs.edit().putInt("attendance_target", value).apply()
                        refresh()
                    } else {
                        toast("Enter a number from 1 to 99")
                    }
                }
                true
            }
        }
        findViewById<RecyclerView>(R.id.list).adapter = adapter
        refresh()
    }

    private fun status(s: Subject): String {
        if (s.held == 0) return "No classes yet"
        val count = "${s.attended}/${s.held}"
        return if (s.attended * 100 >= target * s.held) {
            val canMiss = s.attended * 100 / target - s.held
            "$count  ·  can miss $canMiss"
        } else {
            val rest = 100 - target
            val need = (target * s.held - 100 * s.attended + rest - 1) / rest
            "$count  ·  attend next $need"
        }
    }

    private fun refresh() {
        findViewById<MaterialToolbar>(R.id.toolbar).subtitle = "Target $target%"
        shown = db.subjects()
        adapter.submit(shown.map {
            val percent = if (it.held == 0) "–" else "${it.attended * 100 / it.held}%"
            Row(it.name, status(it), percent)
        })
        findViewById<View>(R.id.empty).visibility =
            if (shown.isEmpty()) View.VISIBLE else View.GONE
    }

    private fun mark(position: Int) {
        val s = shown.getOrNull(position) ?: return
        MaterialAlertDialogBuilder(this)
            .setTitle(s.name)
            .setItems(arrayOf("Present", "Absent", "Edit counts")) { _, which ->
                when (which) {
                    0 -> save(s.id, s.attended + 1, s.held + 1)
                    1 -> save(s.id, s.attended, s.held + 1)
                    2 -> askText("Attended / held", "e.g. 18/24", "${s.attended}/${s.held}") { text ->
                        val parts = text.split("/").map { it.trim().toIntOrNull() }
                        val attended = parts.getOrNull(0)
                        val held = parts.getOrNull(1)
                        if (parts.size == 2 && attended != null && held != null &&
                            held in 0..10000 && attended in 0..held
                        ) {
                            save(s.id, attended, held)
                        } else {
                            toast("Use the form 18/24")
                        }
                    }
                }
            }
            .show()
    }

    private fun save(id: Long, attended: Int, held: Int) {
        db.setAttendance(id, attended, held)
        refresh()
    }
}