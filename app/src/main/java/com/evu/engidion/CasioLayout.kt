package com.evu.engidion

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import kotlin.math.max

/**
 * Lays out an expression the way the fx-991ES PLUS shows it in natural display:
 * fractions stacked, roots with a bar over the contents, powers raised.
 *
 * Templates are stored as plain characters so the cursor can still move one character at a time:
 *   ⁅ ⁆ open and close a slot, ⁄ separates numerator from denominator,
 *   "√⁅…⁆" and "∛⁅…⁆" are roots, "^⁅…⁆" is a raised power, "⁅…⁆ˣ√⁅…⁆" is an n-th root.
 */
class ExprLayout(private val paint: Paint, private val density: Float) {
    private sealed class N
    private class T(val s: String, val at: Int) : N()
    private class Fr(val num: List<N>, val den: List<N>, val open1: Int, val close1: Int, val mid: Int, val open2: Int, val close2: Int) : N()
    private class Rt(val index: List<N>?, val body: List<N>, val open: Int, val close: Int, val cube: Boolean) : N()
    private class Pw(val body: List<N>, val open: Int, val close: Int) : N()
    private class G(val body: List<N>, val open: Int, val close: Int) : N()

    private class M(val w: Float, val a: Float, val d: Float)

    class Result(val width: Float, val positions: Map<Int, FloatArray>, val ops: List<(Canvas, Float, Float) -> Unit>, val ascent: Float, val descent: Float)

    private lateinit var text: String

    // ------------------------------------------------------------------ parsing

    private fun parse(from: Int, inGroup: Boolean): Pair<List<N>, Int> {
        val out = mutableListOf<N>()
        var i = from
        val run = StringBuilder()
        var runAt = i
        fun flush() { if (run.isNotEmpty()) { out.add(T(run.toString(), runAt)); run.clear() } }
        while (i < text.length) {
            val c = text[i]
            if (c == '⁆') { if (inGroup) { flush(); return out to i } else { flush(); i++; runAt = i; continue } }
            if (c == '⁅') {
                flush()
                val (g1, e1) = parse(i + 1, true)
                val close1 = e1
                var next = if (close1 < text.length) close1 + 1 else close1
                if (next + 1 < text.length && text[next] == '⁄' && text[next + 1] == '⁅') {
                    val (g2, e2) = parse(next + 2, true)
                    out.add(Fr(g1, g2, i, close1, next, next + 1, e2))
                    i = if (e2 < text.length) e2 + 1 else e2
                } else if (text.startsWith("ˣ√⁅", next)) {
                    val (g2, e2) = parse(next + 3, true)
                    out.add(Rt(g1, g2, next + 2, e2, false))
                    i = if (e2 < text.length) e2 + 1 else e2
                } else {
                    out.add(G(g1, i, close1))
                    i = next
                }
                runAt = i
                continue
            }
            if ((c == '√' || c == '∛') && i + 1 < text.length && text[i + 1] == '⁅') {
                flush()
                val (g, e) = parse(i + 2, true)
                out.add(Rt(null, g, i + 1, e, c == '∛'))
                i = if (e < text.length) e + 1 else e
                runAt = i
                continue
            }
            if (c == '^' && i + 1 < text.length && text[i + 1] == '⁅') {
                flush()
                val (g, e) = parse(i + 2, true)
                out.add(Pw(g, i + 1, e))
                i = if (e < text.length) e + 1 else e
                runAt = i
                continue
            }
            if (run.isEmpty()) runAt = i
            run.append(c)
            i++
        }
        flush()
        return out to i
    }

    // ------------------------------------------------------------------ measuring

    private fun shown(s: String) = s.replace('Ｐ', 'P').replace('Ｃ', 'C').replace('Ñ', 'n').replace('Ⓐ', 'A').replace('Ⓑ', 'B').replace('Ⓒ', 'C').replace('Ⓡ', 'r')

    private fun measure(list: List<N>, size: Float): M {
        var w = 0f; var a = size * 0.78f; var d = size * 0.22f
        list.forEach { n ->
            val m = one(n, size)
            w += m.w; a = max(a, m.a); d = max(d, m.d)
        }
        return M(w, a, d)
    }

    private fun one(n: N, size: Float): M {
        paint.textSize = size
        return when (n) {
            is T -> M(paint.measureText(shown(n.s)), size * 0.78f, size * 0.22f)
            is G -> measure(n.body, size)
            is Fr -> {
                val mn = measure(n.num, size * 0.92f); val md = measure(n.den, size * 0.92f)
                val bar = size * 0.30f
                M(max(mn.w, md.w) + 6 * density, bar + 2 * density + mn.d + mn.a, max(0f, md.a + md.d + 2 * density - bar))
            }
            is Rt -> {
                val mb = measure(n.body, size)
                val mi = if (n.index != null) measure(n.index, size * 0.6f) else if (n.cube) M(size * 0.4f, 0f, 0f) else M(0f, 0f, 0f)
                M(mi.w + size * 0.55f + mb.w + 3 * density, mb.a + 3 * density, mb.d)
            }
            is Pw -> {
                val mb = measure(n.body, size * 0.66f)
                M(mb.w, size * 0.42f + mb.a, max(0f, mb.d - size * 0.42f))
            }
        }
    }

