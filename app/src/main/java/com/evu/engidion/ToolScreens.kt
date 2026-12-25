package com.evu.engidion

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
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
import kotlin.math.*

private fun Context.pal(attr: Int, fallback: Int) = MaterialColors.getColor(this, attr, fallback)
private fun Context.px(v: Int) = (v * resources.displayMetrics.density).toInt()

/** Shared look for the calculator tool screens. */
private class ToolLook(val c: Context) {
    val ink = c.pal(com.google.android.material.R.attr.colorOnSurface, Color.WHITE)
    val muted = c.pal(com.google.android.material.R.attr.colorOnSurfaceVariant, Color.GRAY)
    val panel = c.pal(com.google.android.material.R.attr.colorSurfaceContainerHigh, Color.DKGRAY)
    val accent = c.pal(androidx.appcompat.R.attr.colorPrimary, Color.GREEN)
    val onAccent = c.pal(com.google.android.material.R.attr.colorOnPrimary, Color.BLACK)
    val error = c.pal(androidx.appcompat.R.attr.colorError, Color.RED)
    fun dp(v: Int) = c.px(v)

    fun header(title: String, onBack: () -> Unit): LinearLayout = LinearLayout(c).apply {
        gravity = Gravity.CENTER_VERTICAL
        addView(ImageView(c).apply {
            setImageResource(R.drawable.ic_back)
            setColorFilter(ink)
            setPadding(dp(12), dp(12), dp(12), dp(12))
            setOnClickListener { onBack() }
        }, LinearLayout.LayoutParams(dp(48), dp(48)))
        addView(TextView(c).apply {
            text = title
            textSize = 22f
            typeface = Typeface.SERIF
            setTextColor(ink)
            setPadding(dp(8), 0, 0, 0)
        })
    }

    fun rippleCard(radius: Int = 20, fill: Int = panel) = RippleDrawable(
        ColorStateList.valueOf((accent and 0x00FFFFFF) or 0x33000000),
        GradientDrawable().apply { cornerRadius = dp(radius).toFloat(); setColor(fill) }, null
    )

    fun scroll(column: LinearLayout) = ScrollView(c).apply {
        isVerticalScrollBarEnabled = false
        isFillViewport = true
        addView(column)
        padForSystemBars()
    }

    fun button(text: String, onClick: () -> Unit) = TextView(c).apply {
        this.text = text
        textSize = 16f
        gravity = Gravity.CENTER
        setTextColor(onAccent)
        background = rippleCard(28, accent)
        setPadding(dp(20), dp(14), dp(20), dp(14))
        isClickable = true
        setOnClickListener { onClick() }
    }
}

/** The list of tools in one group. */
class ToolsActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val group = intent.getStringExtra("group") ?: "advanced"
        val look = ToolLook(this)
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(look.dp(16), 0, look.dp(16), look.dp(24))
        }
        column.addView(look.header(if (group == "meter") "Multimeter and circuits" else "Advanced calculator") { finish() }, LinearLayout.LayoutParams(-1, look.dp(64)))
        ToolBox.group(group).forEach { tool ->
            column.addView(LinearLayout(this).apply {
                gravity = Gravity.CENTER_VERTICAL
                setPadding(look.dp(16), look.dp(14), look.dp(16), look.dp(14))
                background = look.rippleCard()
                isClickable = true
                addView(ImageView(context).apply {
                    setImageDrawable(LineIcon(tool.icon, look.accent))
                    background = GradientDrawable().apply { cornerRadius = look.dp(12).toFloat(); setColor((look.accent and 0x00FFFFFF) or 0x22000000) }
                    setPadding(look.dp(10), look.dp(10), look.dp(10), look.dp(10))
                }, LinearLayout.LayoutParams(look.dp(44), look.dp(44)).apply { marginEnd = look.dp(14) })
                addView(LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    addView(TextView(context).apply { text = tool.title; textSize = 17f; typeface = Typeface.SERIF; setTextColor(look.ink) })
                    addView(TextView(context).apply { text = tool.note; textSize = 13f; setTextColor(look.muted) })
                }, LinearLayout.LayoutParams(0, -2, 1f))
                setOnClickListener { startActivity(android.content.Intent(context, ToolActivity::class.java).putExtra("id", tool.id)) }
            }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = look.dp(10) })
        }
        setContentView(look.scroll(column))
    }
}

