package com.evu.engidion

import android.content.ClipData
import android.content.Intent
import android.net.Uri
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
import java.io.File
import kotlin.concurrent.thread

/** Wraps subjects with their files into one .engidion file and opens the share sheet. */
fun AppCompatActivity.shareSubjects(ids: Set<Long>) {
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
            Backup.write(app, Uri.fromFile(file), Selection(ids, emptySet(), true, false))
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