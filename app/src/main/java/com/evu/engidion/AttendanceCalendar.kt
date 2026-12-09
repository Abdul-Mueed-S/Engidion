package com.evu.engidion

import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.text.format.DateFormat
import android.view.Gravity
import android.widget.GridLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.color.MaterialColors
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.util.Calendar

/** A month of one subject: green days were present, red absent, amber had both. */
fun AppCompatActivity.attendanceCalendar(subject: Subject) {
    val db = Db.get(this)
    val density = resources.displayMetrics.density
    fun dp(v: Int) = (v * density).toInt()
    val ink = MaterialColors.getColor(this, com.google.android.material.R.attr.colorOnSurface, Color.GRAY)
    val muted = MaterialColors.getColor(this, com.google.android.material.R.attr.colorOnSurfaceVariant, Color.GRAY)
    val green = 0xFF3FA66B.toInt()
    val red = 0xFFD2604F.toInt()
    val amber = 0xFFD9A441.toInt()

    // Newest entry decides which month opens first
    val log = db.log(subject.id)
    val month = Calendar.getInstance().apply {
        if (log.isNotEmpty()) timeInMillis = log.first().time
        set(Calendar.DAY_OF_MONTH, 1)
        set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }
    val title = TextView(this).apply {
        textSize = 17f
        gravity = Gravity.CENTER
        setTextColor(ink)
        typeface = android.graphics.Typeface.SERIF
    }
    val grid = GridLayout(this).apply { columnCount = 7 }
    val summary = TextView(this).apply {
        textSize = 13f
        setTextColor(muted)
        gravity = Gravity.CENTER
        setPadding(0, dp(8), 0, 0)
    }

    fun draw() {
        title.text = DateFormat.format("MMMM yyyy", month).toString()
        grid.removeAllViews()
        fun cell(view: TextView) {
            view.layoutParams = GridLayout.LayoutParams(
                GridLayout.spec(GridLayout.UNDEFINED, 1f), GridLayout.spec(GridLayout.UNDEFINED, 1f)
            ).apply {
                width = 0
                height = dp(38)
                setMargins(dp(2), dp(2), dp(2), dp(2))
            }
            grid.addView(view)
        }
        listOf("M", "T", "W", "T", "F", "S", "S").forEach {
            cell(TextView(this).apply {
                text = it
                textSize = 12f
                gravity = Gravity.CENTER
                setTextColor(muted)
            })
        }
        val offset = (month.get(Calendar.DAY_OF_WEEK) - Calendar.MONDAY + 7) % 7
        repeat(offset) { cell(TextView(this)) }
        var present = 0
        var absent = 0
        for (day in 1..month.getActualMaximum(Calendar.DAY_OF_MONTH)) {
            val start = (month.clone() as Calendar).apply { set(Calendar.DAY_OF_MONTH, day) }.timeInMillis
            val marks = log.filter { it.time in start until start + 24L * 3600 * 1000 }
            present += marks.count { it.present }
            absent += marks.count { !it.present }
            val color = when {
                marks.isEmpty() -> null
                marks.all { it.present } -> green
                marks.none { it.present } -> red
                else -> amber
            }
            cell(TextView(this).apply {
                text = "$day"
                textSize = 13f
                gravity = Gravity.CENTER
                setTextColor(if (color != null) Color.WHITE else ink)
                if (color != null) {
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setColor(color)
                    }
                }
            })
        }
        summary.text = "This month: $present present, $absent absent   ·   green present, red absent, amber both"
    }

    fun arrow(label: String, step: Int) = TextView(this).apply {
        text = label
        textSize = 24f
        gravity = Gravity.CENTER
        setTextColor(ink)
        layoutParams = LinearLayout.LayoutParams(dp(48), dp(44))
        setOnClickListener {
            month.add(Calendar.MONTH, step)
            draw()
        }
    }
    val head = LinearLayout(this).apply {
        gravity = Gravity.CENTER_VERTICAL
        addView(arrow("‹", -1))
        addView(title, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        addView(arrow("›", 1))
    }
    val column = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(16), dp(4), dp(16), 0)
        addView(head)
        addView(grid)
        addView(summary)
    }
    draw()
    MaterialAlertDialogBuilder(this)
        .setTitle(subject.name)
        .setView(ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            addView(column)
        })
        .setPositiveButton("Close", null)
        .show()
}