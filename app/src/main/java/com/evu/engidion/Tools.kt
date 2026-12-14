package com.evu.engidion

import java.math.BigInteger
import kotlin.math.*

/** One input of a tool. With [choices] it is picked from a list instead of typed. */
class ToolField(
    val label: String,
    val hint: String = "",
    val default: String = "",
    val choices: List<String>? = null,
    val multiline: Boolean = false
)

/** A small calculator for one job: some inputs, and a text answer. */
class Tool(
    val id: String,
    val group: String,
    val title: String,
    val note: String,
    val icon: String,
    val fields: List<ToolField>,
    val run: (List<String>) -> String,
    /** For graphs: the points to draw for the same inputs. */
    val plot: ((List<String>) -> List<Pair<Double, Double>>)? = null
)

/** Thrown for input that cannot be used. The message is shown to the user. */
class ToolError(message: String) : Exception(message)

private val engine = CalcEngine().also { it.angle = "RAD" }

/** Numbers can be typed as sums too: 4.7k is not allowed, but 1/3 and 2*pi-style input are. */
private fun num(text: String, name: String = "number"): Double {
    val t = text.trim()
    if (t.isEmpty()) throw ToolError("Fill in the $name")
    return try {
        engine.evaluate(t)
    } catch (e: CalcError) {
        throw ToolError("Cannot read \"$t\" as a $name")
    }
}

/** 4.7k, 10M, 100n, 2u2 style values for components. */
private fun value(text: String, name: String = "value"): Double {
    val t = text.trim().replace("µ", "u").replace("Ω", "").replace("ohm", "", true)
    if (t.isEmpty()) throw ToolError("Fill in the $name")
    val units = mapOf('p' to 1e-12, 'n' to 1e-9, 'u' to 1e-6, 'm' to 1e-3, 'k' to 1e3, 'K' to 1e3, 'M' to 1e6, 'G' to 1e9)
    val i = t.indexOfFirst { it in units }
    if (i > 0 && i < t.length) {
        val before = t.substring(0, i)
        val after = t.substring(i + 1)
        val mult = units.getValue(t[i])
        val v = (before + (if (after.isNotEmpty()) ".$after" else "")).toDoubleOrNull()
        if (v != null) return v * mult
    }
    return num(t, name)
}

private fun f(x: Double) = CalcEngine.format(x, "NORM")

/** Component values written the way the parts are labelled: 4.7 kΩ, 220 Ω, 100 nF. */
fun eng(x: Double, unit: String): String {
    if (x == 0.0) return "0 $unit"
    val prefixes = listOf(-12 to "p", -9 to "n", -6 to "µ", -3 to "m", 0 to "", 3 to "k", 6 to "M", 9 to "G")
    val exp = floor(log10(abs(x)) / 3).toInt() * 3
    val pair = prefixes.minByOrNull { abs(it.first - exp) }!!
    val scaled = x / 10.0.pow(pair.first)
    return CalcEngine.format(scaled, "NORM").let { "$it ${pair.second}$unit" }
}

private fun list(text: String): List<Double> =
    text.split(Regex("[,;\\s]+")).filter { it.isNotBlank() }.map { num(it, "data value") }

object ToolBox {

    private val RESISTOR_COLOURS = listOf("Black", "Brown", "Red", "Orange", "Yellow", "Green", "Blue", "Violet", "Grey", "White")
    private val TOLERANCE = listOf("Gold  ±5%" to 5.0, "Silver  ±10%" to 10.0, "Brown  ±1%" to 1.0, "Red  ±2%" to 2.0, "None  ±20%" to 20.0)
    private val MULTIPLIER = RESISTOR_COLOURS.mapIndexed { i, c -> "$c  ×10^$i" } + listOf("Gold  ×0.1", "Silver  ×0.01")

    private fun complex(text: String): Pair<Double, Double> {
        val s = text.replace(" ", "").replace("j", "i")
        if (s.isEmpty()) throw ToolError("Fill in the complex number")
        if (!s.endsWith("i")) return num(s, "complex number") to 0.0
        val body = s.dropLast(1)
        var split = -1
        for (i in body.length - 1 downTo 1) if ((body[i] == '+' || body[i] == '-') && body[i - 1] != 'e' && body[i - 1] != 'E') {
            split = i
            break
        }
        val real = if (split > 0) num(body.substring(0, split), "real part") else 0.0
        val imagText = if (split > 0) body.substring(split) else body
        val imag = when (imagText) { "", "+" -> 1.0; "-" -> -1.0; else -> num(imagText, "imaginary part") }
        return real to imag
    }

