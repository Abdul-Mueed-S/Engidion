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
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.chip.ChipGroup
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.floatingactionbutton.ExtendedFloatingActionButton
import java.util.Calendar

class TasksActivity : AppCompatActivity() {

    private val db by lazy { TaskDb.get(this) }
    private val adapter = RowAdapter(::options, ::options)
    private var shown: List<Task> = emptyList()
    private var filter = "Upcoming"

    private val askNotifications =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (!granted) toast("Reminders stay silent until notifications are allowed")
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setupList("Tasks", adapter)
        findViewById<View>(R.id.chip_scroll).visibility = View.VISIBLE
        findViewById<ExtendedFloatingActionButton>(R.id.fab).apply {
            visibility = View.VISIBLE
            text = "New task"
            setOnClickListener { edit(null) }
        }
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
        findViewById<ChipGroup>(R.id.chips).show(listOf("Upcoming", "Done"), filter) {
            filter = it
            refresh()
        }
        shown = db.all().filter { it.done == (filter == "Done") }.sortedBy { it.nextDue() }
        val now = System.currentTimeMillis()
        adapter.submit(shown.map { task ->
            val due = task.nextDue()
            val details = listOfNotNull(
                if (!task.done && due < now) "OVERDUE" else null,
                formatWhen(due),
                when (task.every) {
                    1 -> "Daily"
                    7 -> "Weekly"
                    else -> null
                },
                task.subject.ifEmpty { null }
            )
            Row(task.title, details.joinToString(" · "), DateFormat.format("d\nMMM", due).toString())
        })
        findViewById<View>(R.id.empty).visibility =
            if (shown.isEmpty()) View.VISIBLE else View.GONE
    }

    private fun options(position: Int) {
        val task = shown.getOrNull(position) ?: return
        val toggle = if (task.done) "Mark not done" else "Mark done"
        MaterialAlertDialogBuilder(this)
            .setTitle(task.title)
            .setItems(arrayOf(toggle, "Edit", "Delete")) { _, which ->
                when (which) {
                    0 -> {
                        val updated = task.copy(done = !task.done)
                        db.save(updated)
                        Reminders.cancel(this, task.id)
                        Reminders.schedule(this, updated)
                        changed()
                    }
                    1 -> edit(task)
                    2 -> confirm("Delete \"${task.title}\"?") {
                        Reminders.cancel(this, task.id)
                        db.delete(task.id)
                        changed()
                    }
                }
            }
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
        var lead = task?.lead ?: 0
        var every = task?.every ?: 0
        var subject = task?.subject ?: ""

        val leads = linkedMapOf(
            "At the time" to 0, "10 minutes before" to 10,
            "1 hour before" to 60, "1 day before" to 1440
        )
        val repeats = linkedMapOf("Does not repeat" to 0, "Every day" to 1, "Every week" to 7)

        val title = EditText(this).apply {
            hint = "Title, e.g. Submit lab record"
            setText(task?.title ?: "")
        }
        val note = EditText(this).apply {
            hint = "Note (optional)"
            setText(task?.note ?: "")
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
            MaterialAlertDialogBuilder(this)
                .setItems(options.toTypedArray()) { _, which -> onPick(options[which]) }
                .show()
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
        button({ "Subject: " + subject.ifEmpty { "None" } }) { view ->
            choose(listOf("None") + Db.get(this).subjects().map { it.name }) {
                subject = if (it == "None") "" else it
                view.text = "Subject: $it"
            }
        }

        MaterialAlertDialogBuilder(this)
            .setTitle(if (task == null) "New task" else "Edit task")
            .setView(ScrollView(this).apply { addView(form) })
            .setPositiveButton("Save") { _, _ ->
                val name = title.text.toString().trim()
                if (name.isEmpty()) {
                    toast("A title is needed")
                    return@setPositiveButton
                }
                val draft = Task(
                    task?.id ?: 0L, name, note.text.toString().trim(), subject,
                    time.timeInMillis, lead, every, false
                )
                val saved = draft.copy(id = db.save(draft))
                Reminders.schedule(this, saved)
                if (saved.nextDue() <= System.currentTimeMillis()) {
                    toast("That time has passed, so there is no reminder")
                }
                changed()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }
}