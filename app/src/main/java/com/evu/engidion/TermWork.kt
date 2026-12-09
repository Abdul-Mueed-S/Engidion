package com.evu.engidion

import android.os.Bundle
import androidx.activity.enableEdgeToEdge
import com.google.android.material.appbar.MaterialToolbar

/** Totals shared by the term-work screen, Today and the weekly review. */
object TermWork {
    class Status(val subject: Subject, val signed: Boolean, val survey: Boolean)

    fun all(db: Db): List<Status> = db.subjects().map {
        val (signed, survey) = db.termwork(it.id)
        Status(it, signed, survey)
    }
}

/** For each subject of the semester: is the term-work sheet signed, is the exit survey filled. */
class TermWorkActivity : ListActivity() {

    private val db by lazy { Db.get(this) }
    private val adapter = RowAdapter(::tap, ::tap)
    private var shown: List<TermWork.Status> = emptyList()

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setupList("Term work and exit survey", adapter)
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    private fun refresh() {
        shown = TermWork.all(db)
        findViewById<MaterialToolbar>(R.id.toolbar).subtitle = "Sem ${Semester.current(this)}"
        val rows = mutableListOf<Row>()
        if (shown.isEmpty()) {
            rows.add(Row("No subjects in this semester", "Add a subject first", "", trailing = Trailing.NONE))
        } else {
            val signed = shown.count { it.signed }
            val survey = shown.count { it.survey }
            rows.add(
                Row(
                    "Term work signed: $signed of ${shown.size}",
                    "Exit survey filled: $survey of ${shown.size}", "", trailing = Trailing.NONE,
                    important = signed < shown.size || survey < shown.size
                )
            )
            shown.forEachIndexed { i, s ->
                rows.add(
                    Row(
                        s.subject.name,
                        "Term work: ${if (s.signed) "Signed" else "Not signed"}  ·  " +
                                "Exit survey: ${if (s.survey) "Filled" else "Not filled"}",
                        if (s.signed && s.survey) "✓" else "${(if (s.signed) 1 else 0) + (if (s.survey) 1 else 0)}/2",
                        grouped = true, trailing = Trailing.CHEVRON,
                        section = if (i == 0) "Subjects" else null,
                        color = s.subject.color.takeIf { c -> c != 0 }, icon = Icons.SUBJECT[s.subject.icon]
                    )
                )
            }
        }
        adapter.submit(rows)
    }

    private fun tap(position: Int) {
        val s = shown.getOrNull(position - 1) ?: return
        menuSheet(
            s.subject.name,
            listOf(
                (if (s.signed) "Mark term work as not signed" else "Mark term work as signed") to {
                    db.setTermwork(s.subject.id, !s.signed, s.survey)
                    refresh()
                },
                (if (s.survey) "Mark exit survey as not filled" else "Mark exit survey as filled") to {
                    db.setTermwork(s.subject.id, s.signed, !s.survey)
                    refresh()
                },
                "Mark both as done" to {
                    db.setTermwork(s.subject.id, true, true)
                    refresh()
                }
            )
        )
    }
}