    private fun showComplex(re: Double, im: Double): String {
        val r = if (abs(re) < 1e-12) 0.0 else re
        val i = if (abs(im) < 1e-12) 0.0 else im
        return when {
            i == 0.0 -> f(r)
            r == 0.0 -> "${f(i)}i"
            else -> "${f(r)} ${if (i < 0) "−" else "+"} ${f(abs(i))}i"
        }
    }

    private fun matrix(text: String): Array<DoubleArray> {
        val rows = text.split(";", "\n").map { it.trim() }.filter { it.isNotEmpty() }.map { row ->
            row.split(Regex("[,\\s]+")).filter { it.isNotEmpty() }.map { num(it, "matrix entry") }.toDoubleArray()
        }
        if (rows.isEmpty()) throw ToolError("Enter a matrix such as  1 2; 3 4")
        if (rows.any { it.size != rows[0].size }) throw ToolError("Every row needs the same number of entries")
        return rows.toTypedArray()
    }

    private fun showMatrix(m: Array<DoubleArray>) = m.joinToString("\n") { row -> row.joinToString("     ") { f(if (abs(it) < 1e-12) 0.0 else it) } }

    private fun determinant(m: Array<DoubleArray>): Double {
        val n = m.size
        if (m.any { it.size != n }) throw ToolError("The matrix must be square")
        val a = m.map { it.clone() }.toTypedArray()
        var det = 1.0
        for (c in 0 until n) {
            var p = c
            for (r in c + 1 until n) if (abs(a[r][c]) > abs(a[p][c])) p = r
            if (abs(a[p][c]) < 1e-14) return 0.0
            if (p != c) { val t = a[p]; a[p] = a[c]; a[c] = t; det = -det }
            det *= a[c][c]
            for (r in c + 1 until n) {
                val k = a[r][c] / a[c][c]
                for (j in c until n) a[r][j] -= k * a[c][j]
            }
        }
        return det
    }

    private fun inverse(m: Array<DoubleArray>): Array<DoubleArray> {
        val n = m.size
        if (m.any { it.size != n }) throw ToolError("The matrix must be square")
        val a = Array(n) { r -> DoubleArray(2 * n) { c -> if (c < n) m[r][c] else if (c - n == r) 1.0 else 0.0 } }
        for (c in 0 until n) {
            var p = c
            for (r in c + 1 until n) if (abs(a[r][c]) > abs(a[p][c])) p = r
            if (abs(a[p][c]) < 1e-14) throw ToolError("This matrix has no inverse (determinant 0)")
            val t = a[p]; a[p] = a[c]; a[c] = t
            val d = a[c][c]
            for (j in 0 until 2 * n) a[c][j] /= d
            for (r in 0 until n) if (r != c) {
                val k = a[r][c]
                for (j in 0 until 2 * n) a[r][j] -= k * a[c][j]
            }
        }
        return Array(n) { r -> DoubleArray(n) { c -> a[r][c + n] } }
    }

    private fun rank(m: Array<DoubleArray>): Int {
        val a = m.map { it.clone() }.toTypedArray()
        var rank = 0
        for (c in 0 until a[0].size) {
            var p = rank
            while (p < a.size && abs(a[p][c]) < 1e-12) p++
            if (p == a.size) continue
            val t = a[p]; a[p] = a[rank]; a[rank] = t
            for (r in a.indices) if (r != rank) {
                val k = a[r][c] / a[rank][c]
                for (j in c until a[0].size) a[r][j] -= k * a[rank][j]
            }
            rank++
            if (rank == a.size) break
        }
        return rank
    }

