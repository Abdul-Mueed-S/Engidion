package com.evu.engidion

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.text.format.DateFormat
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.documentfile.provider.DocumentFile
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlin.concurrent.thread

class BackupActivity : AppCompatActivity() {

    private class Saved(val uri: Uri, val time: Long, val name: String)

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
        setupList("Backups", adapter)
        load()
    }

    private fun date(time: Long) = DateFormat.format("MMM d, yyyy  •  h:mm a", time).toString()

    private fun load() {
        val number = ++loadNumber
        val app = applicationContext
        thread {
            var name: String? = null
            var saved = emptyList<Saved>()
            try {
                val folder = BackupPrefs.folder(app)?.let { DocumentFile.fromTreeUri(app, it) }
                if (folder != null && folder.canRead()) {
                    name = folder.name ?: "Chosen"
                    saved = BackupFiles.list(folder)
                        .map { Saved(it.file.uri, it.time.time, it.file.name ?: "") }
                }
            } catch (e: Exception) {
                // An unreadable folder shows as not chosen
            }
            runOnUiThread { if (number == loadNumber) show(name, saved) }
        }
    }

    private fun show(folderName: String?, saved: List<Saved>) {
        val rows = mutableListOf<Row>()
        actions.clear()
        fun add(row: Row, action: () -> Unit) {
            rows.add(row)
            actions.add(action)
        }
        fun setting(title: String, subtitle: String, section: String? = null) = Row(
            title, subtitle, "", trailing = Trailing.CHEVRON, grouped = true, section = section
        )

        val enabled = BackupPrefs.enabled(this)
        add(Row("Enable", "Automatic backup to your folder", "", trailing = Trailing.SWITCH,
            checked = enabled, grouped = true, section = "Automatic backup")) {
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
        add(setting("Frequency", every)) { chooseFrequency() }
        val keep = BackupPrefs.keep(this)
        add(setting("Retention", if (keep == 0) "Keep all backups" else "Keep last $keep backups")) {
            chooseKeep()
        }
        add(setting("Backup folder", folderName ?: "Not chosen")) { pickFolder.launch(null) }

        val last = BackupPrefs.lastTime(this)
        val status = if (last == 0L) "Never backed up"
        else "Last: ${date(last)} — ${if (BackupPrefs.lastOk(this)) "Succeeded" else "Failed"}"
        add(setting("Back up now", status, "Actions")) {
            if (folderName == null) toast("Choose a folder first") else backupNow()
        }
        add(setting("Restore from a file", "Pick any Engidion backup")) {
            pickFile.launch(
                arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream")
            )
        }

        saved.forEachIndexed { index, backup ->
            add(Row(date(backup.time), backup.name, "", trailing = Trailing.TEXT, label = "Restore",
                section = if (index == 0) "Saved backups" else null)) {
                confirmRestore(backup.uri, "the backup from ${date(backup.time)}")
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
            .setTitle("Retention")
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
                confirmReplace(uri, source)
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun confirmReplace(uri: Uri, source: String) {
        MaterialAlertDialogBuilder(this)
            .setMessage("Delete everything in Engidion and replace it with $source? This cannot be undone.")
            .setPositiveButton("Replace") { _, _ -> restore(uri, replace = true) }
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