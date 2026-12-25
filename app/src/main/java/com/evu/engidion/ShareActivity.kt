package com.evu.engidion

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.EditText
import android.widget.LinearLayout
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.IntentCompat
import androidx.core.content.pm.ShortcutManagerCompat
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlin.concurrent.thread

class ShareActivity : AppCompatActivity() {

    private val db by lazy { Db.get(this) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // A subject pack from another Engidion goes through the import preview
        val shared = sharedUris()
        if (shared.size == 1 && isPack(shared[0])) {
            startImport(shared[0], "from a shared subject", onDone = { finish() }, onCancel = { finish() })
            return
        }
        if (intent.action == Intent.ACTION_VIEW) {
            toast("That is not an Engidion subject pack")
            finish()
            return
        }
        askKind()
    }

    private val direct: Long?
        get() = Shortcuts.subjectId(intent.getStringExtra(ShortcutManagerCompat.EXTRA_SHORTCUT_ID))
            ?.takeIf { db.subject(it) != null }

    /** First question for any shared data: is it new, or a newer version of something already saved? */
    private fun askKind() {
        menuSheet(
            "This data is",
            listOf<Pair<String, () -> Unit>>(
                "New  (first time I add it)" to { startNew() },
                "Newer  (replaces something I already have)" to { startNewer() }
            ),
            icon = { if (it == 0) Icons.PLUS else Icons.MOVE_IN },
            onCancel = { finish() }
        )
    }

    private fun startNew() {
        val id = direct
        if (id != null) chooseCategory(id) else choose()
    }

    // ---- Newer: replace an existing item with this one ----------------------------

    private fun startNewer() {
        val text = intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()?.trim().orEmpty()
        if (sharedUris().size > 1) {
            toast("To replace something, share one file at a time")
            return askKind()
        }
        if (sharedUris().isEmpty() && text.isEmpty()) return askKind()
        val id = direct
        if (id != null) return chooseOld(id)
        val subjects = db.subjects()
        menuSheet(
            "Newer version of something in",
            subjects.map { subject -> subject.name to { chooseOld(subject.id) } },
            icon = { Icons.FOLDER },
            onCancel = { finish() }
        )
    }

    /** What is being shared, as one thing: a file, a link, or the text of a note. */
    private fun sharedText() = intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()?.trim().orEmpty()

    private fun sharedLink(): String? {
        val text = sharedText()
        val url = Regex("https?://\\S+").find(text)?.value
        return if (url != null && text.length - url.length < 200) url else null
    }

    private fun chooseOld(subjectId: Long) {
        val subject = db.subject(subjectId) ?: return finish()
        val link = sharedLink()
        val candidates = db.items(subjectId).filter {
            when {
                sharedUris().isNotEmpty() -> it.type == "file"
                link != null -> it.type == "link"
                else -> it.type == "file" && it.mime == "text/plain"
            }
        }
        if (candidates.isEmpty()) {
            toast("Nothing in ${subject.name} to replace with this. Choose New instead")
            return askKind()
        }
        menuSheet(
            "Which one is this newer than?",
            candidates.map { item -> item.title to { replace(item) } },
            icon = { Icons.FILE },
            onCancel = { finish() }
        )
    }

    private fun replace(item: Item) {
        val uri = sharedUris().firstOrNull()
        val link = sharedLink()
        val text = sharedText()
        val app = applicationContext
        thread {
            val message = when {
                uri != null -> {
                    val copied = Storage.copyIn(app, uri)
                    when {
                        copied == null -> "Could not read that file"
                        copied.hash == Storage.hashOf(java.io.File(item.value)) -> {
                            copied.file.delete()
                            copied.file.parentFile?.delete()
                            "This is the same as the current version"
                        }
                        else -> {
                            db.replaceFile(item, copied.file.absolutePath, copied.mime, copied.hash)
                            Ocr.sweep(app)
                            "Replaced. The old one is under Version history"
                        }
                    }
                }
                link != null -> {
                    db.setLinkValue(item.id, link)
                    "Link updated to the newer address"
                }
                else -> {
                    val file = Storage.newFile(app, "${item.title}.txt")
                    file.writeText(text)
                    db.replaceFile(item, file.absolutePath, "text/plain", Storage.hashText(text))
                    Ocr.sweep(app)
                    "Replaced. The old note is under Version history"
                }
            }
            runOnUiThread {
                toast(message)
                finish()
            }
        }
    }

