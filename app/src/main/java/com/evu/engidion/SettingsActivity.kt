package com.evu.engidion

import android.content.Intent
import android.os.Bundle
import android.view.View
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.appbar.MaterialToolbar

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

    private val adapter = RowAdapter(::open) {}
    private val targets = listOf(
        ThemesActivity::class.java, BackupActivity::class.java,
        AttendanceActivity::class.java, TasksActivity::class.java
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setupList("Settings", adapter)
    }

    override fun onResume() {
        super.onResume()
        fun row(title: String, subtitle: String, section: String? = null) = Row(
            title, subtitle, "", trailing = Trailing.CHEVRON, grouped = true, section = section
        )
        adapter.submit(
            listOf(
                row("Themes", AppPrefs.themeName(this), "Appearance"),
                row("Backup & restore", "Automatic backups to a folder", "Data & backup"),
                row("Attendance", "Classes and target", "Study"),
                row("Tasks", "Reminders and deadlines")
            )
        )
    }

    private fun open(position: Int) {
        targets.getOrNull(position)?.let { startActivity(Intent(this, it)) }
    }
}