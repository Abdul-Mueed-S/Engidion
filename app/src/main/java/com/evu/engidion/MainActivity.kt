package com.evu.engidion

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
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

    private var semestersOpen = false

    private val semesters = (1..Semester.COUNT).map { "Sem $it" }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        findViewById<View>(R.id.root).padForSystemBars()
        drawer = findViewById(R.id.drawer)
        findViewById<View>(R.id.drawer_list).padForSystemBars()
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
        val items = findViewById<LinearLayout>(R.id.drawer_items)
        items.removeAllViews()
        fun add(
            icon: String, label: String, selected: Boolean = false, end: String? = null,
            indent: Int = 0, onClick: () -> Unit
        ) {
            items.addView(
                iconRow(icon, label, selected, end, indent = indent, onClick = onClick)
            )
        }
        fun go(target: Class<*>) = startActivity(Intent(this, target))

        val current = Semester.current(this)
        add(Icons.CAP, "Semester $current", end = if (semestersOpen) Icons.UP else Icons.DOWN) {
            semestersOpen = !semestersOpen
            buildDrawer()
        }
        if (semestersOpen) {
            semesters.forEachIndexed { index, name ->
                val chosen = index + 1 == current
                add(
                    if (chosen) Icons.DONE else Icons.NOT_DONE, name,
                    selected = chosen, indent = 20
                ) {
                    Semester.set(this, index + 1)
                    semestersOpen = false
                    category = ALL_CHIP
                    cards.selected.clear()
                    drawer.closeDrawers()
                    changed()
                }
            }
        }

        items.addView(sectionLabel("Study"))
        add(Icons.TASKS, "Tasks") { go(TasksActivity::class.java) }
        add(Icons.ATTENDANCE, "Attendance") { go(AttendanceActivity::class.java) }
        add(Icons.IMP, "Important") {
            startActivity(
                Intent(this, SubjectActivity::class.java).putExtra("id", SubjectActivity.IMPORTANT)
            )
        }
        items.addView(sectionLabel("App"))
        add(Icons.MOVE_IN, "Move data here") { moveData() }
        add(Icons.SETTINGS, "Settings") { go(SettingsActivity::class.java) }
    }

    /** Brings subjects of another semester into this one, keeping only what the user ticks. */
    private fun moveData() {
        val current = Semester.current(this)
        val all = db.allSubjects()
        val others = (1..Semester.COUNT).filter { sem -> sem != current && all.any { it.sem == sem } }
        if (others.isEmpty()) {
            toast("No other semester has subjects")
            return
        }
        menuSheet(
            "Move into Sem $current from",
            others.map { from ->
                "Sem $from  ·  ${all.count { it.sem == from }} subject(s)" to { pickSubjects(from, current) }
            },
            icon = { Icons.CAP }
        )
    }

    private fun pickSubjects(from: Int, current: Int) {
        val subjects = db.allSubjects().filter { it.sem == from }
        val ticked = BooleanArray(subjects.size) { true }
        MaterialAlertDialogBuilder(this)
            .setTitle("Subjects to move from Sem $from")
            .setMultiChoiceItems(subjects.map { it.name }.toTypedArray(), ticked) { _, which, on ->
                ticked[which] = on
            }
            .setPositiveButton("Next") { _, _ ->
                val chosen = subjects.filterIndexed { index, _ -> ticked[index] }
                if (chosen.isEmpty()) toast("No subject chosen")
                else pickCarry(from, current, chosen, chosen.size == subjects.size)
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun pickCarry(from: Int, current: Int, chosen: List<Subject>, everything: Boolean) {
        val labels = arrayOf(
            "Subject categories", "File categories", "IMP marks", "Attendance records",
            "Tasks (unticked stay in Sem $from)"
        )
        val ticked = BooleanArray(labels.size) { true }
        MaterialAlertDialogBuilder(this)
            .setTitle("Carry over (unticked are reset)")
            .setMultiChoiceItems(labels, ticked) { _, which, on -> ticked[which] = on }
            .setPositiveButton("Move") { _, _ ->
                val carry = Carry(ticked[0], ticked[1], ticked[2], ticked[3], ticked[4])
                db.carry(chosen.map { it.id }.toSet(), current, carry)
                var tasks = 0
                if (carry.tasks) {
                    val names = chosen.map { it.name }.toSet()
                    val taskDb = TaskDb.get(this)
                    // Tasks without a subject move only when every subject moves
                    taskDb.everything().filter {
                        it.sem == from && (it.subject in names || (everything && it.subject.isEmpty()))
                    }.forEach {
                        taskDb.save(it.copy(sem = current))
                        tasks++
                    }
                }
                toast("Moved ${chosen.size} subject(s) and $tasks task(s)")
                drawer.closeDrawers()
                changed()
            }
            .setNegativeButton("Cancel", null)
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
        menuSheet(
            subject.name,
            listOf(
                "Edit" to {
                    subjectDialog(subject) { name, cat ->
                        db.updateSubject(subject.id, name, cat)
                        changed()
                    }
                },
                "Move to semester" to { move("\"${subject.name}\"", setOf(subject.id)) },
                "Add to home screen" to { Shortcuts.pin(this, subject) },
                "Delete" to {
                    confirm("Delete \"${subject.name}\" and everything in it?") {
                        delete(setOf(subject.id))
                    }
                }
            )
        )
    }

    private fun move(what: String, ids: Set<Long>) {
        menuSheet(
            "Move $what to",
            semesters.mapIndexed { index, name ->
                name to {
                    ids.forEach { db.moveSubject(it, index + 1) }
                    cards.selected.clear()
                    changed()
                }
            },
            icon = { Icons.CAP }
        )
    }
}