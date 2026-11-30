package com.evu.engidion

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.EditText
import androidx.activity.OnBackPressedCallback
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.GravityCompat
import androidx.drawerlayout.widget.DrawerLayout
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.chip.ChipGroup
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.floatingactionbutton.ExtendedFloatingActionButton

class MainActivity : AppCompatActivity() {

    private val db by lazy { Db.get(this) }
    private val adapter = RowAdapter(::open, ::options)
    private var shown: List<Subject> = emptyList()
    private var category = "All"
    private lateinit var search: EditText
    private lateinit var drawer: DrawerLayout

    private val drawerActions = mutableListOf<() -> Unit>()
    private val drawerAdapter = RowAdapter({ drawerActions.getOrNull(it)?.invoke() }) {}
    private var semestersOpen = false

    private val semesters = (1..Semester.COUNT).map { "Sem $it" }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        findViewById<View>(R.id.root).padForSystemBars()
        drawer = findViewById(R.id.drawer)
        findViewById<RecyclerView>(R.id.drawer_list).apply {
            adapter = drawerAdapter
            padForSystemBars()
        }
        findViewById<MaterialToolbar>(R.id.toolbar).apply {
            title = ""
            setNavigationIcon(R.drawable.ic_menu)
            setNavigationOnClickListener { drawer.openDrawer(GravityCompat.START) }
        }
        closeDrawerOnBack()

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

    private fun closeDrawerOnBack() {
        val back = object : OnBackPressedCallback(false) {
            override fun handleOnBackPressed() = drawer.closeDrawers()
        }
        onBackPressedDispatcher.addCallback(this, back)
        drawer.addDrawerListener(object : DrawerLayout.SimpleDrawerListener() {
            override fun onDrawerOpened(drawerView: View) {
                back.isEnabled = true
            }

            override fun onDrawerClosed(drawerView: View) {
                back.isEnabled = false
            }
        })
    }

    override fun onResume() {
        super.onResume()
        drawer.closeDrawers()
        changed()
    }

    private fun changed() {
        refresh()
        buildDrawer()
        Shortcuts.publish(this)
        AttendanceWidget.refresh(this)
    }

    private fun buildDrawer() {
        val rows = mutableListOf<Row>()
        drawerActions.clear()
        fun add(row: Row, action: () -> Unit) {
            rows.add(row)
            drawerActions.add(action)
        }
        fun link(title: String, section: String? = null) = Row(
            title, "", "", trailing = Trailing.CHEVRON, grouped = true, section = section
        )
        fun go(target: Class<*>) = startActivity(Intent(this, target))

        val current = Semester.current(this)
        add(Row("Semester $current", "", "", trailing = Trailing.TEXT, grouped = true,
            section = "Semester", label = if (semestersOpen) "▲" else "▼")) {
            semestersOpen = !semestersOpen
            buildDrawer()
        }
        if (semestersOpen) {
            semesters.forEachIndexed { index, name ->
                val trailing = if (index + 1 == current) Trailing.CHECK else Trailing.NONE
                add(Row("     $name", "", "", trailing = trailing, grouped = true)) {
                    Semester.set(this, index + 1)
                    semestersOpen = false
                    category = "All"
                    drawer.closeDrawers()
                    changed()
                }
            }
        }
        add(link("Tasks", "Study")) { go(TasksActivity::class.java) }
        add(link("Attendance")) { go(AttendanceActivity::class.java) }
        add(link("Important")) {
            startActivity(
                Intent(this, SubjectActivity::class.java).putExtra("id", SubjectActivity.IMPORTANT)
            )
        }
        add(link("Move data here", "Data")) { moveData() }
        add(link("Settings")) { go(SettingsActivity::class.java) }
        drawerAdapter.submit(rows)
    }

    /** Brings every subject and task of another semester into the current one. */
    private fun moveData() {
        val current = Semester.current(this)
        val others = (1..Semester.COUNT).filter { it != current }
        MaterialAlertDialogBuilder(this)
            .setTitle("Move into Sem $current from")
            .setItems(others.map { "Sem $it" }.toTypedArray()) { _, which ->
                val from = others[which]
                MaterialAlertDialogBuilder(this)
                    .setMessage("Move all subjects and tasks from Sem $from to Sem $current?")
                    .setPositiveButton("Move") { _, _ ->
                        val subjects = db.moveSemester(from, current)
                        val taskDb = TaskDb.get(this)
                        val tasks = taskDb.everything().filter { it.sem == from }
                        tasks.forEach { taskDb.save(it.copy(sem = current)) }
                        toast("Moved $subjects subject(s) and ${tasks.size} task(s)")
                        drawer.closeDrawers()
                        changed()
                    }
                    .setNegativeButton("Cancel", null)
                    .show()
            }
            .show()
    }

    private fun refresh() {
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