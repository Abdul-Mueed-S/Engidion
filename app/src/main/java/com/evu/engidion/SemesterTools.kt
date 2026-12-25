package com.evu.engidion

import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.dialog.MaterialAlertDialogBuilder

/** Brings subjects of another semester into this one, keeping only what the user ticks. */
fun AppCompatActivity.moveData(onDone: () -> Unit) {
    val db = Db.get(this)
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
            "Sem $from  ·  ${all.count { it.sem == from }} subject(s)" to { pickSubjects(from, current, onDone) }
        },
        icon = { Icons.CAP }
    )
}

private fun AppCompatActivity.pickSubjects(from: Int, current: Int, onDone: () -> Unit) {
    val subjects = Db.get(this).allSubjects().filter { it.sem == from }
    val ticked = BooleanArray(subjects.size) { true }
    MaterialAlertDialogBuilder(this)
        .setTitle("Subjects to move from Sem $from")
        .setMultiChoiceItems(subjects.map { it.name }.toTypedArray(), ticked) { _, which, on ->
            ticked[which] = on
        }
        .setPositiveButton("Next") { _, _ ->
            val chosen = subjects.filterIndexed { index, _ -> ticked[index] }
            if (chosen.isEmpty()) toast("No subject chosen")
            else pickCarry(from, current, chosen, chosen.size == subjects.size, onDone)
        }
        .setNegativeButton("Cancel", null)
        .show()
}

private fun AppCompatActivity.pickCarry(
    from: Int, current: Int, chosen: List<Subject>, everything: Boolean, onDone: () -> Unit
) {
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
            Db.get(this).carry(chosen.map { it.id }.toSet(), current, carry)
            var tasks = 0
            if (carry.tasks) {
                val taskDb = TaskDb.get(this)
                // Tasks without a subject move only when every subject moves
                val ids = chosen.flatMap { taskDb.forSubject(it) }.map { it.id }.toSet()
                taskDb.everything().filter {
                    it.sem == from && (it.id in ids || (everything && it.subject.isEmpty()))
                }.forEach {
                    taskDb.save(it.copy(sem = current))
                    tasks++
                }
            }
            toast("Moved ${chosen.size} subject(s) and $tasks task(s)")
            onDone()
        }
        .setNegativeButton("Cancel", null)
        .show()
}

/** Copies the subject names of an earlier semester here, as empty subjects. */
fun AppCompatActivity.copyList(onDone: () -> Unit) {
    val db = Db.get(this)
    val current = Semester.current(this)
    val all = db.allSubjects()
    val others = (1..Semester.COUNT).filter { sem -> sem != current && all.any { it.sem == sem } }
    if (others.isEmpty()) {
        toast("No other semester has subjects")
        return
    }
    menuSheet(
        "Copy subject list into Sem $current from",
        others.map { from ->
            "Sem $from  ·  ${all.count { it.sem == from }} subject(s)" to {
                val subjects = all.filter { it.sem == from }
                val ticked = BooleanArray(subjects.size) { true }
                MaterialAlertDialogBuilder(this)
                    .setTitle("Subjects to copy (empty, no files)")
                    .setMultiChoiceItems(subjects.map { it.name }.toTypedArray(), ticked) { _, which, on ->
                        ticked[which] = on
                    }
                    .setPositiveButton("Copy") { _, _ ->
                        val here = db.subjects().map { it.name.lowercase() }.toSet()
                        var copied = 0
                        subjects.filterIndexed { i, s -> ticked[i] && s.name.lowercase() !in here }
                            .forEach {
                                val id = db.addSubject(it.name, it.category, current)
                                db.setColor(id, it.color)
                                db.setIcon(id, it.icon)
                                copied++
                            }
                        toast("Copied $copied subject(s)")
                        onDone()
                    }
                    .setNegativeButton("Cancel", null)
                    .show()
            }
        },
        icon = { Icons.CAP }
    )
}

/** Layout of the subject cards and which details they show. */
fun AppCompatActivity.layoutMenu(onDone: () -> Unit) {
    val modes = HomeLayout.MODES
    val flags = listOf(
        "Show category" to "category", "Show item count" to "count",
        "Show attendance %" to "attendance"
    )
    val defaults = mapOf("category" to true, "count" to true, "attendance" to false)
    val labels = modes.map { "$it view" } + flags.map { it.first }
    menuSheet(
        "Layout",
        labels.mapIndexed { index, label ->
            label to {
                if (index < modes.size) {
                    HomeLayout.setMode(this, modes[index])
                } else {
                    val key = flags[index - modes.size].second
                    HomeLayout.setFlag(this, key, !HomeLayout.flag(this, key, defaults.getValue(key)))
                }
                onDone()
                layoutMenu(onDone)
            }
        },
        icon = { index ->
            if (index < modes.size) {
                if (HomeLayout.mode(this) == modes[index]) Icons.DONE else Icons.NOT_DONE
            } else {
                val key = flags[index - modes.size].second
                if (HomeLayout.flag(this, key, defaults.getValue(key))) Icons.DONE else Icons.NOT_DONE
            }
        }
    )
}