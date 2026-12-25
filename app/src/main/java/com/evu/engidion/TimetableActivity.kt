package com.evu.engidion

import android.app.TimePickerDialog
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.os.Bundle
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import android.view.MotionEvent
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.widget.LinearLayout
import android.widget.ScrollView
import com.google.android.material.color.MaterialColors
import android.text.format.DateFormat
import android.view.View
import androidx.activity.enableEdgeToEdge
import com.google.android.material.appbar.MaterialToolbar
import java.util.Calendar
import kotlin.math.abs
import kotlin.math.max

fun minutesLabel(m: Int) = "%02d:%02d".format(m / 60, m % 60)


/** One week as a picture: days across, hours down, each class a coloured block. */
class WeekGridView(context: Context) : View(context) {
    class Block(val slot: Slot, val subject: Subject)

    var days: List<Pair<Int, String>> = emptyList()
    var blocks: List<Block> = emptyList()
    var firstHour = 8
    var lastHour = 17
    var todayDay = -1
    var onBlock: (Slot) -> Unit = {}
    var onEmpty: (day: Int, start: Int) -> Unit = { _, _ -> }
    var progress = 1f

    private val d = resources.displayMetrics.density
    val hourHeight = 68 * d
    private val gutter = 42 * d
    private val line = Paint(Paint.ANTI_ALIAS_FLAG)
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val label = TextPaint(Paint.ANTI_ALIAS_FLAG)
    private val ink = MaterialColors.getColor(context, com.google.android.material.R.attr.colorOnSurface, Color.WHITE)
    private val muted = MaterialColors.getColor(context, com.google.android.material.R.attr.colorOnSurfaceVariant, Color.GRAY)
    private val accent = MaterialColors.getColor(context, androidx.appcompat.R.attr.colorPrimary, Color.GREEN)
    private val danger = MaterialColors.getColor(context, androidx.appcompat.R.attr.colorError, Color.RED)
    private val hits = mutableListOf<Pair<RectF, Slot>>()

    fun contentHeight() = ((lastHour - firstHour) * hourHeight).toInt() + (8 * d).toInt()

    override fun onMeasure(widthSpec: Int, heightSpec: Int) {
        setMeasuredDimension(MeasureSpec.getSize(widthSpec), contentHeight())
    }

    private fun columnWidth() = (width - gutter) / max(1, days.size)

    override fun onDraw(canvas: Canvas) {
        hits.clear()
        val colW = columnWidth()
        // today's column
        val todayIndex = days.indexOfFirst { it.first == todayDay }
        if (todayIndex >= 0) {
            fill.color = (accent and 0x00FFFFFF) or 0x14000000
            canvas.drawRect(gutter + todayIndex * colW, 0f, gutter + (todayIndex + 1) * colW, height.toFloat(), fill)
        }
        // hour lines and labels
        line.strokeWidth = 1 * d
        label.textSize = 11 * d
        label.color = muted
        for (h in firstHour..lastHour) {
            val y = (h - firstHour) * hourHeight
            line.color = (muted and 0x00FFFFFF) or 0x2A000000
            canvas.drawLine(gutter, y, width.toFloat(), y, line)
            if (h < lastHour || true) canvas.drawText("%02d:00".format(h), 4 * d, y + 12 * d, label)
        }
        line.color = (muted and 0x00FFFFFF) or 0x1E000000
        for (i in 0..days.size) canvas.drawLine(gutter + i * colW, 0f, gutter + i * colW, height.toFloat(), line)

        // classes
        days.forEachIndexed { index, (day, _) ->
            val todays = blocks.filter { it.slot.day == day }.sortedBy { it.slot.start }
            val laneEnds = mutableListOf<Int>()
            val lane = HashMap<Long, Int>()
            todays.forEach { b ->
                var l = laneEnds.indexOfFirst { it <= b.slot.start }
                if (l < 0) { laneEnds.add(b.slot.end); l = laneEnds.size - 1 } else laneEnds[l] = b.slot.end
                lane[b.slot.id] = l
            }
            val lanes = max(1, laneEnds.size)
            todays.forEach { b ->
                val l = lane.getValue(b.slot.id)
                val laneW = (colW - 4 * d) / lanes
                val left = gutter + index * colW + 2 * d + l * laneW
                val top = (b.slot.start / 60f - firstHour) * hourHeight + 1.5f * d
                val fullBottom = (b.slot.end / 60f - firstHour) * hourHeight - 1.5f * d
                // Blocks grow downward as the screen opens
                val bottom = top + (fullBottom - top) * progress
                if (bottom - top < 4 * d) return@forEach
                val rect = RectF(left, top, left + laneW - 1.5f * d, bottom)
                val base = b.subject.color.takeIf { it != 0 } ?: accent
                fill.color = base
                canvas.drawRoundRect(rect, 9 * d, 9 * d, fill)
                val onBlock = if (Color.luminance(base) > 0.55f) Color.parseColor("#1B1B1B") else Color.WHITE
                canvas.save()
                canvas.clipRect(rect)
                val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = onBlock
                    textSize = 11.5f * d
                    typeface = Typeface.DEFAULT_BOLD
                }
                val room = rect.height() - 10 * d
                val width = (rect.width() - 10 * d).toInt().coerceAtLeast(8)
                val nameLines = if (room > 48 * d) 3 else if (room > 30 * d) 2 else 1
                val label = if (Hub.below(context, b.subject)) "! ${b.subject.name}" else b.subject.name
                val title = StaticLayout.Builder.obtain(label, 0, label.length, tp, width)
                    .setMaxLines(nameLines).setEllipsize(TextUtils.TruncateAt.END).setAlignment(Layout.Alignment.ALIGN_NORMAL).build()
                canvas.translate(rect.left + 5 * d, rect.top + 5 * d)
                title.draw(canvas)
                if (room - title.height > 12 * d) {
                    val sp = TextPaint(tp).apply { typeface = Typeface.DEFAULT; textSize = 10 * d; alpha = 215 }
                    val time = minutesLabel(b.slot.start) + "–" + minutesLabel(b.slot.end)
                    canvas.drawText(TextUtils.ellipsize(time, sp, width.toFloat(), TextUtils.TruncateAt.END).toString(), 0f, title.height + 12 * d, sp)
                }
                canvas.restore()
                hits.add(rect to b.slot)
            }
        }