    private fun isPack(uri: Uri): Boolean = try {
        contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { it.moveToFirst() && it.getString(0)?.endsWith(".engidion", true) == true } ?: false
    } catch (e: Exception) {
        false
    }

    private fun choose() {
        val subjects = db.subjects()
        val items = subjects.map { subject -> subject.name to { chooseCategory(subject.id) } } +
                listOf<Pair<String, () -> Unit>>(
                    "New subject" to {
                        subjectDialog(null, onCancel = { finish() }) { name, category ->
                            chooseCategory(db.addSubject(name, category))
                        }
                    }
                )
        menuSheet(
            "Save to",
            items,
            icon = { if (it < subjects.size) Icons.FOLDER else Icons.PLUS },
            onCancel = { finish() }
        )
    }

    /** Second step: a category of the chosen subject, a new one, or none. */
    private fun chooseCategory(subjectId: Long) {
        val subject = db.subject(subjectId) ?: return finish()
        val existing = db.items(subjectId).map { it.unit }
            .filter { it.isNotEmpty() }.distinct().sorted()
        val items = listOf<Pair<String, () -> Unit>>("No category" to { save(subjectId, "") }) +
                existing.map { name -> name to { save(subjectId, name) } } +
                listOf<Pair<String, () -> Unit>>("New category…" to { newCategoryFor(subjectId) })
        menuSheet(
            "Save to ${subject.name}",
            items,
            icon = { if (it == 0) Icons.FILE else if (it == items.lastIndex) Icons.PLUS else Icons.FOLDER },
            onCancel = { finish() }
        )
    }

    private fun newCategoryFor(subjectId: Long) {
        val pad = (20 * resources.displayMetrics.density).toInt()
        val input = EditText(this).apply {
            hint = "Category name"
            setSingleLine()
            noCommands()
        }
        val form = LinearLayout(this).apply {
            setPadding(pad, 0, pad, 0)
            addView(input, LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        }
        MaterialAlertDialogBuilder(this)
            .setTitle("New category")
            .setView(form)
            .setPositiveButton("Save") { _, _ ->
                val name = input.text.toString().trim().properCase()
                when {
                    name.isEmpty() -> chooseCategory(subjectId)
                    name == ALL_CHIP || name == NEW_CHIP -> {
                        toast("That name is reserved")
                        chooseCategory(subjectId)
                    }
                    else -> save(subjectId, name)
                }
            }
            .setNegativeButton("Back") { _, _ -> chooseCategory(subjectId) }
            .setOnCancelListener { chooseCategory(subjectId) }
            .show()
    }

    private fun sharedUris(): List<Uri> =
        if (intent.action == Intent.ACTION_VIEW) {
            listOfNotNull(intent.data)
        } else if (intent.action == Intent.ACTION_SEND_MULTIPLE) {
            IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
                .orEmpty()
        } else {
            listOfNotNull(
                IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
            )
        }

    private fun save(subjectId: Long, unit: String) {
        val uris = sharedUris()
        val text = intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()?.trim().orEmpty()
        val title = intent.getStringExtra(Intent.EXTRA_SUBJECT)
        val app = applicationContext
        var textDuplicate = false
        thread {
            val saved = when {
                uris.isNotEmpty() -> uris.count { Storage.import(app, subjectId, it, unit) }
                text.isNotEmpty() -> {
                    if (saveText(subjectId, text, title, unit)) 1 else {
                        textDuplicate = true
                        0
                    }
                }
                else -> 0
            }
            db.touchSubject(subjectId)
            val duplicates = Storage.takeSkipped() + if (textDuplicate) 1 else 0
            runOnUiThread {
                if (duplicates > 0) toast("$duplicates item(s) were already in this subject")
                val total = if (uris.isNotEmpty()) uris.size else 1
                val place = listOf(db.subject(subjectId)?.name, unit.ifEmpty { null }).filterNotNull().joinToString(" · ")
                toast(if (saved == total) "Saved to $place" else "Saved $saved of $total to $place")
                finish()
            }
        }
    }

    private fun saveText(subjectId: Long, text: String, title: String?, unit: String): Boolean {
        val url = Regex("https?://\\S+").find(text)?.value
        return if (url != null && text.length - url.length < 200) {
            val name = title ?: Uri.parse(url).host ?: "Link"
            Storage.addLink(applicationContext, subjectId, name, url, unit)
        } else {
            val name = title ?: text.lineSequence().first().take(40)
            Storage.saveNote(applicationContext, subjectId, name, text, unit)
        }
    }
}