package com.evu.engidion

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.color.MaterialColors
import kotlin.math.acos
import kotlin.math.max
import kotlin.math.sqrt

/**
 * The editor modes of the fx-991ES PLUS: STAT, EQN, MATRIX, VECTOR and TABLE.
 * Started from the MODE menu of [CasioActivity] with the extra "mode".
 */
class CasioModeActivity : AppCompatActivity() {
    private lateinit var mode: String
    private lateinit var content: LinearLayout
    private lateinit var title: TextView

    private val ink get() = MaterialColors.getColor(this, com.google.android.material.R.attr.colorOnSurface, Color.WHITE)
    private val muted get() = MaterialColors.getColor(this, com.google.android.material.R.attr.colorOnSurfaceVariant, Color.GRAY)
    private val panel get() = MaterialColors.getColor(this, com.google.android.material.R.attr.colorSurfaceContainerHigh, Color.DKGRAY)
    private val accent get() = MaterialColors.getColor(this, androidx.appcompat.R.attr.colorPrimary, Color.GREEN)

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private val prefs get() = getSharedPreferences("casio", Context.MODE_PRIVATE)
    private fun angle() = prefs.getString("angle", "DEG") ?: "DEG"

    /** Stored numbers for the matrix and vector memories, so they survive leaving the screen. */
    private fun saved(key: String, size: Int): List<String> {
        val parts = (prefs.getString(key, "") ?: "").split(",")
        return List(size) { parts.getOrElse(it) { "" } }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        mode = intent.getStringExtra("mode") ?: "STAT"
        title = TextView(this).apply { textSize = 18f; typeface = Typeface.SERIF; setTextColor(ink) }
        val bar = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(ImageView(context).apply {
                setImageResource(R.drawable.ic_back)
                setColorFilter(ink)
                setPadding(dp(12), dp(12), dp(12), dp(12))
                setOnClickListener { finish() }
            }, LinearLayout.LayoutParams(dp(48), dp(48)))
            addView(title, LinearLayout.LayoutParams(0, -2, 1f))
            addView(TextView(context).apply {
                text = "Change type"
                textSize = 13f
                setTextColor(accent)
                setPadding(dp(12), dp(12), dp(12), dp(12))
                setOnClickListener { start() }
            })
        }
        content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(4), dp(8), dp(4), dp(24)) }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), 0, dp(14), 0)
            addView(bar, LinearLayout.LayoutParams(-1, dp(52)))
            addView(ScrollView(context).apply {
                isVerticalScrollBarEnabled = false
                isFillViewport = true
                addView(content)
            }, LinearLayout.LayoutParams(-1, 0, 1f))
        }
        setContentView(root)
        root.padForSystemBars()
        title.text = mode
        start()
    }

    private fun start() {
        content.removeAllViews()
        when (mode) {
            "STAT" -> menuSheet("STAT", listOf("1-VAR", "A+BX", "_+CX²", "ln X", "e^X", "A·B^X", "A·X^B", "1/X").mapIndexed { i, n ->
                "${i + 1}  $n" to { stat(n) }
            }, onCancel = { if (content.childCount == 0) finish() })
            "EQN" -> menuSheet("EQN", listOf("anX+bnY=cn  (2 unknowns)", "anX+bnY+cnZ=dn  (3 unknowns)", "aX²+bX+c=0", "aX³+bX²+cX+d=0").mapIndexed { i, n ->
                "${i + 1}  $n" to { eqn(i) }
            }, onCancel = { if (content.childCount == 0) finish() })
            "MATRIX" -> matrix()
            "VECTOR" -> vector()
            "TABLE" -> table()
        }
    }

    // ------------------------------------------------------------------ building blocks

    private fun label(text: String, size: Float = 14f, colour: Int = muted) = TextView(this).apply {
        this.text = text
        textSize = size
        setTextColor(colour)
        setPadding(dp(4), dp(10), dp(4), dp(4))
    }

    private fun field(hint: String, initial: String = ""): EditText = EditText(this).apply {
        this.hint = hint
        setText(initial)
        setSingleLine()
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        typeface = Typeface.MONOSPACE
        textSize = 15f
        gravity = Gravity.CENTER
        setTextColor(ink)
        setHintTextColor(muted)
        background = GradientDrawable().apply { cornerRadius = dp(10).toFloat(); setColor(panel) }
        setPadding(dp(6), dp(10), dp(6), dp(10))
    }

    private fun gridOf(rows: Int, cols: Int, headers: List<String>? = null, initial: List<String> = emptyList()): Pair<LinearLayout, List<EditText>> {
        val cells = mutableListOf<EditText>()
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        if (headers != null) box.addView(LinearLayout(this).apply {
            headers.forEach { h ->
                addView(TextView(context).apply { text = h; gravity = Gravity.CENTER; setTextColor(muted); textSize = 13f }, LinearLayout.LayoutParams(0, -2, 1f))
            }
        })
        repeat(rows) { r ->
            box.addView(LinearLayout(this).apply {
                repeat(cols) { c ->
                    val cell = field("0", initial.getOrElse(r * cols + c) { "" })
                    cells.add(cell)
                    addView(cell, LinearLayout.LayoutParams(0, -2, 1f).apply { setMargins(dp(3), dp(3), dp(3), dp(3)) })
                }
            })
        }
        return box to cells
    }

    private fun button(text: String, action: () -> Unit) = TextView(this).apply {
        this.text = text
        textSize = 15f
        gravity = Gravity.CENTER
        typeface = Typeface.DEFAULT_BOLD
        setTextColor(MaterialColors.getColor(context, com.google.android.material.R.attr.colorOnPrimary, Color.BLACK))
        background = GradientDrawable().apply { cornerRadius = dp(14).toFloat(); setColor(accent) }
        setPadding(dp(16), dp(12), dp(16), dp(12))
        setOnClickListener { action() }
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { setMargins(dp(3), dp(14), dp(3), dp(6)) }
    }

    private fun screen(): TextView = TextView(this).apply {
        typeface = Typeface.MONOSPACE
        textSize = 17f
        setTextColor(0xFF161C12.toInt())
        setPadding(dp(14), dp(12), dp(14), dp(12))
        background = GradientDrawable().apply { cornerRadius = dp(12).toFloat(); setColor(0xFFCBD3B8.toInt()) }
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { setMargins(dp(3), dp(8), dp(3), dp(8)) }
    }

    private val engine get() = CalcEngine().also { it.angle = angle() }

    /** Cells accept numbers or sums such as 1/3 or √2. */
    private fun num(e: EditText): Double {
        val t = e.text.toString().trim()
        if (t.isEmpty()) return 0.0
        return engine.evaluate(t.replace("^", "^"))
    }

    private fun show(into: TextView, lines: List<Pair<String, String>>) {
        into.text = lines.joinToString("\n") { (k, v) -> "${k.padEnd(5)} = $v" }
    }

    private fun fail(into: TextView, e: CalcError) { into.text = e.kind }

    private fun grid(m: Array<DoubleArray>) = m.joinToString("\n") { row -> row.joinToString("  ") { StatMath.format(it) } }

    // ------------------------------------------------------------------ STAT

    private fun stat(kind: String) {
        content.removeAllViews()
        title.text = "STAT  ·  $kind"
        val two = kind != "1-VAR"
        val useFreq = prefs.getBoolean("freq", false)
        val headers = (if (two) listOf("X", "Y") else listOf("X")) + (if (useFreq) listOf("FREQ") else emptyList())
        val cols = headers.size
        val rowsBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val cells = mutableListOf<List<EditText>>()
        val savedRows = (prefs.getString("stat.$kind.$cols", "") ?: "").split(";").filter { it.isNotEmpty() }.map { it.split("|") }
        fun addRow(values: List<String> = emptyList()) {
            val row = List(cols) { field(headers[it], values.getOrElse(it) { "" }) }
            cells.add(row)
            rowsBox.addView(LinearLayout(this).apply {
                row.forEach { addView(it, LinearLayout.LayoutParams(0, -2, 1f).apply { setMargins(dp(3), dp(3), dp(3), dp(3)) }) }
            })
        }
        content.addView(LinearLayout(this).apply {
            headers.forEach { h ->
                addView(TextView(context).apply { text = h; gravity = Gravity.CENTER; setTextColor(muted) }, LinearLayout.LayoutParams(0, -2, 1f))
            }
        })
        content.addView(rowsBox)
        if (savedRows.isEmpty()) repeat(5) { addRow() } else savedRows.forEach { addRow(it) }
        val out = screen()
        val estimate = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        content.addView(LinearLayout(this).apply {
            addView(button("+ Row") { if (cells.size < 80) addRow() }, LinearLayout.LayoutParams(0, -2, 1f))
            addView(button(if (useFreq) "FREQ column: on" else "FREQ column: off") {
                prefs.edit().putBoolean("freq", !useFreq).apply(); stat(kind)
            }, LinearLayout.LayoutParams(0, -2, 1f))
        })
        content.addView(button("=") {
            try {
                prefs.edit().putString("stat.$kind.$cols", cells.joinToString(";") { r -> r.joinToString("|") { it.text.toString() } }).apply()
                val used = cells.filter { r -> r.any { it.text.isNotBlank() } }
                if (used.isEmpty()) throw CalcError("Math ERROR")
                val xs = used.map { num(it[0]) }
                val ys = if (two) used.map { num(it[1]) } else emptyList()
                val fs = used.map { if (useFreq) num(it[cols - 1]) else 1.0 }
                if (fs.any { it < 0 || it != Math.rint(it) } && useFreq) throw CalcError("Math ERROR")
                val result = if (two) StatMath.twoVar(kind, xs, ys, fs) else StatMath.oneVar(xs, fs)
                show(out, result.lines)
                estimate.removeAllViews()
                val reg = result.regression
                if (reg != null) {
                    val ex = field("x"); val ey = field("y")
                    val res = screen()
                    estimate.addView(label("Estimate"))
                    estimate.addView(LinearLayout(this).apply {
                        addView(ex, LinearLayout.LayoutParams(0, -2, 1f).apply { setMargins(dp(3), 0, dp(3), 0) })
                        addView(ey, LinearLayout.LayoutParams(0, -2, 1f).apply { setMargins(dp(3), 0, dp(3), 0) })
                    })
                    estimate.addView(button("ŷ and x̂") {
                        try {
                            val lines = mutableListOf<String>()
                            if (ex.text.isNotBlank()) lines.add("ŷ = " + StatMath.format(reg.yHat(num(ex))))
                            if (ey.text.isNotBlank()) {
                                val xh = reg.xHat(num(ey))
                                if (xh.isEmpty()) lines.add("x̂ = Math ERROR") else xh.forEachIndexed { i, v -> lines.add((if (xh.size > 1) "x̂${i + 1}" else "x̂") + " = " + StatMath.format(v)) }
                            }
                            res.text = lines.joinToString("\n").ifEmpty { "Enter x or y" }
                        } catch (e: CalcError) { res.text = e.kind }
                    })
                    estimate.addView(res)
                }
            } catch (e: CalcError) { fail(out, e); estimate.removeAllViews() }
        })
        content.addView(out)
        content.addView(estimate)
    }

    // ------------------------------------------------------------------ EQN

    private fun eqn(kind: Int) {
        content.removeAllViews()
        val names = listOf("anX+bnY=cn", "anX+bnY+cnZ=dn", "aX²+bX+c=0", "aX³+bX²+cX+d=0")
        title.text = "EQN  ·  ${names[kind]}"
        val rows = when (kind) { 0 -> 2; 1 -> 3; else -> 1 }
        val cols = when (kind) { 0 -> 3; 1 -> 4; 2 -> 3; else -> 4 }
        val headers = listOf("a", "b", "c", "d").take(cols)
        val (box, cells) = gridOf(rows, cols, headers, saved("eqn.$kind", rows * cols))
        content.addView(box)
        val out = screen()
        content.addView(button("=") {
            try {
                prefs.edit().putString("eqn.$kind", cells.joinToString(",") { it.text.toString() }).apply()
                val v = cells.map { num(it) }
                val lines = when (kind) {
                    0 -> EqnMath.simultaneous(Array(2) { r -> DoubleArray(3) { v[r * 3 + it] } })
                    1 -> EqnMath.simultaneous(Array(3) { r -> DoubleArray(4) { v[r * 4 + it] } })
                    else -> EqnMath.polynomial(v.toDoubleArray())
                }
                show(out, lines)
            } catch (e: CalcError) { fail(out, e) }
        })
        content.addView(out)
    }

    // ------------------------------------------------------------------ MATRIX

    private val dims = mutableMapOf("A" to (2 to 2), "B" to (2 to 2), "C" to (2 to 2))
    private val matrixCells = mutableMapOf<String, List<EditText>>()

    private fun matrix() {
        content.removeAllViews()
        title.text = "MATRIX"
        listOf("A", "B", "C").forEach { n ->
            val d = (prefs.getString("mat.$n.dim", "2x2") ?: "2x2").split("x")
            dims[n] = (d[0].toIntOrNull() ?: 2) to (d.getOrNull(1)?.toIntOrNull() ?: 2)
            val (r, c) = dims[n]!!
            content.addView(LinearLayout(this).apply {
                gravity = Gravity.CENTER_VERTICAL
                addView(label("Mat$n  ${r}×${c}", 15f, ink), LinearLayout.LayoutParams(0, -2, 1f))
                addView(TextView(context).apply {
                    text = "Size"
                    setTextColor(accent)
                    setPadding(dp(12), dp(8), dp(12), dp(8))
                    setOnClickListener {
                        menuSheet("Mat$n size", (1..3).flatMap { rr -> (1..3).map { cc -> "$rr × $cc" to { remember(n); prefs.edit().putString("mat.$n.dim", "${rr}x$cc").apply(); matrix() } } })
                    }
                })
            })
            val (box, cells) = gridOf(r, c, null, saved("mat.$n", r * c))
            matrixCells[n] = cells
            content.addView(box)
        }
        val out = screen()
        fun read(n: String): Array<DoubleArray> {
            val (r, c) = dims[n]!!
            return Array(r) { i -> DoubleArray(c) { j -> num(matrixCells[n]!![i * c + j]) } }
        }
        fun run(label: String, op: () -> String) = button(label) {
            try { remember("A"); remember("B"); remember("C"); out.text = op() } catch (e: CalcError) { out.text = e.kind }
        }
        val ops = listOf<Pair<String, () -> String>>(
            "A + B" to { grid(MatMath.add(read("A"), read("B"), 1.0)) },
            "A − B" to { grid(MatMath.add(read("A"), read("B"), -1.0)) },
            "A × B" to { grid(MatMath.mul(read("A"), read("B"))) },
            "A × C" to { grid(MatMath.mul(read("A"), read("C"))) },
            "B × C" to { grid(MatMath.mul(read("B"), read("C"))) },
            "Det(A)" to { StatMath.format(MatMath.det(read("A"))) },
            "Det(B)" to { StatMath.format(MatMath.det(read("B"))) },
            "Det(C)" to { StatMath.format(MatMath.det(read("C"))) },
            "Trn(A)" to { grid(MatMath.trn(read("A"))) },
            "A⁻¹" to { grid(MatMath.inverse(read("A"))) },
            "B⁻¹" to { grid(MatMath.inverse(read("B"))) },
            "A²" to { grid(MatMath.mul(read("A"), read("A"))) },
            "A³" to { val a = read("A"); grid(MatMath.mul(MatMath.mul(a, a), a)) }
        )
        content.addView(button("Calculate…") {
            menuSheet("MATRIX", ops.map { (name, op) -> name to { remember("A"); remember("B"); remember("C"); try { out.text = op() } catch (e: CalcError) { out.text = e.kind } } })
        })
        content.addView(out)
    }

    private fun remember(n: String) {
        val cells = matrixCells[n] ?: return
        prefs.edit().putString("mat.$n", cells.joinToString(",") { it.text.toString() }).apply()
    }

    // ------------------------------------------------------------------ VECTOR

    private fun vector() {
        content.removeAllViews()
        title.text = "VECTOR"
        val cells = mutableMapOf<String, List<EditText>>()
        val size = mutableMapOf<String, Int>()
        listOf("A", "B", "C").forEach { n ->
            val d = prefs.getInt("vec.$n.dim", 3)
            size[n] = d
            content.addView(LinearLayout(this).apply {
                gravity = Gravity.CENTER_VERTICAL
                addView(label("Vct$n  ($d-dimensional)", 15f, ink), LinearLayout.LayoutParams(0, -2, 1f))
                addView(TextView(context).apply {
                    text = if (d == 3) "Make 2D" else "Make 3D"
                    setTextColor(accent)
                    setPadding(dp(12), dp(8), dp(12), dp(8))
                    setOnClickListener { prefs.edit().putInt("vec.$n.dim", if (d == 3) 2 else 3).apply(); vector() }
                })
            })
            val (box, c) = gridOf(1, d, null, saved("vec.$n", d))
            cells[n] = c
            content.addView(box)
        }
        val out = screen()
        fun read(n: String) = cells[n]!!.map { num(it) }
        fun same(a: List<Double>, b: List<Double>) { if (a.size != b.size) throw CalcError("Dimension ERROR") }
        fun text(v: List<Double>) = "(" + v.joinToString(", ") { StatMath.format(it) } + ")"
        fun dot(a: List<Double>, b: List<Double>): Double { same(a, b); return a.indices.sumOf { a[it] * b[it] } }
        fun norm(a: List<Double>) = sqrt(dot(a, a))
        val ops = listOf<Pair<String, () -> String>>(
            "A + B" to { val a = read("A"); val b = read("B"); same(a, b); text(a.indices.map { a[it] + b[it] }) },
            "A − B" to { val a = read("A"); val b = read("B"); same(a, b); text(a.indices.map { a[it] - b[it] }) },
            "A · B  (dot)" to { StatMath.format(dot(read("A"), read("B"))) },
            "A × B  (cross)" to {
                val a = read("A"); val b = read("B")
                if (a.size != 3 || b.size != 3) throw CalcError("Dimension ERROR")
                text(listOf(a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0]))
            },
            "Abs(A)" to { StatMath.format(norm(read("A"))) },
            "Abs(B)" to { StatMath.format(norm(read("B"))) },
            "Angle(A, B)" to {
                val a = read("A"); val b = read("B")
                val d = norm(a) * norm(b)
                if (d == 0.0) throw CalcError("Math ERROR")
                val rad = acos((dot(a, b) / d).coerceIn(-1.0, 1.0))
                val unit = when (angle()) { "RAD" -> rad; "GRAD" -> rad * 200 / Math.PI; else -> rad * 180 / Math.PI }
                StatMath.format(unit)
            },
            "Unit(A)" to { val a = read("A"); val n = norm(a); if (n == 0.0) throw CalcError("Math ERROR"); text(a.map { it / n }) },
            "A + C" to { val a = read("A"); val b = read("C"); same(a, b); text(a.indices.map { a[it] + b[it] }) },
            "A · C" to { StatMath.format(dot(read("A"), read("C"))) }
        )
        content.addView(button("Calculate…") {
            listOf("A", "B", "C").forEach { n -> prefs.edit().putString("vec.$n", cells[n]!!.joinToString(",") { it.text.toString() }).apply() }
            menuSheet("VECTOR", ops.map { (name, op) -> name to { try { out.text = op() } catch (e: CalcError) { out.text = e.kind } } })
        })
        content.addView(out)
    }

    // ------------------------------------------------------------------ TABLE

    private fun table() {
        content.removeAllViews()
        title.text = "TABLE"
        val f = field("f(X)  e.g. X²+1", prefs.getString("table.f", "") ?: "")
        val g = field("g(X)  (optional)", prefs.getString("table.g", "") ?: "")
        val start = field("Start", prefs.getString("table.start", "1") ?: "1")
        val end = field("End", prefs.getString("table.end", "5") ?: "5")
        val step = field("Step", prefs.getString("table.step", "1") ?: "1")
        content.addView(label("f(X) ="))
        content.addView(f)
        content.addView(label("g(X) ="))
        content.addView(g)
        content.addView(LinearLayout(this).apply {
            listOf("Start" to start, "End" to end, "Step" to step).forEach { (name, view) ->
                addView(LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    addView(label(name)); addView(view)
                }, LinearLayout.LayoutParams(0, -2, 1f).apply { setMargins(dp(3), 0, dp(3), 0) })
            }
        })
        val out = screen()
        content.addView(button("=") {
            try {
                prefs.edit().putString("table.f", f.text.toString()).putString("table.g", g.text.toString())
                    .putString("table.start", start.text.toString()).putString("table.end", end.text.toString()).putString("table.step", step.text.toString()).apply()
                if (f.text.isBlank()) throw CalcError("Syntax ERROR")
                val a = num(start); val b = num(end); val s = num(step)
                if (s == 0.0 || (b - a) / s < 0) throw CalcError("Math ERROR")
                val count = ((b - a) / s + 1e-9).toInt() + 1
                if (count > 45) throw CalcError("Too many rows (max 45)")
                val useG = g.text.isNotBlank()
                val lines = StringBuilder()
                val e = engine
                val head = "X".padEnd(10) + "f(X)".padEnd(14) + (if (useG) "g(X)" else "")
                lines.append(head).append('\n')
                for (i in 0 until count) {
                    val x = a + i * s
                    e.vars['X'] = x
                    val fx = try { StatMath.format(e.evaluate(f.text.toString())) } catch (er: CalcError) { er.kind }
                    val gx = if (useG) try { StatMath.format(e.evaluate(g.text.toString())) } catch (er: CalcError) { er.kind } else ""
                    lines.append(StatMath.format(x).padEnd(10)).append(fx.padEnd(14)).append(gx).append('\n')
                }
                out.text = lines.toString().trimEnd()
                out.textSize = 14f
            } catch (e: CalcError) { out.text = e.kind }
        })
        content.addView(out)
    }
}