        // the present moment
        if (todayIndex >= 0) {
            val now = Calendar.getInstance()
            val minutes = now.get(Calendar.HOUR_OF_DAY) * 60 + now.get(Calendar.MINUTE)
            if (minutes / 60f in firstHour.toFloat()..lastHour.toFloat()) {
                val y = (minutes / 60f - firstHour) * hourHeight
                line.color = danger
                line.strokeWidth = 2 * d
                canvas.drawLine(gutter + todayIndex * colW, y, gutter + (todayIndex + 1) * colW, y, line)
                fill.color = danger
                canvas.drawCircle(gutter + todayIndex * colW, y, 4 * d, fill)
            }
        }
    }

    private var downX = 0f
    private var downY = 0f

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> { downX = event.x; downY = event.y; return true }
            MotionEvent.ACTION_UP -> {
                if (abs(event.x - downX) < 12 * d && abs(event.y - downY) < 12 * d) {
                    val hit = hits.lastOrNull { it.first.contains(event.x, event.y) }
                    if (hit != null) { onBlock(hit.second); performClick(); return true }
                    val index = ((event.x - gutter) / columnWidth()).toInt()
                    if (index in days.indices) {
                        val hour = firstHour + (event.y / hourHeight).toInt()
                        onEmpty(days[index].first, hour * 60)
                    }
                }
                return true
            }
        }
        return true
    }

    override fun performClick(): Boolean = super.performClick()
}

/** Day names across the top, today picked out. */
class WeekHeaderView(context: Context) : View(context) {
    var days: List<Pair<Int, String>> = emptyList()
    var dates: List<Int> = emptyList()
    var todayDay = -1
    private val d = resources.displayMetrics.density
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ink = MaterialColors.getColor(context, com.google.android.material.R.attr.colorOnSurface, Color.WHITE)
    private val muted = MaterialColors.getColor(context, com.google.android.material.R.attr.colorOnSurfaceVariant, Color.GRAY)
    private val accent = MaterialColors.getColor(context, androidx.appcompat.R.attr.colorPrimary, Color.GREEN)
    private val onAccent = MaterialColors.getColor(context, com.google.android.material.R.attr.colorOnPrimary, Color.BLACK)

    override fun onDraw(canvas: Canvas) {
        val gutter = 42 * d
        val colW = (width - gutter) / max(1, days.size)
        p.textAlign = Paint.Align.CENTER
        days.forEachIndexed { i, (day, name) ->
            val cx = gutter + (i + 0.5f) * colW
            val today = day == todayDay
            p.typeface = Typeface.DEFAULT
            p.textSize = 11 * d
            p.color = if (today) accent else muted
            canvas.drawText(name.take(3).uppercase(), cx, 16 * d, p)
            if (today) {
                p.color = accent
                canvas.drawCircle(cx, 33 * d, 12 * d, p)
            }
            p.typeface = Typeface.DEFAULT_BOLD
            p.textSize = 14 * d
            p.color = if (today) onAccent else ink
            canvas.drawText("${dates.getOrNull(i) ?: ""}", cx, 38 * d, p)
        }
    }
}

