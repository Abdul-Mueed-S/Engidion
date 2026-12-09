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
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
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

    private val sorts = HomeSort.OPTIONS

    private var semestersOpen = false

    private val semesters = (1..Semester.COUNT).map { "Sem $it" }

    private val pickPack =
        registerForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) startImport(uri, "from a shared subject") { changed() }
        }

    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        applyLayout()
        refresh()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        window.sharedElementsUseOverlay = false
        setExitSharedElementCallback(com.google.android.material.transition.platform.MaterialContainerTransformSharedElementCallback())
        window.exitTransition = com.google.android.material.transition.platform.Hold()
        window.reenterTransition = com.google.android.material.transition.platform.Hold()
        findViewById<View>(R.id.root).padForSystemBars(Int.MAX_VALUE)
        drawer = findViewById(R.id.drawer)
        findViewById<View>(R.id.drawer_list).padForSystemBars(Int.MAX_VALUE)
        setupHeader()
        closeDrawerOnBack()

        findViewById<RecyclerView>(R.id.list).adapter = adapter
        applyLayout()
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

    private fun applyLayout() {
        val mode = HomeLayout.mode(this)
        // More columns when the screen is wide, such as in landscape
        val width = resources.configuration.screenWidthDp
        val spans = if (mode == "Grid") maxOf(2, width / 180) else if (width >= 600) 2 else 1
        findViewById<RecyclerView>(R.id.list).layoutManager =
            if (spans > 1) GridLayoutManager(this, spans) else LinearLayoutManager(this)
        adapter.tile = mode == "Grid"
        adapter.compact = mode == "Compact"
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
        applyLayout()
        drawer.closeDrawers()
        // Names are cleared so that only the card being opened ever carries it
        findViewById<RecyclerView>(R.id.list)?.let { list ->
            for (i in 0 until list.childCount) {
                (list.getChildViewHolder(list.getChildAt(i)) as? RowAdapter.Holder)?.card?.transitionName = null
            }
        }
        changed()
    }

    private fun changed() {
        refresh()
        buildDrawer()
        Shortcuts.publish(this)
        AttendanceWidget.refresh(this)
        ClassAlerts.rescheduleAll(this)
        WeeklyReview.schedule(this)
        Ocr.sweep(this)
        Storage.backfill(this)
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

        // Sections fold shut with a tap, and stay that way
        val folded = getSharedPreferences("drawer", MODE_PRIVATE)
        fun section(name: String, content: () -> Unit) {
            val open = !folded.getBoolean(name, false)
            items.addView(sectionLabel(name, open) {
                folded.edit().putBoolean(name, open).apply()
                buildDrawer()
            })
            if (open) content()
        }
        add(Icons.SEARCH, "Search everything") { go(SearchActivity::class.java) }
        add(Icons.TODAY, "Today") { go(TodayActivity::class.java) }

        section("Plan") {
            add(Icons.CALENDAR, "Calendar") { go(CalendarActivity::class.java) }
            add(Icons.CLOCK, "Timetable") { go(TimetableActivity::class.java) }
            add(Icons.TASKS, "Tasks") { go(TasksActivity::class.java) }
            add(Icons.NOTE, "Assignments") { go(AssignmentsActivity::class.java) }
        }

        section("Track") {
            add(Icons.ATTENDANCE, "Attendance") { go(AttendanceActivity::class.java) }
            add(Icons.SIGMA, "Marks and grades") { go(MarksActivity::class.java) }
            add(Icons.TASKS, "Term work and survey") { go(TermWorkActivity::class.java) }
            add(Icons.WAVE, "Weekly review") { go(WeeklyActivity::class.java) }
        }

        section("Tools") {
            add(Icons.TIMER, "Study timer") { go(StudyActivity::class.java) }
            add(Icons.SPARK, "Open Claude") { drawer.closeDrawers(); openClaude() }
        }

        section("Library") {
            add(Icons.IMP, "Important") {
                startActivity(
                    Intent(this, SubjectActivity::class.java).putExtra("id", SubjectActivity.IMPORTANT)
                )
            }
            add(Icons.GRID, "Collections") { go(CollectionsActivity::class.java) }
            Collections.all(this).forEach { collection ->
                add(Icons.FOLDER, collection.name, indent = 20) {
                    startActivity(
                        Intent(this, CollectionActivity::class.java).putExtra("id", collection.id)
                    )
                }
            }
        }

        section("App") {
            add(Icons.MOVE_IN, "Import subject pack") {
                drawer.closeDrawers()
                pickPack.launch(arrayOf("*/*"))
            }
            add(Icons.SETTINGS, "Settings") { go(SettingsActivity::class.java) }
        }
    }

    private fun sorted(list: List<Subject>) = HomeSort.apply(this, list)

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
            val details = listOf(
                if (HomeLayout.flag(this, "category", true)) it.category else "",
                if (HomeLayout.flag(this, "count", true)) "${it.count} item(s)" else "",
                if (HomeLayout.flag(this, "attendance", false)) "${Attendance.percent(it)} attended" else ""
            ).filter { text -> text.isNotEmpty() }.joinToString("  ·  ")
            Row(
                it.name, details, initials, id = it.id, selected = it.id in cards.selected,
                color = it.color.takeIf { c -> c != 0 }, icon = Icons.SUBJECT[it.icon]
            )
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
        "Share subject pack" to { shareSubjects(ids) },
        "Colour and icon" to {
            val chosen = shown.filter { it.id in ids }
            if (chosen.isNotEmpty()) pickLook(chosen) {
                cards.selected.clear()
                changed()
            }
        },
        "Delete" to { delete(ids) }
    )

    private fun delete(ids: Set<Long>) {
        ids.forEach {
            db.trashSubject(it)
            Shortcuts.remove(this, it)
        }
        cards.selected.clear()
        changed()
        undoBar("Deleted ${ids.size} subject(s)") {
            ids.forEach { db.restoreSubject(it) }
            changed()
        }
    }

    private fun open(position: Int) {
        val subject = shown.getOrNull(position) ?: return
        if (cards.selecting) {
            cards.toggle(subject.id)
            return
        }
        val intent = Intent(this, SubjectActivity::class.java).putExtra("id", subject.id)
        // The card grows into the subject screen, and shrinks back into place on the way out
        val card = (findViewById<RecyclerView>(R.id.list).findViewHolderForAdapterPosition(position)
                as? RowAdapter.Holder)?.card
        if (card == null) {
            startActivity(intent)
            return
        }
        card.transitionName = SubjectActivity.TRANSITION
        startActivity(intent, android.app.ActivityOptions.makeSceneTransitionAnimation(this, card, SubjectActivity.TRANSITION).toBundle())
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
                "Colour and icon" to { pickLook(listOf(subject)) { changed() } },
                "Share subject pack" to { shareSubjects(setOf(subject.id)) },
                "Move to semester" to { move("\"${subject.name}\"", setOf(subject.id)) },
                "Add to home screen" to { Shortcuts.pin(this, subject) },
                "Delete" to { delete(setOf(subject.id)) }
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