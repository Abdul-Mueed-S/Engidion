package com.evu.engidion

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.text.TextPaint
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.widget.LinearLayout
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.color.MaterialColors

/**
 * A small bar chart for insights: a title, a few bars that grow in, an optional target line.
 * Tap it if the screen gave it something to do (for example changing the time range).
 */
class BarChartView(context: Context) : View(context) {
    class Bar(val label: String, val value: Float, val color: Int = 0, val hot: Boolean = false)

    var title = ""
    var subtitle = ""
    var target: Float? = null
    var targetLabel = ""
    var maxValue: Float? = null
    var format: (Float) -> String = { it.toInt().toString() }
    var emptyText = "Nothing to show yet"

    var bars: List<Bar> = emptyList()
        set(value) {
            val same = field.size == value.size && field.indices.all {
                field[it].value == value[it].value && field[it].label == value[it].label && field[it].color == value[it].color
            }
            field = value
            if (same) invalidate() else grow()
        }

    private val d = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val text = TextPaint(Paint.ANTI_ALIAS_FLAG)
    private val ink = MaterialColors.getColor(context, com.google.android.material.R.attr.colorOnSurface, Color.WHITE)
    private val muted = MaterialColors.getColor(context, com.google.android.material.R.attr.colorOnSurfaceVariant, Color.GRAY)
    private val accent = MaterialColors.getColor(context, androidx.appcompat.R.attr.colorPrimary, Color.GREEN)
    private var progress = 1f
    private var animator: ValueAnimator? = null

    init { setBackgroundResource(R.drawable.bg_rounded) }

    private fun grow() {
        animator?.cancel()
        animator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 450
            interpolator = DecelerateInterpolator(1.6f)
            addUpdateListener { progress = it.animatedValue as Float; invalidate() }
            start()
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        val pad = 14 * d
        text.typeface = Typeface.DEFAULT_BOLD
        text.textSize = 12 * d
        text.color = ink
        text.textAlign = Paint.Align.LEFT
        canvas.drawText(title, pad, pad + 10 * d, text)
        text.typeface = Typeface.DEFAULT
        text.textSize = 11 * d
        text.color = muted
        text.textAlign = Paint.Align.RIGHT
        canvas.drawText(subtitle, w - pad, pad + 10 * d, text)

        val top = pad + 34 * d
        val bottom = h - pad - 14 * d
        if (bars.isEmpty() || bars.all { it.value <= 0f }) {
            text.textAlign = Paint.Align.CENTER
            text.textSize = 13 * d
            canvas.drawText(emptyText, w / 2, (top + bottom) / 2 + 4 * d, text)
            return
        }
        val peak = maxValue ?: maxOf(bars.maxOf { it.value }, target ?: 0f, 1f)
        val slot = (w - pad * 2) / bars.size
        val barW = (slot * 0.6f).coerceAtMost(34 * d)
        val maxBar = bars.maxOf { it.value }
        fun y(v: Float) = bottom - (bottom - top) * (v / peak) * progress

        // baseline and target
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1 * d
        paint.color = muted
        paint.alpha = 90
        canvas.drawLine(pad, bottom, w - pad, bottom, paint)
        target?.let {
            paint.pathEffect = DashPathEffect(floatArrayOf(5 * d, 4 * d), 0f)
            paint.alpha = 170
            canvas.drawLine(pad, y(it), w - pad, y(it), paint)
            paint.pathEffect = null
            if (targetLabel.isNotEmpty()) {
                text.textAlign = Paint.Align.LEFT
                text.textSize = 9 * d
                text.color = muted
                canvas.drawText(targetLabel, pad, y(it) - 3 * d, text)
            }
        }
        paint.style = Paint.Style.FILL
        paint.alpha = 255

        val everyLabel = (34 * d / slot).toInt().coerceAtLeast(0) + 1
        bars.forEachIndexed { i, b ->
            val cx = pad + slot * i + slot / 2
            val base = if (b.color != 0) b.color else accent
            paint.color = base
            paint.alpha = if (b.hot || bars.size <= 8) 255 else 150
            val barTop = if (b.value <= 0f) bottom - 2 * d else y(b.value)
            canvas.drawRoundRect(RectF(cx - barW / 2, barTop, cx + barW / 2, bottom), 4 * d, 4 * d, paint)
            paint.alpha = 255
            // the value, when there is room or when the bar matters
            if (b.value > 0f && (bars.size <= 8 || b.value == maxBar || b.hot)) {
                text.textAlign = Paint.Align.CENTER
                text.textSize = 10 * d
                text.color = ink
                canvas.drawText(format(b.value), cx, barTop - 4 * d, text)
            }
            if (i % everyLabel == 0 || b.hot || i == bars.size - 1 && i % everyLabel == 0) {
                text.textAlign = Paint.Align.CENTER
                text.textSize = 10 * d
                text.color = if (b.hot) ink else muted
                text.typeface = if (b.hot) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                canvas.drawText(b.label, cx, h - pad + 1 * d, text)
                text.typeface = Typeface.DEFAULT
            }
        }
    }
}

/** Puts an insight card between the chips and the list on the shared list screen. */
fun AppCompatActivity.addInsight(view: View, heightDp: Int = 170) {
    val list = findViewById<View>(R.id.list)
    val parent = list.parent as ViewGroup
    val d = resources.displayMetrics.density
    parent.addView(
        view, parent.indexOfChild(list),
        LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (heightDp * d).toInt()).apply {
            setMargins((16 * d).toInt(), (4 * d).toInt(), (16 * d).toInt(), (8 * d).toInt())
        }
    )
}