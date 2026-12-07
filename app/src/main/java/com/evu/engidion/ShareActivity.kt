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
        val direct = Shortcuts.subjectId(
            intent.getStringExtra(ShortcutManagerCompat.EXTRA_SHORTCUT_ID)
        )
        if (direct != null && db.subject(direct) != null) chooseCategory(direct) else choose()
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
        }
        val form = LinearLayout(this).apply {
            setPadding(pad, 0, pad, 0)
            addView(input, LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        }
        MaterialAlertDialogBuilder(this)
            .setTitle("New category")
            .setView(form)
            .setPositiveButton("Save") { _, _ ->
                val name = input.text.toString().trim()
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
        if (intent.action == Intent.ACTION_SEND_MULTIPLE) {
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
        thread {
            val saved = when {
                uris.isNotEmpty() -> uris.count { Storage.import(app, subjectId, it, unit) }
                text.isNotEmpty() -> {
                    saveText(subjectId, text, title, unit)
                    1
                }
                else -> 0
            }
            db.touchSubject(subjectId)
            val duplicates = Storage.takeSkipped()
            runOnUiThread {
                if (duplicates > 0) toast("$duplicates file(s) were already in this subject")
                val total = if (uris.isNotEmpty()) uris.size else 1
                val place = listOf(db.subject(subjectId)?.name, unit.ifEmpty { null }).filterNotNull().joinToString(" · ")
                toast(if (saved == total) "Saved to $place" else "Saved $saved of $total to $place")
                finish()
            }
        }
    }

    private fun saveText(subjectId: Long, text: String, title: String?, unit: String) {
        val url = Regex("https?://\\S+").find(text)?.value
        if (url != null && text.length - url.length < 200) {
            val name = title ?: Uri.parse(url).host ?: "Link"
            db.addItem(subjectId, name, "link", url, "link", unit)
        } else {
            val name = title ?: text.lineSequence().first().take(40)
            Storage.saveNote(applicationContext, subjectId, name, text, unit)
        }
    }
}