package com.evu.engidion

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.view.MotionEvent
import android.view.View
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** What a key on the Casio keypad is called and what is printed on it. */
class KDef(
    val id: String,
    val main: String,
    val shift: String = "",
    val alpha: String = "",
    val style: Int = FUNC,
    /** True when the small right-hand label is blue (a mode label) rather than red (a letter). */
    val blue: Boolean = false
) {
    companion object {
        const val FUNC = 0
        const val DIGIT = 1
        const val SHIFT = 2
        const val ALPHA = 3
        const val EDIT = 4
        const val OP = 5
        const val DARK = 6
    }
}

/** One key, drawn like the real thing: SHIFT label above on the left, ALPHA label above on the right. */
class CasioKey(context: Context, val def: KDef, private val onPress: (String) -> Unit) : View(context) {
    var lit = false
        set(value) { field = value; invalidate() }

    private val density = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()

    init {
        isClickable = true
        setOnClickListener { onPress(def.id) }
    }

    override fun drawableStateChanged() {
        super.drawableStateChanged()
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val labelH = h * 0.30f
        val gap = 2f * density
        val bodyTop = labelH
        val bodyBottom = h - gap
        val side = 3f * density

        paint.typeface = Typeface.DEFAULT_BOLD
        paint.textSize = min(labelH * 0.62f, 10.5f * density)
        if (def.shift.isNotEmpty()) {
            paint.color = SHIFT_COLOUR
            paint.textAlign = Paint.Align.LEFT
            fit(def.shift, side + 1, w * 0.62f)
            canvas.drawText(def.shift, side + 1, labelH * 0.78f, paint)
        }
        if (def.alpha.isNotEmpty()) {
            paint.color = if (def.blue) BLUE else ALPHA_COLOUR
            paint.textAlign = Paint.Align.RIGHT
            paint.textSize = min(labelH * 0.62f, 10.5f * density)
            canvas.drawText(def.alpha, w - side - 1, labelH * 0.78f, paint)
        }

        val base = when (def.style) {
            KDef.DIGIT -> 0xFFE9E9E4.toInt()
            KDef.SHIFT -> 0xFFE0A526.toInt()
            KDef.ALPHA -> 0xFFD2463B.toInt()
            KDef.EDIT -> 0xFFD9772F.toInt()
            KDef.OP -> 0xFF8A8E96.toInt()
            KDef.DARK -> 0xFF2A2C31.toInt()
            else -> 0xFF4B4E55.toInt()
        }
        var fill = base
        if (lit) fill = brighten(base, 1.35f)
        if (isPressed) fill = brighten(base, 0.7f)
        paint.color = 0x55000000
        rect.set(side, bodyTop + gap, w - side, bodyBottom + gap * 0.6f)
        canvas.drawRoundRect(rect, 7 * density, 7 * density, paint)
        paint.color = fill
        rect.set(side, bodyTop, w - side, bodyBottom)
        canvas.drawRoundRect(rect, 7 * density, 7 * density, paint)
        if (lit) {
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 2 * density
            paint.color = Color.WHITE
            canvas.drawRoundRect(rect, 7 * density, 7 * density, paint)
            paint.style = Paint.Style.FILL
        }

        paint.color = if (def.style == KDef.DIGIT) 0xFF1B1C1F.toInt() else Color.WHITE
        if (def.style == KDef.SHIFT) paint.color = 0xFF1B1C1F.toInt()
        paint.textAlign = Paint.Align.CENTER
        paint.typeface = if (def.style == KDef.DIGIT) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        val bodyH = bodyBottom - bodyTop
        paint.textSize = min(bodyH * 0.46f, if (def.main.length > 3) 13f * density else 18f * density)
        fit(def.main, 0f, w - side * 2 - 4 * density)
        val y = bodyTop + bodyH / 2 - (paint.ascent() + paint.descent()) / 2
        canvas.drawText(def.main, w / 2, y, paint)
    }

