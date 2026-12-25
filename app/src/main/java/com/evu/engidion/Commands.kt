package com.evu.engidion

import android.content.Context
import android.content.Intent
import android.text.InputFilter
import android.view.KeyEvent
import android.view.inputmethod.EditorInfo
import android.widget.EditText

/** "/name" typed in a search bar opens that screen. */
object Commands {
    private val screens: LinkedHashMap<String, Class<*>> = linkedMapOf(
        "today" to TodayActivity::class.java, "tasks" to TasksActivity::class.java,
        "timetable" to TimetableActivity::class.java, "calendar" to CalendarActivity::class.java,
        "attendance" to AttendanceActivity::class.java, "marks" to MarksActivity::class.java,
        "assignments" to AssignmentsActivity::class.java, "termwork" to TermWorkActivity::class.java,
        "study" to StudyActivity::class.java, "weekly" to WeeklyActivity::class.java,
        "collections" to CollectionsActivity::class.java, "trash" to TrashActivity::class.java,
        "apps" to MyAppsActivity::class.java, "calculator" to CalculatorHubActivity::class.java,
        "rules" to RulesActivity::class.java, "screentime" to ScreenTimeActivity::class.java,
        "search_everything" to SearchActivity::class.java,
        "settings" to SettingsActivity::class.java,
        "settings/appearance" to AppearanceActivity::class.java,
        "settings/themes" to ThemesActivity::class.java,
        "settings/backup" to BackupActivity::class.java,
        "settings/transfer" to TransferActivity::class.java,
        "home" to MainActivity::class.java
    )

    /** Screens that need to know which tool or subject to show. */
    private fun inner(c: Context): LinkedHashMap<String, Intent> {
        fun key(text: String) = text.lowercase().replace(' ', '_')
        val out = linkedMapOf(
            "scientific" to Intent(c, CasioActivity::class.java),
            "tools" to Intent(c, ToolsActivity::class.java),
            "multimeter" to Intent(c, ToolsActivity::class.java).putExtra("group", "meter"),
            "timer" to Intent(c, TimerActivity::class.java)
        )
        ToolBox.ALL.forEach { out["tool_${key(it.title)}"] = Intent(c, ToolActivity::class.java).putExtra("id", it.id) }
        Db.get(c).subjects().forEach { s ->
            listOf(
                "exam" to ExamActivity::class.java, "notes" to NotesActivity::class.java,
                "marks" to SubjectMarksActivity::class.java
            ).forEach { (prefix, screen) -> out["${prefix}_${key(s.name)}"] = Intent(c, screen).putExtra("id", s.id) }
        }
        return out
    }

    fun names(c: Context) = screens.keys.toList() +
            (1..Semester.COUNT).map { "sem_$it" } +
            Db.get(c).subjects().map { it.name.lowercase().replace(' ', '_') } + inner(c).keys

    /** Returns false when [text] is not a command, so the box can treat it as a search. */
    fun run(c: Context, text: String): Boolean {
        if (!text.startsWith("/")) return false
        var name = text.drop(1).trim().lowercase().replace(' ', '_')
        if (name == "search_everyting" || name == "search") name = "search_everything"
        val screen = screens[name]
        val sem = name.removePrefix("sem_").toIntOrNull()?.takeIf { name.startsWith("sem_") && it in 1..Semester.COUNT }
        val subject = Db.get(c).subjects().find { it.name.lowercase().replace(' ', '_') == name }
        val deeper = inner(c)[name]
        when {
            deeper != null -> c.startActivity(deeper)
            screen != null -> c.startActivity(Intent(c, screen))
            sem != null -> {
                Semester.set(c, sem)
                c.startActivity(Intent(c, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP))
            }
            subject != null -> c.startActivity(Intent(c, SubjectActivity::class.java).putExtra("id", subject.id))
            else -> {
                val matches = names(c).filter { it.startsWith(name) }.ifEmpty { names(c) }
                c.menuSheet("Go to", matches.map { n -> "/$n" to { run(c, "/$n"); Unit } })
            }
        }
        return true
    }
}

/** Makes a search box accept commands, run with the keyboard's Go or Enter key. */
fun EditText.commands() {
    val popup = android.widget.ListPopupWindow(context)
    popup.anchorView = this
    popup.inputMethodMode = android.widget.ListPopupWindow.INPUT_METHOD_NEEDED
    var shown = emptyList<String>()
    addTextChangedListener(object : android.text.TextWatcher {
        override fun afterTextChanged(s: android.text.Editable?) {
            val typed = s?.toString().orEmpty().lowercase().replace(' ', '_')
            shown = if (typed.startsWith("/")) Commands.names(context).map { "/$it" }
                .filter { it.startsWith(typed) && it != typed }.take(6) else emptyList()
            if (shown.isEmpty() || !isAttachedToWindow) popup.dismiss()
            else {
                popup.setAdapter(android.widget.ArrayAdapter(context, android.R.layout.simple_list_item_1, shown))
                popup.show()
            }
        }
        override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
        override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
    })
    popup.setOnItemClickListener { _, _, position, _ ->
        val command = shown[position]
        popup.dismiss()
        setText("")
        Commands.run(context, command)
    }
    imeOptions = EditorInfo.IME_ACTION_GO
    setSingleLine()
    setOnEditorActionListener { _, action, event ->
        val enter = action == EditorInfo.IME_ACTION_GO ||
                (event?.keyCode == KeyEvent.KEYCODE_ENTER && event.action == KeyEvent.ACTION_DOWN)
        val ran = enter && Commands.run(context, text.toString())
        if (ran) setText("")
        ran
    }
}

/** Every other text field: it cannot begin with "/". */
fun EditText.noCommands() {
    filters = filters + InputFilter { source, start, end, _, at, _ ->
        if (at == 0 && end > start && source[start] == '/') source.subSequence(start, end).trimStart('/') else null
    }
}