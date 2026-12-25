package com.evu.engidion

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.widget.EditText
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.appbar.MaterialToolbar
import java.io.File
import kotlin.concurrent.thread

/** Finds subjects, files, notes, tasks and words inside scanned pages, in every semester. */
class SearchActivity : AppCompatActivity() {

    private val adapter = RowAdapter(::tap, ::tap)
    private val actions = mutableListOf<() -> Unit>()
    private var ticket = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_list)
        findViewById<View>(R.id.root).padForSystemBars()
        listOf(R.id.chip_scroll, R.id.fab, R.id.empty).forEach {
            findViewById<View>(it).visibility = View.GONE
        }
        findViewById<MaterialToolbar>(R.id.toolbar).title = "Search"
        findViewById<RecyclerView>(R.id.list).adapter = adapter
        val box = findViewById<EditText>(R.id.search)
        box.hint = "Subjects, files, tasks, scanned text"
        box.onTextChanged { run(box.text.toString().trim()) }
        box.commands()
        box.requestFocus()
        run("")
    }

    private fun run(query: String) {
        val mine = ++ticket
        if (query.length < 2) {
            actions.clear()
            adapter.submit(listOf(Row("Type to search", "Looks in every semester, including text inside scans", "", trailing = Trailing.NONE)))
            return
        }
        val app = applicationContext
        thread {
            val db = Db.get(app)
            val subjects = db.allSubjects().filter { it.name.contains(query, true) }
            val files = db.searchFiles(query)
            val tasks = TaskDb.get(app).everything().filter {
                it.title.contains(query, true) || it.note.contains(query, true)
            }
            val related = files.map { it.subjectId }.distinct().take(3)
                .mapNotNull { db.subject(it) }.map { Hub.summary(app, it) }
            runOnUiThread {
                if (mine != ticket) return@runOnUiThread
                val rows = mutableListOf<Row>()
                actions.clear()
                fun add(row: Row, action: () -> Unit) {
                    rows.add(row)
                    actions.add(action)
                }
                subjects.forEachIndexed { i, s ->
                    add(
                        Row(
                            s.name, "Sem ${s.sem}  ·  ${s.count} item(s)", s.name.take(2).uppercase(),
                            grouped = true, section = if (i == 0) "Subjects" else null,
                            color = s.color.takeIf { it != 0 }, icon = Icons.SUBJECT[s.icon]
                        )
                    ) { startActivity(Intent(this, SubjectActivity::class.java).putExtra("id", s.id)) }
                }
                files.forEachIndexed { i, hit ->
                    val item = hit.item
                    val inText = !item.title.contains(query, true)
                    val snippet = if (inText) hit.text?.let { snippet(it, query) } else null
                    val place = "${hit.subject}  ·  Sem ${hit.sem}"
                    add(
                        Row(
                            item.title, if (snippet != null) "$place\n…$snippet…" else place,
                            if (item.type == "link") "LINK" else File(item.value).extension.take(4).uppercase(),
                            if (item.type == "file") item.value else null, item.mime,
                            grouped = true, section = if (i == 0) "Files and notes" else null
                        )
                    ) { view(item, hit.subjectId) }
                }
                tasks.forEachIndexed { i, t ->
                    add(
                        Row(
                            t.title, "${formatWhen(t.nextDue())}  ·  Sem ${t.sem}", "Task",
                            grouped = true, section = if (i == 0) "Tasks" else null
                        )
                    ) { startActivity(Intent(this, TasksActivity::class.java)) }
                }
                // The subjects behind the file matches, with their tasks, attendance and marks
                related.forEach { sum ->
                    val s = sum.subject
                    add(
                        Row(
                            s.name, "Attendance ${sum.attendance}  ·  ${sum.important.size} IMP file(s)", "",
                            grouped = true, section = "Related to ${s.name}", trailing = Trailing.CHEVRON
                        )
                    ) { startActivity(Intent(this, ExamActivity::class.java).putExtra("id", s.id)) }
                    sum.tasks.take(3).forEach { t ->
                        add(Row(t.title, formatWhen(t.nextDue()), "Task", grouped = true)) {
                            startActivity(Intent(this, TasksActivity::class.java))
                        }
                    }
                    sum.marks.take(3).forEach { a ->
                        add(Row(a.name, "${Marks.num(a.score)} / ${Marks.num(a.max)}", "Mark", grouped = true)) {
                            startActivity(Intent(this, SubjectMarksActivity::class.java).putExtra("id", s.id))
                        }
                    }
                }
                if (rows.isEmpty()) {
                    rows.add(Row("No matches", "Nothing found for \"$query\"", "", trailing = Trailing.NONE))
                    actions.add {}
                }
                adapter.submit(rows)
            }
        }
    }

    private fun snippet(text: String, query: String): String {
        val flat = text.replace(Regex("\\s+"), " ")
        val at = flat.indexOf(query, ignoreCase = true).coerceAtLeast(0)
        return flat.substring((at - 25).coerceAtLeast(0), (at + query.length + 40).coerceAtMost(flat.length))
    }

    private fun view(item: Item, subjectId: Long) {
        val intent = if (item.type == "link") {
            Intent(Intent.ACTION_VIEW, Uri.parse(item.value))
        } else {
            Intent(Intent.ACTION_VIEW)
                .setDataAndType(
                    FileProvider.getUriForFile(this, "$packageName.files", File(item.value)), item.mime
                )
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        try {
            startActivity(intent)
        } catch (e: ActivityNotFoundException) {
            startActivity(Intent(this, SubjectActivity::class.java).putExtra("id", subjectId))
        }
    }

    private fun tap(position: Int) {
        actions.getOrNull(position)?.invoke()
    }
}