/** A line graph of points; gaps where the function is not defined. */
private class GraphView(context: Context, val look: ToolLook) : View(context) {
    var points: List<Pair<Double, Double>> = emptyList()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun onDraw(canvas: Canvas) {
        val ys = points.map { it.second }.filter { it.isFinite() }
        if (points.size < 2 || ys.isEmpty()) return
        val d = resources.displayMetrics.density
        val x0 = points.first().first
        val x1 = points.last().first
        var lo = ys.min()
        var hi = ys.max()
        if (hi - lo < 1e-9) { lo -= 1; hi += 1 }
        // Wild functions: keep the picture readable
        val sorted = ys.sorted()
        val cLo = sorted[(sorted.size * 0.02).toInt()]
        val cHi = sorted[(sorted.size * 0.98).toInt().coerceAtMost(sorted.size - 1)]
        if (hi - lo > 50 * max(1e-9, cHi - cLo)) { lo = cLo; hi = cHi }
        val pad = (hi - lo) * 0.08
        lo -= pad; hi += pad
        val w = width.toFloat()
        val h = height.toFloat()
        fun px(x: Double) = ((x - x0) / (x1 - x0) * w).toFloat()
        fun py(y: Double) = (h - (y - lo) / (hi - lo) * h).toFloat()
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1 * d
        paint.color = (look.muted and 0x00FFFFFF) or 0x44000000
        for (i in 1..3) { canvas.drawLine(0f, h * i / 4, w, h * i / 4, paint); canvas.drawLine(w * i / 4, 0f, w * i / 4, h, paint) }
        paint.color = look.muted
        if (lo < 0 && hi > 0) canvas.drawLine(0f, py(0.0), w, py(0.0), paint)
        if (x0 < 0 && x1 > 0) canvas.drawLine(px(0.0), 0f, px(0.0), h, paint)
        paint.color = look.accent
        paint.strokeWidth = 2.5f * d
        paint.strokeJoin = Paint.Join.ROUND
        val path = Path()
        var pen = false
        var prev = 0.0
        for ((x, y) in points) {
            if (!y.isFinite() || y < lo - (hi - lo) || y > hi + (hi - lo) || (pen && abs(y - prev) > (hi - lo) * 1.5)) { pen = false; prev = y; continue }
            if (pen) path.lineTo(px(x), py(y)) else path.moveTo(px(x), py(y))
            pen = true
            prev = y
        }
        canvas.drawPath(path, paint)
    }
}

