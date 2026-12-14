package com.evu.engidion

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Bundle
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.animation.OvershootInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.widget.TextViewCompat
import com.google.android.material.color.MaterialColors

/** The calculators on offer. More are added here and show up in the chooser. */
object Calculators {
    class Kind(val id: String, val title: String, val note: String, val icon: String)

    const val CALCES = "advanced.scientific.calculator.calc991.plus"

    val ALL = listOf(
        Kind("scientific", "Scientific", "Like a Casio fx-991ES PLUS: fractions, trig, logs, powers, memory", Icons.SIGMA),
        Kind("basic", "Basic", "Everyday sums with a live answer as you type", Icons.PLUS),
        Kind("advanced", "Advanced", "Equations, matrices, statistics, bases, complex numbers, calculus, graphs, units", Icons.CHIP),
        Kind("meter", "Multimeter and circuits", "Ohm's law, resistor colours, dividers, RC, LED resistors", Icons.BOLT),
        Kind("scope", "Oscilloscope", "Draw a signal and read its peak, RMS and frequency", Icons.WAVE),
        Kind("calces", "CalcES app", "Open the CalcES calculator on this phone, or get it", Icons.CALC)
    )

    fun open(context: Context, id: String) {
        when (id) {
            "advanced", "meter" -> context.startActivity(Intent(context, ToolsActivity::class.java).putExtra("group", id))
            "scope" -> context.startActivity(Intent(context, ScopeActivity::class.java))
            "calces" -> openCalcEs(context)
            "apps" -> context.startActivity(Intent(context, MyAppsActivity::class.java))
            "scientific" -> context.startActivity(Intent(context, CasioActivity::class.java))
            else -> context.startActivity(Intent(context, CalculatorActivity::class.java).putExtra("type", id))
        }
    }

    private fun openCalcEs(context: Context) {
        val launch = context.packageManager.getLaunchIntentForPackage(CALCES)
        if (launch != null) {
            context.startActivity(launch)
            return
        }
        context.menuSheet("CalcES is not installed", listOf<Pair<String, () -> Unit>>(
            "Install from Play Store" to {
                try {
                    context.startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse("market://details?id=$CALCES")))
                } catch (e: Exception) { browser(context) }
            },
            "Open in browser" to { browser(context) }
        ), icon = { if (it == 0) Icons.MOVE_IN else Icons.GLOBE })
    }

    private fun browser(context: Context) {
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://play.google.com/store/apps/details?id=$CALCES")))
        } catch (e: Exception) { context.toast("No browser found") }
    }
}

private fun Context.themeColor(attr: Int, fallback: Int) = MaterialColors.getColor(this, attr, fallback)

