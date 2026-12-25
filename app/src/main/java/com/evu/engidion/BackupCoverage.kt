package com.evu.engidion

import android.text.format.DateFormat
import android.text.format.Formatter
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.io.File

/** Says plainly what a backup or export carries and what stays only on this phone. */
fun AppCompatActivity.backupCoverage() {
    val db = Db.get(this)
    val subjects = db.allSubjects()
    val items = subjects.flatMap { db.items(it.id) }
    val files = items.filter { it.type == "file" }
    val notes = files.count { it.mime == "text/plain" }
    val bytes = files.sumOf { File(it.value).length() }
    val tasks = TaskDb.get(this).everything().size
    val marks = subjects.sumOf { db.assessments(it.id).size }
    val grades = subjects.count { db.grade(it.id) != null }
    val term = subjects.count { db.termwork(it.id) != (false to false) }
    val log = subjects.sumOf { db.log(it.id).size }
    val study = subjects.sumOf { db.studyFor(it.id).size }
    val slots = db.slots().size

    fun yes(name: String, detail: String) = "✓  $name  ·  $detail"
    val included = listOf(
        yes("Subjects", "${subjects.size} with colours, icons, categories and order"),
        yes("Files", "${files.size - notes} (${Formatter.formatShortFileSize(this, bytes)})"),
        yes("Older file versions", "${items.sumOf { db.versions(it.id).size }}"),
        yes("Attachments, tags, pinned files and rules", "included"),
        yes("Links", "${items.count { it.type == "link" }}"),
        yes("Notes", "$notes"),
        yes("Tasks", "$tasks"),
        yes("Attendance", "$log dated entries and the counts"),
        yes("Timetable", "$slots class slots"),
        yes("Marks and grades", "$marks marks, $grades grades"),
        yes("Term work and exit survey", "$term subject(s) with a status"),
        yes("Study time", "$study sessions")
    )
    val staysHere = listOf(
        "✕  Collections",
        "✕  Widget, theme and layout settings",
        "✕  Mid-Sem and End-Sem default weights",
        "✕  Unfinished drafts",
        "✕  Deleted items waiting in Trash",
        "✕  Subject packs carry files, links, notes and tasks only"
    )
    val last = BackupPrefs.lastTime(this)
    val status = when {
        last == 0L && !BackupPrefs.enabled(this) -> "No backup yet and automatic backup is off."
        last == 0L -> "Automatic backup is on, but none has run yet."
        else -> "Last backup: ${DateFormat.format("d MMM yyyy, h:mm a", last)}, " +
                (if (BackupPrefs.lastOk(this)) "succeeded" else "failed") +
                if (BackupPrefs.enabled(this)) "." else ". Automatic backup is off."
    }
    val text = TextView(this).apply {
        val pad = (24 * resources.displayMetrics.density).toInt()
        setPadding(pad, pad / 2, pad, 0)
        setLineSpacing(0f, 1.3f)
        this.text = "$status\n\nIncluded\n" + included.joinToString("\n") +
                "\n\nStays on this phone\n" + staysHere.joinToString("\n")
    }
    MaterialAlertDialogBuilder(this)
        .setTitle("What a backup includes")
        .setView(ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            addView(text)
        })
        .setPositiveButton("Backup settings") { _, _ ->
            startActivity(android.content.Intent(this, BackupActivity::class.java))
        }
        .setNegativeButton("Close", null)
        .show()
}