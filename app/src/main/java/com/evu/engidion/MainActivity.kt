package com.evu.engidion

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import androidx.activity.OnBackPressedCallback
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.widget.Toolbar
import androidx.core.view.GravityCompat
import androidx.drawerlayout.widget.DrawerLayout
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.chip.ChipGroup
import com.google.android.material.dialog.MaterialAlertDialogBuilder

class MainActivity : ListActivity() {

    private val db by lazy { Db.get(this) }
    private val adapter = RowAdapter(::open, ::options)
    private var shown: List<Subject> = emptyList()
    private var category = ALL_CHIP
    private lateinit var search: EditText
    private lateinit var drawer: DrawerLayout
    private lateinit var cards: CardController

    private val sorts = listOf(
        "Name A–Z", "Name Z–A", "Date created (ascending)", "Date created (descending)",
        "Most items", Sorting.MANUAL
    )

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
        setupHeader()
        closeDrawerOnBack()

        findViewById<RecyclerView>(R.id.list).adapter = adapter
        search = findViewById(R.id.search)
        search.hint = "Search subjects"
        search.onTextChanged { refresh() }

        cards = CardController(this, adapter, ::refresh, "New subject", ::newSubject, ::actions)
        cards.enableDrag(
            "subjects", "order_subjects",
            allIds = { sorted(db.subjects()).map { it.id } },
            chips = { findViewById(R.id.chips) },
            onDrop = { ids, chip ->
                if (chip == NEW_CHIP) newCategory { setCategory(ids, it) } else setCategory(ids, chip)
            }
        )
        addSortButton("subjects", sorts, ::refresh)
    }

    /** One row: menu button, category chips, then the sort and search icons. */
    private fun setupHeader() {
        val toolbar = findViewById<MaterialToolbar>(R.id.toolbar)
        toolbar.title = ""
        toolbar.setNavigationIcon(R.drawable.ic_menu)
        toolbar.setNavigationOnClickListener { drawer.openDrawer(GravityCompat.START) }
        toolbar.setContentInsetsRelative(0, 0)
        toolbar.contentInsetStartWithNavigation = 0
        toolbar.layoutParams = toolbar.layoutParams.apply {
            height = (64 * resources.displayMetrics.density).toInt()
        }

        val scroll = findViewById<View>(R.id.chip_scroll)
        (scroll.parent as ViewGroup).removeView(scroll)
        toolbar.addView(
            scroll,
            Toolbar.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            )
        )
        findViewById<View>(R.id.chips).setPadding(0, 0, 0, 0)
    }

    private fun newSubject() {
        subjectDialog(null) { name, cat ->
            db.addSubject(name, cat)
            changed()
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
                    category = ALL_CHIP
                    cards.selected.clear()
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

    private fun sorted(list: List<Subject>) = when (Sorting.choice(this, "subjects", sorts)) {
        "Name Z–A" -> list.reversed()
        // Ids only ever increase, so they give the order of creation
        "Date created (ascending)" -> list.sortedBy { it.id }
        "Date created (descending)" -> list.sortedByDescending { it.id }
        "Most items" -> list.sortedByDescending { it.count }
        Sorting.MANUAL -> Sorting.manual(this, "order_subjects", list) { it.id }
        else -> list
    }

    private fun categories() = db.subjects().map { it.category }
        .filter { it.isNotEmpty() }.distinct().sorted()

    private fun refresh() {
        val all = sorted(db.subjects())
        val categories = categories()
        if (category != ALL_CHIP && category !in categories) category = ALL_CHIP
        findViewById<ChipGroup>(R.id.chips).show(
            listOf(ALL_CHIP) + categories + NEW_CHIP, category,
            onHold = { old -> editCategory(old) { renameCategory(old, it) } }
        ) {
            if (it != NEW_CHIP) {
                category = it
                refresh()
            } else if (cards.selecting) {
                val ids = cards.selected.toSet()
                newCategory { name -> setCategory(ids, name) }
            } else {
                toast("Drag a subject onto + to make a category")
                refresh()
            }
        }
        val query = search.text.toString().trim()
        shown = all.filter {
            (category == ALL_CHIP || it.category == category) &&
                    it.name.contains(query, ignoreCase = true)
        }
        adapter.submit(shown.map {
            val initials = it.name.split(" ").filter { word -> word.isNotBlank() }
                .take(2).joinToString("") { word -> word.take(1).uppercase() }
            val details = listOf(it.category, "${it.count} item(s)")
                .filter { text -> text.isNotEmpty() }.joinToString("  ·  ")
            Row(it.name, details, initials, id = it.id, selected = it.id in cards.selected)
        })
        cards.sync()
        findViewById<View>(R.id.empty).visibility =
            if (shown.isEmpty()) View.VISIBLE else View.GONE
    }

    private fun setCategory(ids: Set<Long>, name: String) {
        db.subjects().filter { it.id in ids }.forEach { db.updateSubject(it.id, it.name, name) }
        cards.selected.clear()
        changed()
    }

    private fun renameCategory(old: String, new: String) {
        if (category == old) category = new.ifEmpty { ALL_CHIP }
        setCategory(db.subjects().filter { it.category == old }.map { it.id }.toSet(), new)
    }

    private fun actions(ids: Set<Long>): List<Pair<String, () -> Unit>> = listOf(
        "Move to category" to { pickCategory(categories()) { setCategory(ids, it) } },
        "Move to semester" to { move("${ids.size} subject(s)", ids) },
        "Delete" to {
            confirm("Delete ${ids.size} subject(s) and everything in them?") { delete(ids) }
        }
    )

    private fun delete(ids: Set<Long>) {
        ids.forEach {
            db.deleteSubject(it)
            Shortcuts.remove(this, it)
        }
        cards.selected.clear()
        changed()
    }

    private fun open(position: Int) {
        val subject = shown.getOrNull(position) ?: return
        if (cards.selecting) {
            cards.toggle(subject.id)
            return
        }
        startActivity(Intent(this, SubjectActivity::class.java).putExtra("id", subject.id))
    }

    private fun options(position: Int) {
        val subject = shown.getOrNull(position) ?: return
        if (cards.selecting) {
            cards.toggle(subject.id)
            return
        }
        MaterialAlertDialogBuilder(this)
            .setTitle(subject.name)
            .setItems(arrayOf("Edit", "Move to semester", "Add to home screen", "Delete")) { _, which ->
                when (which) {
                    0 -> subjectDialog(subject) { name, cat ->
                        db.updateSubject(subject.id, name, cat)
                        changed()
                    }
                    1 -> move("\"${subject.name}\"", setOf(subject.id))
                    2 -> Shortcuts.pin(this, subject)
                    3 -> confirm("Delete \"${subject.name}\" and everything in it?") {
                        delete(setOf(subject.id))
                    }
                }
            }
            .show()
    }

    private fun move(what: String, ids: Set<Long>) {
        MaterialAlertDialogBuilder(this)
            .setTitle("Move $what to")
            .setItems(semesters.toTypedArray()) { _, which ->
                ids.forEach { db.moveSubject(it, which + 1) }
                cards.selected.clear()
                changed()
            }
            .show()
    }
}