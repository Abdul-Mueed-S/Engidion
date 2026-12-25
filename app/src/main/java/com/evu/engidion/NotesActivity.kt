package com.evu.engidion

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.EditText
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.appbar.MaterialToolbar
import java.io.File

/**
 * One running scratchpad for a subject. It is kept as a text file named "Scratchpad" in the subject,
 * so it is backed up, exported and found by the search like any other note.
 */
class NotesActivity : AppCompatActivity() {

    private val db by lazy { Db.get(this) }
    private val handler = Handler(Looper.getMainLooper())
    private val saveSoon = Runnable { save() }
    private var subjectId = 0L
    private var item: Item? = null
    private var saved = ""
    private var lastFind = ""
    private lateinit var box: EditText

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        subjectId = intent.getLongExtra("id", 0L)
        val subject = db.subject(subjectId)
        if (subject == null) {
            finish()
            return
        }
        setContentView(R.layout.activity_notes)
        findViewById<View>(R.id.root).padForSystemBars()
        findViewById<MaterialToolbar>(R.id.toolbar).apply {
            title = subject.name
            subtitle = "Scratchpad"
            menu.add("Replace note…").setOnMenuItemClickListener {
                replaceNote()
                true
            }
            menu.add("Find in notes").setOnMenuItemClickListener {
                find()
                true
            }
        }
        box = findViewById(R.id.note_box)
        item = db.items(subjectId).firstOrNull { it.title == TITLE && it.mime == "text/plain" }
        saved = item?.let { runCatching { File(it.value).readText() }.getOrNull() }.orEmpty()
        box.setText(saved)
        box.noCommands()
        box.setSelection(box.text.length)
        box.onTextChanged {
            handler.removeCallbacks(saveSoon)
            handler.postDelayed(saveSoon, 800)
        }
    }

    override fun onPause() {
        super.onPause()
        handler.removeCallbacks(saveSoon)
        if (::box.isInitialized) save()
    }

    private fun save() {
        val text = box.text.toString()
        if (text == saved) return
        val current = item
        if (current == null) {
            if (text.isBlank()) return
            val file = Storage.newFile(applicationContext, "$TITLE.txt")
            file.writeText(text)
            db.addItem(subjectId, TITLE, "file", file.absolutePath, "text/plain", "", hash = Storage.hashText(text))
            item = db.items(subjectId).firstOrNull { it.title == TITLE && it.mime == "text/plain" }
        } else {
            val file = File(current.value)
            file.parentFile?.mkdirs()
            file.writeText(text)
            db.setHash(current.id, Storage.hashText(text))
            db.forgetText(current.id)
        }
        saved = text
        db.touchSubject(subjectId)
        // Reads the new text into the search index
        Ocr.sweep(applicationContext)
    }

    /**
     * Starts a new version of the note: either a copy of this one to keep editing, or a blank page.
     * The note as it is now stays under Version history.
     */
    private fun replaceNote() {
        handler.removeCallbacks(saveSoon)
        save()
        val current = item
        if (current == null || saved.isBlank()) {
            toast("Nothing to replace yet")
            return
        }
        menuSheet("Replace note", listOf<Pair<String, () -> Unit>>(
            "Edit a copy of this one" to { startReplacement(keepText = true) },
            "Start a completely new one" to { startReplacement(keepText = false) }
        ))
    }

    private fun startReplacement(keepText: Boolean) {
        val current = item ?: return
        val text = if (keepText) saved else ""
        val file = Storage.newFile(applicationContext, "$TITLE.txt")
        file.writeText(text)
        db.replaceFile(current, file.absolutePath, "text/plain", Storage.hashText(text))
        db.forgetText(current.id)
        item = db.items(subjectId).firstOrNull { it.title == TITLE && it.mime == "text/plain" }
        saved = text
        box.setText(text)
        box.setSelection(box.text.length)
        box.requestFocus()
        Ocr.sweep(applicationContext)
        toast(if (keepText) "Copy ready to edit. The old note is under Version history" else "New note. The old one is under Version history")
    }

    /** Jumps to the next match of a word, from where the cursor is. Run it again for the next one. */
    private fun find() {
        askText("Find in notes", "A word or phrase", lastFind) { query ->
            lastFind = query
            val text = box.text
            var at = text.indexOf(query, box.selectionEnd, ignoreCase = true)
            if (at < 0) at = text.indexOf(query, 0, ignoreCase = true)
            if (at < 0) {
                toast("No match")
            } else {
                box.requestFocus()
                box.setSelection(at, at + query.length)
            }
        }
    }

    companion object {
        const val TITLE = "Scratchpad"
    }
}