package com.evu.engidion

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.text.format.DateFormat
import android.text.format.Formatter
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.documentfile.provider.DocumentFile
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlin.concurrent.thread

class BackupActivity : AppCompatActivity() {

    private val actions = mutableListOf<() -> Unit>()
    private val adapter = RowAdapter({ actions.getOrNull(it)?.invoke() }) {}
    private var loadNumber = 0

    private val pickFolder =
        registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
            if (uri != null) {
                contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                )
                BackupPrefs.setFolder(this, uri)
                load()
            }
        }

    private val pickFile =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) confirmRestore(uri, "this file")
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setupList("Backup & restore", adapter)
        load()
    }

    private fun date(time: Long) = DateFormat.format("d MMM yyyy, h:mm a", time).toString()

    private fun load() {
        val number = ++loadNumber
        val app = applicationContext
        thread {
            val uri = BackupPrefs.folder(app)
            val folder = uri?.let { DocumentFile.fromTreeUri(app, it) }
            val readable = folder != null && folder.canRead()
            val name = if (readable) folder?.name ?: "Chosen" else null
            val entries = try {
                if (readable) BackupFiles.list(folder!!).map { Triple(it.file.uri, it.time.time, it.file.length()) }
                else emptyList()
            } catch (e: Exception) {
                emptyList()
            }
            runOnUiThread { if (number == loadNumber) show(name, entries) }
        }
    }

    private fun show(folderName: String?, entries: List<Triple<Uri, Long, Long>>) {
        val rows = mutableListOf<Row>()
        actions.clear()
        fun add(title: String, value: String, badge: String, action: () -> Unit) {
            rows.add(Row(title, value, badge))
            actions.add(action)
        }

        add("Backup folder", folderName ?: "Tap to choose", "DIR") { pickFolder.launch(null) }

        val enabled = BackupPrefs.enabled(this)
        add("Automatic backup", if (enabled) "On" else "Off", "AUTO") {
            if (!enabled && folderName == null) {
                toast("Choose a folder first")
            } else {
                BackupPrefs.setEnabled(this, !enabled)
                BackupRunner.schedule(this)
                load()
            }
        }

        val hours = BackupPrefs.hours(this)
        val every = if (hours % 24 == 0L) "Every ${hours / 24} day(s)" else "Every $hours hour(s)"
        add("Frequency", every, "⏱") { chooseFrequency() }

        val keep = BackupPrefs.keep(this)
        add("Keep", if (keep == 0) "All backups" else "Last $keep backups", "#") { chooseKeep() }

        val last = BackupPrefs.lastTime(this)
        val status = if (last == 0L) "Never backed up"
        else "${if (BackupPrefs.lastOk(this)) "Succeeded" else "Failed"} · ${date(last)}"
        add("Back up now", status, "▲") {
            if (folderName == null) toast("Choose a folder first") else backupNow()
        }

        add("Restore from a file", "Pick any Engidion backup", "▼") {
            pickFile.launch(
                arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream")
            )
        }

        entries.forEach { (uri, time, size) ->
            add(date(time), "Tap to restore · ${Formatter.formatShortFileSize(this, size)}", "ZIP") {
                confirmRestore(uri, "the backup from ${date(time)}")
            }
        }
        adapter.submit(rows)
    }

    private fun chooseFrequency() {
        val options = arrayOf("Every day", "Every 7 days", "Every 30 days", "Custom...")
        MaterialAlertDialogBuilder(this)
            .setTitle("Frequency")
            .setItems(options) { _, which ->
                if (which == 3) {
                    askText("Custom interval", "e.g. 12h or 3d") { text ->
                        val match = Regex("""^(\d{1,4})\s*([hd])$""").matchEntire(text.lowercase())
                        val number = match?.groupValues?.get(1)?.toLong() ?: 0L
                        if (match == null || number == 0L) {
                            toast("Use a form like 12h or 3d")
                        } else {
                            setHours(if (match.groupValues[2] == "d") number * 24 else number)
                        }
                    }
                } else {
                    setHours(longArrayOf(24, 168, 720)[which])
                }
            }
            .show()
    }

    private fun setHours(hours: Long) {
        BackupPrefs.setHours(this, hours)
        BackupRunner.schedule(this)
        load()
    }

    private fun chooseKeep() {
        val values = intArrayOf(3, 5, 10, 20, 0)
        val labels = values.map { if (it == 0) "All" else "Last $it" }.toTypedArray()
        MaterialAlertDialogBuilder(this)
            .setTitle("Keep")
            .setItems(labels) { _, which ->
                BackupPrefs.setKeep(this, values[which])
                load()
            }
            .show()
    }

    private fun backupNow() {
        toast("Backing up...")
        val app = applicationContext
        thread {
            val ok = BackupRunner.run(app)
            runOnUiThread {
                toast(if (ok) "Backup saved" else "Backup failed. Re-choose the folder.")
                load()
            }
        }
    }

    private fun confirmRestore(uri: Uri, source: String) {
        MaterialAlertDialogBuilder(this)
            .setTitle("Restore")
            .setMessage("Restore from $source?\n\nMerge adds what is missing. Replace all deletes your current data first.")
            .setPositiveButton("Merge") { _, _ -> restore(uri, replace = false) }
            .setNeutralButton("Replace all") { _, _ ->
                MaterialAlertDialogBuilder(this)
                    .setMessage("Delete everything in Engidion and replace it with $source? This cannot be undone.")
                    .setPositiveButton("Replace") { _, _ -> restore(uri, replace = true) }
                    .setNegativeButton("Cancel", null)
                    .show()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun restore(uri: Uri, replace: Boolean) {
        toast("Restoring...")
        val app = applicationContext
        thread {
            val message = try {
                val count = Backup.restore(app, uri, replace)
                Shortcuts.publish(app)
                "Restored $count item(s)"
            } catch (e: Exception) {
                "Restore failed. Your data was not changed."
            }
            runOnUiThread { toast(message) }
        }
    }
}