    private fun fit(text: String, left: Float, maxWidth: Float) {
        while (paint.measureText(text) > maxWidth - left && paint.textSize > 6 * density) paint.textSize -= 0.5f * density
    }

    private fun brighten(color: Int, f: Float): Int {
        val r = min(255, (Color.red(color) * f).toInt())
        val g = min(255, (Color.green(color) * f).toInt())
        val b = min(255, (Color.blue(color) * f).toInt())
        return Color.rgb(r, g, b)
    }

    companion object {
        const val SHIFT_COLOUR = 0xFFF2C14E.toInt()
        const val ALPHA_COLOUR = 0xFFFF6E63.toInt()
        const val BLUE = 0xFF6DB5F2.toInt()
    }
}

/** The round REPLAY pad: up, down, left, right. Hold a direction to repeat it. */
class CasioPad(context: Context, private val onDirection: (String) -> Unit) : View(context) {
    private val density = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val handler = Handler(Looper.getMainLooper())
    private var held: String? = null
    private val repeat = object : Runnable {
        override fun run() {
            val d = held ?: return
            onDirection(d)
            handler.postDelayed(this, 110)
        }
    }

    private fun zone(x: Float, y: Float): String? {
        val cx = width / 2f
        val cy = height / 2f
        val r = min(width, height) / 2f
        val dx = x - cx
        val dy = y - cy
        val dist = Math.hypot(dx.toDouble(), dy.toDouble()).toFloat()
        if (dist > r * 1.1f || dist < r * 0.22f) return null
        return if (abs(dx) > abs(dy)) (if (dx < 0) "LEFT" else "RIGHT") else (if (dy < 0) "UP" else "DOWN")
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val z = zone(event.x, event.y) ?: return true
                held = z
                onDirection(z)
                invalidate()
                handler.postDelayed(repeat, 380)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                held = null
                handler.removeCallbacks(repeat)
                invalidate()
            }
        }
        return true
    }

    override fun onDetachedFromWindow() {
        handler.removeCallbacks(repeat)
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        val cx = width / 2f
        val cy = height / 2f
        val r = min(width, height) / 2f - 3 * density
        paint.style = Paint.Style.FILL
        paint.color = 0x55000000
        canvas.drawCircle(cx, cy + 2 * density, r, paint)
        paint.color = 0xFF3A3D43.toInt()
        canvas.drawCircle(cx, cy, r, paint)
        paint.color = 0xFF2A2C31.toInt()
        canvas.drawCircle(cx, cy, r * 0.30f, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1.5f * density
        paint.color = 0xFF55585F.toInt()
        canvas.drawCircle(cx, cy, r * 0.30f, paint)
        paint.style = Paint.Style.FILL
        arrow(canvas, cx, cy - r * 0.64f, 0f, "UP")
        arrow(canvas, cx, cy + r * 0.64f, 180f, "DOWN")
        arrow(canvas, cx - r * 0.64f, cy, 270f, "LEFT")
        arrow(canvas, cx + r * 0.64f, cy, 90f, "RIGHT")
    }

    private fun arrow(canvas: Canvas, x: Float, y: Float, degrees: Float, id: String) {
        val s = 7f * density
        val path = Path().apply {
            moveTo(0f, -s); lineTo(s, s * 0.7f); lineTo(-s, s * 0.7f); close()
        }
        canvas.save()
        canvas.translate(x, y)
        canvas.rotate(degrees)
        paint.color = if (held == id) Color.WHITE else 0xFFC9CCD3.toInt()
        canvas.drawPath(path, paint)
        canvas.restore()
    }
}

/** How an answer is drawn: [lead] text, then an optional stacked fraction, then [tail]. */
class Shown(val lead: String, val top: String? = null, val bottom: String? = null, val tail: String = "")

