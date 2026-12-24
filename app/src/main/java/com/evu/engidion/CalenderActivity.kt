package com.evu.engidion

import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.SpannableString
import android.text.format.DateFormat
import android.view.Gravity
import android.view.View
import android.widget.GridLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.color.MaterialColors
import java.util.Calendar

/** A month at a glance: dots for classes, tasks and tests, and the day's list underneath. */
class CalendarActivity : AppCompatActivity() {

    private val adapter = RowAdapter({}, {})
    private val month = Calendar.getInstance().apply {
        set(Calendar.DAY_OF_MONTH, 1)
        set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }
    private var selected = dayStart(System.currentTimeMillis())
    private lateinit var grid: GridLayout
    private lateinit var title: TextView
    private lateinit var strip: DayStripView
    private lateinit var stripBox: android.widget.HorizontalScrollView

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private val landscape get() = resources.configuration.screenWidthDp > resources.configuration.screenHeightDp

    /** Rows of the month are shorter in landscape, so the whole month fits on screen. */
    private val cellHeight: Int
        get() = if (landscape) {
            ((resources.configuration.screenHeightDp - 72 - 44 - 24 - 36) / 6).coerceIn(24, 46)
        } else 46

    private fun dayStart(time: Long) = Calendar.getInstance().apply {
        timeInMillis = time
        set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setupList("Calendar", adapter)
        findViewById<View>(R.id.root).padForSystemBars(1100)

        val ink = MaterialColors.getColor(this, com.google.android.material.R.attr.colorOnSurface, Color.GRAY)
        val muted = MaterialColors.getColor(this, com.google.android.material.R.attr.colorOnSurfaceVariant, Color.GRAY)

        fun arrow(text: String, step: Int) = TextView(this).apply {
            this.text = text
            textSize = 24f
            gravity = Gravity.CENTER
            setTextColor(ink)
            layoutParams = LinearLayout.LayoutParams(dp(48), dp(44))
            setOnClickListener {
                month.add(Calendar.MONTH, step)
                draw()
            }
        }
        title = TextView(this).apply {
            textSize = 18f
            typeface = android.graphics.Typeface.SERIF
            gravity = Gravity.CENTER
            setTextColor(ink)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup_WRAP, 1f)
        }
        val head = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(arrow("‹", -1))
            addView(title)
            addView(arrow("›", 1))
        }
        val weekdays = LinearLayout(this).apply {
            listOf("M", "T", "W", "T", "F", "S", "S").forEach {
                addView(TextView(context).apply {
                    text = it
                    textSize = 12f
                    gravity = Gravity.CENTER
                    setTextColor(muted)
                    layoutParams = LinearLayout.LayoutParams(0, dp(24), 1f)
                })
            }
        }
        grid = GridLayout(this).apply { columnCount = 7 }
        strip = DayStripView(this)
        stripBox = android.widget.HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            isFillViewport = true
            overScrollMode = View.OVER_SCROLL_NEVER
            addView(strip)
            visibility = View.GONE
        }
        val top = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), 0, dp(12), dp(6))
            addView(head)
            addView(weekdays)
            addView(grid)
            if (!landscape) addView(stripBox, LinearLayout.LayoutParams(ViewGroup_MATCH, ViewGroup_WRAP).apply { topMargin = dp(6) })
        }
        val list = findViewById<RecyclerView>(R.id.list)
        val parent = list.parent as LinearLayout
        if (landscape) {
            // Month on the left, the chosen day on the right
            val index = parent.indexOfChild(list)
            parent.removeView(list)
            val side = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            side.addView(top, LinearLayout.LayoutParams(0, ViewGroup_MATCH, 1f))
            val right = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                addView(stripBox, LinearLayout.LayoutParams(ViewGroup_MATCH, ViewGroup_WRAP))
                addView(list, LinearLayout.LayoutParams(ViewGroup_MATCH, 0, 1f))
            }
            side.addView(right, LinearLayout.LayoutParams(0, ViewGroup_MATCH, 1f))
            parent.addView(side, index, LinearLayout.LayoutParams(ViewGroup_MATCH, 0, 1f))
        } else {
            parent.addView(top, parent.indexOfChild(list))
        }
    }

    override fun onResume() {
        super.onResume()
        draw()
    }

    private fun draw() {
        val db = Db.get(this)
        val taskDb = TaskDb.get(this)
        val subjects = db.subjects().associateBy { it.id }
        val slots = db.slots().filter { it.subjectId in subjects }
        val tasks = taskDb.all().filter { !it.done }
        val accent = MaterialColors.getColor(this, androidx.appcompat.R.attr.colorPrimary, Color.GRAY)
        val ink = MaterialColors.getColor(this, com.google.android.material.R.attr.colorOnSurface, Color.GRAY)
        val muted = MaterialColors.getColor(this, com.google.android.material.R.attr.colorOnSurfaceVariant, Color.GRAY)
        val error = MaterialColors.getColor(this, androidx.appcompat.R.attr.colorError, Color.RED)
        val exam = 0xFFF2A33A.toInt()
        val today = dayStart(System.currentTimeMillis())

        title.text = DateFormat.format("MMMM yyyy", month).toString()
        grid.removeAllViews()
        val first = (month.clone() as Calendar)
        val offset = (first.get(Calendar.DAY_OF_WEEK) - Calendar.MONDAY + 7) % 7
        repeat(offset) { grid.addView(cell(null)) }
        for (day in 1..month.getActualMaximum(Calendar.DAY_OF_MONTH)) {
            val c = (month.clone() as Calendar).apply { set(Calendar.DAY_OF_MONTH, day) }
            val start = c.timeInMillis
            val weekday = c.get(Calendar.DAY_OF_WEEK)
            val dots = SpannableString("•••")
            val hasClass = slots.any { it.day == weekday }
            val onDay = tasks.filter { it.fallsOn(start) }
            val colours = listOf(
                if (hasClass) muted else Color.TRANSPARENT,
                if (onDay.any { it.kind != "Test" && it.kind != "Exam" }) accent else Color.TRANSPARENT,
                if (onDay.any { it.kind == "Test" }) error else Color.TRANSPARENT
            )
            colours.forEachIndexed { i, color ->
                dots.setSpan(android.text.style.ForegroundColorSpan(color), i, i + 1, 0)
            }
            val examDay = onDay.any { it.kind == "Exam" }
            val text = TextView(this).apply {
                gravity = Gravity.CENTER
                setTextColor(if (start == selected) Color.WHITE else if (examDay) Color.BLACK else ink)
                this.text = android.text.TextUtils.concat("$day\n", if (examDay) SpannableString("EXAM").apply {
                    setSpan(android.text.style.RelativeSizeSpan(0.55f), 0, 4, 0)
                    setSpan(android.text.style.StyleSpan(Typeface.BOLD), 0, 4, 0)
                } else dots)
                textSize = if (landscape) 12f else 14f
                setLineSpacing(0f, if (landscape) 0.7f else 0.8f)
                if (start == selected) {
                    background = GradientDrawable().apply {
                        cornerRadius = dp(12).toFloat()
                        setColor(accent)
                    }
                } else if (examDay) {
                    // Exam days are filled in a warm colour so they stand out from classes and tasks
                    background = GradientDrawable().apply {
                        cornerRadius = dp(12).toFloat()
                        setColor(exam)
                        if (start == today) setStroke(dp(2), accent)
                    }
                } else if (start == today) {
                    background = GradientDrawable().apply {
                        cornerRadius = dp(12).toFloat()
                        setStroke(dp(1), accent)
                    }
                }
                if (start == selected && examDay) {
                    background = GradientDrawable().apply {
                        cornerRadius = dp(12).toFloat()
                        setColor(accent)
                        setStroke(dp(3), exam)
                    }
                }
                setOnClickListener {
                    selected = start
                    draw()
                }
            }
            grid.addView(cell(text))
        }

        // The chosen day
        findViewById<MaterialToolbar>(R.id.toolbar).subtitle =
            DateFormat.format("EEEE, d MMMM", selected).toString()
        val weekday = Calendar.getInstance().apply { timeInMillis = selected }.get(Calendar.DAY_OF_WEEK)
        val rows = mutableListOf<Row>()
        slots.filter { it.day == weekday }.sortedBy { it.start }.forEachIndexed { i, slot ->
            val s = subjects.getValue(slot.subjectId)
            rows.add(
                Row(
                    s.name, "${minutesLabel(slot.start)} – ${minutesLabel(slot.end)}", minutesLabel(slot.start),
                    grouped = true, section = if (i == 0) "Classes" else null,
                    color = s.color.takeIf { it != 0 }, icon = Icons.SUBJECT[s.icon], trailing = Trailing.NONE
                )
            )
        }
        taskDb.all().filter { it.fallsOn(selected) }.sortedBy { it.due }.forEachIndexed { i, t ->
            rows.add(
                Row(
                    t.title,
                    listOfNotNull(if (t.done) "Done" else null, t.kind.ifEmpty { null }, t.subject.ifEmpty { null }, formatWhen(t.due))
                        .joinToString(" · "),
                    if (t.kind == "Exam") "EXAM" else DateFormat.format("h:mm\na", t.due).toString(),
                    grouped = true, section = if (i == 0) "Tasks" else null, trailing = Trailing.NONE
                )
            )
        }
        // The chosen day as a picture above the list
        val dayTasks = taskDb.all().filter { it.fallsOn(selected) && !it.done }
        strip.showNow = selected == today
        strip.marks = dayTasks.map {
            val c = Calendar.getInstance().apply { timeInMillis = it.due }
            DayStripView.Mark(c.get(Calendar.HOUR_OF_DAY) * 60 + c.get(Calendar.MINUTE), if (it.kind == "Exam") exam else if (it.kind == "Test") error else accent, it.title)
        }
        strip.blocks = slots.filter { it.day == weekday }.map { WeekGridView.Block(it, subjects.getValue(it.subjectId)) }
        val hasStrip = strip.blocks.isNotEmpty() || strip.marks.isNotEmpty()
        stripBox.visibility = if (hasStrip) View.VISIBLE else View.GONE
        if (hasStrip) strip.animateIn()
        if (rows.isEmpty()) rows.add(Row("Nothing on this day", "", "", trailing = Trailing.NONE))
        adapter.submit(rows)
    }

    private fun cell(view: View?): View = (view ?: View(this)).apply {
        layoutParams = GridLayout.LayoutParams(
            GridLayout.spec(GridLayout.UNDEFINED, 1f), GridLayout.spec(GridLayout.UNDEFINED, 1f)
        ).apply {
            width = 0
            height = dp(cellHeight)
            setMargins(dp(2), dp(2), dp(2), dp(2))
        }
    }

    companion object {
        private const val ViewGroup_WRAP = android.view.ViewGroup.LayoutParams.WRAP_CONTENT
        private const val ViewGroup_MATCH = android.view.ViewGroup.LayoutParams.MATCH_PARENT
    }
}