/** One tool: fill in the boxes, tap Work out. */
class ToolActivity : AppCompatActivity() {
    private lateinit var tool: Tool
    private val values = mutableListOf<String>()
    private val boxes = mutableMapOf<Int, EditText>()
    private lateinit var result: TextView
    private var graph: GraphView? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        tool = ToolBox.byId(intent.getStringExtra("id") ?: "quadratic")
        val look = ToolLook(this)
        tool.fields.forEach { values.add(it.default) }
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(look.dp(16), 0, look.dp(16), look.dp(32))
        }
        column.addView(look.header(tool.title) { finish() }, LinearLayout.LayoutParams(-1, look.dp(64)))
        column.addView(TextView(this).apply {
            text = tool.note
            textSize = 14f
            setTextColor(look.muted)
            setPadding(look.dp(8), 0, 0, look.dp(14))
        })
        tool.fields.forEachIndexed { index, field ->
            column.addView(TextView(this).apply {
                text = field.label
                textSize = 13f
                setTextColor(look.muted)
                setPadding(look.dp(6), look.dp(8), 0, look.dp(4))
            })
            if (field.choices != null) {
                val shown = TextView(this).apply {
                    text = values[index]
                    textSize = 17f
                    setTextColor(look.ink)
                    setPadding(look.dp(16), look.dp(14), look.dp(16), look.dp(14))
                    background = look.rippleCard(14)
                    isClickable = true
                }
                shown.setOnClickListener {
                    menuSheet(field.label, field.choices.map { choice -> choice to { values[index] = choice; shown.text = choice; work() } },
                        current = values[index], icon = { Icons.DOT })
                }
                column.addView(shown, LinearLayout.LayoutParams(-1, -2))
            } else {
                val box = EditText(this).apply {
                    setText(field.default)
                    hint = field.hint
                    noCommands()
                    textSize = 17f
                    setTextColor(look.ink)
                    setHintTextColor((look.muted and 0x00FFFFFF) or 0x88000000.toInt())
                    background = GradientDrawable().apply { cornerRadius = look.dp(14).toFloat(); setColor(look.panel) }
                    setPadding(look.dp(16), look.dp(12), look.dp(16), look.dp(12))
                    inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS or
                            (if (field.multiline) InputType.TYPE_TEXT_FLAG_MULTI_LINE else 0)
                    if (field.multiline) minLines = 2 else setSingleLine()
                    imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_DONE
                    setOnEditorActionListener { _, _, _ -> work(); false }
                }
                boxes[index] = box
                column.addView(box, LinearLayout.LayoutParams(-1, -2))
            }
        }
        column.addView(look.button("Work it out") { work() }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = look.dp(18) })
        if (tool.plot != null) {
            graph = GraphView(this, look)
            column.addView(graph, LinearLayout.LayoutParams(-1, look.dp(240)).apply { topMargin = look.dp(16) }.also { })
            graph!!.background = GradientDrawable().apply { cornerRadius = look.dp(16).toFloat(); setColor(look.panel) }
        }
        result = TextView(this).apply {
            textSize = 18f
            typeface = Typeface.MONOSPACE
            setTextColor(look.ink)
            setTextIsSelectable(true)
            setPadding(look.dp(18), look.dp(16), look.dp(18), look.dp(16))
            background = GradientDrawable().apply { cornerRadius = look.dp(16).toFloat(); setColor(look.panel) }
            visibility = View.GONE
        }
        column.addView(result, LinearLayout.LayoutParams(-1, -2).apply { topMargin = look.dp(16) })
        column.addView(TextView(this).apply {
            text = "Copy answer"
            textSize = 14f
            setTextColor(look.accent)
            setPadding(look.dp(8), look.dp(12), look.dp(8), look.dp(12))
            setOnClickListener {
                (getSystemService(CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("answer", result.text))
                toast("Copied")
            }
        })
        setContentView(look.scroll(column))
        work(quiet = true)
    }

    private fun work(quiet: Boolean = false) {
        val look = ToolLook(this)
        boxes.forEach { (i, box) -> values[i] = box.text.toString() }
        try {
            val answer = tool.run(values)
            graph?.let { g -> g.points = tool.plot!!(values); g.invalidate() }
            result.setTextColor(look.ink)
            result.text = answer
            result.visibility = View.VISIBLE
        } catch (e: ToolError) {
            if (quiet) return
            result.setTextColor(look.error)
            result.text = e.message
            result.visibility = View.VISIBLE
        } catch (e: Exception) {
            if (quiet) return
            result.setTextColor(look.error)
            result.text = "Something in the numbers does not work out"
            result.visibility = View.VISIBLE
        }
    }
}

