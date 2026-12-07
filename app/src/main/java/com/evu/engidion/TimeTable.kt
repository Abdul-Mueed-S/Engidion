package com.evu.engidion

import android.app.TimePickerDialog
import android.os.Bundle
import android.text.format.DateFormat
import android.view.View
import androidx.activity.enableEdgeToEdge
import com.google.android.material.appbar.MaterialToolbar
import java.util.Calendar

fun minutesLabel(m: Int) = "%02d:%02d".format(m / 60, m % 60)

/** The weekly timetable. When a class ends, Engidion asks whether you attended. */
class TimetableActivity : ListActivity() {

    private val db by lazy { Db.get(this) }
    private val adapter = RowAdapter(::options, ::options)
    private var shown: List<Slot?> = emptyList()

    // Calendar.DAY_OF_WEEK values, Monday first
    private val days = listOf(
        Calendar.MONDAY to "Monday", Calendar.TUESDAY to "Tuesday", Calendar.WEDNESDAY to "Wednesday",
        Calendar.THURSDAY to "Thursday", Calendar.FRIDAY to "Friday", Calendar.SATURDAY to "Saturday",
        Calendar.SUNDAY to "Sunday"
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setupList("Timetable", adapter)
        val fab = findViewById<com.google.android.material.floatingactionbutton.ExtendedFloatingActionButton>(R.id.fab)
        fab.visibility = View.VISIBLE
        fab.text = "Add class"
        fab.setIconResource(R.drawable.ic_plus)
        fab.setOnClickListener { addClass() }
        findViewById<MaterialToolbar>(R.id.toolbar).menu.add("Class reminders").apply {
            setOnMenuItemClickListener {
                val on = !ClassAlerts.enabled(this@TimetableActivity)
                ClassAlerts.setEnabled(this@TimetableActivity, on)
                toast(if (on) "You will be asked after each class" else "Class reminders are off")
                refresh()
                true
            }
        }
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    private fun refresh() {
        findViewById<MaterialToolbar>(R.id.toolbar).subtitle =
            "Sem ${Semester.current(this)}  ·  Reminders " +
                    if (ClassAlerts.enabled(this)) "on" else "off"
        val subjects = db.subjects().associateBy { it.id }
        val slots = db.slots().filter { it.subjectId in subjects }
        val rows = mutableListOf<Row>()
        val order = mutableListOf<Slot?>()
        days.forEach { (day, name) ->
            slots.filter { it.day == day }.sortedBy { it.start }.forEachIndexed { index, slot ->
                val subject = subjects.getValue(slot.subjectId)
                rows.add(
                    Row(
                        subject.name, "${minutesLabel(slot.start)} – ${minutesLabel(slot.end)}",
                        minutesLabel(slot.start), grouped = true,
                        section = if (index == 0) name else null,
                        color = subject.color.takeIf { it != 0 }, icon = Icons.SUBJECT[subject.icon]
                    )
                )
                order.add(slot)
            }
        }
        shown = order
        adapter.submit(
            rows.ifEmpty {
                listOf(Row("No classes yet", "Tap Add class to build your week", "", trailing = Trailing.NONE))
            }
        )
    }

    private fun addClass() = classFlow(null)

    /** Subject, day, start and end, one after another. [old] pre-fills an edit. */
    private fun classFlow(old: Slot?) {
        val subjects = db.subjects()
        if (subjects.isEmpty()) {
            toast("Add a subject first")
            return
        }
        menuSheet(
            if (old == null) "Class of" else "Change subject",
            subjects.map { s -> s.name to { chooseDay(s, old) } },
            current = subjects.find { it.id == old?.subjectId }?.name,
            icon = { Icons.FOLDER }
        )
    }

    private fun chooseDay(subject: Subject, old: Slot?) {
        menuSheet(
            "${subject.name} on",
            days.map { (day, name) -> name to { chooseStart(subject, day, old) } },
            current = days.find { it.first == old?.day }?.second,
            icon = { Icons.TODAY }
        )
    }

    private fun chooseStart(subject: Subject, day: Int, old: Slot?) {
        TimePicker("Starts", old?.start ?: (9 * 60)) { start ->
            TimePicker("Ends", old?.end ?: (start + 60)) { end ->
                if (end <= start) {
                    toast("A class must end after it starts")
                } else {
                    if (old == null) db.addSlot(subject.id, day, start, end)
                    else db.updateSlot(old.id, subject.id, day, start, end)
                    ClassAlerts.rescheduleAll(this)
                    refresh()
                }
            }
        }
    }

    private fun TimePicker(title: String, initial: Int, onPick: (Int) -> Unit) {
        val clamped = initial.coerceIn(0, 24 * 60 - 1)
        TimePickerDialog(
            this, { _, h, m -> onPick(h * 60 + m) },
            clamped / 60, clamped % 60, DateFormat.is24HourFormat(this)
        ).apply { setTitle(title) }.show()
    }

    private fun options(position: Int) {
        val slot = shown.getOrNull(position) ?: return
        menuSheet(
            "${minutesLabel(slot.start)} – ${minutesLabel(slot.end)}",
            listOf("Edit class" to { classFlow(slot) }, "Delete class" to {
                db.deleteSlot(slot.id)
                ClassAlerts.rescheduleAll(this)
                refresh()
                undoBar("Class removed") {
                    db.addSlot(slot.subjectId, slot.day, slot.start, slot.end)
                    ClassAlerts.rescheduleAll(this)
                    refresh()
                }
            })
        )
    }
}