/** A table on the screen: the STAT, EQN, MATRIX, VECTOR and TABLE editors. */
class GridDraw(
    val title: String,
    val headers: List<String>,
    val cells: List<List<String>>,
    val top: Int,
    val row: Int,
    val col: Int,
    val editing: String?,
    val equation: Boolean = false
)

/** The liquid-crystal screen: indicators, the expression with its cursor, and the answer. */
class CasioLcd(context: Context) : View(context) {
    private val density = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val handler = Handler(Looper.getMainLooper())
    private var blink = true
    private val ticker = object : Runnable {
        override fun run() {
            blink = !blink
            invalidate()
            handler.postDelayed(this, 520)
        }
    }

    var indicators: List<String> = emptyList()
    var expression: String = ""
    var cursor: Int = 0
    var overwrite = false
    var shown: Shown? = null
    var error: String? = null
    var moreUp = false
    var moreDown = false
    var contrast = 3
    var onTapExpression: (() -> Unit)? = null
    var grid: GridDraw? = null
    var prompt: String = ""
    var cursorVisible = true

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        handler.postDelayed(ticker, 520)
    }

    override fun onDetachedFromWindow() {
        handler.removeCallbacks(ticker)
        super.onDetachedFromWindow()
    }

    fun poke() { blink = true; invalidate() }

    private fun ink(): Int {
        val a = 90 + contrast * 41
        return Color.argb(min(255, a), 22, 28, 18)
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        paint.style = Paint.Style.FILL
        paint.color = 0xFFA7B093.toInt()
        val frame = RectF(0f, 0f, w, h)
        canvas.drawRoundRect(frame, 10 * density, 10 * density, paint)
        paint.color = 0xFFCBD3B8.toInt()
        canvas.drawRoundRect(RectF(3 * density, 3 * density, w - 3 * density, h - 3 * density), 8 * density, 8 * density, paint)

        val pad = 10 * density
        val ink = ink()

        // indicator row
        paint.typeface = Typeface.DEFAULT_BOLD
        paint.textSize = 9.5f * density
        paint.color = ink
        paint.textAlign = Paint.Align.LEFT
        var x = pad
        indicators.forEach {
            canvas.drawText(it, x, 17 * density, paint)
            x += paint.measureText(it) + 9 * density
        }
        paint.textAlign = Paint.Align.RIGHT
        val arrows = (if (moreUp) "▲" else "") + (if (moreDown) " ▼" else "")
        if (arrows.isNotEmpty()) canvas.drawText(arrows, w - pad, 17 * density, paint)

        val table = grid
        if (table != null) {
            drawGrid(canvas, table, w, h, pad, ink)
            return
        }
        if (prompt.isNotEmpty()) {
            paint.typeface = Typeface.DEFAULT_BOLD
            paint.textSize = 9.5f * density
            paint.textAlign = Paint.Align.RIGHT
            paint.color = ink
            canvas.drawText(prompt, w - pad - (if (moreUp || moreDown) 28 * density else 0f), 17 * density, paint)
        }

        // expression, laid out like natural display: stacked fractions, roots and raised powers
        paint.typeface = Typeface.MONOSPACE
        paint.textAlign = Paint.Align.LEFT
        val layout = ExprLayout(paint, density).layout(expression, 19f * density)
        val room = w - pad * 2
        val here = layout.positions[min(cursor, expression.length)] ?: floatArrayOf(layout.width, 0f, 19f * density)
        var offset = 0f
        if (here[0] > room - 12 * density) offset = here[0] - (room - 12 * density)
        val baseline = 54 * density
        canvas.save()
        canvas.clipRect(pad, 20 * density, w - pad, h - 44 * density)
        paint.color = ink
        paint.style = Paint.Style.FILL
        layout.ops.forEach { it(canvas, offset - pad, baseline) }
        if (blink && cursorVisible) {
            val cx = pad - offset + here[0]
            val cy = baseline + here[1]
            val size = here[2]
            paint.textSize = size
            if (overwrite) {
                paint.alpha = 120
                canvas.drawRect(cx, cy - size * 0.8f, cx + paint.measureText("0"), cy + size * 0.22f, paint)
                paint.alpha = 255
            } else {
                canvas.drawRect(cx, cy - size * 0.8f, cx + 2 * density, cy + size * 0.22f, paint)
            }
        }
        canvas.restore()
        if (offset > 0) {
            paint.textSize = 12f * density
            paint.color = ink
            canvas.drawText("◂", 2 * density, baseline - 6 * density, paint)
        }

        // answer
        val err = error
        if (err != null) {
            paint.typeface = Typeface.DEFAULT_BOLD
            paint.textAlign = Paint.Align.RIGHT
            paint.textSize = 24f * density
            paint.color = ink
            canvas.drawText(err, w - pad, h - 18 * density, paint)
            paint.textAlign = Paint.Align.LEFT
            paint.textSize = 9.5f * density
            canvas.drawText("[AC] :Cancel  [◀][▶] :Goto", pad, h - 8 * density, paint)
            return
        }
        val s = shown ?: return
        drawAnswer(canvas, s, w - pad, h - 12 * density, ink)
    }

    /** The EQN editor as on the real calculator: letters across the top, row numbers down the side, a block on the chosen cell. */
    private fun drawEquationGrid(canvas: Canvas, g: GridDraw, w: Float, h: Float, pad: Float, ink: Int) {
        val cols = g.headers.size
        val side = 20 * density
        val colW = (w - pad * 2 - side) / cols
        val top = 26 * density
        val lineH = (h - top - 6 * density) / 4f
        // which equation, small, at the right of the indicator row
        paint.textAlign = Paint.Align.RIGHT
        paint.typeface = Typeface.DEFAULT_BOLD
        paint.textSize = 9f * density
        paint.color = ink
        canvas.drawText(g.title.removePrefix("EQN").trim(), w - pad - (if (moreUp || moreDown) 28 * density else 0f), 17 * density, paint)
        // column letters
        paint.typeface = Typeface.create(Typeface.SERIF, Typeface.ITALIC)
        paint.textSize = 15f * density
        paint.textAlign = Paint.Align.CENTER
        g.headers.forEachIndexed { c, t -> canvas.drawText(t, pad + side + colW * c + colW / 2, top + lineH * 0.78f, paint) }
        paint.typeface = Typeface.MONOSPACE
        for (i in 0 until 3) {
            val r = g.top + i
            if (r >= g.cells.size) break
            val y = top + lineH * (i + 1) + lineH * 0.78f
            // row number
            paint.textAlign = Paint.Align.CENTER
            paint.textSize = 11f * density
            paint.color = ink
            if (g.cells.size > 1) canvas.drawText("${r + 1}", pad + side / 2, y, paint)
            paint.textSize = 15f * density
            for (c in 0 until cols) {
                val selected = r == g.row && c == g.col
                val left = pad + side + colW * c
                var text = g.cells[r].getOrElse(c) { "" }
                val empty = text.isEmpty()
                if (empty) text = "0"
                if (selected) {
                    paint.style = Paint.Style.FILL
                    paint.color = ink
                    canvas.drawRect(RectF(left + 3 * density, y - lineH * 0.78f, left + colW - 3 * density, y + lineH * 0.2f), paint)
                    paint.color = 0xFFCBD3B8.toInt()
                    if (g.editing != null) text = g.editing + (if (blink) "_" else " ")
                } else paint.color = if (empty) (ink and 0x00FFFFFF) or 0x88000000.toInt() else ink
                while (paint.measureText(text) > colW - 10 * density && text.length > 1) text = text.substring(1)
                paint.textAlign = Paint.Align.RIGHT
                canvas.drawText(text, left + colW - 7 * density, y, paint)
            }
        }
        paint.color = ink
    }

    private fun drawGrid(canvas: Canvas, g: GridDraw, w: Float, h: Float, pad: Float, ink: Int) {
        if (g.equation) { drawEquationGrid(canvas, g, w, h, pad, ink); return }
        paint.textAlign = Paint.Align.RIGHT
        paint.typeface = Typeface.DEFAULT_BOLD
        paint.textSize = 9.5f * density
        paint.color = ink
        canvas.drawText(g.title, w - pad - (if (moreUp || moreDown) 28 * density else 0f), 17 * density, paint)
        val cols = g.headers.size
        val colW = (w - pad * 2) / cols
        val lineH = (h - 46 * density) / 4f
        // headers
        paint.textAlign = Paint.Align.CENTER
        paint.textSize = 11f * density
        g.headers.forEachIndexed { c, t -> canvas.drawText(t, pad + colW * c + colW / 2, 22 * density + lineH * 0.7f, paint) }
        paint.strokeWidth = 1f * density
        canvas.drawLine(pad, 24 * density + lineH * 0.85f, w - pad, 24 * density + lineH * 0.85f, paint)
        paint.typeface = Typeface.MONOSPACE
        paint.textSize = 14f * density
        for (i in 0 until 3) {
            val r = g.top + i
            if (r >= g.cells.size) break
            val y = 26 * density + lineH * (i + 1)
            for (c in 0 until cols) {
                val selected = r == g.row && c == g.col
                val left = pad + colW * c
                var text = g.cells[r].getOrElse(c) { "" }
                if (selected) {
                    paint.style = Paint.Style.FILL
                    paint.color = ink
                    canvas.drawRoundRect(RectF(left + 2 * density, y - lineH * 0.78f, left + colW - 2 * density, y + lineH * 0.22f), 4 * density, 4 * density, paint)
                    paint.color = 0xFFCBD3B8.toInt()
                    if (g.editing != null) text = g.editing + (if (blink) "_" else " ")
                } else paint.color = ink
                while (paint.measureText(text) > colW - 8 * density && text.length > 1) text = text.substring(1)
                canvas.drawText(text, left + colW / 2, y, paint)
            }
        }
        paint.color = ink
    }

    private fun drawAnswer(canvas: Canvas, s: Shown, right: Float, baseline: Float, ink: Int) {
        paint.typeface = Typeface.SERIF
        paint.color = ink
        var size = 30f * density
        val maxW = width - 20 * density
        fun total(sz: Float): Float {
            paint.textSize = sz
            var t = paint.measureText(s.lead) + paint.measureText(s.tail)
            if (s.top != null) {
                paint.textSize = sz * 0.78f
                t += max(paint.measureText(s.top), paint.measureText(s.bottom ?: "")) + 8 * density
            }
            return t
        }
        while (total(size) > maxW && size > 12 * density) size -= 1f * density
        paint.textSize = size
        val tailW = paint.measureText(s.tail)
        val leadW = paint.measureText(s.lead)
        var fracW = 0f
        paint.textSize = size * 0.78f
        if (s.top != null) fracW = max(paint.measureText(s.top), paint.measureText(s.bottom ?: "")) + 8 * density
        paint.textSize = size
        paint.textAlign = Paint.Align.LEFT
        var x = right - (leadW + fracW + tailW)
        canvas.drawText(s.lead, x, baseline, paint)
        x += leadW
        if (s.top != null) {
            val fs = size * 0.78f
            paint.textSize = fs
            val centre = x + fracW / 2
            val barY = baseline - size * 0.30f
            paint.textAlign = Paint.Align.CENTER
            canvas.drawText(s.top, centre, barY - 4 * density, paint)
            canvas.drawText(s.bottom ?: "", centre, barY + fs * 0.88f, paint)
            paint.strokeWidth = 1.6f * density
            canvas.drawLine(x + 2 * density, barY, x + fracW - 2 * density, barY, paint)
            paint.textAlign = Paint.Align.LEFT
            paint.textSize = size
            x += fracW
        }
        canvas.drawText(s.tail, x, baseline, paint)
    }
}