/** The signal on the screen, drawn like a bench oscilloscope. */
private class ScopeView(context: Context, val look: ToolLook) : View(context) {
    var wave = "Sine"
    var amplitude = 2.0     // volts, peak
    var frequency = 1000.0  // hertz
    var offset = 0.0
    var timeDiv = 0.0005    // seconds per division
    var voltDiv = 1.0       // volts per division
    var running = true
    private var phase = 0.0
    private var last = 0L
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    fun value(t: Double): Double {
        val x = (t * frequency + phase) % 1.0
        val u = if (x < 0) x + 1 else x
        val unit = when (wave) {
            "Square" -> if (u < 0.5) 1.0 else -1.0
            "Triangle" -> if (u < 0.5) 4 * u - 1 else 3 - 4 * u
            "Sawtooth" -> 2 * u - 1
            else -> sin(2 * PI * u)
        }
        return offset + amplitude * unit
    }

    override fun onDraw(canvas: Canvas) {
        val d = resources.displayMetrics.density
        val w = width.toFloat()
        val h = height.toFloat()
        val screen = Color.parseColor("#0B1410")
        val rect = RectF(0f, 0f, w, h)
        paint.style = Paint.Style.FILL
        paint.color = screen
        canvas.drawRoundRect(rect, 16 * d, 16 * d, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1 * d
        paint.color = Color.parseColor("#2A4A3A")
        for (i in 1 until 10) canvas.drawLine(w * i / 10, 0f, w * i / 10, h, paint)
        for (i in 1 until 8) canvas.drawLine(0f, h * i / 8, w, h * i / 8, paint)
        paint.color = Color.parseColor("#3F7A5E")
        canvas.drawLine(0f, h / 2, w, h / 2, paint)
        canvas.drawLine(w / 2, 0f, w / 2, h, paint)
        paint.color = Color.parseColor("#4CFFA8")
        paint.strokeWidth = 2.5f * d
        paint.strokeJoin = Paint.Join.ROUND
        val path = Path()
        val steps = max(300, (w / (2 * d)).toInt())
        for (i in 0..steps) {
            val t = (i.toDouble() / steps - 0.5) * 10 * timeDiv
            val v = value(t)
            val y = (h / 2 - v / voltDiv * (h / 8)).toFloat().coerceIn(-h, 2 * h)
            val x = w * i / steps
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        canvas.save()
        canvas.clipRect(rect)
        canvas.drawPath(path, paint)
        canvas.restore()
        if (running) {
            val now = System.nanoTime()
            if (last != 0L) phase = (phase + (now - last) / 1e9 * 0.25) % 1.0
            last = now
            postInvalidateOnAnimation()
        } else last = 0L
    }
}

class ScopeActivity : AppCompatActivity() {
    private lateinit var scope: ScopeView
    private lateinit var readout: TextView
    private val refreshers = mutableListOf<() -> Unit>()
    private val steps = run {
        val list = mutableListOf<Double>()
        for (e in -9..6) for (m in listOf(1.0, 2.0, 5.0)) list.add(m * 10.0.pow(e))
        list
    }

    private fun nearest(value: Double) = steps.indices.minByOrNull { abs(ln(steps[it] / value)) }!!

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val look = ToolLook(this)
        scope = ScopeView(this, look)
        readout = TextView(this).apply { textSize = 13f; typeface = Typeface.MONOSPACE; setTextColor(look.ink) }
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(look.dp(16), 0, look.dp(16), look.dp(24))
        }
        column.addView(look.header("Oscilloscope") { finish() }, LinearLayout.LayoutParams(-1, look.dp(64)))
        column.addView(scope, LinearLayout.LayoutParams(-1, look.dp(260)))
        column.addView(readout, LinearLayout.LayoutParams(-1, -2).apply { topMargin = look.dp(10); bottomMargin = look.dp(10) })

        fun stepper(label: String, get: () -> Double, set: (Double) -> Unit, unit: String) {
            val shown = TextView(this).apply { textSize = 16f; setTextColor(look.ink); gravity = Gravity.CENTER }
            fun refresh() { shown.text = eng(get(), unit) }
            fun move(dir: Int) { set(steps[(nearest(get()) + dir).coerceIn(0, steps.size - 1)]); refresh(); update() }
            fun round(text: String, onClick: () -> Unit) = TextView(this).apply {
                this.text = text; textSize = 20f; gravity = Gravity.CENTER; setTextColor(look.accent)
                background = look.rippleCard(14); isClickable = true; setOnClickListener { onClick() }
            }
            refresh()
            refreshers.add { refresh() }
            column.addView(LinearLayout(this).apply {
                gravity = Gravity.CENTER_VERTICAL
                addView(TextView(context).apply { text = label; textSize = 14f; setTextColor(look.muted) }, LinearLayout.LayoutParams(look.dp(110), -2))
                addView(round("−") { move(-1) }, LinearLayout.LayoutParams(look.dp(52), look.dp(44)))
                addView(shown, LinearLayout.LayoutParams(0, -2, 1f))
                addView(round("+") { move(1) }, LinearLayout.LayoutParams(look.dp(52), look.dp(44)))
            }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = look.dp(8) })
        }
        stepper("Amplitude (peak)", { scope.amplitude }, { scope.amplitude = it }, "V")
        stepper("Frequency", { scope.frequency }, { scope.frequency = it }, "Hz")
        stepper("Time per div", { scope.timeDiv }, { scope.timeDiv = it }, "s")
        stepper("Volts per div", { scope.voltDiv }, { scope.voltDiv = it }, "V")

