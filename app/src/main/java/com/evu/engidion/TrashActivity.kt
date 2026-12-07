package com.evu.engidion

import android.os.Bundle
import android.text.format.DateUtils
import android.view.View
import androidx.activity.enableEdgeToEdge
import com.google.android.material.appbar.MaterialToolbar

/** Deleted subjects, files and tasks. They stay here for 30 days. */
class TrashActivity : ListActivity() {

    private class Entry(val kind: Char, val id: Long, val title: String, val place: String, val time: Long)

    private val adapter = RowAdapter(::options, ::options)
    private var entries: List<Entry> = emptyList()

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setupList("Trash", adapter)
        findViewById<MaterialToolbar>(R.id.toolbar).menu.add("Empty trash")
            .setOnMenuItemClickListener {
                if (entries.isEmpty()) toast("Trash is empty")
                else confirm("Delete everything in the trash for good?") {
                    Db.get(this).emptyTrash()
                    TaskDb.get(this).purgeTrash(Long.MAX_VALUE)
                    refresh()
                }
                true
            }
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    private fun refresh() {
        val db = Db.get(this)
        entries = (db.trash().map { Entry(it.kind, it.id, it.title, it.place, it.time) } +
                TaskDb.get(this).trashed().map { (task, time) ->
                    Entry('t', task.id, task.title, "Task · Sem ${task.sem}", time)
                }).sortedByDescending { it.time }
        findViewById<MaterialToolbar>(R.id.toolbar).subtitle = "Removed after 30 days"
        val rows = if (entries.isEmpty()) {
            listOf(Row("Trash is empty", "Deleted items wait here for 30 days", "", trailing = Trailing.NONE))
        } else {
            entries.map {
                val kind = when (it.kind) {
                    's' -> "Subject"
                    'i' -> "File"
                    else -> "Task"
                }
                val ago = DateUtils.getRelativeTimeSpanString(it.time)
                Row(
                    it.title, "${if (it.kind == 't') it.place else "$kind · ${it.place}"} · $ago",
                    kind.take(1), grouped = true
                )
            }
        }
        adapter.submit(rows)
    }

    private fun options(position: Int) {
        val entry = entries.getOrNull(position) ?: return
        menuSheet(
            entry.title,
            listOf(
                "Restore" to {
                    when (entry.kind) {
                        's' -> Db.get(this).restoreSubject(entry.id)
                        'i' -> Db.get(this).restoreItem(entry.id)
                        else -> {
                            val db = TaskDb.get(this)
                            db.restore(entry.id)
                            db.get(entry.id)?.let { Reminders.schedule(this, it) }
                            Widgets.refresh(this)
                        }
                    }
                    Shortcuts.publish(this)
                    ClassAlerts.rescheduleAll(this)
                    Ocr.sweep(this)
                    refresh()
                },
                "Delete forever" to {
                    confirm("Delete \"${entry.title}\" for good?") {
                        if (entry.kind == 't') {
                            TaskDb.get(this).delete(entry.id)
                        } else {
                            Db.get(this).deleteForever(
                                TrashRow(entry.kind, entry.id, entry.title, entry.place, entry.time)
                            )
                        }
                        refresh()
                    }
                }
            )
        )
    }
}