package com.evu.engidion

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity

/**
 * A small sheet over whatever is on screen: the files attached to a task, mark or class,
 * or opening the last file of a subject.
 */
class LinkActivity : AppCompatActivity() {

    private val db by lazy { Db.get(this) }
    private val kind get() = intent.getStringExtra("kind") ?: "task"
    private val ref get() = intent.getLongExtra("ref", 0L)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (intent.getStringExtra("run") == "last_file") {
            val id = intent.getLongExtra("subject", 0L)
            val subject = db.subject(id)
            val item = subject?.let { Recent.item(this, id) }
            if (subject == null || item == null) toast("No file in that subject yet")
            else viewFound(Found(item, id, subject.name, subject.sem, 0L))
            finish()
            return
        }
        list()
    }

    private fun list() {
        val linked = db.linked(kind, ref)
        val items = linked.map { (found, page) ->
            (found.item.title + if (page > 0) "  ·  p. $page" else "") to {
                if (page > 0 && found.item.mime == "application/pdf") {
                    startActivity(Intent(this, PdfViewActivity::class.java).putExtra("path", found.item.value).putExtra("page", page))
                } else viewFound(found)
                finish()
            }
        } + listOf<Pair<String, () -> Unit>>("Attach a file…" to { pickSubject() }) +
                if (linked.isEmpty()) emptyList()
                else listOf<Pair<String, () -> Unit>>("Remove an attachment…" to { remove() })
        menuSheet("Attached files", items, onCancel = { finish() })
    }

    private fun pickSubject() {
        val subjects = db.subjects()
        if (subjects.isEmpty()) {
            toast("Add a subject first")
            finish()
            return
        }
        menuSheet("From which subject", subjects.map { s -> s.name to { pickItem(s.id) } }, onCancel = { finish() })
    }

    private fun pickItem(subject: Long) {
        val items = db.items(subject)
        if (items.isEmpty()) {
            toast("No files there")
            finish()
            return
        }
        menuSheet("Attach", items.map { item ->
            item.title to {
                if (item.mime != "application/pdf") attach(item.id, 0)
                else askText("Page (optional)", "0 for the whole file", "0") { attach(item.id, it.toIntOrNull() ?: 0) }
            }
        }, onCancel = { finish() })
    }

    private fun attach(item: Long, page: Int) {
        db.link(kind, ref, item, page)
        toast("Attached")
        finish()
    }

    private fun remove() {
        menuSheet("Remove", db.linked(kind, ref).map { (found, _) ->
            found.item.title to {
                db.unlink(kind, ref, found.item.id)
                finish()
            }
        }, onCancel = { finish() })
    }

    companion object {
        fun intent(c: Context, kind: String, ref: Long): Intent =
            Intent(c, LinkActivity::class.java).putExtra("kind", kind).putExtra("ref", ref)
    }
}