    private val UNITS: Map<String, Pair<String, Double>> = linkedMapOf(
        "Metre (m)" to ("Length" to 1.0), "Kilometre (km)" to ("Length" to 1000.0), "Centimetre (cm)" to ("Length" to 0.01),
        "Millimetre (mm)" to ("Length" to 0.001), "Mile (mi)" to ("Length" to 1609.344), "Foot (ft)" to ("Length" to 0.3048),
        "Inch (in)" to ("Length" to 0.0254), "Yard (yd)" to ("Length" to 0.9144),
        "Kilogram (kg)" to ("Mass" to 1.0), "Gram (g)" to ("Mass" to 0.001), "Milligram (mg)" to ("Mass" to 1e-6),
        "Pound (lb)" to ("Mass" to 0.45359237), "Ounce (oz)" to ("Mass" to 0.028349523125),
        "Second (s)" to ("Time" to 1.0), "Millisecond (ms)" to ("Time" to 0.001), "Minute (min)" to ("Time" to 60.0),
        "Hour (h)" to ("Time" to 3600.0), "Day (d)" to ("Time" to 86400.0),
        "Metre per second (m/s)" to ("Speed" to 1.0), "Kilometre per hour (km/h)" to ("Speed" to 1 / 3.6),
        "Mile per hour (mph)" to ("Speed" to 0.44704), "Knot (kn)" to ("Speed" to 0.514444),
        "Joule (J)" to ("Energy" to 1.0), "Kilojoule (kJ)" to ("Energy" to 1000.0), "Calorie (cal)" to ("Energy" to 4.184),
        "Kilowatt hour (kWh)" to ("Energy" to 3.6e6), "Electronvolt (eV)" to ("Energy" to 1.602176634e-19),
        "Watt (W)" to ("Power" to 1.0), "Kilowatt (kW)" to ("Power" to 1000.0), "Horsepower (hp)" to ("Power" to 745.69987),
        "Pascal (Pa)" to ("Pressure" to 1.0), "Kilopascal (kPa)" to ("Pressure" to 1000.0), "Bar (bar)" to ("Pressure" to 1e5),
        "Atmosphere (atm)" to ("Pressure" to 101325.0), "Millimetre of mercury (mmHg)" to ("Pressure" to 133.322387),
        "Degree (°)" to ("Angle" to PI / 180), "Radian (rad)" to ("Angle" to 1.0), "Grad (grad)" to ("Angle" to PI / 200),
        "Byte (B)" to ("Data" to 1.0), "Kilobyte (kB)" to ("Data" to 1e3), "Megabyte (MB)" to ("Data" to 1e6),
        "Gigabyte (GB)" to ("Data" to 1e9), "Bit (bit)" to ("Data" to 0.125),
        "Celsius (°C)" to ("Temperature" to 0.0), "Fahrenheit (°F)" to ("Temperature" to 0.0), "Kelvin (K)" to ("Temperature" to 0.0)
    )

    private fun toKelvin(v: Double, unit: String) = when {
        unit.contains("°C") -> v + 273.15
        unit.contains("°F") -> (v - 32) * 5 / 9 + 273.15
        else -> v
    }

    private fun fromKelvin(k: Double, unit: String) = when {
        unit.contains("°C") -> k - 273.15
        unit.contains("°F") -> (k - 273.15) * 9 / 5 + 32
        else -> k
    }

    private fun quadratic(a: Double, b: Double, c: Double): String {
        if (a == 0.0) {
            if (b == 0.0) throw ToolError("a and b cannot both be 0")
            return "Not quadratic. Linear: x = ${f(-c / b)}"
        }
        val d = b * b - 4 * a * c
        val head = "Discriminant  b² − 4ac = ${f(d)}\n"
        return head + when {
            d > 0 -> "Two real roots\nx₁ = ${f((-b + sqrt(d)) / (2 * a))}\nx₂ = ${f((-b - sqrt(d)) / (2 * a))}"
            d == 0.0 -> "One repeated root\nx = ${f(-b / (2 * a))}"
            else -> "Two complex roots\nx₁ = ${showComplex(-b / (2 * a), sqrt(-d) / (2 * a))}\nx₂ = ${showComplex(-b / (2 * a), -sqrt(-d) / (2 * a))}"
        }
    }

    private fun cubic(a: Double, b: Double, c: Double, d: Double): String {
        if (a == 0.0) return "Not cubic.\n" + quadratic(b, c, d)
        val p = (3 * a * c - b * b) / (3 * a * a)
        val q = (2 * b * b * b - 9 * a * b * c + 27 * a * a * d) / (27 * a * a * a)
        val shift = b / (3 * a)
        val disc = q * q / 4 + p * p * p / 27
        val roots = mutableListOf<String>()
        when {
            disc > 1e-14 -> {
                val u = Math.cbrt(-q / 2 + sqrt(disc))
                val v = Math.cbrt(-q / 2 - sqrt(disc))
                roots.add(f(u + v - shift))
                roots.add(showComplex(-(u + v) / 2 - shift, sqrt(3.0) / 2 * (u - v)))
                roots.add(showComplex(-(u + v) / 2 - shift, -sqrt(3.0) / 2 * (u - v)))
            }
            abs(disc) <= 1e-14 -> {
                if (abs(p) < 1e-14) roots.add(f(-shift)) else {
                    roots.add(f(3 * q / p - shift))
                    roots.add(f(-3 * q / (2 * p) - shift))
                }
            }
            else -> {
                val r = 2 * sqrt(-p / 3)
                val phi = acos((3 * q / (2 * p)) * sqrt(-3 / p)) / 3
                for (k in 0..2) roots.add(f(r * cos(phi - 2 * PI * k / 3) - shift))
            }
        }
        return roots.mapIndexed { i, r -> "x${"₁₂₃"[i]} = $r" }.joinToString("\n")
    }