/** The weekly timetable. When a class ends, Engidion asks whether you attended. */
class TimetableActivity : ListActivity() {

    private val db by lazy { Db.get(this) }
    private val adapter = RowAdapter(::options, ::options)
    private var shown: List<Slot?> = emptyList()

    // Calendar.DAY_OF_WEEK values, Monday first
    private val days = listOf(
        Calendar.MONDAY to "Monday", Calendar.TUESDAY to "Tuesday", Calendar.WEDNESDAY to "Wednesday",
        Calendar.THURSDAY to "Thursday", Calendar.FRIDAY to "Friday", Calendar.SATURDAY to "Saturday",
        Calendar.SUNDAY to "Sunday"
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setupList("Timetable", adapter)
        val fab = findViewById<com.google.android.material.floatingactionbutton.ExtendedFloatingActionButton>(R.id.fab)
        fab.visibility = View.VISIBLE
        fab.text = "Add class"
        fab.setIconResource(R.drawable.ic_plus)
        fab.setOnClickListener { addClass() }
        buildGrid()
        findViewById<MaterialToolbar>(R.id.toolbar).menu.add(if (gridMode) "List view" else "Week view").apply {
            setOnMenuItemClickListener {
                getSharedPreferences("timetable", MODE_PRIVATE).edit().putBoolean("grid", !gridMode).apply()
                recreate()
                true
            }
        }
        findViewById<MaterialToolbar>(R.id.toolbar).menu.add("Class reminders").apply {
            setOnMenuItemClickListener {
                val on = !ClassAlerts.enabled(this@TimetableActivity)
                ClassAlerts.setEnabled(this@TimetableActivity, on)
                toast(if (on) "You will be asked after each class" else "Class reminders are off")
                refresh()
                true
            }
        }
    }

    private val gridMode get() = getSharedPreferences("timetable", MODE_PRIVATE).getBoolean("grid", true)
    private lateinit var grid: WeekGridView
    private lateinit var header: WeekHeaderView
    private var gridBox: View? = null
    private var animator: ValueAnimator? = null

