package com.evu.engidion

import android.animation.ArgbEvaluator
import android.animation.ValueAnimator
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.format.DateFormat
import android.view.GestureDetector
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import com.google.android.material.color.MaterialColors
import java.util.Calendar
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * A card grows to fill the screen, and the screen it opens takes over from there.
 * [open] starts it, [clear] is called when the home screen comes back.
 */
object Morph {
    private var overlay: View? = null

    @Suppress("DEPRECATION")
    fun open(activity: Activity, from: View, intent: Intent) {
        val decor = activity.window.decorView as? ViewGroup
        if (decor == null || from.width == 0) { activity.startActivity(intent); return }
        val here = IntArray(2); from.getLocationInWindow(here)
        val density = activity.resources.displayMetrics.density
        val start = MaterialColors.getColor(activity, com.google.android.material.R.attr.colorSurfaceContainerHigh, Color.DKGRAY)
        val end = MaterialColors.getColor(activity, android.R.attr.colorBackground, Color.BLACK)
        val shape = GradientDrawable().apply { setColor(start); cornerRadius = 24 * density }
        val view = View(activity).apply { background = shape; elevation = 12 * density }
        val params = FrameLayout.LayoutParams(from.width, from.height).apply { leftMargin = here[0]; topMargin = here[1] }
        decor.addView(view, params)
        overlay = view
        val w = decor.width; val h = decor.height
        val left0 = here[0]; val top0 = here[1]; val w0 = from.width; val h0 = from.height
        ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 340
            interpolator = DecelerateInterpolator(1.6f)
            addUpdateListener {
                val f = it.animatedFraction
                params.leftMargin = (left0 * (1 - f)).roundToInt()
                params.topMargin = (top0 * (1 - f)).roundToInt()
                params.width = (w0 + (w - w0) * f).roundToInt()
                params.height = (h0 + (h - h0) * f).roundToInt()
                view.layoutParams = params
                shape.cornerRadius = 24 * density * (1 - f)
                shape.setColor(ArgbEvaluator().evaluate(f, start, end) as Int)
            }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: android.animation.Animator) {
                    activity.startActivity(intent)
                    activity.overridePendingTransition(0, 0)
                }
            })
        }.start()
    }

    /** Fades the grown card away once we are back on the home screen. */
    fun clear() {
        val view = overlay ?: return
        overlay = null
        view.animate().alpha(0f).setDuration(220).withEndAction { (view.parent as? ViewGroup)?.removeView(view) }.start()
    }
}

/** A ring that fills to show a percentage, with the number in the middle. */
class RingView(context: Context) : View(context) {
    private val density = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var fraction = 0f
    var label = ""
    var colour = 0xFF8BD18E.toInt()
    private var animator: ValueAnimator? = null

    fun setProgress(target: Float, animate: Boolean) {
        animator?.cancel()
        if (!animate) { fraction = target; invalidate(); return }
        animator = ValueAnimator.ofFloat(fraction, target).apply {
            duration = 520
            interpolator = DecelerateInterpolator()
            addUpdateListener { fraction = it.animatedValue as Float; invalidate() }
            start()
        }
    }

    override fun onDraw(canvas: Canvas) {
        val stroke = 9 * density
        val box = RectF(stroke, stroke, width - stroke, height - stroke)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = stroke
        paint.strokeCap = Paint.Cap.ROUND
        paint.color = 0x33FFFFFF
        canvas.drawArc(box, 0f, 360f, false, paint)
        paint.color = colour
        canvas.drawArc(box, -90f, 360f * fraction.coerceIn(0f, 1f), false, paint)
        paint.style = Paint.Style.FILL
        paint.color = Color.WHITE
        paint.textAlign = Paint.Align.CENTER
        paint.typeface = Typeface.DEFAULT_BOLD
        paint.textSize = 20 * density
        canvas.drawText(label, width / 2f, height / 2f - (paint.ascent() + paint.descent()) / 2, paint)
    }
}