    private fun solve(a: Array<DoubleArray>, b: DoubleArray): DoubleArray {
        val n = b.size
        val m = Array(n) { r -> DoubleArray(n + 1) { c -> if (c < n) a[r][c] else b[r] } }
        for (c in 0 until n) {
            var p = c
            for (r in c + 1 until n) if (abs(m[r][c]) > abs(m[p][c])) p = r
            if (abs(m[p][c]) < 1e-12) throw ToolError("No single answer: the equations are dependent or contradict each other")
            val t = m[p]; m[p] = m[c]; m[c] = t
            for (r in 0 until n) if (r != c) {
                val k = m[r][c] / m[c][c]
                for (j in c..n) m[r][j] -= k * m[c][j]
            }
        }
        return DoubleArray(n) { m[it][n] / m[it][it] }
    }

    private fun function(text: String): (Double) -> Double {
        if (text.isBlank()) throw ToolError("Fill in f(x)")
        val local = CalcEngine().also { it.angle = "RAD" }
        return { x ->
            local.vars['X'] = x
            try { local.evaluate(text) } catch (e: CalcError) { Double.NaN }
        }
    }

    private fun checkFunction(text: String) {
        val probe = function(text)
        // One real evaluation to catch typing mistakes early
        val v = probe(1.0)
        val w = probe(0.5)
        if (v.isNaN() && w.isNaN()) throw ToolError("Cannot work out f(x). Write it with X, like  X^2 + 3X")
    }

