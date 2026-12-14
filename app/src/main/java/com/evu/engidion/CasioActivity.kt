package com.evu.engidion

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.sqrt

/** An answer that can be written exactly: sign, num/den, optionally times a square root and/or π. */
private class Exact(val negative: Boolean, val num: Long, val den: Long, val root: Long, val pi: Boolean)

private object Exacts {
    private fun gcd(a: Long, b: Long): Long = if (b == 0L) a else gcd(b, a % b)

    fun rational(x: Double, maxDen: Long): Pair<Long, Long>? {
        if (x < 0 || x > 1e12) return null
        if (x == floor(x)) return x.toLong() to 1L
        var h1 = 1L; var h0 = 0L; var k1 = 0L; var k0 = 1L
        var b = x
        repeat(40) {
            val a = floor(b).toLong()
            val h2 = a * h1 + h0
            val k2 = a * k1 + k0
            if (k2 > maxDen) return null
            h0 = h1; h1 = h2; k0 = k1; k1 = k2
            if (abs(x - h1.toDouble() / k1) < 1e-11 * max(1.0, x)) {
                val g = gcd(h1, k1)
                return h1 / g to k1 / g
            }
            val frac = b - a
            if (frac < 1e-13) return null
            b = 1.0 / frac
        }
        return null
    }

    fun find(v: Double): Exact? {
        if (v == 0.0 || v.isNaN() || v.isInfinite()) return null
        val neg = v < 0
        val x = abs(v)
        if (x > 1e9 || x < 1e-7) return null
        rational(x, 10000)?.let { return Exact(neg, it.first, it.second, 1, false) }
        rational(x / Math.PI, 1000)?.let { if (it.first <= 10000) return Exact(neg, it.first, it.second, 1, true) }
        rational(x * x, 1000)?.let { (n, d) ->
            val nd = n * d
            if (nd in 2..1_000_000_000L) {
                var k = 1L
                var r = nd
                var f = 2L
                while (f * f <= r) {
                    while (r % (f * f) == 0L) { r /= f * f; k *= f }
                    f++
                }
                if (r > 1) {
                    val g = gcd(k, d)
                    return Exact(neg, k / g, d / g, r, false)
                }
            }
        }
        return null
    }
}

private class Entry(val expr: String, val value: Double)

/**
 * A Casio fx-991ES PLUS: the same keys, SHIFT and ALPHA labels and menus as the real calculator.
 * Part 1 covers the COMP mode; the other modes follow.
 */
class CasioActivity : AppCompatActivity() {
    private val eng = CalcEngine()
    private val expr = StringBuilder()
    private var cur = 0
    private var overwrite = false

    private var shift = false
    private var alpha = false
    private var pending = ""          // "STO" or "RCL" while waiting for a variable key

    private var value: Double? = null
    private var exact: Exact? = null
    private var exactOn = true
    private var engOn = false
    private var engStep = 0
    private var dmsOn = false
    private var pairText: String? = null
    private var noteText: String? = null
    private var fresh = false
    private var error: String? = null

    private var ans = 0.0
    private val vars = mutableMapOf<Char, Double>()
    private val history = mutableListOf<Entry>()
    private var histPos = -1
    private var stash = ""
    private var lastExpr = ""

    // modes: COMP, CMPLX or BASE (the editor modes open their own screens)
    private var mode = "COMP"
    private var base = 10
    private var ansC = Cx(0.0)
    private var lastC: Cx? = null
    private var polarOut = false

    // set-up
    private var mathIo = true
    private var angle = "DEG"
    private var format = "NORM1"
    private var digits = 2
    private var mixed = true
    private var comma = false
    private var contrast = 3

    private lateinit var lcd: CasioLcd
    private val keys = mutableMapOf<String, CasioKey>()

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    // ------------------------------------------------------------------ the screen

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        restore()

