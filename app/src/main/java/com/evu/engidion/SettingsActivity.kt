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

    private lateinit var page: SettingsPage
    private var shownOnce = false

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        page = SettingsPage(this, "Settings")
        page.show()
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    private fun refresh() {
        page.begin()
        /** A row the user can hold to hide; null when it is hidden. */
        fun hideable(title: String, row: View): View? {
            val id = "settings:$title"
            if (Hidden.isHidden(this, id)) return null
            row.setOnLongClickListener {
                menuSheet(title, listOf<Pair<String, () -> Unit>>(
                    "Hide from Settings" to { Hidden.hide(this, id); toast("Hidden. Bring it back under Hidden items"); refresh() }
                ), icon = { Icons.UNMARK })
                true
            }
            return row
        }
        fun chevron(title: String, detail: String, action: () -> Unit) = hideable(title, page.row(title, detail, page.chevron(), onClick = action))
        fun switch(title: String, detail: String, on: Boolean, action: () -> Unit) = hideable(title, page.row(title, detail, page.switch(on), onClick = action))
        fun group(name: String, vararg rows: View?) {
            val shown = rows.filterNotNull()
            if (shown.isEmpty()) return
            page.section(name)
            page.card(*shown.toTypedArray())
        }

        group("Appearance",
            chevron("Appearance", "${AppPrefs.themeName(this)} theme") { startActivity(Intent(this, AppearanceActivity::class.java)) },
            chevron("Layout and card details", "${HomeLayout.mode(this)} view") { layoutMenu { refresh() } }
        )

        group("Home screen",
            switch("Engidion home screen", if (HomeScreen.enabled(this)) "On. Press Home to see it" else "Use Engidion as your phone's home screen", HomeScreen.enabled(this)) {
                if (HomeScreen.enabled(this)) {
                    HomeScreen.setEnabled(this, false)
                    toast("Off. Your previous launcher is back")
                } else {
                    HomeScreen.setEnabled(this, true)
                    HomeScreen.request(this)
                }
                refresh()
            },
            if (HomeScreen.enabled(this)) chevron("Make Engidion my home app", if (HomeScreen.isDefault(this)) "Engidion is your home app" else "Android will ask you to confirm") { HomeScreen.request(this) } else null,
            if (HomeScreen.enabled(this)) chevron("Go back to my previous launcher", "Opens Android's home app setting") { HomeScreen.openSettings(this) } else null
        )

        group("Semesters",
            chevron("Move data here", "Bring subjects from another semester") { moveData { refresh() } },
            chevron("Copy subject list from…", "Start a semester with empty subjects") { copyList { refresh() } }
        )

        group("Study",
            chevron("My rules", "When this happens, do that") { startActivity(Intent(this, RulesActivity::class.java)) },
            chevron("Screen time", "Time spent in each app") { startActivity(Intent(this, ScreenTimeActivity::class.java)) },
            switch("Block Shorts and Reels", if (Shorts.on(this) && !LockService.ready()) "Also turn on Engidion in Accessibility" else "Goes back when they open", Shorts.on(this)) {
                Shorts.set(this, !Shorts.on(this))
                if (Shorts.on(this) && !LockService.ready()) {
                    MaterialAlertDialogBuilder(this)
                        .setTitle("Accessibility access")
                        .setMessage(getString(R.string.lock_service_description))
                        .setPositiveButton("Continue") { _, _ ->
                            startActivity(Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS))
                        }
                        .setNegativeButton("Not now", null)
                        .show()
                }
                refresh()
            },
            chevron("Notification previews", if (NotifyService.allowed(this)) "On, shown on the launcher" else "Off") {
                startActivity(Intent(android.provider.Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
            },
            switch("Timer in notifications", "Shows the running timer on the lock screen, with Stop and Discard", StudyTimer.liveEnabled(this)) {
                StudyTimer.setLiveEnabled(this, !StudyTimer.liveEnabled(this))
                refresh()
            },
            chevron("Attendance target", "${Attendance.target(this)}%") {
                askText("Target %", "1 to 99", "${Attendance.target(this)}") { text ->
                    val value = text.toIntOrNull()
                    if (value != null && value in 1..99) {
                        getSharedPreferences("settings", MODE_PRIVATE).edit().putInt("attendance_target", value).apply()
                        AttendanceWidget.refresh(this)
                        refresh()
                    } else {
                        toast("Enter a number from 1 to 99")
                    }
                }
            },
            switch("Class reminders", "Ask present, absent or cancelled when a class starts", ClassAlerts.enabled(this)) {
                ClassAlerts.setEnabled(this, !ClassAlerts.enabled(this))
                refresh()
            },
            switch("Weekly review", "A summary every Sunday evening", WeeklyReview.enabled(this)) {
                WeeklyReview.setEnabled(this, !WeeklyReview.enabled(this))
                refresh()
            }
        )

        group("Data and backup",
            chevron("Backup and restore", "Automatic backups to a folder") { startActivity(Intent(this, BackupActivity::class.java)) },
            chevron("Export and import", "Pick exactly what to send or bring in") { startActivity(Intent(this, TransferActivity::class.java)) },
            chevron("Subject packs", "How to share a subject and import one") { packHelp() },
            chevron("What a backup includes", "Check that your data is covered") { backupCoverage() },
            chevron("Trash", "Deleted items stay for 30 days") { startActivity(Intent(this, TrashActivity::class.java)) },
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
        )
        val hidden = Hidden.all(this)
        page.section("Menu and settings")
        page.card(page.row("Hidden items", if (hidden.isEmpty()) "Nothing hidden. Hold an entry to hide it" else "${hidden.size} hidden", page.chevron()) { hiddenItems() })
        if (!shownOnce) {
            shownOnce = true
            animateStagger(page.column)
        }
    }

    private fun hiddenItems() {
        val ids = Hidden.all(this)
        if (ids.isEmpty()) { toast("Nothing is hidden"); return }
        menuSheet("Hidden items  ·  tap to bring back",
            ids.map { id -> Hidden.describe(id) to { Hidden.show(this, id); refresh() } } +
                    listOf<Pair<String, () -> Unit>>("Bring back everything" to { Hidden.showAll(this); refresh() })
        )
    }
}