    val ALL: List<Tool> = listOf(
        // ------------------------------------------------------------- advanced
        Tool("quadratic", "advanced", "Quadratic equation", "ax² + bx + c = 0, with real or complex roots", Icons.SIGMA,
            listOf(ToolField("a", "coefficient of x²", "1"), ToolField("b", "coefficient of x", "0"), ToolField("c", "constant", "0")),
            { quadratic(num(it[0], "a"), num(it[1], "b"), num(it[2], "c")) }),
        Tool("cubic", "advanced", "Cubic equation", "ax³ + bx² + cx + d = 0", Icons.SIGMA,
            listOf(ToolField("a", "", "1"), ToolField("b", "", "0"), ToolField("c", "", "0"), ToolField("d", "", "0")),
            { cubic(num(it[0], "a"), num(it[1], "b"), num(it[2], "c"), num(it[3], "d")) }),
        Tool("simul2", "advanced", "Two equations, two unknowns", "a₁x + b₁y = c₁ and a₂x + b₂y = c₂", Icons.TASKS,
            listOf("a₁", "b₁", "c₁", "a₂", "b₂", "c₂").map { ToolField(it, "", "1") },
            {
                val v = it.mapIndexed { i, t -> num(t, "entry ${i + 1}") }
                val r = solve(arrayOf(doubleArrayOf(v[0], v[1]), doubleArrayOf(v[3], v[4])), doubleArrayOf(v[2], v[5]))
                "x = ${f(r[0])}\ny = ${f(r[1])}"
            }),
        Tool("simul3", "advanced", "Three equations, three unknowns", "Each row is  a b c = d", Icons.TASKS,
            listOf(ToolField("Equation 1", "a b c d, e.g. 1 2 3 14", "1 1 1 6"), ToolField("Equation 2", "", "0 2 5 -4"), ToolField("Equation 3", "", "2 5 -1 27")),
            {
                val rows = it.map { row -> row.trim().split(Regex("[,\\s]+")).map { t -> num(t, "entry") } }
                if (rows.any { r -> r.size != 4 }) throw ToolError("Each equation needs four numbers: a b c d")
                val r = solve(Array(3) { i -> doubleArrayOf(rows[i][0], rows[i][1], rows[i][2]) }, DoubleArray(3) { i -> rows[i][3] })
                "x = ${f(r[0])}\ny = ${f(r[1])}\nz = ${f(r[2])}"
            }),
        Tool("matrix", "advanced", "Matrices", "Determinant, inverse, transpose, rank, A + B, A × B", Icons.GRID,
            listOf(
                ToolField("Matrix A", "rows split with ;  e.g. 1 2; 3 4", "1 2; 3 4", multiline = true),
                ToolField("Matrix B", "only for A + B and A × B", "", multiline = true),
                ToolField("Operation", "", "Determinant", choices = listOf("Determinant", "Inverse", "Transpose", "Rank", "A + B", "A × B"))
            ),
            {
                val a = matrix(it[0])
                when (it[2]) {
                    "Determinant" -> "det A = ${f(determinant(a))}"
                    "Inverse" -> "A⁻¹\n" + showMatrix(inverse(a))
                    "Transpose" -> "Aᵀ\n" + showMatrix(Array(a[0].size) { c -> DoubleArray(a.size) { r -> a[r][c] } })
                    "Rank" -> "rank A = ${rank(a)}"
                    else -> {
                        val b = matrix(it[1])
                        if (it[2] == "A + B") {
                            if (a.size != b.size || a[0].size != b[0].size) throw ToolError("A and B must be the same size")
                            "A + B\n" + showMatrix(Array(a.size) { r -> DoubleArray(a[0].size) { c -> a[r][c] + b[r][c] } })
                        } else {
                            if (a[0].size != b.size) throw ToolError("A needs as many columns as B has rows")
                            "A × B\n" + showMatrix(Array(a.size) { r -> DoubleArray(b[0].size) { c -> a[r].indices.sumOf { k -> a[r][k] * b[k][c] } } })
                        }
                    }
                }
            }),
        Tool("stats", "advanced", "Statistics", "Mean, spread and a straight-line fit", Icons.CHIP,
            listOf(
                ToolField("Data (x)", "numbers separated by spaces or commas", "2 4 4 4 5 5 7 9", multiline = true),
                ToolField("Data (y)", "optional, for a line of best fit", "", multiline = true)
            ),
            {
                val x = list(it[0]).also { d -> if (d.isEmpty()) throw ToolError("Enter some numbers") }
                val n = x.size
                val mean = x.average()
                val sorted = x.sorted()
                val median = if (n % 2 == 1) sorted[n / 2] else (sorted[n / 2 - 1] + sorted[n / 2]) / 2
                val ss = x.sumOf { v -> (v - mean).pow(2) }
                val modeCount = x.groupingBy { v -> v }.eachCount()
                val top = modeCount.values.max()
                val modes = if (top == 1) "none" else modeCount.filter { e -> e.value == top }.keys.sorted().joinToString(", ") { v -> f(v) }
                var out = "Count  n = $n\nSum  Σx = ${f(x.sum())}\nMean  x̄ = ${f(mean)}\nMedian = ${f(median)}\nMode = $modes\n" +
                        "Smallest = ${f(sorted.first())}\nLargest = ${f(sorted.last())}\nRange = ${f(sorted.last() - sorted.first())}\n" +
                        "Population σ = ${f(sqrt(ss / n))}\nSample s = ${if (n > 1) f(sqrt(ss / (n - 1))) else "–"}\n" +
                        "Variance (population) = ${f(ss / n)}"
                if (it[1].isNotBlank()) {
                    val y = list(it[1])
                    if (y.size != n) throw ToolError("x and y need the same number of values")
                    val my = y.average()
                    val sxy = x.indices.sumOf { i -> (x[i] - mean) * (y[i] - my) }
                    val syy = y.sumOf { v -> (v - my).pow(2) }
                    if (ss == 0.0) throw ToolError("All x values are the same, so no line can be fitted")
                    val b = sxy / ss
                    val a = my - b * mean
                    out += "\n\nLine of best fit\ny = ${f(a)} ${if (b < 0) "−" else "+"} ${f(abs(b))}x\nCorrelation r = ${if (syy == 0.0) "–" else f(sxy / sqrt(ss * syy))}"
                }
                out
            }),
        Tool("basen", "advanced", "Number bases", "Binary, octal, decimal and hexadecimal", Icons.CALC,
            listOf(ToolField("Number", "digits only, e.g. 255 or FF", "255"), ToolField("Written in", "", "Decimal", choices = listOf("Decimal", "Binary", "Octal", "Hexadecimal"))),
            {
                val radix = when (it[1]) { "Binary" -> 2; "Octal" -> 8; "Hexadecimal" -> 16; else -> 10 }
                val v = try { BigInteger(it[0].trim().replace(" ", ""), radix) } catch (e: NumberFormatException) { throw ToolError("That is not a valid ${it[1].lowercase()} number") }
                "Decimal  ${v.toString(10)}\nBinary  ${v.toString(2)}\nOctal  ${v.toString(8)}\nHexadecimal  ${v.toString(16).uppercase()}"
            }),
        Tool("complex", "advanced", "Complex numbers", "Add, subtract, multiply, divide, size and angle", Icons.WAVE,
            listOf(
                ToolField("First", "e.g. 3+4i", "3+4i"), ToolField("Second", "e.g. 1-2i", "1-2i"),
                ToolField("Operation", "", "Multiply", choices = listOf("Add", "Subtract", "Multiply", "Divide"))
            ),
            {
                val (a, b) = complex(it[0])
                val (c, d) = complex(it[1])
                val (re, im) = when (it[2]) {
                    "Add" -> a + c to b + d
                    "Subtract" -> a - c to b - d
                    "Multiply" -> a * c - b * d to a * d + b * c
                    else -> {
                        val den = c * c + d * d
                        if (den == 0.0) throw ToolError("Cannot divide by zero")
                        (a * c + b * d) / den to (b * c - a * d) / den
                    }
                }
                "Answer  ${showComplex(re, im)}\nSize  |z| = ${f(hypot(re, im))}\nAngle  = ${f(Math.toDegrees(atan2(im, re)))}°\n" +
                        "Polar  ${f(hypot(re, im))} ∠ ${f(Math.toDegrees(atan2(im, re)))}°"
            }),
        Tool("derivative", "advanced", "Derivative", "Slope of f(x) at a point", Icons.WAVE,
            listOf(ToolField("f(x)", "use X, e.g. X^3 + sin(X)", "X^2"), ToolField("At x =", "", "2")),
            {
                checkFunction(it[0])
                val g = function(it[0])
                val x = num(it[1], "x")
                val h = 1e-4 * max(1.0, abs(x))
                val d1 = (-g(x + 2 * h) + 8 * g(x + h) - 8 * g(x - h) + g(x - 2 * h)) / (12 * h)
                val d2 = (-g(x + 2 * h) + 16 * g(x + h) - 30 * g(x) + 16 * g(x - h) - g(x - 2 * h)) / (12 * h * h)
                if (d1.isNaN()) throw ToolError("f(x) is not defined around x = ${f(x)}")
                "f(${f(x)}) = ${f(g(x))}\nf′(${f(x)}) ≈ ${f(round(d1 * 1e8) / 1e8)}\nf″(${f(x)}) ≈ ${f(round(d2 * 1e5) / 1e5)}"
            }),
        Tool("integral", "advanced", "Integral", "Area under f(x) between two points", Icons.WAVE,
            listOf(ToolField("f(x)", "use X, e.g. X^2", "X^2"), ToolField("From", "", "0"), ToolField("To", "", "3")),
            {
                checkFunction(it[0])
                val g = function(it[0])
                val a = num(it[1], "lower limit")
                val b = num(it[2], "upper limit")
                val n = 2000
                val h = (b - a) / n
                var s = g(a) + g(b)
                for (i in 1 until n) s += g(a + i * h) * (if (i % 2 == 0) 2 else 4)
                val v = s * h / 3
                if (v.isNaN() || v.isInfinite()) throw ToolError("f(x) is not defined everywhere between the limits")
                "∫ f(x) dx from ${f(a)} to ${f(b)}\n≈ ${f(round(v * 1e9) / 1e9)}"
            }),
        Tool("graph", "advanced", "Graph", "Plot f(x) and see where it goes", Icons.CHIP,
            listOf(ToolField("f(x)", "use X in radians, e.g. sin(X)", "sin(X)"), ToolField("x from", "", "-6.28"), ToolField("x to", "", "6.28")),
            {
                checkFunction(it[0])
                val pts = plotPoints(it)
                val ys = pts.map { p -> p.second }.filter { y -> !y.isNaN() }
                if (ys.isEmpty()) throw ToolError("f(x) has no values in this range")
                "Lowest  ${f(ys.min())}\nHighest  ${f(ys.max())}"
            },
            plot = { plotPoints(it) }),
        Tool("convert", "advanced", "Unit converter", "Length, mass, time, speed, energy, pressure, angle, data, temperature", Icons.MOVE_IN,
            listOf(
                ToolField("Value", "", "1"),
                ToolField("From", "", "Mile (mi)", choices = UNITS.keys.toList()),
                ToolField("To", "", "Kilometre (km)", choices = UNITS.keys.toList())
            ),
            {
                val v = num(it[0], "value")
                val from = UNITS[it[1]]!!
                val to = UNITS[it[2]]!!
                if (from.first != to.first) throw ToolError("${it[1].substringBefore(" (")} is a ${from.first.lowercase()} unit and ${it[2].substringBefore(" (")} is a ${to.first.lowercase()} unit")
                val out = if (from.first == "Temperature") fromKelvin(toKelvin(v, it[1]), it[2]) else v * from.second / to.second
                "${f(v)} ${it[1].substringAfter("(").dropLast(1)} = ${f(out)} ${it[2].substringAfter("(").dropLast(1)}"
            }),

        // ------------------------------------------------------------- electronics
        Tool("ohm", "meter", "Ohm's law and power", "Fill in any two, and the others are worked out", Icons.WAVE,
            listOf(ToolField("Voltage V", "volts, or leave empty"), ToolField("Current I", "amps, e.g. 20m"), ToolField("Resistance R", "ohms, e.g. 4.7k"), ToolField("Power P", "watts")),
            {
                val given = it.map { t -> if (t.isBlank()) null else value(t) }
                var (v, i, r, p) = given
                if (given.count { x -> x != null } != 2) throw ToolError("Fill in exactly two of the four values")
                when {
                    v != null && i != null -> { r = v / i; p = v * i }
                    v != null && r != null -> { i = v / r; p = v * v / r }
                    v != null && p != null -> { i = p / v; r = v * v / p }
                    i != null && r != null -> { v = i * r; p = i * i * r }
                    i != null && p != null -> { v = p / i; r = p / (i * i) }
                    else -> { v = sqrt(p!! * r!!); i = sqrt(p / r) }
                }
                "Voltage    V = ${eng(v!!, "V")}\nCurrent    I = ${eng(i!!, "A")}\nResistance R = ${eng(r!!, "Ω")}\nPower      P = ${eng(p!!, "W")}"
            }),
        Tool("resistor4", "meter", "Resistor colour code", "Four bands to a value", Icons.NOTE,
            listOf(
                ToolField("Band 1", "", "Brown", choices = RESISTOR_COLOURS.drop(1)),
                ToolField("Band 2", "", "Black", choices = RESISTOR_COLOURS),
                ToolField("Multiplier", "", "Red  ×10^2", choices = MULTIPLIER),
                ToolField("Tolerance", "", "Gold  ±5%", choices = TOLERANCE.map { t -> t.first })
            ),
            {
                val digits = RESISTOR_COLOURS.indexOf(it[0]) * 10 + RESISTOR_COLOURS.indexOf(it[1])
                val mult = multiplier(it[2])
                val tol = TOLERANCE.first { t -> t.first == it[3] }.second
                val r = digits * mult
                "${eng(r, "Ω")}  ±${f(tol)}%\nBetween ${eng(r * (1 - tol / 100), "Ω")} and ${eng(r * (1 + tol / 100), "Ω")}"
            }),
        Tool("resistor5", "meter", "Resistor colour code, 5 bands", "Five bands to a value", Icons.NOTE,
            listOf(
                ToolField("Band 1", "", "Brown", choices = RESISTOR_COLOURS.drop(1)),
                ToolField("Band 2", "", "Black", choices = RESISTOR_COLOURS),
                ToolField("Band 3", "", "Black", choices = RESISTOR_COLOURS),
                ToolField("Multiplier", "", "Red  ×10^2", choices = MULTIPLIER),
                ToolField("Tolerance", "", "Brown  ±1%", choices = TOLERANCE.map { t -> t.first })
            ),
            {
                val digits = RESISTOR_COLOURS.indexOf(it[0]) * 100 + RESISTOR_COLOURS.indexOf(it[1]) * 10 + RESISTOR_COLOURS.indexOf(it[2])
                val r = digits * multiplier(it[3])
                val tol = TOLERANCE.first { t -> t.first == it[4] }.second
                "${eng(r, "Ω")}  ±${f(tol)}%\nBetween ${eng(r * (1 - tol / 100), "Ω")} and ${eng(r * (1 + tol / 100), "Ω")}"
            }),
        Tool("resistorValue", "meter", "Value to colour bands", "Which colours make a resistor of this size", Icons.NOTE,
            listOf(ToolField("Resistance", "e.g. 4.7k, 330, 1M", "4.7k")),
            {
                val r = value(it[0], "resistance")
                if (r < 1) throw ToolError("Use a value of 1 Ω or more")
                var exp = floor(log10(r)).toInt() - 1
                var digits = Math.round(r / 10.0.pow(exp)).toInt()
                if (digits >= 100) { digits /= 10; exp++ }
                if (exp < -2 || exp > 9) throw ToolError("That value is outside the usual colour code range")
                val mult = if (exp >= 0) RESISTOR_COLOURS[exp] else if (exp == -1) "Gold" else "Silver"
                val exact = digits * 10.0.pow(exp)
                "${RESISTOR_COLOURS[digits / 10]}, ${RESISTOR_COLOURS[digits % 10]}, $mult, Gold (±5%)\n" +
                        "Colour code value = ${eng(exact, "Ω")}" + if (abs(exact - r) > 1e-9 * r) "\n(Nearest to ${eng(r, "Ω")})" else ""
            }),
        Tool("seriesParallel", "meter", "Series and parallel", "Resistors, capacitors or inductors together", Icons.GRID,
            listOf(ToolField("Values", "e.g. 100 220 4.7k", "100 220 470", multiline = true), ToolField("Parts", "", "Resistors", choices = listOf("Resistors", "Capacitors", "Inductors"))),
            {
                val v = it[0].split(Regex("[,;\\s]+")).filter { t -> t.isNotBlank() }.map { t -> value(t) }
                if (v.size < 2) throw ToolError("Enter at least two values")
                val unit = when (it[1]) { "Capacitors" -> "F"; "Inductors" -> "H"; else -> "Ω" }
                val sum = v.sum()
                val recip = 1 / v.sumOf { x -> 1 / x }
                val (series, parallel) = if (it[1] == "Capacitors") recip to sum else sum to recip
                "In series  ${eng(series, unit)}\nIn parallel  ${eng(parallel, unit)}"
            }),
        Tool("divider", "meter", "Voltage divider", "Two resistors across a supply", Icons.GRID,
            listOf(ToolField("Supply Vin", "volts", "5"), ToolField("R1 (top)", "ohms", "10k"), ToolField("R2 (bottom)", "ohms", "10k")),
            {
                val vin = value(it[0], "supply")
                val r1 = value(it[1], "R1")
                val r2 = value(it[2], "R2")
                val i = vin / (r1 + r2)
                "Output  Vout = ${eng(vin * r2 / (r1 + r2), "V")}\nCurrent = ${eng(i, "A")}\nPower used = ${eng(vin * i, "W")}"
            }),
        Tool("rc", "meter", "RC and RL circuits", "Time constant and cut-off frequency", Icons.CLOCK,
            listOf(ToolField("R", "ohms", "10k"), ToolField("C", "farads, e.g. 100n", "100n")),
            {
                val r = value(it[0], "R")
                val c = value(it[1], "C")
                val tau = r * c
                "Time constant  τ = ${eng(tau, "s")}\nFull charge (5τ) ≈ ${eng(5 * tau, "s")}\nCut-off  f = 1 ÷ 2πRC = ${eng(1 / (2 * PI * tau), "Hz")}"
            }),
        Tool("led", "meter", "LED resistor", "Series resistor for an LED", Icons.IMP,
            listOf(ToolField("Supply", "volts", "5"), ToolField("LED voltage", "volts, red is about 2", "2"), ToolField("LED current", "e.g. 20m", "20m")),
            {
                val vs = value(it[0], "supply")
                val vf = value(it[1], "LED voltage")
                val i = value(it[2], "current")
                if (vs <= vf) throw ToolError("The supply must be higher than the LED voltage")
                val r = (vs - vf) / i
                val e12 = listOf(1.0, 1.2, 1.5, 1.8, 2.2, 2.7, 3.3, 3.9, 4.7, 5.6, 6.8, 8.2)
                val decade = 10.0.pow(floor(log10(r)))
                val next = (e12.map { x -> x * decade } + e12.map { x -> x * decade * 10 }).filter { x -> x >= r }.min()
                "Exact  ${eng(r, "Ω")}\nUse the next standard value  ${eng(next, "Ω")}\nPower in the resistor = ${eng(i * i * next, "W")}"
            })
    )

    private fun multiplier(label: String): Double = when {
        label.startsWith("Gold") -> 0.1
        label.startsWith("Silver") -> 0.01
        else -> 10.0.pow(RESISTOR_COLOURS.indexOf(label.substringBefore("  ")))
    }

    fun plotPoints(inputs: List<String>): List<Pair<Double, Double>> {
        val g = function(inputs[0])
        val a = num(inputs[1], "start")
        val b = num(inputs[2], "end")
        if (b <= a) throw ToolError("\"x to\" must be larger than \"x from\"")
        val n = 400
        return (0..n).map { i -> val x = a + (b - a) * i / n; x to g(x) }
    }

    fun group(name: String) = ALL.filter { it.group == name }
    fun byId(id: String) = ALL.first { it.id == id }
}