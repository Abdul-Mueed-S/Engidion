package com.evu.engidion

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.EditText
import android.widget.HorizontalScrollView
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.floatingactionbutton.ExtendedFloatingActionButton

class MainActivity : AppCompatActivity() {

    private val db by lazy { Db.get(this) }
    private val adapter = RowAdapter(::open, ::options)
    private var shown: List<Subject> = emptyList()
    private var category = "All"
    private lateinit var search: EditText
    private val semesters = (1..Semester.COUNT).map { "Sem $it" }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_list)
        findViewById<View>(R.id.root).padForSystemBars()
        findViewById<MaterialToolbar>(R.id.toolbar).apply {
            title = "  Engidion"
            setLogo(R.drawable.ic_logo)
            addAction(this, "Tasks") {
                startActivity(Intent(this@MainActivity, TasksActivity::class.java))
            }
            addAction(this, "★ Important") {
                startActivity(
                    Intent(this@MainActivity, SubjectActivity::class.java)
                        .putExtra("id", SubjectActivity.IMPORTANT)
                )
            }
            addAction(this, "Attendance") {
                startActivity(Intent(this@MainActivity, AttendanceActivity::class.java))
            }
            addAction(this, "Settings") {
                startActivity(Intent(this@MainActivity, SettingsActivity::class.java))
            }
        }
        findViewById<View>(R.id.unit_scroll).visibility = View.VISIBLE
        findViewById<RecyclerView>(R.id.list).adapter = adapter
        search = findViewById(R.id.search)
        search.hint = "Search subjects"
        search.onTextChanged { refresh() }
        findViewById<ExtendedFloatingActionButton>(R.id.fab).apply {
            text = "New subject"
            setOnClickListener {
                subjectDialog(null) { name, cat ->
                    db.addSubject(name, cat)
                    changed()
                }
            }
        }
    }

    private fun addAction(toolbar: MaterialToolbar, label: String, action: () -> Unit) {
        toolbar.menu.add(label).setOnMenuItemClickListener {
            action()
            true
        }
    }

    override fun onResume() {
        super.onResume()
        changed()
        scrollToSemester()
    }

    private fun changed() {
        refresh()
        Shortcuts.publish(this)
    }

    private fun scrollToSemester() {
        val scroll = findViewById<HorizontalScrollView>(R.id.unit_scroll)
        scroll.post {
            val chips = findViewById<ChipGroup>(R.id.unit_chips)
            for (i in 0 until chips.childCount) {
                val chip = chips.getChildAt(i) as Chip
                if (chip.isChecked) scroll.smoothScrollTo(chip.left, 0)
            }
        }
    }

    private fun refresh() {
        val sem = Semester.current(this)
        findViewById<ChipGroup>(R.id.unit_chips).show(semesters, "Sem $sem") {
            Semester.set(this, semesters.indexOf(it) + 1)
            category = "All"
            changed()
        }

        val all = db.subjects()
        val categories = listOf("All") + all.map { it.category }.distinct().sorted()
        if (category !in categories) category = "All"
        findViewById<ChipGroup>(R.id.chips).show(categories, category) {
            category = it
            refresh()
        }
        val query = search.text.toString().trim()
        shown = all.filter {
            (category == "All" || it.category == category) && it.name.contains(query, ignoreCase = true)
        }
        adapter.submit(shown.map {
            val initials = it.name.split(" ").filter { word -> word.isNotBlank() }
                .take(2).joinToString("") { word -> word.take(1).uppercase() }
            Row(it.name, "${it.category}  ·  ${it.count} item(s)", initials)
        })
        findViewById<View>(R.id.empty).visibility =
            if (shown.isEmpty()) View.VISIBLE else View.GONE
    }

    private fun open(position: Int) {
        val subject = shown.getOrNull(position) ?: return
        startActivity(Intent(this, SubjectActivity::class.java).putExtra("id", subject.id))
    }

    private fun options(position: Int) {
        val subject = shown.getOrNull(position) ?: return
        MaterialAlertDialogBuilder(this)
            .setTitle(subject.name)
            .setItems(arrayOf("Edit", "Move to semester", "Add to home screen", "Delete")) { _, which ->
                when (which) {
                    0 -> subjectDialog(subject) { name, cat ->
                        db.updateSubject(subject.id, name, cat)
                        changed()
                    }
                    1 -> move(subject)
                    2 -> Shortcuts.pin(this, subject)
                    3 -> confirm("Delete \"${subject.name}\" and everything in it?") {
                        db.deleteSubject(subject.id)
                        Shortcuts.remove(this, subject.id)
                        changed()
                    }
                }
            }
            .show()
    }

    private fun move(subject: Subject) {
        MaterialAlertDialogBuilder(this)
            .setTitle("Move \"${subject.name}\" to")
            .setItems(semesters.toTypedArray()) { _, which ->
                db.moveSubject(subject.id, which + 1)
                changed()
            }
            .show()
    }
}