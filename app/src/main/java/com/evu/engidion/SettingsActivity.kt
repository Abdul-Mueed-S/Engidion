package com.evu.engidion

import android.content.Intent
import android.os.Bundle
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import android.view.View
import androidx.recyclerview.widget.RecyclerView

/** Sets up the shared layout as a plain list screen. */
fun AppCompatActivity.setupList(title: String, adapter: RowAdapter) {
    setContentView(R.layout.activity_list)
    findViewById<View>(R.id.root).padForSystemBars()
    listOf(R.id.search, R.id.chip_scroll, R.id.fab, R.id.empty).forEach {
        findViewById<View>(it).visibility = View.GONE
    }
    findViewById<MaterialToolbar>(R.id.toolbar).title = title
    findViewById<RecyclerView>(R.id.list).adapter = adapter
}

class SettingsActivity : AppCompatActivity() {

    private val adapter = RowAdapter(::tap, ::tap)
    private var actions: List<() -> Unit> = emptyList()

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setupList("Settings", adapter)
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    private fun refresh() {
        val rows = mutableListOf<Row>()
        val todo = mutableListOf<() -> Unit>()
        var section: String? = null
        fun group(name: String) {
            section = name
        }
        fun add(r: Row, action: () -> Unit) {
            rows.add(r.copy(section = section, grouped = true))
            todo.add(action)
            section = null
        }
        fun chevron(title: String, detail: String, action: () -> Unit) =
            add(Row(title, detail, "", trailing = Trailing.CHEVRON), action)
        fun switch(title: String, detail: String, on: Boolean, action: () -> Unit) =
            add(Row(title, detail, "", trailing = Trailing.SWITCH, checked = on), action)

        group("Appearance")
        chevron("Themes", AppPrefs.themeName(this)) { startActivity(Intent(this, ThemesActivity::class.java)) }
        chevron("Layout and card details", "${HomeLayout.mode(this)} view") { layoutMenu { refresh() } }

        group("Semesters")
        chevron("Move data here", "Bring subjects from another semester") { moveData { refresh() } }
        chevron("Copy subject list from…", "Start a semester with empty subjects") { copyList { refresh() } }

        group("Study")
        switch(
            "Timer in notifications", "Shows the running timer on the lock screen, with Stop and Discard",
            StudyTimer.liveEnabled(this)
        ) {
            StudyTimer.setLiveEnabled(this, !StudyTimer.liveEnabled(this))
            refresh()
        }
        chevron("Attendance target", "${Attendance.target(this)}%") {
            askText("Target %", "1 to 99", "${Attendance.target(this)}") { text ->
                val value = text.toIntOrNull()
                if (value != null && value in 1..99) {
                    getSharedPreferences("settings", MODE_PRIVATE).edit()
                        .putInt("attendance_target", value).apply()
                    AttendanceWidget.refresh(this)
                    refresh()
                } else {
                    toast("Enter a number from 1 to 99")
                }
            }
        }
        switch("Class reminders", "Ask for attendance when a class ends", ClassAlerts.enabled(this)) {
            ClassAlerts.setEnabled(this, !ClassAlerts.enabled(this))
            refresh()
        }
        switch("Weekly review", "A summary every Sunday evening", WeeklyReview.enabled(this)) {
            WeeklyReview.setEnabled(this, !WeeklyReview.enabled(this))
            refresh()
        }

        group("Data and backup")
        chevron("Backup and restore", "Automatic backups to a folder") { startActivity(Intent(this, BackupActivity::class.java)) }
        chevron("Export and import", "Pick exactly what to send or bring in") { startActivity(Intent(this, TransferActivity::class.java)) }
        chevron("Subject packs", "How to share a subject and import one") { packHelp() }
        chevron("What a backup includes", "Check that your data is covered") { backupCoverage() }
        chevron("Trash", "Deleted items stay for 30 days") { startActivity(Intent(this, TrashActivity::class.java)) }
        chevron("Re-read scanned text", "Rebuilds what search finds inside files") {
            MaterialAlertDialogBuilder(this)
                .setMessage("Read the text of every photo, scan and note again? It runs in the background.")
                .setPositiveButton("Re-read") { _, _ ->
                    Db.get(this).clearText()
                    Ocr.sweep(this)
                    toast("Reading in the background")
                }
                .setNegativeButton("Cancel", null)
                .show()
        }

        actions = todo
        adapter.submit(rows)
    }

    private fun tap(position: Int) {
        actions.getOrNull(position)?.invoke()
    }
}