    // ------------------------------------------------------------------ placing

    private fun place(list: List<N>, x0: Float, y: Float, size: Float, ops: MutableList<(Canvas, Float, Float) -> Unit>, pos: MutableMap<Int, FloatArray>): Float {
        var x = x0
        list.forEach { n ->
            val m = one(n, size)
            when (n) {
                is T -> {
                    paint.textSize = size
                    val s = shown(n.s)
                    for (k in 0..n.s.length) pos[n.at + k] = floatArrayOf(x + paint.measureText(s.substring(0, k)), y, size)
                    val startX = x
                    ops.add { c, ox, oy -> paint.textSize = size; c.drawText(s, startX - ox, y + oy, paint) }
                    x += m.w
                }
                is G -> {
                    pos[n.open] = floatArrayOf(x, y, size)
                    val end = place(n.body, x, y, size, ops, pos)
                    pos[n.close] = floatArrayOf(end, y, size)
                    x = end
                }
                is Fr -> {
                    val sub = size * 0.92f
                    val mn = measure(n.num, sub); val md = measure(n.den, sub)
                    val bar = size * 0.30f
                    val barY = y - bar
                    val left = x + 3 * density
                    val width = m.w - 6 * density
                    val nx = left + (width - mn.w) / 2
                    val dx = left + (width - md.w) / 2
                    pos[n.open1] = floatArrayOf(nx, barY - 2 * density - mn.d, sub)
                    val ne = place(n.num, nx, barY - 2 * density - mn.d, sub, ops, pos)
                    pos[n.close1] = floatArrayOf(ne, barY - 2 * density - mn.d, sub)
                    pos[n.mid] = floatArrayOf(ne, barY - 2 * density - mn.d, sub)
                    val denY = barY + 2 * density + md.a
                    pos[n.open2] = floatArrayOf(dx, denY, sub)
                    val de = place(n.den, dx, denY, sub, ops, pos)
                    pos[n.close2] = floatArrayOf(de, denY, sub)
                    val bx = x; val bw = m.w
                    ops.add { c, ox, oy -> paint.strokeWidth = 1.5f * density; c.drawLine(bx + 1 * density - ox, barY + oy, bx + bw - 1 * density - ox, barY + oy, paint) }
                    x += m.w
                }
                is Rt -> {
                    val mb = measure(n.body, size)
                    val mi = if (n.index != null) measure(n.index, size * 0.6f) else if (n.cube) M(size * 0.4f, 0f, 0f) else M(0f, 0f, 0f)
                    val rad = size * 0.55f
                    val rx = x + mi.w
                    if (n.index != null) {
                        val e = place(n.index, x, y - size * 0.5f, size * 0.6f, ops, pos)
                        pos[n.open - 2] = floatArrayOf(x, y - size * 0.5f, size * 0.6f)
                        pos[n.open - 1] = floatArrayOf(e, y - size * 0.5f, size * 0.6f)
                    } else if (n.cube) {
                        val cx = x
                        ops.add { c, ox, oy -> paint.textSize = size * 0.6f; c.drawText("3", cx - ox, y - size * 0.4f + oy, paint) }
                    }
                    val top = y - mb.a - 2 * density
                    val bottom = y + mb.d
                    val endX = rx + rad + mb.w + 2 * density
                    ops.add { c, ox, oy ->
                        val p = Path()
                        p.moveTo(rx - ox, y - size * 0.28f + oy)
                        p.lineTo(rx + rad * 0.3f - ox, y - size * 0.34f + oy)
                        p.lineTo(rx + rad * 0.62f - ox, bottom + oy)
                        p.lineTo(rx + rad - ox, top + oy)
                        p.lineTo(endX - ox, top + oy)
                        paint.style = Paint.Style.STROKE
                        paint.strokeWidth = 1.5f * density
                        c.drawPath(p, paint)
                        paint.style = Paint.Style.FILL
                    }
                    pos[n.open] = floatArrayOf(rx + rad, y, size)
                    val e = place(n.body, rx + rad + 1 * density, y, size, ops, pos)
                    pos[n.close] = floatArrayOf(e, y, size)
                    x += m.w
                }
                is Pw -> {
                    val sub = size * 0.66f
                    val yy = y - size * 0.42f
                    pos[n.open - 1] = floatArrayOf(x, y, size)
                    pos[n.open] = floatArrayOf(x, yy, sub)
                    val e = place(n.body, x, yy, sub, ops, pos)
                    pos[n.close] = floatArrayOf(e, yy, sub)
                    x += m.w
                }
            }
        }
        return x
    }

    fun layout(expression: String, size: Float): Result {
        text = expression
        val (nodes, _) = parse(0, false)
        val ops = mutableListOf<(Canvas, Float, Float) -> Unit>()
        val pos = mutableMapOf<Int, FloatArray>()
        val m = measure(nodes, size)
        val end = place(nodes, 0f, 0f, size, ops, pos)
        if (!pos.containsKey(expression.length)) pos[expression.length] = floatArrayOf(end, 0f, size)
        return Result(end, pos, ops, m.a, m.d)
    }
}