        val waveRow = TextView(this).apply {
            text = "Wave   ${scope.wave}"
            textSize = 16f
            setTextColor(look.ink)
            setPadding(look.dp(16), look.dp(14), look.dp(16), look.dp(14))
            background = look.rippleCard(14)
            isClickable = true
        }
        waveRow.setOnClickListener {
            menuSheet("Wave shape", listOf("Sine", "Square", "Triangle", "Sawtooth").map { name ->
                name to { scope.wave = name; waveRow.text = "Wave   $name"; update() }
            }, current = scope.wave, icon = { Icons.WAVE })
        }
        column.addView(waveRow, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = look.dp(8) })
        val offsetRow = TextView(this).apply {
            text = "Offset   0 V"
            textSize = 16f
            setTextColor(look.ink)
            setPadding(look.dp(16), look.dp(14), look.dp(16), look.dp(14))
            background = look.rippleCard(14)
            isClickable = true
        }
        offsetRow.setOnClickListener {
            askText("DC offset in volts", "e.g. 1.5") { text ->
                val v = text.trim().toDoubleOrNull()
                if (v == null) toast("Enter a number") else { scope.offset = v; offsetRow.text = "Offset   ${eng(v, "V")}"; update() }
            }
        }
        column.addView(offsetRow, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = look.dp(12) })

        val buttons = LinearLayout(this)
        val run = look.button("Stop") {}
        run.setOnClickListener {
            scope.running = !scope.running
            run.text = if (scope.running) "Stop" else "Run"
            scope.invalidate()
        }
        val auto = look.button("Auto set") {
            // Show about three cycles and fit the height
            scope.timeDiv = steps[nearest(3 / scope.frequency / 10)]
            scope.voltDiv = steps[nearest(max(1e-9, (abs(scope.offset) + scope.amplitude) / 3))]
            update()
        }
        buttons.addView(run, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = look.dp(8) })
        buttons.addView(auto, LinearLayout.LayoutParams(0, -2, 1f))
        column.addView(buttons, LinearLayout.LayoutParams(-1, -2))
        setContentView(look.scroll(column))
        update()
    }

    private fun update() {
        refreshers.forEach { it() }
        val a = scope.amplitude
        val f = scope.frequency
        val vrms = when (scope.wave) {
            "Square" -> a
            "Sine" -> a / sqrt(2.0)
            else -> a / sqrt(3.0)
        }
        val rms = sqrt(scope.offset * scope.offset + vrms * vrms)
        readout.text = "Vpk ${eng(a, "V")}   Vpp ${eng(2 * a, "V")}\n" +
                "Vrms ${eng(rms, "V")}   Vavg ${eng(scope.offset, "V")}\n" +
                "f ${eng(f, "Hz")}   T ${eng(1 / f, "s")}"
        scope.invalidate()
    }
}