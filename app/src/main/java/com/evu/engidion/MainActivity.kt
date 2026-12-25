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
        findViewById<View>(R.id.root).padForSystemBars(Int.MAX_VALUE)
        drawer = findViewById(R.id.drawer)
        findViewById<View>(R.id.drawer_list).padForSystemBars(Int.MAX_VALUE)
        setupHeader()
        closeDrawerOnBack()

        findViewById<RecyclerView>(R.id.list).adapter = adapter
        applyLayout()
        search = findViewById(R.id.search)
        search.hint = "Search subjects, or /today"
        search.onTextChanged { refresh() }
        search.commands()

        addBottomBar()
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

    /** Four shortcuts along the bottom of the home screen. */
    private fun addBottomBar() {
        val density = resources.displayMetrics.density
        fun dp(v: Int) = (v * density).toInt()
        val root = findViewById<android.widget.FrameLayout>(R.id.root)
        val ink = com.google.android.material.color.MaterialColors.getColor(this, com.google.android.material.R.attr.colorOnSurface, android.graphics.Color.WHITE)
        val muted = com.google.android.material.color.MaterialColors.getColor(this, com.google.android.material.R.attr.colorOnSurfaceVariant, android.graphics.Color.GRAY)
        val accent = com.google.android.material.color.MaterialColors.getColor(this, androidx.appcompat.R.attr.colorPrimary, android.graphics.Color.GREEN)
        val panel = com.google.android.material.color.MaterialColors.getColor(this, com.google.android.material.R.attr.colorSurfaceContainerHigh, android.graphics.Color.DKGRAY)
        val height = dp(62)
        val bar = android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.HORIZONTAL
            background = android.graphics.drawable.GradientDrawable().apply {
                cornerRadii = floatArrayOf(dp(24).toFloat(), dp(24).toFloat(), dp(24).toFloat(), dp(24).toFloat(), 0f, 0f, 0f, 0f)
                setColor(panel)
            }
            elevation = dp(6).toFloat()
        }
        listOf(
            Triple(Icons.TODAY, "Today", TodayActivity::class.java),
            Triple(Icons.CLOCK, "Timetable", TimetableActivity::class.java),
            Triple(Icons.TASKS, "Tasks", TasksActivity::class.java),
            Triple(Icons.GRID, "Apps", MyAppsActivity::class.java)
        ).forEach { (icon, name, target) ->
            bar.addView(android.widget.LinearLayout(this).apply {
                orientation = android.widget.LinearLayout.VERTICAL
                gravity = android.view.Gravity.CENTER
                isClickable = true
                background = android.graphics.drawable.RippleDrawable(
                    android.content.res.ColorStateList.valueOf((accent and 0x00FFFFFF) or 0x33000000), null,
                    android.graphics.drawable.ColorDrawable(android.graphics.Color.WHITE)
                )
                addView(android.widget.ImageView(context).apply { setImageDrawable(LineIcon(icon, ink)) },
                    android.widget.LinearLayout.LayoutParams(dp(24), dp(24)))
                addView(android.widget.TextView(context).apply {
                    text = name; textSize = 11f; setTextColor(muted); gravity = android.view.Gravity.CENTER
                    setPadding(0, dp(3), 0, 0)
                })
                setOnClickListener { v ->
                    v.animate().scaleX(0.92f).scaleY(0.92f).setDuration(70).withEndAction {
                        v.animate().scaleX(1f).scaleY(1f).setDuration(110).start()
                        startActivity(Intent(this@MainActivity, target))
                    }.start()
                }
            }, android.widget.LinearLayout.LayoutParams(0, -1, 1f))
        }
        root.addView(bar, android.widget.FrameLayout.LayoutParams(-1, height, android.view.Gravity.BOTTOM))
        // Everything else sits above the bar
        (root.getChildAt(0).layoutParams as android.widget.FrameLayout.LayoutParams).bottomMargin = height
        val fab = findViewById<View>(R.id.fab)
        (fab.layoutParams as android.widget.FrameLayout.LayoutParams).bottomMargin += height
        root.getChildAt(0).requestLayout()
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
        /** An entry the user can hold to hide; it comes back from Settings > Hidden items. */
        fun item(icon: String, label: String, onClick: () -> Unit) {
            val id = "menu:$label"
            if (Hidden.isHidden(this, id)) return
            val row = iconRow(icon, label, false, null, indent = 0, onClick = onClick)
            row.setOnLongClickListener {
                menuSheet(label, listOf<Pair<String, () -> Unit>>(
                    "Hide from menu" to {
                        Hidden.hide(this, id)
                        toast("Hidden. Bring it back in Settings, Hidden items")
                        buildDrawer()
                    }
                ), icon = { Icons.UNMARK })
                true
            }
            items.addView(row)
        }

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
        item(Icons.SEARCH, "Search everything") { go(SearchActivity::class.java) }
        item(Icons.TODAY, "Today") { go(TodayActivity::class.java) }

        section("Plan") {
            item(Icons.CALENDAR, "Calendar") { go(CalendarActivity::class.java) }
            item(Icons.CLOCK, "Timetable") { go(TimetableActivity::class.java) }
            item(Icons.TASKS, "Tasks") { go(TasksActivity::class.java) }
            item(Icons.NOTE, "Assignments") { go(AssignmentsActivity::class.java) }
        }

        section("Track") {
            item(Icons.ATTENDANCE, "Attendance") { go(AttendanceActivity::class.java) }
            item(Icons.SIGMA, "Marks and grades") { go(MarksActivity::class.java) }
            item(Icons.TASKS, "Term work and survey") { go(TermWorkActivity::class.java) }
            item(Icons.WAVE, "Weekly review") { go(WeeklyActivity::class.java) }
        }

        section("Tools") {
            item(Icons.TIMER, "Study timer") { go(StudyActivity::class.java) }
            item(Icons.CALC, "Calculators") { go(CalculatorHubActivity::class.java) }
        }

        section("Library") {
            item(Icons.IMP, "Important") {
                startActivity(
                    Intent(this, SubjectActivity::class.java).putExtra("id", SubjectActivity.IMPORTANT)
                )
            }
            item(Icons.GRID, "Collections") { go(CollectionsActivity::class.java) }
            Collections.all(this).forEach { collection ->
                add(Icons.FOLDER, collection.name, indent = 20) {
                    startActivity(
                        Intent(this, CollectionActivity::class.java).putExtra("id", collection.id)
                    )
                }
            }
        }

        section("App") {
            item(Icons.MOVE_IN, "Import subject pack") {
                drawer.closeDrawers()
                pickPack.launch(arrayOf("*/*"))
            }
            add(Icons.SETTINGS, "Settings") { go(SettingsActivity::class.java) }
        }
    }

    private fun sorted(list: List<Subject>) = HomeSort.apply(this, list)

    private fun categories() = db.subjects().map { it.category }
        .filter { it.isNotEmpty() }.distinct().sorted()

    private var loadTicket = 0

    /** Reads off the main thread and draws back on it. Only the newest request is drawn. */
    private fun refresh() {
        val mine = ++loadTicket
        kotlin.concurrent.thread {
            val all = sorted(db.subjects())
            val categories = all.map { it.category }.filter { it.isNotEmpty() }.distinct().sorted()
            runOnUiThread { if (mine == loadTicket && !isDestroyed) render(all, categories) }
        }
    }

    private fun render(all: List<Subject>, categories: List<String>) {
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
        val card = (findViewById<RecyclerView>(R.id.list).findViewHolderForAdapterPosition(position)
                as? RowAdapter.Holder)?.card
        if (card == null) {
            startActivity(intent)
            return
        }
        // The subject opens out of the card, as a clean expanding window
        startActivity(intent, android.app.ActivityOptions.makeClipRevealAnimation(card, 0, 0, card.width, card.height).toBundle())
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