        val bar = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            val ink = com.google.android.material.color.MaterialColors.getColor(context, com.google.android.material.R.attr.colorOnSurface, Color.WHITE)
            addView(ImageView(context).apply {
                setImageResource(R.drawable.ic_back)
                setColorFilter(ink)
                setPadding(dp(12), dp(12), dp(12), dp(12))
                setOnClickListener { finish() }
            }, LinearLayout.LayoutParams(dp(48), dp(48)))
            addView(TextView(context).apply {
                text = "Scientific  ·  fx-991ES PLUS"
                textSize = 18f
                typeface = Typeface.SERIF
                setTextColor(ink)
            }, LinearLayout.LayoutParams(0, -2, 1f))
            addView(TextView(context).apply {
                text = "⋮"
                textSize = 24f
                gravity = Gravity.CENTER
                setTextColor(ink)
                setOnClickListener { overflow() }
            }, LinearLayout.LayoutParams(dp(48), dp(48)))
        }

        lcd = CasioLcd(this)

        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(8), dp(8), dp(8), dp(8))
            background = GradientDrawable().apply {
                cornerRadius = dp(26).toFloat()
                setColor(0xFF1C1D21.toInt())
            }
        }

        fun key(d: KDef) = CasioKey(this, d) { onKey(it) }.also { keys[d.id] = it }
        fun row(vararg defs: KDef) = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            defs.forEach { addView(key(it), LinearLayout.LayoutParams(0, -1, 1f)) }
        }

        body.addView(lcd, LinearLayout.LayoutParams(-1, 0, 2.2f).apply { setMargins(dp(4), dp(2), dp(4), dp(8)) })

        // SHIFT / ALPHA, the round pad, MODE / ON over two rows
        val band = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        band.addView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(row(KDef("SHIFT", "SHIFT", style = KDef.SHIFT), KDef("ALPHA", "ALPHA", style = KDef.ALPHA)), LinearLayout.LayoutParams(-1, 0, 1f))
            addView(row(KDef("CALC", "CALC", "SOLVE", "="), KDef("INTEG", "∫▫dx", "d/dx", ":")), LinearLayout.LayoutParams(-1, 0, 1f))
        }, LinearLayout.LayoutParams(0, -1, 2f))
        band.addView(CasioPad(this) { onKey(it) }, LinearLayout.LayoutParams(0, -1, 2f).apply { setMargins(dp(4), dp(10), dp(4), 0) })
        band.addView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(row(KDef("MODE", "MODE", "SETUP", style = KDef.DARK), KDef("ON", "ON", style = KDef.DARK)), LinearLayout.LayoutParams(-1, 0, 1f))
            addView(row(KDef("INV", "x⁻¹", "x!"), KDef("LOGA", "logₐ▫", "Σ")), LinearLayout.LayoutParams(-1, 0, 1f))
        }, LinearLayout.LayoutParams(0, -1, 2f))
        body.addView(band, LinearLayout.LayoutParams(-1, 0, 2.1f))

        val grid = listOf(
            arrayOf(KDef("FRAC", "▫⁄▫", "▫▫⁄▫"), KDef("SQRT", "√▫", "³√▫"), KDef("SQR", "x²", "x³", "DEC", blue = true),
                KDef("POW", "x▫", "▫√▫", "HEX", blue = true), KDef("LOG", "log", "10▫", "BIN", blue = true), KDef("LN", "ln", "e▫", "OCT", blue = true)),
            arrayOf(KDef("NEG", "(−)", "∠", "A"), KDef("DMS", "°′″", "←", "B"), KDef("HYP", "hyp", "Abs", "C"),
                KDef("SIN", "sin", "sin⁻¹", "D"), KDef("COS", "cos", "cos⁻¹", "E"), KDef("TAN", "tan", "tan⁻¹", "F")),
            arrayOf(KDef("RCL", "RCL", "STO"), KDef("ENG", "ENG", "←", "i", blue = true), KDef("LP", "(", "%"),
                KDef("RP", ")", ",", "X"), KDef("SD", "S⇔D", "a b/c⇔d/c", "Y"), KDef("MPLUS", "M+", "M−", "M"))
        )
        grid.forEach { r -> body.addView(row(*r), LinearLayout.LayoutParams(-1, 0, 1f)) }

        fun five(vararg defs: KDef) = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            defs.forEach { addView(key(it), LinearLayout.LayoutParams(0, -1, 1f)) }
        }
        listOf(
            arrayOf(KDef("7", "7", "CONST", style = KDef.DIGIT), KDef("8", "8", "CONV", style = KDef.DIGIT), KDef("9", "9", "CLR", style = KDef.DIGIT),
                KDef("DEL", "DEL", "INS", style = KDef.EDIT), KDef("AC", "AC", "OFF", style = KDef.EDIT)),
            arrayOf(KDef("4", "4", "MATRIX", style = KDef.DIGIT), KDef("5", "5", "VECTOR", style = KDef.DIGIT), KDef("6", "6", style = KDef.DIGIT),
                KDef("MUL", "×", "nPr", style = KDef.OP), KDef("DIV", "÷", "nCr", style = KDef.OP)),
            arrayOf(KDef("1", "1", "STAT", style = KDef.DIGIT), KDef("2", "2", "CMPLX", style = KDef.DIGIT), KDef("3", "3", "BASE", style = KDef.DIGIT),
                KDef("ADD", "+", "Pol", style = KDef.OP), KDef("SUB", "−", "Rec", style = KDef.OP)),
            arrayOf(KDef("0", "0", "Rnd", style = KDef.DIGIT), KDef(".", ".", "Ran#", "RanInt", style = KDef.DIGIT),
                KDef("EXP", "×10ˣ", "π", "e", style = KDef.DIGIT), KDef("ANS", "Ans", "DRG▸", style = KDef.DIGIT), KDef("EQ", "=", style = KDef.DIGIT))
        ).forEach { r -> body.addView(five(*r), LinearLayout.LayoutParams(-1, 0, 1f)) }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(10), 0, dp(10), dp(10))
            addView(bar, LinearLayout.LayoutParams(-1, dp(52)))
            addView(body, LinearLayout.LayoutParams(-1, 0, 1f))
        }
        setContentView(root)
        root.padForSystemBars()
        refresh()
    }

    // ------------------------------------------------------------------ key handling

    private val variableKeys = mapOf("NEG" to 'A', "DMS" to 'B', "HYP" to 'C', "SIN" to 'D', "COS" to 'E', "TAN" to 'F', "RP" to 'X', "SD" to 'Y', "MPLUS" to 'M')

    private fun onKey(id: String) {
        if (id == "SHIFT") { shift = !shift; alpha = false; pending = ""; refresh(); return }
        if (id == "ALPHA") { alpha = !alpha; shift = false; pending = ""; refresh(); return }
        val s = shift
        val a = alpha
        shift = false
        alpha = false
        if (error != null && id !in setOf("AC", "LEFT", "RIGHT", "ON")) { refresh(); return }
        if (pending.isNotEmpty()) {
            val p = pending
            pending = ""
            val letter = variableKeys[id]
            if (letter != null) {
                if (p == "STO") { vars[letter] = value ?: ans; toast("${letter} = " + CalcEngine.format(vars[letter] ?: 0.0)) }
                else insert(letter.toString())
            } else if (p == "RCL" && id == "ANS") insert("Ans")
            refresh()
            return
        }
        if (listLines != null) { listKey(id); refresh(); return }
        if (grid != null) {
            if (s && id in setOf("MODE", "9", "1", "4", "5")) shifted(id) else gridKey(id, s)
            refresh()
            return
        }
        when {
            s -> shifted(id)
            a -> alphaKey(id)
            else -> plain(id)
        }
        refresh()
    }

    private fun plain(id: String) {
        if (mode == "BASE") {
            val handled = when (id) {
                "SQR" -> { setBase(10); true }
                "POW" -> { setBase(16); true }
                "LOG" -> { setBase(2); true }
                "LN" -> { setBase(8); true }
                "NEG", "DMS", "HYP", "SIN", "COS", "TAN" -> { insert("ABCDEF"["NEG DMS HYP SIN COS TAN".split(" ").indexOf(id)].toString()); true }
                else -> false
            }
            if (handled) return
        }
        when (id) {
            "0", "1", "2", "3", "4", "5", "6", "7", "8", "9", "." -> insert(id)
            "ADD" -> insert("+")
            "SUB" -> insert("−")
            "MUL" -> insert("×")
            "DIV" -> insert("÷")
            "LP" -> insert("(")
            "RP" -> insert(")")
            "NEG" -> insert("−")
            "SIN" -> insert("sin(")
            "COS" -> insert("cos(")
            "TAN" -> insert("tan(")
            "LOG" -> insert("log(")
            "LN" -> insert("ln(")
            "SQRT" -> template("√⁅▯⁆")
            "SQR" -> insert("²")
            "POW" -> template("^⁅▯⁆")
            "INV" -> insert("⁻¹")
            "FRAC" -> fraction()
            "LOGA" -> template("logₐ(▯,▯)")
            "INTEG" -> template("∫(▯,▯,▯)")
            "EXP" -> template("×10^⁅▯⁆")
            "ANS" -> insert("Ans")
            "HYP" -> hyperbolic()
            "DMS" -> dmsKey()
            "RCL" -> pending = "RCL"
            "ENG" -> engKey(+1)
            "SD" -> toggleExact()
            "MPLUS" -> memory(+1)
            "CALC" -> calcMode()
            "EQ" -> equals()
            "DEL" -> delete()
            "AC" -> clear()
            "ON" -> clear()
            "MODE" -> modeMenu()
            "UP" -> up()
            "DOWN" -> down()
            "LEFT" -> move(-1)
            "RIGHT" -> move(+1)
        }
    }

    private fun shifted(id: String) {
        when (id) {
            "INV" -> insert("!")
            "SQRT" -> template("∛⁅▯⁆")
            "SQR" -> insert("³")
            "POW" -> template("⁅▯⁆ˣ√⁅▯⁆")
            "LOG" -> template("10^⁅▯⁆")
            "LN" -> template("ℯ^⁅▯⁆")
            "FRAC" -> template("(▯+⁅▯⁆⁄⁅▯⁆)")
            "NEG" -> if (mode == "CMPLX") insert("∠") else toast("∠ is used in CMPLX mode (MODE 2)")
            "DMS" -> { dmsOn = true; engOn = false; renderResult() }
            "HYP" -> template("Abs(▯)")
            "SIN" -> insert("sin⁻¹(")
            "COS" -> insert("cos⁻¹(")
            "TAN" -> insert("tan⁻¹(")
            "RCL" -> pending = "STO"
            "ENG" -> engKey(-1)
            "LP" -> insert("%")
            "RP" -> insert(",")
            "SD" -> { mixed = !mixed; renderResult(); toast(if (mixed) "Mixed fractions (a b/c)" else "Improper fractions (d/c)") }
            "MPLUS" -> memory(-1)
            "7" -> constants()
            "8" -> conversions()
            "9" -> clearMenu()
            "DEL" -> { overwrite = !overwrite; toast(if (overwrite) "Overwrite" else "Insert") }
            "AC" -> finish()
            "4" -> if (mode == "MATRIX") matrixMenu() else toast("Switch to MATRIX mode first (MODE 6)")
            "5" -> if (mode == "VECTOR") vectorMenu() else toast("Switch to VECTOR mode first (MODE 8)")
            "1" -> if (mode == "STAT") statMenu() else toast("Switch to STAT mode first (MODE 3)")
            "2" -> if (mode == "CMPLX") complexMenu() else toast("Switch to CMPLX mode first (MODE 2)")
            "3" -> if (mode == "BASE") logicMenu() else toast("Switch to BASE-N mode first (MODE 4)")
            "MUL" -> insert("Ｐ")
            "DIV" -> insert("Ｃ")
            "ADD" -> template("Pol(▯,▯)")
            "SUB" -> template("Rec(▯,▯)")
            "0" -> template("Rnd(▯)")
            "." -> insert("Ran#")
            "EXP" -> insert("π")
            "ANS" -> drgMenu()
            "MODE" -> setupMenu(1)
            "CALC" -> solveMode()
            "INTEG" -> template("d/dx(▯,▯)")
            "LOGA" -> template("Σ(▯,▯,▯)")
            "UP", "DOWN", "LEFT", "RIGHT" -> plain(id)
        }
    }

    private fun alphaKey(id: String) {
        val letter = variableKeys[id]
        when {
            letter != null -> insert(letter.toString())
            id == "CALC" -> insert("=")
            id == "INTEG" -> insert(":")
            id == "ENG" && mode == "CMPLX" -> insert("i")
            id == "EXP" -> insert("ℯ")
            id == "." -> template("RanInt(▯,▯)")
            id in setOf("UP", "DOWN", "LEFT", "RIGHT") -> plain(id)
        }
    }

    // ------------------------------------------------------------------ editing

    private val tokens = listOf(
        "sinh⁻¹(", "cosh⁻¹(", "tanh⁻¹(", "sin⁻¹(", "cos⁻¹(", "tan⁻¹(", "sinh(", "cosh(", "tanh(", "sin(", "cos(", "tan(",
        "log(", "ln(", "logₐ(", "Abs(", "∫(", "d/dx(", "Σ(", "Pol(", "Rec(", "Rnd(", "RanInt(", "Ran#", "Ans", "×10^(", "√(", "∛(",
        "MatAns", "VctAns", "MatA", "MatB", "MatC", "VctA", "VctB", "VctC", "Det(", "Trn(", "Identity(", "Dot(", "Unitv(", "Angle(",
        "Σx²y", "Σx²", "Σx³", "Σx⁴", "Σxy", "Σy²", "Σx", "Σy", "σx", "σy", "minX", "maxX", "minY", "maxY", "Q1", "Q3", "Med", "x̄", "x̂(", "ŷ(", "sx", "sy"
    ).sortedByDescending { it.length }

    private fun beginEdit(text: String) {
        if (fresh) {
            val startsWithOperator = text.isNotEmpty() && (text[0] in "+×÷^²³!%" || text.startsWith("⁻¹") || text.startsWith("×10") || text[0] == 'Ｐ' || text[0] == 'Ｃ')
            val old = expr.toString()
            expr.clear()
            if (startsWithOperator) expr.append("Ans")
            cur = expr.length
            fresh = false
            lastExpr = old
        }
        histPos = -1
        clearResult()
    }

    private fun insert(text: String, cursorAt: Int = -1) {
        if (grid != null || listLines != null) return
        beginEdit(text)
        if (cur < expr.length && expr[cur] == '▯' && !text.contains('▯')) expr.deleteCharAt(cur)
        if (overwrite && cur < expr.length) expr.delete(cur, minOf(expr.length, cur + text.length))
        expr.insert(cur, text)
        cur += if (cursorAt >= 0) cursorAt else text.length
    }

    private fun template(text: String) {
        if (grid != null || listLines != null) return
        beginEdit(text)
        val first = text.indexOf('▯')
        expr.insert(cur, text)
        cur += if (first >= 0) first else text.length
    }

    private fun fraction() {
        if (grid != null || listLines != null) return
        beginEdit("(")
        var start = cur
        while (start > 0 && (expr[start - 1].isDigit() || expr[start - 1] == '.')) start--
        if (start < cur) {
            val number = expr.substring(start, cur)
            expr.replace(start, cur, "⁅$number⁆⁄⁅▯⁆")
            cur = start + number.length + 5
        } else template("⁅▯⁆⁄⁅▯⁆")
    }

    private val emptyTemplates = listOf(
        Regex("⁅▯?⁆⁄⁅▯?⁆$"), Regex("(?:√|∛)⁅▯?⁆$"), Regex("⁅▯?⁆ˣ√⁅▯?⁆$"), Regex("\\^⁅▯?⁆$")
    )

    private fun delete() {
        if (fresh) { fresh = false; cur = expr.length; clearResult() }
        histPos = -1
        if (error != null) { error = null }
        if (cur == 0) return
        val before = expr.substring(0, cur)
        emptyTemplates.firstNotNullOfOrNull { it.find(before) }?.let {
            expr.delete(it.range.first, cur)
            cur = it.range.first
            return
        }
        val token = tokens.firstOrNull { before.endsWith(it) }
        val n = token?.length ?: 1
        expr.delete(cur - n, cur)
        cur -= n
    }

    private fun clear() {
        expr.clear(); cur = 0; fresh = false; error = null; histPos = -1; clearResult()
    }

    private fun clearResult() {
        value = null; exact = null; pairText = null; noteText = null; dmsOn = false; engOn = false; engStep = 0
    }

    private fun move(d: Int) {
        if (error != null) { error = null; cur = expr.length; return }
        if (fresh) { fresh = false; clearResult(); cur = if (d < 0) expr.length else 0; return }
        cur = (cur + d).coerceIn(0, expr.length)
        // step over the invisible joints of a fraction, so one press always moves the cursor
        if (d > 0 && cur >= 1 && cur < expr.length && expr[cur - 1] == '⁆' && expr[cur] == '⁄') cur = minOf(expr.length, cur + 2)
        if (d < 0 && cur >= 1 && cur < expr.length && expr[cur] == '⁅' && expr[cur - 1] == '⁄') cur = maxOf(0, cur - 2)
    }

    private fun up() {
        if (histPos == -1) stash = expr.toString()
        if (histPos + 1 >= history.size) return
        histPos++
        loadEntry(history[histPos])
    }

    private fun down() {
        if (histPos < 0) return
        histPos--
        if (histPos < 0) { expr.clear(); expr.append(stash); cur = expr.length; fresh = false; clearResult() }
        else loadEntry(history[histPos])
    }

    private fun loadEntry(e: Entry) {
        expr.clear(); expr.append(e.expr); cur = expr.length
        value = e.value; error = null; fresh = true
        exactOn = mathIo
        pairText = null
        renderResult()
    }

    // ------------------------------------------------------------------ working things out

    private fun prepare(text: String): String {
        val source = if (mode == "STAT") statSubst(text) else text
        return source.replace("▯", "").replace("⁅", "(").replace("⁆", ")").replace("⁄", "÷")
            .replace("∫(", "integ(").replace("d/dx(", "deriv(").replace("Σ(", "sigma(")
            .replace("logₐ(", "logb(").replace("Pol(", "pol(").replace("Rec(", "rec(")
            .replace("Rnd(", "rnd(").replace("RanInt(", "ranint(").replace("Abs(", "abs(")
            .replace("sinh⁻¹(", "asinh(").replace("cosh⁻¹(", "acosh(").replace("tanh⁻¹(", "atanh(")
    }

    private fun syncEngine() {
        eng.angle = angle
        eng.ans = ans
        for (c in "ABCDEFXYM") eng.vars[c] = vars[c] ?: 0.0
        eng.rounder = { v -> roundForDisplay(v) }
    }

    private fun roundForDisplay(v: Double): Double = try {
        when (format) {
            "FIX" -> BigDecimal(v).setScale(digits, RoundingMode.HALF_UP).toDouble()
            "SCI" -> BigDecimal(v).round(MathContext(digits)).toDouble()
            else -> BigDecimal(v).round(MathContext(10)).toDouble()
        }
    } catch (e: Exception) { v }

    private fun equals() {
        if (fresh) { fresh = false }
        if (expr.isEmpty()) return
        val source = expr.toString()
        if (mode == "CMPLX") { equalsComplex(source); return }
        if (mode == "BASE") { equalsBase(source); return }
        if (mode == "MATRIX" || mode == "VECTOR") { equalsMatVec(source); return }
        if (mode == "TABLE") { equalsTable(source); return }
        try {
            val prepared = prepare(source)
            syncEngine()
            eng.pair = null
            var v = 0.0
            for (part in prepared.split(":")) {
                if (part.isBlank()) continue
                v = eng.evaluate(part)
                eng.ans = v
            }
            ans = v
            vars['X'] = eng.vars['X'] ?: 0.0
            vars['Y'] = eng.vars['Y'] ?: 0.0
            val pair = eng.pair
            pairText = pair?.let { (a, b) -> "${a.first}=${decimal(a.second)}  ${b.first}=${decimal(b.second)}" }
            value = v
            exactOn = mathIo
            exact = if (prepared.contains('.') || prepared.contains("Ran") || prepared.contains("ran") || pair != null) null else Exacts.find(v)
            error = null
            fresh = true
            histPos = -1
            history.add(0, Entry(source, v))
            if (history.size > 40) history.removeAt(history.size - 1)
            dmsOn = false; engOn = false; engStep = 0
            renderResult()
        } catch (e: CalcError) {
            error = e.kind
            value = null
            cur = expr.length
        } catch (e: Exception) {
            error = "Math ERROR"
            value = null
        }
    }

    private fun decimal(v: Double): String {
        val t = CalcEngine.format(v, format, digits)
        return if (comma) t.replace('.', ',') else t
    }

    private fun renderResult() {
        val v = value
        if (v == null) { lcd.shown = null; return }
        val sup = "⁰¹²³⁴⁵⁶⁷⁸⁹"
        lcd.shown = when {
            noteText != null -> Shown(noteText!!)
            pairText != null -> Shown(pairText!!)
            dmsOn -> Shown(dmsText(v))
            engOn -> Shown(engText(v, engStep))
            exact != null && exactOn && (mathIo || (exact!!.root == 1L && !exact!!.pi)) -> exactShown(exact!!)
            else -> Shown(decimal(v))
        }
        sup.length
    }

    private fun exactShown(e: Exact): Shown {
        val sign = if (e.negative) "−" else ""
        val radical = (if (e.root > 1) "√${e.root}" else "") + (if (e.pi) "π" else "")
        val numText = (if (e.num == 1L && radical.isNotEmpty()) "" else e.num.toString()) + radical
        if (e.den == 1L) return Shown(sign + numText)
        if (!mathIo) {
            return if (mixed && e.num > e.den) Shown("$sign${e.num / e.den}⌟${e.num % e.den}⌟${e.den}") else Shown("$sign${e.num}⌟${e.den}")
        }
        if (mixed && radical.isEmpty() && e.num > e.den) return Shown(sign + (e.num / e.den), (e.num % e.den).toString(), e.den.toString())
        return Shown(sign, numText, e.den.toString())
    }

    private fun toggleExact() {
        if (value == null) return
        dmsOn = false; engOn = false
        if (exact != null) exactOn = !exactOn
        renderResult()
    }

    private fun dmsText(v: Double): String {
        val neg = v < 0
        val x = abs(v)
        var d = floor(x)
        var m = floor((x - d) * 60 + 1e-9)
        var s = ((x - d) * 60 - m) * 60
        s = BigDecimal(s).setScale(2, RoundingMode.HALF_UP).toDouble()
        if (s >= 60) { s -= 60; m += 1 }
        if (m >= 60) { m -= 60; d += 1 }
        val sec = BigDecimal(s).stripTrailingZeros().toPlainString()
        return (if (neg) "−" else "") + "${d.toLong()}°${m.toLong()}′$sec″"
    }

    private fun engText(v: Double, step: Int): String {
        if (v == 0.0) return "0"
        val exp = floor(log10(abs(v))).toInt()
        val e3 = Math.floorDiv(exp, 3) * 3 + step * 3
        val mantissa = BigDecimal(v).round(MathContext(10)).movePointLeft(e3).stripTrailingZeros().toPlainString()
        val sup = "⁰¹²³⁴⁵⁶⁷⁸⁹"
        val e = e3.toString().map { if (it == '-') "⁻" else sup[it - '0'].toString() }.joinToString("")
        return "$mantissa×10$e"
    }

    private fun engKey(direction: Int) {
        if (value == null) return
        dmsOn = false
        if (engOn) engStep += direction else { engOn = true; engStep = if (direction > 0) 0 else -1 }
        if (direction > 0 && engStep == 0 && !engOn) engStep = 0
        renderResult()
    }

    private fun dmsKey() {
        val last = if (cur > 0) expr[cur - 1] else ' '
        when {
            last == '°' -> insert("′")
            last == '′' -> insert("″")
            else -> insert("°")
        }
    }

    private fun hyperbolic() {
        val list = listOf("sinh", "cosh", "tanh", "sinh⁻¹", "cosh⁻¹", "tanh⁻¹")
        menuSheet("hyp", list.map { name -> name to { insert("$name("); refresh() } })
    }

    private fun memory(sign: Int) {
        val v = try {
            if (expr.isNotEmpty() && !fresh) { syncEngine(); eng.evaluate(prepare(expr.toString())) } else (value ?: ans)
        } catch (e: CalcError) { error = e.kind; return }
        vars['M'] = (vars['M'] ?: 0.0) + sign * v
        ans = v
        value = v
        exact = Exacts.find(v)
        fresh = true
        renderResult()
    }

    // ------------------------------------------------------------------ CALC and SOLVE

    private fun letters(text: String): List<Char> {
        val clean = text.replace("Ans", "").replace("Ran#", "").replace("RanInt(", "").replace("Abs(", "").replace("Pol(", "").replace("Rec(", "").replace("Rnd(", "")
        return clean.filter { it in "ABCDEFXYM" }.toList().distinct()
    }

    private fun calcMode() {
        val text = if (expr.isNotEmpty()) expr.toString() else lastExpr
        if (text.isBlank()) return
        val needed = letters(text)
        if (expr.isEmpty()) { expr.append(text); cur = text.length }
        fresh = false
        fun ask(i: Int) {
            if (i >= needed.size) { equals(); refresh(); return }
            val c = needed[i]
            askText("$c = ?", "Value or expression", CalcEngine.format(vars[c] ?: 0.0)) { answer ->
                try {
                    syncEngine()
                    vars[c] = eng.evaluate(prepare(answer))
                } catch (e: CalcError) { toast(e.kind); return@askText }
                ask(i + 1)
            }
        }
        ask(0)
    }

    private fun solveMode() {
        val text = expr.toString()
        if (!text.contains('=')) { toast("Type an equation with = (ALPHA then CALC)"); return }
        askText("Solve for X", "Starting guess", CalcEngine.format(vars['X'] ?: 0.0)) { guess ->
            try {
                syncEngine()
                val start = eng.evaluate(guess)
                val sides = prepare(text).split("=")
                if (sides.size != 2) throw CalcError("Syntax ERROR")
                val child = CalcEngine().also { it.angle = angle; it.ans = ans; it.vars.putAll(eng.vars) }
                fun f(x: Double): Double { child.vars['X'] = x; return child.evaluate(sides[0]) - child.evaluate(sides[1]) }
                var x = start
                var ok = false
                for (i in 0 until 200) {
                    val fx = f(x)
                    if (abs(fx) < 1e-12) { ok = true; break }
                    val h = 1e-6 * max(1.0, abs(x))
                    val d = (f(x + h) - f(x - h)) / (2 * h)
                    if (d == 0.0 || d.isNaN()) { x += 0.37 * (i + 1); continue }
                    val next = x - fx / d
                    if (abs(next - x) < 1e-13 * max(1.0, abs(x))) { x = next; ok = abs(f(x)) < 1e-7; break }
                    x = next
                }
                if (!ok) throw CalcError("Can't Solve")
                val cleaned = BigDecimal(x).round(MathContext(11)).toDouble()
                vars['X'] = cleaned
                value = cleaned; ans = cleaned
                noteText = "X=" + decimal(cleaned)
                exact = null; fresh = true; error = null
                renderResult()
                refresh()
            } catch (e: CalcError) { error = e.kind; refresh() }
        }
    }

    // ------------------------------------------------------------------ menus

    private fun overflow() {
        menuSheet("fx-991ES PLUS", listOf<Pair<String, () -> Unit>>(
            "Copy answer" to {
                val v = value
                if (v == null) toast("No answer yet") else {
                    (getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager)
                        .setPrimaryClip(ClipData.newPlainText("answer", BigDecimal(v).round(MathContext(12)).stripTrailingZeros().toPlainString()))
                    toast("Answer copied")
                }
            },
            "Set-up" to { setupMenu(1) },
            "Clear history" to { history.clear(); histPos = -1; refresh() }
        ))
    }

    private fun modeMenu() {
        val modes = listOf("COMP" to "COMP", "CMPLX" to "CMPLX", "STAT" to "STAT", "BASE" to "BASE-N", "EQN" to "EQN", "MATRIX" to "MATRIX", "TABLE" to "TABLE", "VECTOR" to "VECTOR")
        menuSheet("MODE", modes.mapIndexed { i, (code, name) ->
            "${i + 1}  $name" + (if (code == mode) "   ✓" else "") to {
                switchMode(code)
                refresh()
            }
        })
    }

    private fun switchMode(m: String) {
        mode = m
        base = 10
        clear()
        grid = null
        listLines = null
        tableStage = 0
        when (m) {
            "STAT" -> statTypeMenu()
            "EQN" -> eqnTypeMenu()
            "MATRIX" -> matrixMenu()
            "VECTOR" -> vectorMenu()
            "TABLE" -> tableBegin()
        }
    }

    // ------------------------------------------------------------------ CMPLX and BASE-N

    private fun cx(c: Cx): String {
        if (polarOut) {
            val th = ComplexEval(angle, ansC, vars).argIn(c)
            return decimal(c.abs()) + "∠" + decimal(th)
        }
        if (c.im == 0.0) return decimal(c.re)
        val im = if (abs(c.im) == 1.0) "" else decimal(abs(c.im))
        if (c.re == 0.0) return (if (c.im < 0) "−" else "") + im + "i"
        return decimal(c.re) + (if (c.im < 0) "−" else "+") + im + "i"
    }

    private fun equalsComplex(source: String) {
        try {
            val text = source.replace("▯", "").replace("⁅", "(").replace("⁆", ")").replace("⁄", "÷").replace("Abs(", "abs(").replace("Arg(", "arg(").replace("Conj(", "conj(")
                .replace("ReP(", "re(").replace("ImP(", "im(")
            val v = ComplexEval(angle, ansC, vars).eval(text)
            ansC = v; lastC = v; ans = v.re
            value = v.re; exact = null; noteText = cx(v)
            error = null; fresh = true; histPos = -1
            renderResult()
        } catch (e: CalcError) { error = e.kind; value = null; cur = expr.length }
    }

    private fun complexMenu() {
        fun conv(polar: Boolean) { lastC?.let { polarOut = polar; noteText = cx(it); renderResult() } ?: toast("Calculate something first") }
        menuSheet("CMPLX", listOf<Pair<String, () -> Unit>>(
            "1  Abs" to { template("Abs(▯)"); refresh() },
            "2  Arg" to { template("Arg(▯)"); refresh() },
            "3  Conjg" to { template("Conj(▯)"); refresh() },
            "4  ReP" to { template("ReP(▯)"); refresh() },
            "5  ImP" to { template("ImP(▯)"); refresh() },
            "6  ▸r∠θ" to { val keep = polarOut; conv(true); polarOut = keep; refresh() },
            "7  ▸a+bi" to { val keep = polarOut; conv(false); polarOut = keep; refresh() }
        ))
    }

    private fun setBase(b: Int) {
        base = b
        if (fresh && noteText != null) {
            try { noteText = BaseEval.show(baseValue, b); renderResult() } catch (e: Exception) {}
        }
    }

    private var baseValue = 0L

    private fun equalsBase(source: String) {
        try {
            val text = source.replace("▯", "").replace("⁅", "(").replace("⁆", ")").replace("⁄", "÷").replace("Ans", BaseEval.show(baseValue, base))
            val v = BaseEval(base).eval(text)
            baseValue = v
            value = v.toDouble(); ans = v.toDouble(); exact = null
            noteText = BaseEval.show(v, base)
            error = null; fresh = true; histPos = -1
            renderResult()
        } catch (e: CalcError) { error = e.kind; value = null; cur = expr.length }
    }

    private fun logicMenu() {
        menuSheet("BASE", listOf<Pair<String, () -> Unit>>(
            "1  and" to { insert(" and "); refresh() },
            "2  or" to { insert(" or "); refresh() },
            "3  xor" to { insert(" xor "); refresh() },
            "4  xnor" to { insert(" xnor "); refresh() },
            "5  Not" to { template("Not(▯)"); refresh() },
            "6  Neg" to { template("Neg(▯)"); refresh() }
        ))
    }

    private fun setupMenu(page: Int) {
        fun tick(on: Boolean) = if (on) "✓  " else "     "
        if (page == 1) {
            menuSheet("SETUP", listOf<Pair<String, () -> Unit>>(
                tick(mathIo) + "1  MthIO" to { mathIo = true; exactOn = true; renderResult(); refresh() },
                tick(!mathIo) + "2  LineIO" to { mathIo = false; exactOn = false; renderResult(); refresh() },
                tick(angle == "DEG") + "3  Deg" to { angle = "DEG"; refresh() },
                tick(angle == "RAD") + "4  Rad" to { angle = "RAD"; refresh() },
                tick(angle == "GRAD") + "5  Gra" to { angle = "GRAD"; refresh() },
                tick(format == "FIX") + "6  Fix" to { askDigits("Fix: decimal places (0–9)", 0, 9) { format = "FIX"; digits = it; renderResult(); refresh() } },
                tick(format == "SCI") + "7  Sci" to { askDigits("Sci: significant digits (1–10)", 1, 10) { format = "SCI"; digits = it; renderResult(); refresh() } },
                tick(format.startsWith("NORM")) + "8  Norm" to {
                    menuSheet("Norm", listOf<Pair<String, () -> Unit>>(
                        tick(format == "NORM1") + "1  Norm 1" to { format = "NORM1"; renderResult(); refresh() },
                        tick(format == "NORM") + "2  Norm 2" to { format = "NORM"; renderResult(); refresh() }
                    ))
                },
                "▼  More" to { setupMenu(2) }
            ))
        } else {
            menuSheet("SETUP  2", listOf<Pair<String, () -> Unit>>(
                tick(mixed) + "1  ab/c" to { mixed = true; renderResult(); refresh() },
                tick(!mixed) + "2  d/c" to { mixed = false; renderResult(); refresh() },
                tick(!polarOut) + "3  CMPLX: a+bi" to { polarOut = false; lastC?.let { noteText = cx(it) }; renderResult(); refresh() },
                tick(polarOut) + "3  CMPLX: r∠θ" to { polarOut = true; lastC?.let { noteText = cx(it) }; renderResult(); refresh() },
                tick(!comma) + "5  Disp: Dot" to { comma = false; renderResult(); refresh() },
                tick(comma) + "5  Disp: Comma" to { comma = true; renderResult(); refresh() },
                "6  ◂CONT  (contrast ${contrast + 1}/5)" to { contrast = (contrast + 1) % 5; refresh(); setupMenu(2) },
                tick(statFreq) + "4  STAT: frequency column ON" to { statFreq = true; statCells.clear(); refresh() },
                tick(!statFreq) + "4  STAT: frequency column OFF" to { statFreq = false; statCells.clear(); refresh() },
                tick(!tableTwo) + "TABLE: f(X)" to { tableTwo = false; refresh() },
                tick(tableTwo) + "TABLE: f(X), g(X)" to { tableTwo = true; refresh() },
                "▲  Back" to { setupMenu(1) }
            ))
        }
    }

    private fun askDigits(title: String, lo: Int, hi: Int, done: (Int) -> Unit) {
        askText(title, "$lo to $hi", digits.toString()) {
            val n = it.trim().toIntOrNull()
            if (n == null || n < lo || n > hi) toast("Enter a number from $lo to $hi") else done(n)
        }
    }

    private fun clearMenu() {
        menuSheet("CLR", listOf<Pair<String, () -> Unit>>(
            "1  Setup" to { mathIo = true; angle = "DEG"; format = "NORM1"; digits = 2; mixed = true; comma = false; exactOn = true; renderResult(); refresh() },
            "2  Memory" to { vars.clear(); ans = 0.0; refresh(); toast("Memory cleared") },
            "3  All" to {
                menuSheet("Reset all?", listOf<Pair<String, () -> Unit>>("Yes, clear everything" to {
                    vars.clear(); ans = 0.0; history.clear(); mathIo = true; angle = "DEG"; format = "NORM1"; digits = 2; mixed = true; comma = false
                    clear(); refresh()
                }))
            }
        ))
    }

    private fun drgMenu() {
        menuSheet("DRG▸", listOf<Pair<String, () -> Unit>>(
            "1  °  (degrees)" to { insert("°"); refresh() },
            "2  ʳ  (radians)" to { insert("ʳ"); refresh() },
            "3  ᵍ  (grads)" to { insert("ᵍ"); refresh() }
        ))
    }

    private val constantTable = listOf(
        Triple("mp", "Proton mass", 1.672621898e-27), Triple("mn", "Neutron mass", 1.674927471e-27),
        Triple("me", "Electron mass", 9.10938356e-31), Triple("mμ", "Muon mass", 1.883531594e-28),
        Triple("a0", "Bohr radius", 5.2917721067e-11), Triple("h", "Planck constant", 6.626070040e-34),
        Triple("μN", "Nuclear magneton", 5.050783699e-27), Triple("μB", "Bohr magneton", 9.274009994e-24),
        Triple("ħ", "Dirac constant", 1.054571800e-34), Triple("α", "Fine-structure constant", 7.2973525664e-3),
        Triple("re", "Classical electron radius", 2.8179403227e-15), Triple("λc", "Compton wavelength", 2.4263102367e-12),
        Triple("γp", "Proton gyromagnetic ratio", 2.675221900e8), Triple("λcp", "Proton Compton wavelength", 1.3214098396e-15),
        Triple("λcn", "Neutron Compton wavelength", 1.3195909048e-15), Triple("R∞", "Rydberg constant", 10973731.568508),
        Triple("u", "Atomic mass unit", 1.660539040e-27), Triple("μp", "Proton magnetic moment", 1.4106067873e-26),
        Triple("μe", "Electron magnetic moment", -9.28476462e-24), Triple("μn", "Neutron magnetic moment", -9.66236e-27),
        Triple("μμ", "Muon magnetic moment", -4.49044826e-26), Triple("F", "Faraday constant", 96485.33289),
        Triple("e", "Elementary charge", 1.6021766208e-19), Triple("NA", "Avogadro constant", 6.022140857e23),
        Triple("k", "Boltzmann constant", 1.38064852e-23), Triple("Vm", "Molar volume of ideal gas", 0.022413962),
        Triple("R", "Molar gas constant", 8.3144598), Triple("c0", "Speed of light in vacuum", 299792458.0),
        Triple("c1", "First radiation constant", 3.741771790e-16), Triple("c2", "Second radiation constant", 1.43877736e-2),
        Triple("σ", "Stefan–Boltzmann constant", 5.670367e-8), Triple("ε0", "Electric constant", 8.854187817e-12),
        Triple("μ0", "Magnetic constant", 1.2566370614e-6), Triple("Φ0", "Magnetic flux quantum", 2.067833831e-15),
        Triple("g", "Standard gravity", 9.80665), Triple("G0", "Conductance quantum", 7.748091731e-5),
        Triple("Z0", "Characteristic impedance of vacuum", 376.730313461), Triple("t", "Celsius temperature", 273.15),
        Triple("G", "Gravitational constant", 6.67408e-11), Triple("atm", "Standard atmosphere", 101325.0)
    )

    private fun constants() {
        menuSheet("CONST  (CODATA 2014)", constantTable.mapIndexed { i, (symbol, name, v) ->
            "%02d  %s  ·  %s".format(i + 1, symbol, name) to {
                insert("(" + BigDecimal(v).round(MathContext(11)).stripTrailingZeros().let { b -> if (b.scale() < -8 || b.precision() - b.scale() > 12 || abs(v) < 1e-4) b.toEngineeringString().replace("E+", "E") else b.toPlainString() }.replace("E", "×10^") + ")")
                refresh()
            }
        })
    }

    private class Conv(val label: String, val factor: Double, val offset: Double = 0.0, val scale: Double = 1.0)

    private val conversionTable = listOf(
        Conv("in▸cm", 2.54), Conv("cm▸in", 1 / 2.54), Conv("ft▸m", 0.3048), Conv("m▸ft", 1 / 0.3048),
        Conv("yd▸m", 0.9144), Conv("m▸yd", 1 / 0.9144), Conv("mile▸km", 1.609344), Conv("km▸mile", 1 / 1.609344),
        Conv("n mile▸m", 1852.0), Conv("m▸n mile", 1 / 1852.0), Conv("acre▸m²", 4046.8564224), Conv("m²▸acre", 1 / 4046.8564224),
        Conv("gal(US)▸ℓ", 3.785411784), Conv("ℓ▸gal(US)", 1 / 3.785411784), Conv("gal(UK)▸ℓ", 4.54609), Conv("ℓ▸gal(UK)", 1 / 4.54609),
        Conv("pc▸km", 30856775814671.9), Conv("km▸pc", 1 / 30856775814671.9), Conv("km/h▸m/s", 1 / 3.6), Conv("m/s▸km/h", 3.6),
        Conv("oz▸g", 28.349523125), Conv("g▸oz", 1 / 28.349523125), Conv("lb▸kg", 0.45359237), Conv("kg▸lb", 1 / 0.45359237),
        Conv("atm▸Pa", 101325.0), Conv("Pa▸atm", 1 / 101325.0), Conv("mmHg▸Pa", 133.322387415), Conv("Pa▸mmHg", 1 / 133.322387415),
        Conv("hp▸kW", 0.74569987158), Conv("kW▸hp", 1 / 0.74569987158), Conv("kgf/cm²▸Pa", 98066.5), Conv("Pa▸kgf/cm²", 1 / 98066.5),
        Conv("kgf·m▸J", 9.80665), Conv("J▸kgf·m", 1 / 9.80665), Conv("lbf/in²▸kPa", 6.894757293168), Conv("kPa▸lbf/in²", 1 / 6.894757293168),
        Conv("°F▸°C", 5.0 / 9, -32.0), Conv("°C▸°F", 1.8, 0.0, 1.0), Conv("J▸cal", 1 / 4.1868), Conv("cal▸J", 4.1868)
    )

    private fun conversions() {
        val v = try {
            syncEngine()
            if (expr.isNotEmpty()) eng.evaluate(prepare(expr.toString())) else (value ?: ans)
        } catch (e: CalcError) { error = e.kind; refresh(); return }
        menuSheet("CONV  (NIST SP 811)", conversionTable.mapIndexed { i, c ->
            "%02d  %s".format(i + 1, c.label) to {
                val r = when (c.label) {
                    "°F▸°C" -> (v - 32) * 5 / 9
                    "°C▸°F" -> v * 9 / 5 + 32
                    else -> v * c.factor
                }
                val clean = BigDecimal(r).round(MathContext(10)).toDouble()
                val before = expr.toString()
                expr.clear(); expr.append(before)
                value = clean; ans = clean; exact = null; exactOn = false
                noteText = null
                fresh = true; error = null; dmsOn = false; engOn = false
                lcd.shown = Shown(decimal(clean))
                toast("${CalcEngine.format(v)} ${c.label} = ${decimal(clean)}")
                refresh()
            }
        })
    }

    // ------------------------------------------------------------------ the editor modes: STAT, EQN, MATRIX, VECTOR, TABLE

    private class Grid(
        val kind: String, val title: String, val headers: List<String>, val cells: MutableList<MutableList<String>>,
        val growable: Boolean = false, val readOnly: Boolean = false, val tag: String = ""
    )

    private var grid: Grid? = null
    private var gr = 0
    private var gc = 0
    private var gtop = 0
    private var buf: String? = null
    private var listLines: List<Pair<String, String>>? = null
    private var listAt = 0

    private var statType = "1-VAR"
    private var statFreq = false
    private val statCells = mutableListOf<MutableList<String>>()
    private var statVals: Map<String, Double> = emptyMap()
    private var statReg: Regression? = null
    private val mats = mutableMapOf<String, Mx>()
    private val vecs = mutableMapOf<String, Mx>()
    private var matAns: Mx? = null
    private var vecAns: Mx? = null
    private var eqnType = 0
    private var tableStage = 0
    private var tableTwo = false
    private var tableF = ""
    private var tableG = ""
    private var tableStart = "1"
    private var tableEnd = "5"
    private var tableStep = "1"

    private fun plain(v: Double): String = BigDecimal(v).round(MathContext(12)).stripTrailingZeros().toPlainString()

    private fun openGrid(g: Grid) {
        grid = g; gr = 0; gc = 0; gtop = 0; buf = null; listLines = null
        error = null; clearResult(); fresh = false
    }

    private fun scrollGrid() {
        if (gr < gtop) gtop = gr
        if (gr >= gtop + 3) gtop = gr - 2
    }

    private val gridChars = mapOf(
        "0" to "0", "1" to "1", "2" to "2", "3" to "3", "4" to "4", "5" to "5", "6" to "6", "7" to "7", "8" to "8", "9" to "9",
        "." to ".", "ADD" to "+", "SUB" to "−", "MUL" to "×", "DIV" to "÷", "LP" to "(", "RP" to ")", "NEG" to "−"
    )

    private fun gridKey(id: String, shifted: Boolean) {
        val g = grid ?: return
        val rows = g.cells.size
        val cols = g.headers.size
        val ch = gridChars[id]
        when {
            ch != null -> if (!g.readOnly) buf = (buf ?: "") + ch
            id == "EXP" && shifted -> if (!g.readOnly) buf = (buf ?: "") + "π"
            id == "UP" || id == "DOWN" || id == "LEFT" || id == "RIGHT" -> {
                if (!commitCell()) return
                when (id) {
                    "UP" -> if (gr > 0) gr--
                    "DOWN" -> if (gr < rows - 1) gr++
                    "LEFT" -> if (gc > 0) gc--
                    else -> if (gc < cols - 1) gc++
                }
                scrollGrid()
            }
            id == "DEL" -> if (!g.readOnly) {
                val b = buf
                if (b != null && b.isNotEmpty()) buf = b.dropLast(1)
                else if (g.kind == "STAT" && rows > 1) { g.cells.removeAt(gr); if (gr >= g.cells.size) gr = g.cells.size - 1; scrollGrid() }
                else g.cells[gr][gc] = ""
            }
            id == "AC" -> leaveGrid()
            id == "EQ" -> enterCell()
            id == "MODE" -> modeMenu()
        }
    }

    private fun commitCell(): Boolean {
        val g = grid ?: return true
        val text = buf ?: return true
        val v = if (text.isBlank()) "" else try {
            syncEngine()
            plain(eng.evaluate(text))
        } catch (e: CalcError) { toast(e.kind); return false }
        g.cells[gr][gc] = v
        buf = null
        return true
    }

    private fun enterCell() {
        val g = grid ?: return
        if (g.readOnly) return
        if (!commitCell()) return
        val rows = g.cells.size
        val cols = g.headers.size
        when (g.kind) {
            "STAT" -> {
                if (gr == rows - 1) g.cells.add(MutableList(cols) { "" })
                gr++
            }
            "EQN" -> {
                if (gr == rows - 1 && gc == cols - 1) { solveEqn(); return }
                gc++
                if (gc >= cols) { gc = 0; gr++ }
            }
            else -> {
                gc++
                if (gc >= cols) { gc = 0; if (gr < rows - 1) gr++ }
            }
        }
        scrollGrid()
    }

    private fun leaveGrid() {
        val g = grid ?: return
        commitCell()
        buf = null
        when (g.kind) {
            "STAT" -> { grid = null; statCompute() }
            "MAT" -> { saveMx(g, false); grid = null }
            "VCT" -> { saveMx(g, true); grid = null }
            "EQN" -> { g.cells.forEach { row -> for (i in row.indices) row[i] = "" }; gr = 0; gc = 0; gtop = 0 }
            "TABLE" -> { grid = null; tableBegin() }
            else -> grid = null
        }
    }

    private fun listKey(id: String) {
        val lines = listLines ?: return
        when (id) {
            "UP" -> if (listAt > 0) listAt--
            "DOWN", "EQ" -> if (listAt < lines.size - 1) listAt++
            "AC" -> listLines = null
            "MODE" -> modeMenu()
        }
    }

    // ---- STAT

    private fun statTypeMenu() {
        val types = listOf("1-VAR", "A+BX", "_+CX²", "ln X", "e^X", "A·B^X", "A·X^B", "1/X")
        menuSheet("STAT", types.mapIndexed { i, name ->
            "${i + 1}  $name" + (if (name == statType) "   ✓" else "") to {
                statType = name; statCells.clear(); statVals = emptyMap(); statReg = null
                statEditor(); refresh()
            }
        }, onCancel = { if (grid == null && mode == "STAT") statEditor().also { refresh() } })
    }

    private fun statEditor() {
        val two = statType != "1-VAR"
        val headers = listOf("X") + (if (two) listOf("Y") else emptyList()) + (if (statFreq) listOf("FREQ") else emptyList())
        statCells.forEach { while (it.size < headers.size) it.add(""); while (it.size > headers.size) it.removeAt(it.size - 1) }
        if (statCells.isEmpty()) repeat(3) { statCells.add(MutableList(headers.size) { "" }) }
        openGrid(Grid("STAT", "STAT  $statType", headers, statCells, growable = true))
    }

    private fun statCompute() {
        val two = statType != "1-VAR"
        val xs = ArrayList<Double>(); val ys = ArrayList<Double>(); val fs = ArrayList<Double>()
        statCells.forEach { r ->
            if (r.getOrElse(0) { "" }.isBlank()) return@forEach
            xs.add(r[0].toDoubleOrNull() ?: 0.0)
            if (two) ys.add(r.getOrElse(1) { "" }.toDoubleOrNull() ?: 0.0)
            fs.add(if (statFreq) (r.getOrElse(if (two) 2 else 1) { "" }.toDoubleOrNull() ?: 1.0) else 1.0)
        }
        if (xs.isEmpty()) { statVals = emptyMap(); statReg = null; toast("No data. Press SHIFT 1, then Data"); return }
        try {
            if (fs.any { it < 0 || it != Math.rint(it) }) throw CalcError("Math ERROR")
            val (vals, reg) = statValues(statType, xs, ys, fs)
            statVals = vals; statReg = reg
        } catch (e: CalcError) { statVals = emptyMap(); statReg = null; error = e.kind }
    }

    /** Puts the statistics into an expression: x̄, σx, Σx², A, B, r and the estimates x̂( and ŷ(. */
    private fun statSubst(text: String): String {
        if (statVals.isEmpty() && !text.contains("x̂(") && !text.contains("ŷ(") && statTokens().none { text.contains(it) }) return text
        if (statVals.isEmpty()) throw CalcError("Math ERROR")
        var t = text
        for ((token, f) in listOf<Pair<String, (Double) -> Double>>(
            "ŷ(" to { v -> (statReg ?: throw CalcError("Math ERROR")).yHat(v) },
            "x̂(" to { v -> (statReg ?: throw CalcError("Math ERROR")).xHat(v).firstOrNull() ?: throw CalcError("Math ERROR") }
        )) {
            while (true) {
                val at = t.indexOf(token)
                if (at < 0) break
                var depth = 1
                var i = at + token.length
                while (i < t.length && depth > 0) { if (t[i] == '(') depth++; if (t[i] == ')') depth--; i++ }
                val inner = t.substring(at + token.length, if (depth == 0) i - 1 else i)
                syncEngine()
                val x = eng.evaluate(prepare(inner))
                t = t.substring(0, at) + "(" + plain(f(x)) + ")" + t.substring(i)
            }
        }
        for ((k, v) in statVals.entries.sortedByDescending { it.key.length }) {
            if (t.contains(k)) {
                if (v.isNaN()) throw CalcError("Math ERROR")
                t = t.replace(k, "(" + plain(v) + ")")
            }
        }
        return t
    }

    private fun statTokens() = listOf("Ñ", "x̄", "Σx", "σx", "sx", "minX", "maxX", "Q1", "Q3", "Med", "ȳ", "Σy", "σy", "sy", "minY", "maxY", "Ⓐ", "Ⓑ", "Ⓒ", "Ⓡ")

    private fun statMenu() {
        val two = statType != "1-VAR"
        fun put(list: List<Pair<String, String>>, title: String) = menuSheet(title, list.map { (label, token) -> label to { insert(token); refresh() } })
        menuSheet("STAT", listOf<Pair<String, () -> Unit>>(
            "1  Type" to { statTypeMenu() },
            "2  Data" to { statEditor(); refresh() },
            "3  Sum" to {
                put(listOf("Σx²" to "Σx²", "Σx" to "Σx") + (if (two) listOf("Σy²" to "Σy²", "Σy" to "Σy", "Σxy" to "Σxy", "Σx³" to "Σx³", "Σx²y" to "Σx²y", "Σx⁴" to "Σx⁴") else emptyList()), "Sum")
            },
            "4  Var" to {
                put(listOf("n" to "Ñ", "x̄" to "x̄", "σx" to "σx", "sx" to "sx") + (if (two) listOf("ȳ" to "ȳ", "σy" to "σy", "sy" to "sy") else emptyList()), "Var")
            },
            "5  MinMax" to {
                put(listOf("minX" to "minX", "maxX" to "maxX") + (if (two) listOf("minY" to "minY", "maxY" to "maxY") else listOf("Q1" to "Q1", "Med" to "Med", "Q3" to "Q3")), "MinMax")
            },
            "6  Reg" to {
                if (!two) toast("Choose a two-variable type first (SHIFT 1, Type)")
                else put(listOf("A" to "Ⓐ", "B" to "Ⓑ") + (if (statType == "_+CX²") listOf("C" to "Ⓒ") else emptyList()) + listOf("r" to "Ⓡ", "x̂" to "x̂(", "ŷ" to "ŷ("), "Reg")
            }
        ))
    }

    // ---- EQN

    private fun eqnTypeMenu() {
        val names = listOf("anX+bnY=cn", "anX+bnY+cnZ=dn", "aX²+bX+c=0", "aX³+bX²+cX+d=0")
        menuSheet("EQN", names.mapIndexed { i, n -> "${i + 1}  $n" to { eqnType = i; eqnEditor(); refresh() } },
            onCancel = { if (grid == null && mode == "EQN") eqnEditor().also { refresh() } })
    }

    private fun eqnEditor() {
        val (rows, cols) = when (eqnType) { 0 -> 2 to 3; 1 -> 3 to 4; 2 -> 1 to 3; else -> 1 to 4 }
        val headers = listOf("a", "b", "c", "d").take(cols)
        val names = listOf("anX+bnY=cn", "anX+bnY+cnZ=dn", "aX²+bX+c=0", "aX³+bX²+cX+d=0")
        openGrid(Grid("EQN", "EQN  ${names[eqnType]}", headers, MutableList(rows) { MutableList(cols) { "" } }))
    }

    private fun solveEqn() {
        val g = grid ?: return
        try {
            val v = g.cells.flatten().map { it.toDoubleOrNull() ?: 0.0 }
            val result = when (eqnType) {
                0 -> EqnMath.simultaneous(Array(2) { r -> DoubleArray(3) { v[r * 3 + it] } })
                1 -> EqnMath.simultaneous(Array(3) { r -> DoubleArray(4) { v[r * 4 + it] } })
                else -> EqnMath.polynomial(v.toDoubleArray())
            }
            listLines = result.map { (k, value) -> "$k =" to value }
            listAt = 0
        } catch (e: CalcError) { error = e.kind }
    }

    // ---- MATRIX and VECTOR

    private fun matrixMenu() {
        menuSheet("MATRIX", listOf<Pair<String, () -> Unit>>(
            "1  Dim" to { pickMx(false, true) },
            "2  Define" to { pickMx(false, false) },
            "3  MatA" to { insert("MatA"); refresh() },
            "4  MatB" to { insert("MatB"); refresh() },
            "5  MatC" to { insert("MatC"); refresh() },
            "6  MatAns" to { insert("MatAns"); refresh() },
            "7  Det(" to { insert("Det("); refresh() },
            "8  Trn(" to { insert("Trn("); refresh() },
            "9  Identity(" to { insert("Identity("); refresh() }
        ))
    }

    private fun vectorMenu() {
        menuSheet("VECTOR", listOf<Pair<String, () -> Unit>>(
            "1  Dim" to { pickMx(true, true) },
            "2  Define" to { pickMx(true, false) },
            "3  VctA" to { insert("VctA"); refresh() },
            "4  VctB" to { insert("VctB"); refresh() },
            "5  VctC" to { insert("VctC"); refresh() },
            "6  VctAns" to { insert("VctAns"); refresh() },
            "7  Dot(" to { insert("Dot("); refresh() },
            "8  Unitv(" to { insert("Unitv("); refresh() },
            "9  Angle(" to { insert("Angle("); refresh() }
        ))
    }

    private fun pickMx(vector: Boolean, sizeFirst: Boolean) {
        val kind = if (vector) "Vct" else "Mat"
        menuSheet(kind, listOf("A", "B", "C").map { n ->
            "$kind$n" to {
                if (!sizeFirst) { editMx(vector, n); refresh() }
                else if (vector) menuSheet("Dim", listOf(2, 3).map { d -> "$d" to { resizeMx(true, n, 1, d); editMx(true, n); refresh() } })
                else menuSheet("Dim  (rows × columns)", (1..3).flatMap { r -> (1..3).map { c -> "$r × $c" to { resizeMx(false, n, r, c); editMx(false, n); refresh() } } })
            }
        })
    }

    private fun resizeMx(vector: Boolean, name: String, rows: Int, cols: Int) {
        val store = if (vector) vecs else mats
        val old = store[name]
        val fresh = Mx.zeros(rows, cols, vector)
        if (old != null) for (i in 0 until minOf(rows, old.rows)) for (j in 0 until minOf(cols, old.cols)) fresh.v[i][j] = old.v[i][j]
        store[name] = fresh
    }

    private fun editMx(vector: Boolean, name: String) {
        val store = if (vector) vecs else mats
        val m = store.getOrPut(name) { if (vector) Mx.zeros(1, 3, true) else Mx.zeros(2, 2) }
        val cells = MutableList(m.rows) { i -> MutableList(m.cols) { j -> plain(m.v[i][j]) } }
        val kind = if (vector) "Vct" else "Mat"
        openGrid(Grid(if (vector) "VCT" else "MAT", "$kind$name  ${m.rows}×${m.cols}", List(m.cols) { "${it + 1}" }, cells, tag = name))
    }

    private fun saveMx(g: Grid, vector: Boolean) {
        val rows = g.cells.size
        val cols = g.headers.size
        val m = Mx(rows, cols, Array(rows) { i -> DoubleArray(cols) { j -> g.cells[i][j].toDoubleOrNull() ?: 0.0 } }, vector)
        (if (vector) vecs else mats)[g.tag] = m
    }

    private fun equalsMatVec(source: String) {
        try {
            val vector = mode == "VECTOR"
            val prefix = if (vector) "Vct" else "Mat"
            val named = (if (vector) vecs else mats).entries.associate { (k, v) -> prefix + k to v }
            val result = MatVecEval(vector, named, if (vector) vecAns else matAns, angle).eval(prepare(source))
            if (result is Mx) {
                if (vector) vecAns = result else matAns = result
                val cells = MutableList(result.rows) { i -> MutableList(result.cols) { j -> plain(result.v[i][j]) } }
                openGrid(Grid("RESULT", prefix + "Ans  ${result.rows}×${result.cols}", List(result.cols) { "${it + 1}" }, cells, readOnly = true))
            } else {
                val v = result as Double
                ans = v; value = v; exact = Exacts.find(v); noteText = null; pairText = null
                error = null; fresh = true; histPos = -1
                renderResult()
            }
        } catch (e: CalcError) { error = e.kind; value = null; cur = expr.length }
    }

    // ---- TABLE

    private fun setExpr(text: String) {
        expr.clear(); expr.append(text); cur = expr.length; fresh = false; clearResult(); error = null
    }

    private fun tableBegin() {
        tableStage = 1
        setExpr(tableF)
    }

    private fun equalsTable(source: String) {
        try {
            when (tableStage) {
                1 -> {
                    if (source.isBlank()) return
                    tableF = source
                    if (tableTwo) { tableStage = 2; setExpr(tableG) } else { tableStage = 3; setExpr(tableStart) }
                }
                2 -> { tableG = source; tableStage = 3; setExpr(tableStart) }
                3, 4, 5 -> {
                    syncEngine()
                    val v = eng.evaluate(prepare(source))
                    val text = plain(v)
                    when (tableStage) {
                        3 -> { tableStart = text; tableStage = 4; setExpr(tableEnd) }
                        4 -> { tableEnd = text; tableStage = 5; setExpr(tableStep) }
                        else -> { tableStep = text; buildTable() }
                    }
                }
                else -> { tableStage = 1; setExpr(tableF) }
            }
        } catch (e: CalcError) { error = e.kind; cur = expr.length }
    }

    private fun buildTable() {
        val start = tableStart.toDouble(); val end = tableEnd.toDouble(); val step = tableStep.toDouble()
        if (step == 0.0 || (end - start) / step < 0) throw CalcError("Math ERROR")
        val count = ((end - start) / step + 1e-9).toInt() + 1
        if (count > 45) throw CalcError("Math ERROR")
        val useG = tableTwo && tableG.isNotBlank()
        val rows = MutableList(count) { i ->
            val x = start + i * step
            fun at(f: String): String = try {
                syncEngine()
                eng.vars['X'] = x
                decimal(eng.evaluate(prepare(f)))
            } catch (e: CalcError) { "ERROR" }
            mutableListOf(decimal(x), at(tableF)) + (if (useG) listOf(at(tableG)) else emptyList())
        }
        tableStage = 0
        openGrid(Grid("TABLE", "TABLE", listOf("X", "f(X)") + (if (useG) listOf("g(X)") else emptyList()), rows.map { it.toMutableList() }.toMutableList(), readOnly = true))
    }

    // ------------------------------------------------------------------ keeping the screen up to date

    private fun refresh() {
        lcd.expression = expr.toString()
        lcd.cursor = cur
        lcd.overwrite = overwrite
        lcd.error = error
        lcd.contrast = contrast
        val list = mutableListOf<String>()
        if (shift) list.add("S")
        if (alpha) list.add("A")
        if ((vars['M'] ?: 0.0) != 0.0) list.add("M")
        if (pending.isNotEmpty()) list.add(pending)
        if (mode == "BASE") list.add("BASE") else list.add(when (angle) { "RAD" -> "R"; "GRAD" -> "G"; else -> "D" })
        if (mode == "CMPLX") list.add("CMPLX")
        if (mode == "BASE") list.add(when (base) { 16 -> "h"; 2 -> "b"; 8 -> "o"; else -> "d" })
        when (format) { "FIX" -> list.add("FIX"); "SCI" -> list.add("SCI") }
        if (mathIo && mode != "BASE") list.add("Math")
        lcd.indicators = list
        lcd.moreUp = histPos + 1 < history.size
        lcd.moreDown = histPos >= 0
        if (value == null && error == null) lcd.shown = null else if (value != null) renderResult()
        keys["SHIFT"]?.lit = shift
        keys["ALPHA"]?.lit = alpha
        lcd.indicators = lcd.indicators + (when (mode) { "STAT" -> listOf("STAT"); "EQN" -> listOf("EQN"); "MATRIX" -> listOf("MAT"); "VECTOR" -> listOf("VCT"); "TABLE" -> listOf("TABLE"); else -> emptyList() })
        lcd.prompt = when (tableStage) { 1 -> "f(X)="; 2 -> "g(X)="; 3 -> "Start?"; 4 -> "End?"; 5 -> "Step?"; else -> "" }
        lcd.cursorVisible = true
        lcd.grid = null
        val lines = listLines
        val g = grid
        if (lines != null) {
            val (label, text) = lines[listAt]
            lcd.expression = label
            lcd.cursorVisible = false
            lcd.error = null
            lcd.shown = Shown(text)
            lcd.moreUp = listAt > 0
            lcd.moreDown = listAt < lines.size - 1
        } else if (g != null) {
            lcd.grid = GridDraw(g.title, g.headers, g.cells, gtop, gr, gc, buf)
            lcd.moreUp = gtop > 0
            lcd.moreDown = gtop + 3 < g.cells.size
        }
        lcd.poke()
    }

    private fun toast(text: String) = (this as Context).toast(text)

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        val id = when (keyCode) {
            in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9 -> (keyCode - KeyEvent.KEYCODE_0).toString()
            KeyEvent.KEYCODE_PERIOD -> "."
            KeyEvent.KEYCODE_PLUS -> "ADD"
            KeyEvent.KEYCODE_MINUS -> "SUB"
            KeyEvent.KEYCODE_STAR -> "MUL"
            KeyEvent.KEYCODE_SLASH -> "DIV"
            KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_EQUALS -> "EQ"
            KeyEvent.KEYCODE_DEL -> "DEL"
            KeyEvent.KEYCODE_DPAD_LEFT -> "LEFT"
            KeyEvent.KEYCODE_DPAD_RIGHT -> "RIGHT"
            KeyEvent.KEYCODE_DPAD_UP -> "UP"
            KeyEvent.KEYCODE_DPAD_DOWN -> "DOWN"
            else -> return super.onKeyDown(keyCode, event)
        }
        onKey(id)
        return true
    }

    // ------------------------------------------------------------------ remembering

    private fun restore() {
        val p = getSharedPreferences("casio", Context.MODE_PRIVATE)
        mathIo = p.getBoolean("mathIo", true)
        angle = p.getString("angle", "DEG") ?: "DEG"
        format = p.getString("format", "NORM1") ?: "NORM1"
        digits = p.getInt("digits", 2)
        mixed = p.getBoolean("mixed", true)
        comma = p.getBoolean("comma", false)
        polarOut = p.getBoolean("polar", false)
        contrast = p.getInt("contrast", 3)
        ans = p.getString("ans", "0")?.toDoubleOrNull() ?: 0.0
        (p.getString("vars", "") ?: "").split(";").forEach {
            val parts = it.split("=")
            if (parts.size == 2 && parts[0].length == 1) vars[parts[0][0]] = parts[1].toDoubleOrNull() ?: 0.0
        }
        (p.getString("history", "") ?: "").split("\n").forEach {
            val parts = it.split("\u0001")
            if (parts.size == 2) parts[1].toDoubleOrNull()?.let { v -> history.add(Entry(parts[0], v)) }
        }
        statType = p.getString("statType", "1-VAR") ?: "1-VAR"
        statFreq = p.getBoolean("statFreq", false)
        tableTwo = p.getBoolean("tableTwo", false)
        tableF = p.getString("tableF", "") ?: ""; tableG = p.getString("tableG", "") ?: ""
        tableStart = p.getString("tableStart", "1") ?: "1"; tableEnd = p.getString("tableEnd", "5") ?: "5"; tableStep = p.getString("tableStep", "1") ?: "1"
        (p.getString("statCells", "") ?: "").split(";").filter { it.isNotEmpty() }.forEach { statCells.add(it.split("|").toMutableList()) }
        listOf("A", "B", "C").forEach { n ->
            Mx.decode(p.getString("mat$n", "") ?: "", false)?.let { mats[n] = it }
            Mx.decode(p.getString("vct$n", "") ?: "", true)?.let { vecs[n] = it }
        }
        val saved = p.getString("expr", "") ?: ""
        expr.append(saved)
        cur = expr.length
    }

    override fun onPause() {
        super.onPause()
        getSharedPreferences("casio", Context.MODE_PRIVATE).edit()
            .putBoolean("mathIo", mathIo).putString("angle", angle).putString("format", format).putInt("digits", digits)
            .putBoolean("mixed", mixed).putBoolean("comma", comma).putBoolean("polar", polarOut).putInt("contrast", contrast)
            .putString("ans", ans.toString())
            .putString("vars", vars.entries.joinToString(";") { "${it.key}=${it.value}" })
            .putString("history", history.joinToString("\n") { it.expr.replace("\n", " ") + "\u0001" + it.value })
            .putString("expr", expr.toString())
            .putString("statType", statType).putBoolean("statFreq", statFreq).putBoolean("tableTwo", tableTwo)
            .putString("tableF", tableF).putString("tableG", tableG)
            .putString("tableStart", tableStart).putString("tableEnd", tableEnd).putString("tableStep", tableStep)
            .putString("statCells", statCells.joinToString(";") { it.joinToString("|") })
            .also { e -> mats.forEach { (n, m) -> e.putString("mat$n", Mx.encode(m)) }; vecs.forEach { (n, m) -> e.putString("vct$n", Mx.encode(m)) } }
            .apply()
    }
}