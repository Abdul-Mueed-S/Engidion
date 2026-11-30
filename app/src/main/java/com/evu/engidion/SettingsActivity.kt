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

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setupList("Settings", adapter)
        adapter.submit(
            listOf(
                Row("Appearance", "Themes, colours, corners, text size", "Aa"),
                Row("Backup & restore", "Automatic backups to a folder", "⟳")
            )
        )
    }

    private fun open(position: Int) {
        val target = if (position == 0) ThemesActivity::class.java else BackupActivity::class.java
        startActivity(Intent(this, target))
    }
}