/** Pick which calculator to use. */
class CalculatorHubActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val density = resources.displayMetrics.density
        fun dp(v: Int) = (v * density).toInt()
        val ink = themeColor(com.google.android.material.R.attr.colorOnSurface, Color.WHITE)
        val muted = themeColor(com.google.android.material.R.attr.colorOnSurfaceVariant, Color.GRAY)
        val panel = themeColor(com.google.android.material.R.attr.colorSurfaceContainerHigh, Color.DKGRAY)
        val accent = themeColor(androidx.appcompat.R.attr.colorPrimary, Color.GREEN)

        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), 0, dp(16), dp(24))
        }
        column.addView(LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(ImageView(context).apply {
                setImageResource(R.drawable.ic_back)
                setColorFilter(ink)
                setPadding(dp(12), dp(12), dp(12), dp(12))
                setOnClickListener { finish() }
            }, LinearLayout.LayoutParams(dp(48), dp(48)))
            addView(TextView(context).apply {
                text = "Calculators"
                textSize = 22f
                typeface = android.graphics.Typeface.SERIF
                setTextColor(ink)
                setPadding(dp(8), 0, 0, 0)
            })
        }, LinearLayout.LayoutParams(-1, dp(64)))
        column.addView(TextView(this).apply {
            text = "Choose the one that suits the job"
            textSize = 14f
            setTextColor(muted)
            setPadding(dp(8), dp(4), 0, dp(16))
        })
        Calculators.ALL.forEach { kind ->
            column.addView(LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(18), dp(18), dp(18), dp(18))
                background = RippleDrawable(
                    ColorStateList.valueOf((accent and 0x00FFFFFF) or 0x33000000),
                    GradientDrawable().apply {
                        cornerRadius = dp(20).toFloat()
                        setColor(panel)
                    }, null
                )
                isClickable = true
                isFocusable = true
                addView(ImageView(context).apply {
                    setImageDrawable(LineIcon(kind.icon, accent))
                    background = GradientDrawable().apply {
                        cornerRadius = dp(14).toFloat()
                        setColor((accent and 0x00FFFFFF) or 0x22000000)
                    }
                    setPadding(dp(12), dp(12), dp(12), dp(12))
                }, LinearLayout.LayoutParams(dp(52), dp(52)).apply { marginEnd = dp(16) })
                addView(LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    addView(TextView(context).apply {
                        text = kind.title
                        textSize = 18f
                        typeface = android.graphics.Typeface.SERIF
                        setTextColor(ink)
                    })
                    addView(TextView(context).apply {
                        text = kind.note
                        textSize = 13f
                        setTextColor(muted)
                    })
                }, LinearLayout.LayoutParams(0, -2, 1f))
                setOnClickListener { Calculators.open(this@CalculatorHubActivity, kind.id) }
            }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12) })
        }
        setContentView(android.widget.ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            addView(column)
            padForSystemBars()
        })
    }
}

/** One key of the keypad and what it does on its own, after SHIFT and after ALPHA. */
private class Key(
    val main: String,
    val shift: String? = null,
    val alpha: String? = null,
    val kind: Int = FN,
    val sticky: Boolean = false,
    val tap: () -> Unit,
    val shiftTap: (() -> Unit)? = null,
    val alphaTap: (() -> Unit)? = null
) {
    companion object {
        const val FN = 0
        const val DIGIT = 1
        const val ACCENT = 2
        const val DANGER = 3
        const val MODIFIER = 4
    }
}

private class KeyView(val key: Key, val root: FrameLayout, val main: TextView)

class CalculatorActivity : AppCompatActivity() {

    private val engine = CalcEngine()
    private lateinit var type: String
    private val scientific get() = type == "scientific"

    private val expr = StringBuilder()
    private var cursor = 0
    private var shift = false
    private var alpha = false
    private var hyp = false
    private var storing = false
    private var fresh = false
    private var result: Double? = null
    private var resultText = ""
    private var preview = ""
    private var asFraction = false
    private var displayMode = "NORM"
    private var displayDigits = 2
    private val history = mutableListOf<String>()

    private lateinit var exprView: TextView
    private lateinit var resultView: TextView
    private lateinit var statusView: TextView
    private val keyViews = mutableListOf<KeyView>()

    private val prefs get() = getSharedPreferences("calc", MODE_PRIVATE)

    private val ink get() = themeColor(com.google.android.material.R.attr.colorOnSurface, Color.WHITE)
    private val muted get() = themeColor(com.google.android.material.R.attr.colorOnSurfaceVariant, Color.GRAY)
    private val accent get() = themeColor(androidx.appcompat.R.attr.colorPrimary, Color.GREEN)
    private val onAccent get() = themeColor(com.google.android.material.R.attr.colorOnPrimary, Color.BLACK)
    private val error get() = themeColor(androidx.appcompat.R.attr.colorError, Color.RED)
    private val panel get() = themeColor(com.google.android.material.R.attr.colorSurfaceContainerHigh, Color.DKGRAY)
    private val panelHigh get() = themeColor(com.google.android.material.R.attr.colorSurfaceContainerHighest, Color.GRAY)
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    // ------------------------------------------------------------------ building the screen

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        type = intent.getStringExtra("type") ?: "scientific"
        engine.percentOfBase = !scientific
        restore()

