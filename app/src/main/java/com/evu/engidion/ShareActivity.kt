package com.evu.engidion

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.IntentCompat
import androidx.core.content.pm.ShortcutManagerCompat
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlin.concurrent.thread

class ShareActivity : AppCompatActivity() {

    private val db by lazy { Db.get(this) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val direct = Shortcuts.subjectId(
            intent.getStringExtra(ShortcutManagerCompat.EXTRA_SHORTCUT_ID)
        )
        if (direct != null && db.subject(direct) != null) save(direct) else choose()
    }

    private fun choose() {
        val subjects = db.subjects()
        val names = subjects.map { it.name } + "+ New subject"
        MaterialAlertDialogBuilder(this)
            .setTitle("Save to")
            .setItems(names.toTypedArray()) { _, which ->
                if (which < subjects.size) {
                    save(subjects[which].id)
                } else {
                    subjectDialog(null, onCancel = { finish() }) { name, category ->
                        save(db.addSubject(name, category))
                    }
                }
            }
            .setOnCancelListener { finish() }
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

    private fun save(subjectId: Long) {
        val uris = sharedUris()
        val text = intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()?.trim().orEmpty()
        val title = intent.getStringExtra(Intent.EXTRA_SUBJECT)
        val app = applicationContext
        thread {
            val saved = when {
                uris.isNotEmpty() -> uris.count { Storage.import(app, subjectId, it) }
                text.isNotEmpty() -> {
                    saveText(subjectId, text, title)
                    1
                }
                else -> 0
            }
            db.touchSubject(subjectId)
            runOnUiThread {
                val total = if (uris.isNotEmpty()) uris.size else 1
                toast(if (saved == total) "Saved to Engidion" else "Saved $saved of $total")
                finish()
            }
        }
    }

    private fun saveText(subjectId: Long, text: String, title: String?) {
        val url = Regex("https?://\\S+").find(text)?.value
        if (url != null && text.length - url.length < 200) {
            val name = title ?: Uri.parse(url).host ?: "Link"
            db.addItem(subjectId, name, "link", url, "link")
        } else {
            val name = title ?: text.lineSequence().first().take(40)
            Storage.saveNote(applicationContext, subjectId, name, text)
        }
    }
}