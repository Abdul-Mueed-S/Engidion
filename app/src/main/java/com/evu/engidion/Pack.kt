package com.evu.engidion

import android.content.ClipData
import android.content.Intent
import android.net.Uri
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.io.File
import kotlin.concurrent.thread

/** A short guide to subject packs: how to send one and how the other person brings it in. */
fun AppCompatActivity.packHelp(onShare: (() -> Unit)? = null) {
    val builder = MaterialAlertDialogBuilder(this)
        .setTitle("Share a subject")
        .setMessage(
            "A subject pack is one file ending in .engidion. It holds the subject's files, links, notes and " +
                    "tasks. Attendance and marks stay with you.\n\n" +
                    "To send\n" +
                    "1. Tap ⋯ on a subject, then Share subject pack.\n" +
                    "2. Pick WhatsApp, Drive, email, Bluetooth, anything.\n\n" +
                    "To receive\n" +
                    "1. Tap the file in the chat or the download, and choose Engidion. " +
                    "Or open Engidion, tap Import subject pack in the sidebar and pick the file.\n" +
                    "2. A preview shows what is inside. Tick what you want and tap Import."
        )
    if (onShare != null) {
        builder.setPositiveButton("Share now") { _, _ -> onShare() }
            .setNegativeButton("Cancel", null)
    } else {
        builder.setPositiveButton("Got it", null)
    }
    builder.show()
}

/** Wraps subjects with their files into one .engidion file and opens the share sheet. */
fun AppCompatActivity.shareSubjects(ids: Set<Long>) {
    val prefs = getSharedPreferences("settings", android.content.Context.MODE_PRIVATE)
    if (!prefs.getBoolean("pack_help_seen", false)) {
        // The first time, explain the whole process before sharing
        prefs.edit().putBoolean("pack_help_seen", true).apply()
        packHelp { buildAndShare(ids) }
    } else {
        buildAndShare(ids)
    }
}

private fun AppCompatActivity.buildAndShare(ids: Set<Long>) {
    val db = Db.get(this)
    val names = db.allSubjects().filter { it.id in ids }.map { it.name }
    if (names.isEmpty()) return
    toast("Preparing…")
    val app = applicationContext
    thread {
        val label = (if (names.size == 1) names.first() else "Engidion subjects")
            .replace(Regex("[^A-Za-z0-9 ._-]"), "").trim().ifEmpty { "Subject" }
        val folder = File(app.cacheDir, "share").apply {
            deleteRecursively()
            mkdirs()
        }
        val file = File(folder, "$label.engidion")
        val ok = try {
            Backup.write(app, Uri.fromFile(file), Selection(ids, emptySet(), true, false, false, false))
            true
        } catch (e: Exception) {
            false
        }
        runOnUiThread {
            if (!ok) {
                toast("Could not prepare the pack")
                return@runOnUiThread
            }
            val uri = FileProvider.getUriForFile(this, "$packageName.files", file)
            val send = Intent(Intent.ACTION_SEND)
                .setType("application/octet-stream")
                .putExtra(Intent.EXTRA_STREAM, uri)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            send.clipData = ClipData.newRawUri(label, uri)
            startActivity(Intent.createChooser(send, "Share $label"))
        }
    }
}