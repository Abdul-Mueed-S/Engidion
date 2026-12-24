package com.evu.engidion

import android.content.Intent
import android.os.Bundle
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.appbar.MaterialToolbar
import java.io.File

/** Exam mode: one subject's countdown, IMP files and weak marks in one place. */
class ExamActivity : AppCompatActivity() {

    private val actions = mutableListOf<() -> Unit>()
    private val adapter = RowAdapter({ actions.getOrNull(it)?.invoke() }, { actions.getOrNull(it)?.invoke() })

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setupList("Exam mode", adapter)
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    private fun refresh() {
        val db = Db.get(this)
        val subject = db.subject(intent.getLongExtra("id", 0L)) ?: return finish()
        findViewById<MaterialToolbar>(R.id.toolbar).subtitle = subject.name
        val rows = mutableListOf<Row>()
        actions.clear()
        fun add(row: Row, action: () -> Unit = {}) {
            rows.add(row)
            actions.add(action)
        }
        fun note(title: String, detail: String, section: String) =
            add(Row(title, detail, "", trailing = Trailing.NONE, grouped = true, section = section))

        val now = System.currentTimeMillis()
        val coming = TaskDb.get(this).everything()
            .filter { it.sem == subject.sem && it.subject == subject.name && !it.done }
            .filter { (it.kind == "Exam" || it.kind == "Test") && it.nextDue() >= now }
            .sortedBy { it.nextDue() }
        if (coming.isEmpty()) note("No exam or test ahead", "Add a task of type Exam or Test", "Countdown")
        coming.forEachIndexed { i, t ->
            add(
                Row(
                    t.title, formatWhen(t.nextDue()), "", trailing = Trailing.TEXT, grouped = true,
                    section = if (i == 0) "Countdown" else null, label = Dash.label(t.nextDue(), now)
                )
            ) { startActivity(Intent(this, TasksActivity::class.java)) }
        }

        val important = db.items(subject.id).filter { it.fav }
        if (important.isEmpty()) note("Nothing marked IMP", "Mark files as IMP inside the subject", "IMP files")
        important.forEachIndexed { i, item ->
            add(
                Row(
                    item.title, item.unit,
                    if (item.type == "link") "LINK" else File(item.value).extension.take(4).uppercase(),
                    if (item.type == "file") item.value else null, item.mime,
                    grouped = true, section = if (i == 0) "IMP files" else null, trailing = Trailing.CHEVRON
                )
            ) { viewFound(Found(item, subject.id, subject.name, subject.sem, 0L)) }
        }

        val marks = db.assessments(subject.id)
        val weak = marks.filter { it.max > 0 && it.score / it.max < 0.6 }
        if (weak.isEmpty()) {
            note(if (marks.isEmpty()) "No marks yet" else "No mark below 60%", "", "Weak areas")
        }
        weak.forEachIndexed { i, a ->
            add(
                Row(
                    a.name, "${Marks.num(a.score)} / ${Marks.num(a.max)}", "", trailing = Trailing.CHEVRON,
                    grouped = true, section = if (i == 0) "Weak areas" else null
                )
            ) { startActivity(Intent(this, SubjectMarksActivity::class.java).putExtra("id", subject.id)) }
        }
        adapter.submit(rows)
    }
}