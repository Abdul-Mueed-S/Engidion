package com.evu.engidion

import android.Manifest
import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.format.DateFormat
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.chip.ChipGroup
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.util.Calendar

class TasksActivity : ListActivity() {

    private val db by lazy { TaskDb.get(this) }
    private val adapter = RowAdapter(::options, ::options)
    private var shown: List<Task> = emptyList()
    private var filter = "Upcoming"
    private lateinit var cards: CardController

    private val sorts = listOf(
        "Due date", "Title A–Z", "Date created (ascending)", "Date created (descending)",
        Sorting.MANUAL
    )

    private val askNotifications =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (!granted) toast("Reminders stay silent until notifications are allowed")
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setupList("Tasks", adapter)
        findViewById<View>(R.id.chip_scroll).visibility = View.VISIBLE
        cards = CardController(this, adapter, ::refresh, "New task", { edit(null) }, ::actions)
        cards.enableDrag(
            "tasks", "order_tasks",
            allIds = { sorted(db.all()).map { it.id } },
            chips = { findViewById(R.id.chips) },
            onDrop = { ids, chip -> if (chip == "Done") setDone(ids, true) else if (chip == "Upcoming") setDone(ids, false) }
        )
        addSortButton("tasks", sorts, ::refresh)
        findViewById<MaterialToolbar>(R.id.toolbar).menu.add("Allow exact reminder times")
            .setOnMenuItemClickListener {
                if (Reminders.canBeExact(this)) {
                    toast("Already allowed")
                } else if (Build.VERSION.SDK_INT >= 31) {
                    startActivity(
                        Intent(
                            Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                            Uri.parse("package:$packageName")
                        )
                    )
                }
                true
            }
        if (Build.VERSION.SDK_INT >= 33 && savedInstanceState == null) {
            askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    override fun onResume() {
        super.onResume()
        Reminders.rescheduleAll(this)
        refresh()
    }

    private fun changed() {
        refresh()
        Widgets.refresh(this)
    }

    private fun refresh() {
        findViewById<ChipGroup>(R.id.chips).show(
            listOf("Upcoming", "Submissions", "Tests", "Exams", "Done"), filter
        ) {
            filter = it
            refresh()
        }
        shown = sorted(db.all()).filter {
            when (filter) {
                "Done" -> it.done
                "Submissions" -> !it.done && it.kind == "Submission"
                "Tests" -> !it.done && it.kind == "Test"
                "Exams" -> !it.done && it.kind == "Exam"
                else -> !it.done
            }
        }
        val now = System.currentTimeMillis()
        val counts = db.stepCounts()
        adapter.submit(shown.map { task ->
            val due = task.nextDue()
            val details = listOfNotNull(
                counts[task.id]?.let { (done, total) -> "$done/$total steps" },
                if (!task.done && due < now) "OVERDUE" else null,
                formatWhen(due),
                when (task.every) {
                    1 -> "Daily"
                    7 -> "Weekly"
                    else -> null
                },
                task.kind.ifEmpty { null },
                task.subject.ifEmpty { null }
            )
            Row(
                task.title, details.joinToString(" · "), DateFormat.format("d\nMMM", due).toString(),
                id = task.id, selected = task.id in cards.selected
            )
        })
        cards.sync()
        findViewById<View>(R.id.empty).visibility =
            if (shown.isEmpty()) View.VISIBLE else View.GONE
    }

    private fun sorted(list: List<Task>) = when (Sorting.choice(this, "tasks", sorts)) {
        "Title A–Z" -> list.sortedBy { it.title.lowercase() }
        "Date created (ascending)" -> list.sortedBy { it.id }
        "Date created (descending)" -> list.sortedByDescending { it.id }
        Sorting.MANUAL -> Sorting.manual(this, "order_tasks", list) { it.id }
        else -> list.sortedBy { it.nextDue() }
    }

    private fun setDone(ids: Set<Long>, done: Boolean) {
        db.all().filter { it.id in ids }.forEach {
            val updated = it.copy(done = done)
            db.save(updated)
            Reminders.cancel(this, it.id)
            Reminders.schedule(this, updated)
        }
        cards.selected.clear()
        changed()
    }

    private fun delete(ids: Set<Long>) {
        ids.forEach {
            Reminders.cancel(this, it)
            db.trash(it)
        }
        cards.selected.clear()
        changed()
        undoBar("Deleted ${ids.size} task(s)") {
            ids.forEach {
                db.restore(it)
                db.get(it)?.let { task -> Reminders.schedule(this, task) }
            }
            changed()
        }
    }

    private fun moveToSemester(ids: Set<Long>) {
        menuSheet(
            "Move to",
            (1..Semester.COUNT).map { sem ->
                "Sem $sem" to {
                    db.all().filter { it.id in ids }.forEach { db.save(it.copy(sem = sem)) }
                    cards.selected.clear()
                    changed()
                }
            },
            icon = { Icons.CAP }
        )
    }

    private fun actions(ids: Set<Long>): List<Pair<String, () -> Unit>> = listOf(
        "Mark done" to { setDone(ids, true) },
        "Mark not done" to { setDone(ids, false) },
        "Move to semester" to { moveToSemester(ids) },
        "Delete" to { delete(ids) }
    )

    private fun options(position: Int) {
        val task = shown.getOrNull(position) ?: return
        if (cards.selecting) {
            cards.toggle(task.id)
            return
        }
        val toggle = if (task.done) "Mark not done" else "Mark done"
        menuSheet(
            task.title,
            listOf(
                toggle to { setDone(setOf(task.id), !task.done) },
                "Steps" to { steps(task) },
                "How long will it take…" to {
                    menuSheet("About how long", listOf(15, 30, 45, 60, 90, 120, 0).map { m ->
                        (if (m == 0) "Not sure" else "$m minutes") to { Estimate.set(this, task.id, m) }
                    }, icon = { Icons.TIMER })
                },
                "Files…" to { startActivity(LinkActivity.intent(this, "task", task.id)) },
                "Edit" to { edit(task) },
                "Delete" to { delete(setOf(task.id)) }
            )
        )
    }

    /** The task's checklist: tick steps off, add new ones, remove old ones. */
    private fun steps(task: Task) {
        val density = resources.displayMetrics.density
        fun dp(v: Int) = (v * density).toInt()
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(4), dp(20), 0)
        }
        val input = EditText(this).apply {
            hint = "New step, e.g. Write the report"
            noCommands()
            setSingleLine()
            imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_DONE
        }
        val add = Button(this, null, android.R.attr.borderlessButtonStyle).apply {
            text = "Add"
            isAllCaps = false
        }
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        lateinit var draw: () -> Unit
        fun finishedAll() {
            if (!task.done) {
                MaterialAlertDialogBuilder(this)
                    .setTitle("All steps done")
                    .setMessage("Mark \"${task.title}\" as done?")
                    .setPositiveButton("Mark done") { _, _ ->
                        setDone(setOf(task.id), true)
                    }
                    .setNegativeButton("Not yet", null)
                    .show()
            }
        }
        draw = {
            list.removeAllViews()
            val steps = db.steps(task.id)
            if (steps.isEmpty()) {
                list.addView(android.widget.TextView(this).apply {
                    text = "Break the task into steps, such as write, print, get it signed."
                    textSize = 13f
                    setPadding(0, dp(4), 0, dp(8))
                })
            }
            steps.forEach { step ->
                val row = LinearLayout(this).apply { gravity = android.view.Gravity.CENTER_VERTICAL }
                row.addView(android.widget.CheckBox(this).apply {
                    text = step.text
                    isChecked = step.done
                    setOnCheckedChangeListener { _, on ->
                        db.setStep(step.id, on)
                        changed()
                        if (on && db.steps(task.id).all { it.done }) finishedAll()
                        draw()
                    }
                }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
                row.addView(android.widget.TextView(this).apply {
                    text = "✕"
                    textSize = 16f
                    setPadding(dp(12), dp(8), dp(4), dp(8))
                    setOnClickListener {
                        db.deleteStep(step.id)
                        changed()
                        draw()
                    }
                })
                list.addView(row)
            }
        }
        fun addStep() {
            val text = input.text.toString().trim()
            if (text.isNotEmpty()) {
                db.addStep(task.id, text.properCase())
                input.setText("")
                changed()
                draw()
            }
        }
        add.setOnClickListener { addStep() }
        input.setOnEditorActionListener { _, _, _ ->
            addStep()
            true
        }
        val entry = LinearLayout(this).apply { gravity = android.view.Gravity.CENTER_VERTICAL }
        entry.addView(input, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        entry.addView(add)
        column.addView(list)
        column.addView(entry)
        draw()
        MaterialAlertDialogBuilder(this)
            .setTitle("Steps: ${task.title}")
            .setView(ScrollView(this).apply {
                isVerticalScrollBarEnabled = false
                addView(column)
            })
            .setPositiveButton("Close", null)
            .show()
    }

    private fun edit(task: Task?) {
        val time = Calendar.getInstance().apply {
            if (task != null) {
                timeInMillis = task.due
            } else {
                add(Calendar.DATE, 1)
                set(Calendar.HOUR_OF_DAY, 9)
                set(Calendar.MINUTE, 0)
            }
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        // An unfinished new task is kept: title, note, time, reminder, repeat and subject
        val draft = if (task == null) Drafts.get(this, "task") else null
        if (draft != null && draft.size == 7) draft[2].toLongOrNull()?.let { time.timeInMillis = it }
        var lead = draft?.get(3)?.toIntOrNull() ?: task?.lead ?: 0
        var every = draft?.get(4)?.toIntOrNull() ?: task?.every ?: 0
        var subject = draft?.get(5) ?: task?.subject ?: ""
        // A new task starts with the type of the chip that is selected
        var kind = draft?.get(6) ?: task?.kind ?: when (filter) {
            "Submissions" -> "Submission"
            "Tests" -> "Test"
            "Exams" -> "Exam"
            else -> ""
        }

        val leads = linkedMapOf(
            "At the time" to 0, "10 minutes before" to 10,
            "1 hour before" to 60, "1 day before" to 1440
        )
        val repeats = linkedMapOf("Does not repeat" to 0, "Every day" to 1, "Every week" to 7)

        val title = EditText(this).apply {
            hint = "Title, e.g. Submit lab record"
            noCommands()
            setText(draft?.get(0) ?: task?.title ?: "")
        }
        val note = EditText(this).apply {
            hint = "Note (optional)"
            noCommands()
            setText(draft?.get(1) ?: task?.note ?: "")
        }
        val form = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val pad = (20 * resources.displayMetrics.density).toInt()
            setPadding(pad, 0, pad, 0)
            addView(title)
            addView(note)
        }
        fun button(label: () -> String, onTap: (Button) -> Unit) {
            val view = Button(this)
            view.text = label()
            view.isAllCaps = false
            view.setOnClickListener { onTap(view) }
            form.addView(view)
        }
        fun choose(options: List<String>, onPick: (String) -> Unit) {
            menuSheet(
                null,
                options.map { option -> option to { onPick(option) } },
                icon = { Icons.NOT_DONE }
            )
        }

        val dateLabel = { DateFormat.format("EEE, d MMM yyyy", time).toString() }
        button(dateLabel) { view ->
            DatePickerDialog(
                this,
                { _, year, month, day ->
                    time.set(year, month, day)
                    view.text = dateLabel()
                },
                time.get(Calendar.YEAR), time.get(Calendar.MONTH), time.get(Calendar.DAY_OF_MONTH)
            ).show()
        }
        val timeLabel = { DateFormat.getTimeFormat(this).format(time.time) }
        button(timeLabel) { view ->
            TimePickerDialog(
                this,
                { _, hour, minute ->
                    time.set(Calendar.HOUR_OF_DAY, hour)
                    time.set(Calendar.MINUTE, minute)
                    view.text = timeLabel()
                },
                time.get(Calendar.HOUR_OF_DAY), time.get(Calendar.MINUTE),
                DateFormat.is24HourFormat(this)
            ).show()
        }
        button({ "Remind: " + leads.entries.first { it.value == lead }.key }) { view ->
            choose(leads.keys.toList()) {
                lead = leads.getValue(it)
                view.text = "Remind: $it"
            }
        }
        button({ repeats.entries.first { it.value == every }.key }) { view ->
            choose(repeats.keys.toList()) {
                every = repeats.getValue(it)
                view.text = it
            }
        }
        button({ "Type: " + kind.ifEmpty { "None" } }) { view ->
            choose(listOf("None", "Submission", "Test", "Exam")) {
                kind = if (it == "None") "" else it
                view.text = "Type: $it"
            }
        }
        button({ "Subject: " + subject.ifEmpty { "None" } }) { view ->
            choose(listOf("None") + Db.get(this).subjects().map { it.name }) {
                subject = if (it == "None") "" else it
                view.text = "Subject: $it"
            }
        }

        var finished = false
        val builder = MaterialAlertDialogBuilder(this)
            .setTitle(if (task == null) "New task" else "Edit task")
            .setView(ScrollView(this).apply { isVerticalScrollBarEnabled = false; addView(form) })
            .setOnDismissListener {
                if (!finished && task == null) {
                    val values = listOf(
                        title.text.toString(), note.text.toString(), "${time.timeInMillis}",
                        "$lead", "$every", subject, kind
                    )
                    Drafts.put(this, "task", values, listOf(values[0], values[1]))
                    if (values[0].isNotBlank() || values[1].isNotBlank()) toast("Draft kept")
                }
            }
            .setPositiveButton("Save") { _, _ ->
                val name = title.text.toString().trim().properCase()
                if (name.isEmpty()) {
                    toast("A title is needed")
                    return@setPositiveButton
                }
                finished = true
                if (task == null) Drafts.clear(this, "task")
                val draft = Task(
                    task?.id ?: 0L, name, note.text.toString().trim(), subject,
                    time.timeInMillis, lead, every, false, task?.sem ?: 0, kind
                )
                val saved = draft.copy(id = db.save(draft))
                Reminders.schedule(this, saved)
                if (saved.nextDue() <= System.currentTimeMillis()) {
                    toast("That time has passed, so there is no reminder")
                }
                changed()
            }
            .setNegativeButton("Cancel", null)
        if (task == null) {
            builder.setNeutralButton("Discard") { _, _ ->
                finished = true
                Drafts.clear(this, "task")
            }
        }
        builder.show()
        if (draft != null && draft[0].isNotBlank()) toast("Draft restored")
    }
}