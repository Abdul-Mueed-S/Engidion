package com.evu.engidion

import android.os.Bundle
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity

/** Submissions grouped by subject, each with a progress bar. */
class AssignmentsActivity : AppCompatActivity() {

    private val adapter = RowAdapter(::open, ::open)
    private var groups: List<Pair<String, List<Task>>> = emptyList()

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setupList("Assignments", adapter)
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    private fun bar(done: Int, total: Int): String {
        val cells = 8
        val filled = if (total == 0) 0 else done * cells / total
        return "▰".repeat(filled) + "▱".repeat(cells - filled)
    }

    private fun refresh() {
        val colours = Db.get(this).subjects().associateBy { it.name }
        groups = TaskDb.get(this).all().filter { it.kind == "Submission" }
            .groupBy { it.subject.ifEmpty { "No subject" } }.toList().sortedBy { it.first.lowercase() }
        adapter.submit(
            if (groups.isEmpty()) {
                listOf(Row("No submissions", "Create a task and set its type to Submission", "", trailing = Trailing.NONE))
            } else {
                groups.map { (name, tasks) ->
                    val done = tasks.count { it.done }
                    val next = tasks.filter { !it.done }.minByOrNull { it.nextDue() }
                    val s = colours[name]
                    Row(
                        name,
                        "${bar(done, tasks.size)}  $done/${tasks.size} submitted" +
                                (next?.let { "\nNext: ${it.title}, ${formatWhen(it.nextDue())}" } ?: ""),
                        name.take(2).uppercase(), grouped = true, trailing = Trailing.CHEVRON,
                        color = s?.color?.takeIf { it != 0 }, icon = s?.let { Icons.SUBJECT[it.icon] }
                    )
                }
            }
        )
    }

    private fun open(position: Int) {
        val (name, tasks) = groups.getOrNull(position) ?: return
        val db = TaskDb.get(this)
        menuSheet(
            name,
            tasks.sortedBy { it.nextDue() }.map { task ->
                (if (task.done) "${task.title}  ·  submitted" else "${task.title}  ·  ${formatWhen(task.nextDue())}") to {
                    val updated = task.copy(done = !task.done)
                    db.save(updated)
                    Reminders.cancel(this, task.id)
                    Reminders.schedule(this, updated)
                    Widgets.refresh(this)
                    refresh()
                }
            },
            icon = { if (tasks.sortedBy { t -> t.nextDue() }[it].done) Icons.DONE else Icons.NOT_DONE }
        )
    }
}