/** Horizontal pages that snap into place. */
class PagerScroll(context: Context, private val onPage: (Int) -> Unit) : HorizontalScrollView(context) {
    var pageWidth = 0
    var pages = 1
    private var startPage = 0
    private var direction = 0
    private val gestures = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onFling(e1: MotionEvent?, e2: MotionEvent, vx: Float, vy: Float): Boolean {
            if (abs(vx) > 400) direction = if (vx < 0) 1 else -1
            return false
        }
    })

    override fun onTouchEvent(ev: MotionEvent): Boolean {
        if (ev.actionMasked == MotionEvent.ACTION_DOWN) {
            startPage = if (pageWidth > 0) (scrollX.toFloat() / pageWidth).roundToInt() else 0
            direction = 0
        }
        val handled = super.onTouchEvent(ev)
        gestures.onTouchEvent(ev)
        if ((ev.actionMasked == MotionEvent.ACTION_UP || ev.actionMasked == MotionEvent.ACTION_CANCEL) && pageWidth > 0) {
            val page = if (direction != 0) startPage + direction else (scrollX.toFloat() / pageWidth).roundToInt()
            val target = page.coerceIn(0, pages - 1)
            post { smoothScrollTo(target * pageWidth, 0) }
        }
        return handled
    }

    override fun onScrollChanged(l: Int, t: Int, oldl: Int, oldt: Int) {
        super.onScrollChanged(l, t, oldl, oldt)
        if (pageWidth > 0) onPage((l.toFloat() / pageWidth).roundToInt().coerceIn(0, pages - 1))
    }
}

/** The pages on the Engidion home screen: attendance, today and tasks. */
class HomePanels(private val activity: Activity) {
    private val density = activity.resources.displayMetrics.density
    private fun dp(v: Int) = (v * density).toInt()
    private val db get() = Db.get(activity)
    private val prefs = activity.getSharedPreferences("home", Context.MODE_PRIVATE)
    private val ink = Color.WHITE
    private val muted = 0xB3FFFFFF.toInt()
    private val card = 0x8C000000.toInt()

    private val dots = LinearLayout(activity).apply { gravity = Gravity.CENTER }
    private val refreshers = mutableListOf<(Boolean) -> Unit>()

