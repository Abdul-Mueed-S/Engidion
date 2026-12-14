package com.evu.engidion

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import android.view.View
import android.view.animation.DecelerateInterpolator
import com.google.android.material.color.MaterialColors
import java.util.Calendar
import kotlin.math.max
import kotlin.math.min

/** One day laid out left to right: classes as coloured blocks, tasks as flags, the time now as a red line. */
class DayStripView(context: Context) : View(context) {
    class Mark(val minute: Int, val color: Int, val label: String)

    var blocks: List<WeekGridView.Block> = emptyList()
        set(value) { field = value; fit() }
    var marks: List<Mark> = emptyList()
        set(value) { field = value; fit() }
    var showNow = false

    private val d = resources.displayMetrics.density
    private val hourWidth = 58 * d
    private val bodyHeight = 62 * d
    private val axisHeight = 22 * d
    private var firstHour = 8
    private var lastHour = 17
    private var progress = 1f
    private val line = Paint(Paint.ANTI_ALIAS_FLAG)
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val label = TextPaint(Paint.ANTI_ALIAS_FLAG)
    private val muted = MaterialColors.getColor(context, com.google.android.material.R.attr.colorOnSurfaceVariant, Color.GRAY)
    private val accent = MaterialColors.getColor(context, androidx.appcompat.R.attr.colorPrimary, Color.GREEN)
    private val danger = MaterialColors.getColor(context, androidx.appcompat.R.attr.colorError, Color.RED)
    private var animator: ValueAnimator? = null

    private fun fit() {
        val starts = blocks.map { it.slot.start } + marks.map { it.minute }
        val ends = blocks.map { it.slot.end } + marks.map { it.minute + 30 }
        val now = Calendar.getInstance().let { it.get(Calendar.HOUR_OF_DAY) * 60 + it.get(Calendar.MINUTE) }
        val lo = if (starts.isEmpty()) 8 * 60 else min(starts.min(), if (showNow) now else Int.MAX_VALUE)
        val hi = if (ends.isEmpty()) 17 * 60 else max(ends.max(), if (showNow) now else 0)
        firstHour = (lo / 60 - 0).coerceIn(0, 22)
        lastHour = ((hi + 59) / 60).coerceIn(firstHour + 4, 24)
        requestLayout()
        invalidate()
    }

    /** Blocks sweep in from the left. */
    fun animateIn() {
        animator?.cancel()
        animator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 450
            interpolator = DecelerateInterpolator()
            addUpdateListener { progress = it.animatedValue as Float; invalidate() }
            start()
        }
    }

    override fun onMeasure(widthSpec: Int, heightSpec: Int) {
        val needed = ((lastHour - firstHour) * hourWidth + 8 * d).toInt()
        setMeasuredDimension(max(MeasureSpec.getSize(widthSpec), needed), (bodyHeight + axisHeight + 8 * d).toInt())
    }

    private fun x(minute: Float) = 4 * d + (minute / 60f - firstHour) * hourWidth

    override fun onDraw(canvas: Canvas) {
        label.textSize = 10.5f * d
        label.color = muted
        line.strokeWidth = 1 * d
        for (h in firstHour..lastHour) {
            val x = x(h * 60f)
            line.color = (muted and 0x00FFFFFF) or 0x2A000000
            canvas.drawLine(x, 0f, x, bodyHeight + 4 * d, line)
            canvas.drawText("%02d".format(h % 24), x - 6 * d, bodyHeight + 18 * d, label)
        }
        // overlapping classes share the height
        val sorted = blocks.sortedBy { it.slot.start }
        val laneEnds = mutableListOf<Int>()
        val lane = HashMap<Long, Int>()
        sorted.forEach { b ->
            var l = laneEnds.indexOfFirst { it <= b.slot.start }
            if (l < 0) { laneEnds.add(b.slot.end); l = laneEnds.size - 1 } else laneEnds[l] = b.slot.end
            lane[b.slot.id] = l
        }
        val lanes = max(1, laneEnds.size)
        val laneHeight = (bodyHeight - 2 * d) / lanes
        sorted.forEach { b ->
            val l = lane.getValue(b.slot.id)
            val left = x(b.slot.start.toFloat()) + 1.5f * d
            val fullRight = x(b.slot.end.toFloat()) - 1.5f * d
            val right = left + (fullRight - left) * progress
            val top = 1 * d + l * laneHeight
            val rect = RectF(left, top, right, top + laneHeight - 2 * d)
            val base = b.subject.color.takeIf { it != 0 } ?: accent
            fill.color = base
            canvas.drawRoundRect(rect, 9 * d, 9 * d, fill)
            canvas.save()
            canvas.clipRect(rect)
            val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = if (Color.luminance(base) > 0.55f) Color.parseColor("#1B1B1B") else Color.WHITE
                textSize = 11.5f * d
                typeface = Typeface.DEFAULT_BOLD
            }
            val width = (rect.width() - 10 * d).toInt().coerceAtLeast(8)
            val lines = if (laneHeight > 40 * d) 2 else 1
            val layout = StaticLayout.Builder.obtain(b.subject.name, 0, b.subject.name.length, tp, width)
                .setMaxLines(lines).setEllipsize(TextUtils.TruncateAt.END).setAlignment(Layout.Alignment.ALIGN_NORMAL).build()
            canvas.translate(rect.left + 5 * d, rect.top + 5 * d)
            layout.draw(canvas)
            if (laneHeight > 40 * d) {
                val sp = TextPaint(tp).apply { typeface = Typeface.DEFAULT; textSize = 10 * d; alpha = 215 }
                canvas.drawText(minutesLabel(b.slot.start) + "–" + minutesLabel(b.slot.end), 0f, layout.height + 12 * d, sp)
            }
            canvas.restore()
        }
        // tasks
        marks.forEach { m ->
            val x = x(m.minute.toFloat())
            line.color = m.color
            line.strokeWidth = 2 * d
            canvas.drawLine(x, 0f, x, bodyHeight, line)
            fill.color = m.color
            canvas.drawCircle(x, 5 * d, 5 * d, fill)
        }
        if (showNow) {
            val now = Calendar.getInstance().let { it.get(Calendar.HOUR_OF_DAY) * 60 + it.get(Calendar.MINUTE) }
            val x = x(now.toFloat())
            line.color = danger
            line.strokeWidth = 2 * d
            canvas.drawLine(x, 0f, x, bodyHeight + 4 * d, line)
            fill.color = danger
            canvas.drawCircle(x, bodyHeight + 4 * d, 4 * d, fill)
        }
    }
}