    /** The week picture sits where the list would be. */
    private fun buildGrid() {
        if (!gridMode) return
        val list = findViewById<View>(R.id.list)
        val parent = list.parent as ViewGroup
        findViewById<View>(R.id.search).visibility = View.GONE
        findViewById<View>(R.id.chip_scroll).visibility = View.GONE
        list.visibility = View.GONE
        header = WeekHeaderView(this)
        grid = WeekGridView(this).apply {
            onBlock = { slot -> options(slot) }
            onEmpty = { day, start -> addAt(day, start) }
        }
        val scroll = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            clipToPadding = false
            setPadding(0, 0, 0, (96 * resources.displayMetrics.density).toInt())
            addView(grid)
        }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(header, LinearLayout.LayoutParams(-1, (48 * resources.displayMetrics.density).toInt()))
            addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        }
        parent.addView(box, parent.indexOfChild(list), LinearLayout.LayoutParams(-1, 0, 1f))
        gridBox = box
        scrollOnce = scroll
    }

    private var scrollOnce: ScrollView? = null

    private fun refreshGrid(slots: List<Slot>, subjects: Map<Long, Subject>) {
        val shownDays = days.filter { (day, _) -> day != Calendar.SUNDAY || slots.any { it.day == day } }
        val first = if (slots.isEmpty()) 8 else (slots.minOf { it.start } / 60).coerceAtLeast(0)
        val last = if (slots.isEmpty()) 17 else ((slots.maxOf { it.end } + 59) / 60).coerceAtMost(24)
        grid.days = shownDays
        grid.firstHour = (first - 0).coerceAtMost(last - 1)
        grid.lastHour = max(last, grid.firstHour + 4).coerceAtMost(24).let { if (it - grid.firstHour < 4) grid.firstHour + 4 else it }
        grid.blocks = slots.map { WeekGridView.Block(it, subjects.getValue(it.subjectId)) }
        val today = Calendar.getInstance()
        grid.todayDay = today.get(Calendar.DAY_OF_WEEK)
        header.days = shownDays
        header.todayDay = grid.todayDay
        // Dates of this week, Monday first
        val monday = (today.clone() as Calendar).apply {
            add(Calendar.DAY_OF_MONTH, -((get(Calendar.DAY_OF_WEEK) + 5) % 7))
        }
        header.dates = shownDays.map { (day, _) ->
            (monday.clone() as Calendar).apply { add(Calendar.DAY_OF_MONTH, (day + 5) % 7) }.get(Calendar.DAY_OF_MONTH)
        }
        header.invalidate()
        grid.requestLayout()
        animator?.cancel()
        animator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 420
            interpolator = DecelerateInterpolator()
            addUpdateListener { grid.progress = it.animatedValue as Float; grid.invalidate() }
            start()
        }
        scrollOnce?.let { sv ->
            sv.post {
                val now = today.get(Calendar.HOUR_OF_DAY) - grid.firstHour - 1
                sv.scrollTo(0, (max(0, now) * grid.hourHeight).toInt())
                scrollOnce = null
            }
        }
    }

    private fun addAt(day: Int, start: Int) {
        val subjects = db.subjects()
        if (subjects.isEmpty()) { toast("Add a subject first"); return }
        menuSheet(
            "New class, ${days.first { it.first == day }.second} ${minutesLabel(start)}",
            subjects.map { s -> s.name to { chooseStart(s, day, null, start) } },
            icon = { Icons.FOLDER }
        )
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    private fun refresh() {
        findViewById<MaterialToolbar>(R.id.toolbar).subtitle =
            "Sem ${Semester.current(this)}  ·  Reminders " +
                    if (ClassAlerts.enabled(this)) "on" else "off"
        val subjects = db.subjects().associateBy { it.id }
        val slots = db.slots().filter { it.subjectId in subjects }
        val rows = mutableListOf<Row>()
        val order = mutableListOf<Slot?>()
        days.forEach { (day, name) ->
            slots.filter { it.day == day }.sortedBy { it.start }.forEachIndexed { index, slot ->
                val subject = subjects.getValue(slot.subjectId)
                rows.add(
                    Row(
                        subject.name, "${minutesLabel(slot.start)} – ${minutesLabel(slot.end)}" +
                                if (Hub.below(this, subject)) "  ·  don't skip" else "",
                        minutesLabel(slot.start), grouped = true,
                        section = if (index == 0) name else null,
                        color = subject.color.takeIf { it != 0 }, icon = Icons.SUBJECT[subject.icon]
                    )
                )
                order.add(slot)
            }
        }
        shown = order
        if (gridMode) refreshGrid(slots, subjects)
        adapter.submit(
            rows.ifEmpty {
                listOf(Row("No classes yet", "Tap Add class to build your week", "", trailing = Trailing.NONE))
            }
        )
    }

    private fun addClass() = classFlow(null)

    /** Subject, day, start and end, one after another. [old] pre-fills an edit. */
    private fun classFlow(old: Slot?) {
        val subjects = db.subjects()
        if (subjects.isEmpty()) {
            toast("Add a subject first")
            return
        }
        menuSheet(
            if (old == null) "Class of" else "Change subject",
            subjects.map { s -> s.name to { chooseDay(s, old) } },
            current = subjects.find { it.id == old?.subjectId }?.name,
            icon = { Icons.FOLDER }
        )
    }

    private fun chooseDay(subject: Subject, old: Slot?) {
        menuSheet(
            "${subject.name} on",
            days.map { (day, name) -> name to { chooseStart(subject, day, old) } },
            current = days.find { it.first == old?.day }?.second,
            icon = { Icons.TODAY }
        )
    }

    private fun chooseStart(subject: Subject, day: Int, old: Slot?, suggested: Int = 9 * 60) {
        TimePicker("Starts", old?.start ?: suggested) { start ->
            TimePicker("Ends", old?.end ?: (start + 60)) { end ->
                if (end <= start) {
                    toast("A class must end after it starts")
                } else {
                    if (old == null) db.addSlot(subject.id, day, start, end)
                    else db.updateSlot(old.id, subject.id, day, start, end)
                    ClassAlerts.rescheduleAll(this)
                    refresh()
                }
            }
        }
    }

    private fun TimePicker(title: String, initial: Int, onPick: (Int) -> Unit) {
        val clamped = initial.coerceIn(0, 24 * 60 - 1)
        TimePickerDialog(
            this, { _, h, m -> onPick(h * 60 + m) },
            clamped / 60, clamped % 60, DateFormat.is24HourFormat(this)
        ).apply { setTitle(title) }.show()
    }

    private fun options(position: Int) {
        options(shown.getOrNull(position) ?: return)
    }

    private fun options(slot: Slot) {
        menuSheet(
            "${minutesLabel(slot.start)} – ${minutesLabel(slot.end)}",
            listOf("Notes and files…" to { startActivity(LinkActivity.intent(this, "slot", slot.id)) }, "Edit class" to { classFlow(slot) }, "Delete class" to {
                db.deleteSlot(slot.id)
                ClassAlerts.rescheduleAll(this)
                refresh()
                undoBar("Class removed") {
                    db.addSlot(slot.subjectId, slot.day, slot.start, slot.end)
                    ClassAlerts.rescheduleAll(this)
                    refresh()
                }
            })
        )
    }
}