    val view: LinearLayout = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }

    init {
        val pager = PagerScroll(activity) { page ->
            for (i in 0 until dots.childCount) dots.getChildAt(i).alpha = if (i == page) 1f else 0.35f
        }
        val strip = LinearLayout(activity)
        val pages = order(activity).map {
            when (it) { "attendance" -> attendancePage(); "today" -> todayPage(); else -> tasksPage() }
        }
        pager.pages = maxOf(1, pages.size)
        pager.isHorizontalScrollBarEnabled = false
        pager.overScrollMode = View.OVER_SCROLL_NEVER
        pager.addView(strip)
        pages.forEach { strip.addView(it, LinearLayout.LayoutParams(0, dp(210))) }
        if (pages.isNotEmpty()) view.addView(pager, LinearLayout.LayoutParams(-1, dp(210)))
        repeat(pages.size) { i ->
            dots.addView(View(activity).apply {
                background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.WHITE) }
                alpha = if (i == 0) 1f else 0.35f
            }, LinearLayout.LayoutParams(dp(7), dp(7)).apply { setMargins(dp(4), dp(8), dp(4), 0) })
        }
        if (pages.isNotEmpty()) view.addView(dots, LinearLayout.LayoutParams(-1, -2))
        // Each page is as wide as the pager, which is only known once the screen has been measured
        pager.viewTreeObserver.addOnGlobalLayoutListener {
            val w = pager.width
            if (w > 0 && pager.pageWidth != w) {
                pager.pageWidth = w
                for (i in 0 until strip.childCount) strip.getChildAt(i).layoutParams = LinearLayout.LayoutParams(w, dp(210))
            }
        }
    }

    companion object {
        val ALL = listOf("attendance" to "Attendance", "today" to "Today", "tasks" to "Tasks")

        /** The panels that show, in order. Anything left out is hidden. */
        fun order(c: Context): List<String> {
            val saved = c.getSharedPreferences("home", Context.MODE_PRIVATE).getString("panels", null)
                ?: return ALL.map { it.first }
            return saved.split(",").filter { id -> ALL.any { it.first == id } }.distinct()
        }

        fun save(c: Context, ids: List<String>) {
            c.getSharedPreferences("home", Context.MODE_PRIVATE).edit().putString("panels", ids.joinToString(",")).apply()
        }
    }

    fun refresh(animate: Boolean = false) = refreshers.forEach { it(animate) }

    private fun shell(): LinearLayout = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(18), dp(14), dp(18), dp(14))
        background = GradientDrawable().apply { cornerRadius = dp(24).toFloat(); setColor(card) }
        isClickable = true
    }

    private fun page(content: View): FrameLayout = FrameLayout(activity).apply {
        setPadding(dp(4), 0, dp(4), 0)
        addView(content, FrameLayout.LayoutParams(-1, -1))
    }

    private fun text(value: String, size: Float, colour: Int = ink, bold: Boolean = false) = TextView(activity).apply {
        text = value
        textSize = size
        setTextColor(colour)
        if (bold) typeface = Typeface.DEFAULT_BOLD
        maxLines = 1
        ellipsize = android.text.TextUtils.TruncateAt.END
    }

    // ------------------------------------------------------------------ attendance

    private fun attendancePage(): View {
        val box = shell()
        val name = text("", 18f, ink, true).apply { gravity = Gravity.CENTER }
        val ring = RingView(activity)
        val status = text("", 13f, muted).apply { maxLines = 2 }
        val undo = text("", 12f, muted).apply { alpha = 0f }
        fun arrow(symbol: String, step: Int) = text(symbol, 26f).apply {
            gravity = Gravity.CENTER
            setOnClickListener { moveSubject(step, name) { refreshAttendance(false, name, ring, status, undo) } }
        }
        box.addView(LinearLayout(activity).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(arrow("‹", -1), LinearLayout.LayoutParams(dp(40), dp(36)))
            addView(name, LinearLayout.LayoutParams(0, -2, 1f))
            addView(arrow("›", 1), LinearLayout.LayoutParams(dp(40), dp(36)))
        })
        box.addView(LinearLayout(activity).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(ring, LinearLayout.LayoutParams(dp(86), dp(86)))
            addView(LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(14), 0, 0, 0)
                addView(status)
                addView(undo, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(4) })
            }, LinearLayout.LayoutParams(0, -2, 1f))
        }, LinearLayout.LayoutParams(-1, 0, 1f))
        fun button(label: String, colour: Int, present: Boolean) = text(label, 15f, ink, true).apply {
            gravity = Gravity.CENTER
            background = GradientDrawable().apply { cornerRadius = dp(14).toFloat(); setColor(colour) }
            setOnClickListener {
                animate().scaleX(0.94f).scaleY(0.94f).setDuration(80).withEndAction { animate().scaleX(1f).scaleY(1f).setDuration(120).start() }.start()
                mark(present) { refreshAttendance(true, name, ring, status, undo) }
            }
        }
        box.addView(LinearLayout(activity).apply {
            addView(button("✓  Present", 0xCC2E7D4F.toInt(), true), LinearLayout.LayoutParams(0, dp(42), 1f).apply { marginEnd = dp(6) })
            addView(button("✗  Absent", 0xCCB3473F.toInt(), false), LinearLayout.LayoutParams(0, dp(42), 1f).apply { marginStart = dp(6) })
        })
        box.setOnClickListener { Morph.open(activity, box, Intent(activity, AttendanceActivity::class.java)) }
        refreshers.add { animate -> refreshAttendance(animate, name, ring, status, undo) }
        return page(box)
    }

    private fun current(): Subject? {
        val subjects = db.subjects()
        if (subjects.isEmpty()) return null
        val saved = prefs.getLong("subject", 0L)
        return subjects.find { it.id == saved } ?: subjects.first()
    }

    private fun moveSubject(step: Int, name: TextView, after: () -> Unit) {
        val subjects = db.subjects()
        if (subjects.isEmpty()) return
        val index = subjects.indexOfFirst { it.id == current()?.id }
        val next = subjects[(index + step + subjects.size) % subjects.size]
        prefs.edit().putLong("subject", next.id).apply()
        name.animate().translationX(-step * dp(40).toFloat()).alpha(0f).setDuration(110).withEndAction {
            after()
            name.translationX = step * dp(40).toFloat()
            name.animate().translationX(0f).alpha(1f).setDuration(160).setInterpolator(DecelerateInterpolator()).start()
        }.start()
    }

    private fun mark(present: Boolean, after: () -> Unit) {
        val subject = current() ?: return
        db.mark(subject.id, present)
        AttendanceWidget.refresh(activity)
        after()
    }

    private fun refreshAttendance(animate: Boolean, name: TextView, ring: RingView, status: TextView, undo: TextView) {
        val subject = current()
        if (subject == null) {
            name.text = "No subjects yet"; ring.label = ""; ring.setProgress(0f, false); status.text = "Add one in Engidion"; undo.alpha = 0f
            return
        }
        val target = Attendance.target(activity)
        name.text = subject.name
        ring.label = Attendance.percent(subject)
        ring.colour = if (subject.held == 0 || subject.attended * 100 >= target * subject.held) 0xFF8BD18E.toInt() else 0xFFFFB86B.toInt()
        ring.setProgress(if (subject.held == 0) 0f else subject.attended.toFloat() / subject.held, animate)
        status.text = Attendance.status(subject, target)
        val last = db.log(subject.id).firstOrNull()
        val recent = last != null && System.currentTimeMillis() - last.time < 10 * 60_000L
        if (last != null && recent) {
            undo.text = (if (last.present) "Present" else "Absent") + " at " + DateFormat.getTimeFormat(activity).format(last.time) + "  ·  Undo"
            undo.setOnClickListener {
                db.undoMark(subject.id, last)
                AttendanceWidget.refresh(activity)
                refreshAttendance(true, name, ring, status, undo)
            }
            undo.animate().alpha(1f).setDuration(220).start()
        } else {
            undo.setOnClickListener(null)
            undo.animate().alpha(0f).setDuration(160).start()
        }
    }

    // ------------------------------------------------------------------ today

    private class Line(val lead: String, val colour: Int, val title: String, val meta: String, val taskId: Long = 0L)

    private fun todayLines(): Pair<String, List<Line>> {
        val names = db.subjects().associateBy { it.id }
        val now = Calendar.getInstance()
        val nowMin = now.get(Calendar.HOUR_OF_DAY) * 60 + now.get(Calendar.MINUTE)
        val today = now.get(Calendar.DAY_OF_WEEK)
        val slots = db.slots().filter { it.subjectId in names }
        val lines = mutableListOf<Line>()
        slots.filter { it.day == today && it.end > nowMin }.sortedBy { it.start }.take(3).forEach {
            val live = it.start <= nowMin
            lines.add(Line(if (live) "Now" else minutesLabel(it.start), if (live) 0xFFFFB86B.toInt() else 0xFF9FD3FF.toInt(),
                names.getValue(it.subjectId).name, "${minutesLabel(it.start)}–${minutesLabel(it.end)}"))
        }
        val limit = System.currentTimeMillis() + 24 * 3600_000L
        val due = TaskDb.get(activity).all().filter { !it.done && it.nextDue() < limit }.sortedBy { it.nextDue() }
        due.take(4 - lines.size).forEach {
            val diff = it.nextDue() - System.currentTimeMillis()
            val lead = if (diff < 0) "Late" else if (diff < 3600_000L) "${maxOf(1, diff / 60_000)}m" else "${diff / 3600_000L}h"
            lines.add(Line(lead, if (diff < 0) 0xFFFF8A80.toInt() else 0xFFFFD27F.toInt(), it.title, it.subject.take(10)))
        }
        val head = DateFormat.format("EEEE", now).toString()
        return head to lines
    }

    private fun listPage(title: String, empty: String, intent: Class<*>, build: () -> Pair<String, List<Line>>): View {
        val box = shell()
        val head = LinearLayout(activity).apply { gravity = Gravity.CENTER_VERTICAL }
        val heading = text(title, 18f, ink, true)
        val sub = text("", 13f, muted).apply { gravity = Gravity.END }
        head.addView(heading, LinearLayout.LayoutParams(0, -2, 1f))
        head.addView(sub)
        val rows = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        box.addView(head)
        box.addView(rows, LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = dp(8) })
        box.setOnClickListener { Morph.open(activity, box, Intent(activity, intent)) }
        refreshers.add { animate ->
            val (note, lines) = build()
            sub.text = note
            rows.removeAllViews()
            if (lines.isEmpty()) {
                rows.addView(text(empty, 14f, muted).apply { setPadding(0, dp(20), 0, 0); maxLines = 3 })
            } else {
                lines.forEach { line ->
                    rows.addView(LinearLayout(activity).apply {
                        gravity = Gravity.CENTER_VERTICAL
                        setPadding(0, dp(6), 0, dp(6))
                        val row = this
                        val title = text(line.title, 15f)
                        if (line.taskId != 0L) {
                            // A circle to tick: it fills, the title is struck through, then the row slides away
                            val circle = View(activity).apply {
                                background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setStroke(dp(2), Color.WHITE); setColor(Color.TRANSPARENT) }
                            }
                            circle.setOnClickListener {
                                circle.isClickable = false
                                (circle.background as GradientDrawable).setColor(0xFF8BD18E.toInt())
                                title.paintFlags = title.paintFlags or android.graphics.Paint.STRIKE_THRU_TEXT_FLAG
                                row.animate().alpha(0f).translationX(dp(48).toFloat()).setStartDelay(220).setDuration(260).withEndAction {
                                    finish(line.taskId)
                                    refresh(false)
                                }.start()
                            }
                            addView(circle, LinearLayout.LayoutParams(dp(24), dp(24)).apply { marginEnd = dp(10) })
                        } else {
                            addView(text(line.lead, 12f, line.colour, true), LinearLayout.LayoutParams(dp(52), -2))
                        }
                        addView(title, LinearLayout.LayoutParams(0, -2, 1f))
                        if (line.taskId != 0L) addView(text(line.lead, 12f, line.colour, true), LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(8) })
                        addView(text(line.meta, 12f, muted))
                    })
                }
                if (animate) animateStagger(rows, 10)
            }
        }
        return page(box)
    }

    /** Ticks a task off, the same way the Tasks screen does. */
    private fun finish(id: Long) {
        val db = TaskDb.get(activity)
        val task = db.get(id) ?: return
        val updated = task.copy(done = true)
        db.save(updated)
        Reminders.cancel(activity, id)
        Reminders.schedule(activity, updated)
        Widgets.refresh(activity)
    }

    private fun todayPage() = listPage("Today", "No classes or deadlines coming up", TodayActivity::class.java) { todayLines() }

    private fun tasksPage() = listPage("Tasks", "Nothing due. Enjoy the free time", TasksActivity::class.java) {
        val pending = TaskDb.get(activity).all().filter { !it.done }.sortedBy { it.nextDue() }
        val soon = pending.count { it.nextDue() - System.currentTimeMillis() < 24 * 3600_000L }
        val note = if (pending.isEmpty()) "" else if (soon > 0) "$soon due soon" else "${pending.size} pending"
        note to pending.take(4).map {
            val due = it.nextDue()
            val diff = due - System.currentTimeMillis()
            val lead = if (diff < 0) "Late" else if (diff < 24 * 3600_000L) "Soon" else DateFormat.format("d MMM", due).toString()
            Line(lead, if (diff < 0) 0xFFFF8A80.toInt() else if (diff < 24 * 3600_000L) 0xFFFFD27F.toInt() else 0xFF9FD3FF.toInt(), it.title,
                when (it.kind) { "Submission" -> "SUBMIT"; "Test" -> "TEST"; "Exam" -> "EXAM"; else -> it.subject.take(8).uppercase() }, it.id)
        }
    }
}