        exprView = TextView(this).apply {
            setTextColor(ink)
            gravity = Gravity.START or Gravity.BOTTOM
            maxLines = 3
            textSize = if (scientific) 24f else 32f
        }
        resultView = TextView(this).apply {
            setTextColor(ink)
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
            maxLines = 1
            typeface = android.graphics.Typeface.SERIF
        }
        TextViewCompat.setAutoSizeTextTypeUniformWithConfiguration(
            resultView, 22, if (scientific) 40 else 48, 2, android.util.TypedValue.COMPLEX_UNIT_SP
        )
        statusView = TextView(this).apply {
            textSize = 11f
            setTextColor(muted)
            setPadding(dp(4), dp(6), dp(4), dp(6))
            setOnClickListener { cycleAngle() }
        }

        val display = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(12), dp(18), dp(12))
            background = GradientDrawable().apply {
                cornerRadius = dp(22).toFloat()
                setColor(panel)
            }
            addView(exprView, LinearLayout.LayoutParams(-1, 0, 1f))
            addView(resultView, LinearLayout.LayoutParams(-1, dp(if (scientific) 52 else 64)))
        }

        val bar = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(ImageView(context).apply {
                setImageResource(R.drawable.ic_back)
                setColorFilter(ink)
                setPadding(dp(12), dp(12), dp(12), dp(12))
                setOnClickListener { finish() }
            }, LinearLayout.LayoutParams(dp(48), dp(48)))
            addView(TextView(context).apply {
                text = if (scientific) "Scientific" else "Basic"
                textSize = 20f
                typeface = android.graphics.Typeface.SERIF
                setTextColor(ink)
            }, LinearLayout.LayoutParams(0, -2, 1f))
            addView(TextView(context).apply {
                text = "⋮"
                textSize = 24f
                gravity = Gravity.CENTER
                setTextColor(ink)
                setOnClickListener { menu() }
            }, LinearLayout.LayoutParams(dp(48), dp(48)))
        }

        val keypad = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val rows = if (scientific) scientificRows() else basicRows()
            rows.forEach { row ->
                addView(LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    row.forEach { key ->
                        val view = keyView(key)
                        keyViews.add(view)
                        addView(view.root, LinearLayout.LayoutParams(0, -1, 1f).apply {
                            setMargins(dp(3), dp(3), dp(3), dp(3))
                        })
                    }
                }, LinearLayout.LayoutParams(-1, 0, 1f))
            }
        }

        val landscape = resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
        val root = LinearLayout(this)
        if (landscape) {
            root.orientation = LinearLayout.HORIZONTAL
            root.setPadding(dp(12), 0, dp(12), dp(8))
            root.addView(LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                addView(bar)
                addView(display, LinearLayout.LayoutParams(-1, 0, 1f))
                addView(statusView)
            }, LinearLayout.LayoutParams(0, -1, 1f).apply { marginEnd = dp(8) })
            root.addView(keypad, LinearLayout.LayoutParams(0, -1, 1.5f))
        } else {
            root.orientation = LinearLayout.VERTICAL
            root.setPadding(dp(12), 0, dp(12), dp(12))
            root.addView(bar, LinearLayout.LayoutParams(-1, dp(56)))
            root.addView(display, LinearLayout.LayoutParams(-1, 0, if (scientific) 0.9f else 1.3f))
            root.addView(statusView)
            root.addView(keypad, LinearLayout.LayoutParams(-1, 0, if (scientific) 2.6f else 2.2f))
        }
        setContentView(root)
        root.padForSystemBars()
        live()
        refresh()
    }

    private fun keyView(key: Key): KeyView {
        val fill = when (key.kind) {
            Key.DIGIT -> panelHigh
            Key.ACCENT -> accent
            Key.DANGER -> (error and 0x00FFFFFF) or 0x55000000
            Key.MODIFIER -> (accent and 0x00FFFFFF) or 0x33000000
            else -> panel
        }
        val textColor = if (key.kind == Key.ACCENT) onAccent else ink
        val main = TextView(this).apply {
            text = key.main
            gravity = Gravity.CENTER
            setTextColor(textColor)
            textSize = if (key.kind == Key.DIGIT) 22f else if (scientific) 15f else 22f
            maxLines = 1
        }
        val root = FrameLayout(this).apply {
            background = RippleDrawable(
                ColorStateList.valueOf((ink and 0x00FFFFFF) or 0x33000000),
                GradientDrawable().apply {
                    cornerRadius = dp(14).toFloat()
                    setColor(fill)
                }, null
            )
            isClickable = true
            isFocusable = true
            addView(main, FrameLayout.LayoutParams(-1, -1))
            if (scientific) {
                key.shift?.let {
                    addView(TextView(context).apply {
                        text = it
                        textSize = 9f
                        setTextColor(0xFFE6B450.toInt())
                        setPadding(dp(6), dp(3), 0, 0)
                    }, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.START))
                }
                key.alpha?.let {
                    addView(TextView(context).apply {
                        text = it
                        textSize = 9f
                        setTextColor(0xFFC792EA.toInt())
                        setPadding(0, dp(3), dp(6), 0)
                    }, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.END))
                }
            }
            setOnClickListener { press(key) }
            setOnTouchListener { v, event ->
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> v.animate().scaleX(0.94f).scaleY(0.94f).setDuration(80).start()
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL ->
                        v.animate().scaleX(1f).scaleY(1f).setDuration(200)
                            .setInterpolator(OvershootInterpolator(2f)).start()
                }
                false
            }
        }
        return KeyView(key, root, main)
    }

    // ------------------------------------------------------------------ the keys

    private fun digit(d: String) = Key(d, kind = Key.DIGIT, tap = { put(d) })

    private fun op(label: String, shiftLabel: String? = null, shiftText: String? = null, text: String = label) =
        Key(label, shiftLabel, kind = Key.FN, tap = { put(text) }, shiftTap = shiftText?.let { t -> { put(t) } })

    private fun letter(l: String) = { typeLetter(l) }

    private fun trig(name: String, alphaLetter: String? = null) = Key(
        name, "$name⁻¹", alphaLetter,
        tap = { put(name + (if (hyp) "h(" else "(")); hyp = false },
        shiftTap = { put(name + (if (hyp) "h" else "") + "⁻¹("); hyp = false },
        alphaTap = alphaLetter?.let { letter(it) }
    )

    private fun scientificRows(): List<List<Key>> = listOf(
        listOf(
            Key("SHIFT", kind = Key.MODIFIER, sticky = true, tap = { shift = !shift; if (shift) alpha = false }),
            Key("ALPHA", kind = Key.MODIFIER, sticky = true, tap = { alpha = !alpha; if (alpha) shift = false }),
            Key("◀", tap = { move(-1) }),
            Key("▶", tap = { move(1) }),
            Key("MODE", tap = { settings() })
        ),
        listOf(
            op("x⁻¹", "x!", "!", "⁻¹"), op("x²", "x³", "³", "²"), op("xʸ", "ʸ√", "ˣ√", "^"),
            op("√", "∛", "∛(", "√("), op("log", "10ˣ", "10^(", "log(")
        ),
        listOf(
            Key("(−)", null, "A", tap = { put("−") }, alphaTap = letter("A")),
            Key("ln", "eˣ", "B", tap = { put("ln(") }, shiftTap = { put("ℯ^(") }, alphaTap = letter("B")),
            Key("hyp", "Abs", null, sticky = true, tap = { hyp = !hyp }, shiftTap = { put("abs(") }),
            trig("sin", "D"),
            trig("cos", "E")
        ),
        listOf(
            trig("tan", "F"),
            Key("RCL", "STO", null, tap = { alpha = true; toast("Press a letter key to recall it") },
                shiftTap = { storing = true; alpha = true; toast("Press a letter key to store ${shown()} in it") }),
            Key("(", null, "X", tap = { put("(") }, alphaTap = letter("X")),
            Key(")", ",", "Y", tap = { put(")") }, shiftTap = { put(",") }, alphaTap = letter("Y")),
            Key("S⇔D", "%", "M", tap = { toggleFraction() }, shiftTap = { put("%") }, alphaTap = letter("M"))
        ),
        listOf(
            Key("7", "CONST", kind = Key.DIGIT, tap = { put("7") }, shiftTap = { constants() }),
            Key("8", null, kind = Key.DIGIT, tap = { put("8") }),
            Key("9", "CLR", kind = Key.DIGIT, tap = { put("9") }, shiftTap = { clearMemory() }),
            Key("DEL", kind = Key.DANGER, tap = { delete() }),
            Key("AC", kind = Key.DANGER, tap = { clearAll() })
        ),
        listOf(
            Key("4", kind = Key.DIGIT, tap = { put("4") }), digit("5"), digit("6"),
            Key("×", "nPr", kind = Key.FN, tap = { put("×") }, shiftTap = { put("P") }),
            Key("÷", "nCr", kind = Key.FN, tap = { put("÷") }, shiftTap = { put("C") })
        ),
        listOf(
            digit("1"), digit("2"), digit("3"),
            Key("+", "GCD", kind = Key.FN, tap = { put("+") }, shiftTap = { put("gcd(") }),
            Key("−", "LCM", kind = Key.FN, tap = { put("−") }, shiftTap = { put("lcm(") })
        ),
        listOf(
            digit("0"),
            Key(".", "Ran#", kind = Key.DIGIT, tap = { put(".") },
                shiftTap = { put(CalcEngine.format(Math.random(), "FIX", 3)) }),
            Key("×10ˣ", "π", kind = Key.FN, tap = { put("×10^") }, shiftTap = { put("π") }),
            Key("Ans", "ℯ", kind = Key.FN, tap = { put("Ans") }, shiftTap = { put("ℯ") }),
            Key("=", kind = Key.ACCENT, tap = { equals() })
        )
    )

    private fun basicRows(): List<List<Key>> = listOf(
        listOf(
            Key("AC", kind = Key.DANGER, tap = { clearAll() }),
            Key("⌫", kind = Key.DANGER, tap = { delete() }),
            Key("%", tap = { put("%") }),
            Key("÷", kind = Key.MODIFIER, tap = { put("÷") })
        ),
        listOf(digit("7"), digit("8"), digit("9"), Key("×", kind = Key.MODIFIER, tap = { put("×") })),
        listOf(digit("4"), digit("5"), digit("6"), Key("−", kind = Key.MODIFIER, tap = { put("−") })),
        listOf(digit("1"), digit("2"), digit("3"), Key("+", kind = Key.MODIFIER, tap = { put("+") })),
        listOf(
            Key("( )", tap = { put(if (openBrackets() > 0 && !expr.endsWith("(")) ")" else "(") }),
            digit("0"), digit("."),
            Key("=", kind = Key.ACCENT, tap = { equals() })
        )
    )

    // ------------------------------------------------------------------ pressing

    private fun press(key: Key) {
        when {
            alpha && key.alphaTap != null -> {
                alpha = false
                shift = false
                key.alphaTap.invoke()
            }
            shift && key.shiftTap != null -> {
                shift = false
                alpha = false
                key.shiftTap.invoke()
            }
            key.sticky -> key.tap()
            else -> {
                shift = false
                alpha = false
                key.tap()
            }
        }
        refresh()
    }

    private val operators = listOf("+", "−", "×", "÷", "^", "ˣ√", "P", "C", "!", "²", "³", "%", "⁻¹")

    private fun put(text: String) {
        if (fresh) {
            fresh = false
            expr.clear()
            cursor = 0
            if (operators.any { text.startsWith(it) }) {
                expr.append("Ans")
                cursor = 3
            }
        }
        expr.insert(cursor, text)
        cursor += text.length
        live()
    }

    private fun move(by: Int) {
        fresh = false
        cursor = (cursor + by).coerceIn(0, expr.length)
    }

    private val tokens = listOf(
        "sinh⁻¹(", "cosh⁻¹(", "tanh⁻¹(", "sin⁻¹(", "cos⁻¹(", "tan⁻¹(", "sinh(", "cosh(", "tanh(",
        "sin(", "cos(", "tan(", "log(", "ln(", "abs(", "gcd(", "lcm(", "10^(", "ℯ^(", "∛(", "√(", "Ans", "ˣ√", "⁻¹"
    )

    /** Removes the whole function name when the cursor sits right after one. */
    private fun delete() {
        fresh = false
        if (cursor == 0) return
        val before = expr.substring(0, cursor)
        val length = tokens.filter { before.endsWith(it) }.maxOfOrNull { it.length } ?: 1
        expr.delete(cursor - length, cursor)
        cursor -= length
        live()
    }

    private fun clearAll() {
        expr.clear()
        cursor = 0
        result = null
        resultText = ""
        preview = ""
        fresh = false
        asFraction = false
    }

    private fun openBrackets() = expr.count { it == '(' } - expr.count { it == ')' }

    private fun equals() {
        if (expr.isBlank()) return
        try {
            val v = engine.evaluate(expr.toString())
            engine.ans = v
            result = v
            asFraction = false
            resultText = CalcEngine.format(v, displayMode, displayDigits)
            preview = ""
            history.add(0, "$expr\t$resultText\t" + java.math.BigDecimal(v).round(java.math.MathContext(15)).stripTrailingZeros().toPlainString())
            if (history.size > 40) history.removeAt(history.size - 1)
            fresh = true
        } catch (e: CalcError) {
            result = null
            resultText = e.kind
            fresh = false
        }
    }

    /** The basic calculator shows the answer while you type. */
    private fun live() {
        preview = ""
        if (scientific || expr.isBlank() || fresh) return
        val text = expr.toString()
        if (text.none { it in "+−×÷%^" }) return
        preview = try {
            CalcEngine.format(engine.evaluate(text), displayMode, displayDigits)
        } catch (e: CalcError) {
            ""
        }
        resultText = ""
    }

    private fun toggleFraction() {
        val v = result ?: return
        asFraction = !asFraction
        resultText = if (asFraction) CalcEngine.fraction(v) ?: CalcEngine.format(v, displayMode, displayDigits)
        else CalcEngine.format(v, displayMode, displayDigits)
    }

    private fun shown() = result?.let { CalcEngine.format(it, displayMode, displayDigits) } ?: "the answer"

    private fun typeLetter(l: String) {
        if (storing) {
            storing = false
            val value = result ?: engine.ans
            engine.vars[l[0]] = value
            toast("$l = ${CalcEngine.format(value, displayMode, displayDigits)}")
        } else put(l)
    }

    private fun clearMemory() {
        engine.vars.clear()
        toast("Memory cleared")
    }

    private fun cycleAngle() {
        engine.angle = when (engine.angle) { "DEG" -> "RAD"; "RAD" -> "GRAD"; else -> "DEG" }
        refresh()
    }

    // ------------------------------------------------------------------ menus

    private fun constants() {
        val list = listOf(
            Triple("Speed of light  c", "299792458", "m/s"),
            Triple("Gravity  g", "9.80665", "m/s²"),
            Triple("Planck  h", "6.62607015×10^−34", "J·s"),
            Triple("Elementary charge  e", "1.602176634×10^−19", "C"),
            Triple("Boltzmann  k", "1.380649×10^−23", "J/K"),
            Triple("Avogadro  N", "6.02214076×10^23", "1/mol"),
            Triple("Gas constant  R", "8.314462618", "J/mol·K"),
            Triple("Permittivity  ε₀", "8.8541878128×10^−12", "F/m"),
            Triple("Permeability  μ₀", "1.25663706212×10^−6", "H/m"),
            Triple("Electron mass", "9.1093837015×10^−31", "kg"),
            Triple("Gravitation  G", "6.6743×10^−11", "N·m²/kg²")
        )
        menuSheet("Constants", list.map { (name, value, unit) ->
            "$name   ($unit)" to { put(value); refresh() }
        }, icon = { Icons.SIGMA })
    }

    private fun settings() {
        val angle = when (engine.angle) { "DEG" -> "Degrees"; "RAD" -> "Radians"; else -> "Grads" }
        val shownMode = when (displayMode) {
            "FIX" -> "Fixed, $displayDigits decimals"
            "SCI" -> "Scientific, $displayDigits decimals"
            "ENG" -> "Engineering"
            else -> "Normal"
        }
        val choices = listOf<Pair<String, () -> Unit>>(
            "§Angle unit" to {},
            "Degrees" to { engine.angle = "DEG"; refresh() },
            "Radians" to { engine.angle = "RAD"; refresh() },
            "Grads" to { engine.angle = "GRAD"; refresh() },
            "§Number display" to {},
            "Normal" to { setDisplay("NORM", 2) },
            "Fixed, 2 decimals" to { setDisplay("FIX", 2) },
            "Fixed, 4 decimals" to { setDisplay("FIX", 4) },
            "Scientific, 4 decimals" to { setDisplay("SCI", 4) },
            "Engineering" to { setDisplay("ENG", 2) }
        )
        // Two ticks cannot show at once, so the angle is ticked here and the display in the title
        menuSheet("Settings  ·  $shownMode", choices, current = angle, icon = { Icons.SETTINGS })
    }

    private fun setDisplay(mode: String, digits: Int) {
        displayMode = mode
        displayDigits = digits
        result?.let { resultText = CalcEngine.format(it, mode, digits) }
        asFraction = false
        refresh()
    }

    private fun menu() {
        menuSheet("Calculator", listOf<Pair<String, () -> Unit>>(
            "History" to { showHistory() },
            "Copy result" to { copyResult() },
            "Variables" to { showVariables() },
            "Settings" to { settings() },
            "Clear history" to { history.clear(); toast("History cleared") },
            "Switch calculator" to { finish() }
        ), icon = {
            listOf(Icons.CLOCK, Icons.FILE, Icons.SIGMA, Icons.SETTINGS, Icons.DELETE, Icons.HOME)[it]
        })
    }

    private fun showHistory() {
        if (history.isEmpty()) {
            toast("Nothing in the history yet")
            return
        }
        menuSheet("History", history.map { line ->
            val parts = line.split("\t")
            "${parts[0]}  =  ${parts[1]}" to { fresh = false; put(parts.getOrElse(2) { parts[1] }); refresh() }
        }, icon = { Icons.CLOCK })
    }

    private fun showVariables() {
        val names = "ABDEFXYM"
        menuSheet("Variables", names.map { c ->
            "$c  =  ${engine.vars[c]?.let { CalcEngine.format(it, displayMode, displayDigits) } ?: "0"}" to {
                put(c.toString())
                refresh()
            }
        }, icon = { Icons.NOTE })
    }

    private fun copyResult() {
        val text = result?.let { CalcEngine.format(it, displayMode, displayDigits) } ?: preview
        if (text.isEmpty()) {
            toast("Nothing to copy")
            return
        }
        (getSystemService(CLIPBOARD_SERVICE) as ClipboardManager)
            .setPrimaryClip(ClipData.newPlainText("result", text))
        toast("Copied $text")
    }

    // ------------------------------------------------------------------ showing

    private fun refresh() {
        // What each key reads while SHIFT or ALPHA is on
        keyViews.forEach { v ->
            val k = v.key
            v.main.text = when {
                alpha && k.alpha != null -> k.alpha
                shift && k.shift != null -> k.shift
                k.main == "hyp" && hyp -> "HYP"
                else -> k.main
            }
            val lit = (k.main == "SHIFT" && shift) || (k.main == "ALPHA" && alpha) || (k.main == "hyp" && hyp)
            v.main.setTextColor(
                if (lit) accent else if (shift && k.shift != null) 0xFFE6B450.toInt()
                else if (alpha && k.alpha != null) 0xFFC792EA.toInt()
                else if (k.kind == Key.ACCENT) onAccent else ink
            )
        }
        val text = SpannableStringBuilder(expr)
        if (scientific) {
            text.insert(cursor, "▏")
            text.setSpan(ForegroundColorSpan(accent), cursor, cursor + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        exprView.text = text
        val showing = if (resultText.isNotEmpty()) resultText else preview
        resultView.text = showing
        resultView.alpha = if (resultText.isEmpty() && preview.isNotEmpty()) 0.55f else 1f
        resultView.setTextColor(if (resultText.endsWith("ERROR")) error else ink)
        statusView.text = (if (!scientific) "" else listOfNotNull(
            if (shift) "SHIFT" else null, if (alpha) "ALPHA" else null, if (hyp) "HYP" else null,
            if (storing) "STO" else null,
            engine.angle, if (asFraction) "FRAC" else displayMode
        ).joinToString("   ")).ifEmpty { "" }
        statusView.visibility = if (scientific) View.VISIBLE else View.GONE
    }

    // ------------------------------------------------------------------ keyboard

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        val c = event.unicodeChar.toChar()
        val handled = when {
            keyCode == KeyEvent.KEYCODE_ENTER || keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER || c == '=' -> { equals(); true }
            keyCode == KeyEvent.KEYCODE_DEL -> { delete(); true }
            keyCode == KeyEvent.KEYCODE_DPAD_LEFT && scientific -> { move(-1); true }
            keyCode == KeyEvent.KEYCODE_DPAD_RIGHT && scientific -> { move(1); true }
            c.isDigit() || c == '.' || c == '(' || c == ')' || c == '^' || c == '%' || c == '!' || c == ',' -> { put(c.toString()); true }
            c == '+' -> { put("+"); true }
            c == '-' -> { put("−"); true }
            c == '*' -> { put("×"); true }
            c == '/' -> { put("÷"); true }
            keyCode == KeyEvent.KEYCODE_FORWARD_DEL -> { clearAll(); true }
            else -> false
        }
        if (handled) {
            refresh()
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    // ------------------------------------------------------------------ keeping state

    private fun restore() {
        val p = prefs
        engine.angle = p.getString("angle", "DEG") ?: "DEG"
        displayMode = p.getString("mode", "NORM") ?: "NORM"
        displayDigits = p.getInt("digits", 2)
        engine.ans = p.getString("ans", "0")?.toDoubleOrNull() ?: 0.0
        "ABDEFXYM".forEach { c -> p.getString("var$c", null)?.toDoubleOrNull()?.let { engine.vars[c] = it } }
        expr.append(p.getString("expr_$type", "") ?: "")
        cursor = p.getInt("cursor_$type", expr.length).coerceIn(0, expr.length)
        history.addAll((p.getString("history_$type", "") ?: "").split("\n").filter { it.contains("\t") })
    }

    override fun onPause() {
        super.onPause()
        val edit = prefs.edit()
            .putString("angle", engine.angle)
            .putString("mode", displayMode)
            .putInt("digits", displayDigits)
            .putString("ans", engine.ans.toString())
            .putString("expr_$type", expr.toString())
            .putInt("cursor_$type", cursor)
            .putString("history_$type", history.joinToString("\n"))
        "ABDEFXYM".forEach { c ->
            val v = engine.vars[c]
            if (v != null) edit.putString("var$c", v.toString()) else edit.remove("var$c")
        }
        edit.apply()
    }
}