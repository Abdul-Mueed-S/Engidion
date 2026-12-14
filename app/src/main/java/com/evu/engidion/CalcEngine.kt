package com.evu.engidion

import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode
import kotlin.math.*

/** What went wrong while working out an expression: "Math ERROR" or "Syntax ERROR". */
class CalcError(val kind: String) : Exception(kind)

/**
 * The calculator's brain. It reads an expression such as `2π×sin(30)+3²` and works it out.
 * Written to behave like a Casio fx-991ES: 1÷2π means 1÷(2π), angles can be degrees, radians or
 * grads, trig of exact multiples of 90° is exact, and a missing ")" at the end is fine.
 */
class CalcEngine {
    var angle = "DEG"            // DEG, RAD or GRAD
    var ans = 0.0
    val vars = mutableMapOf<Char, Double>()
    /** In the basic calculator, 50+10% means 50 plus 10% of 50. */
    var percentOfBase = false

    // ---------------------------------------------------------------- reading

    private var s = ""
    private var p = 0

    fun evaluate(expression: String): Double {
        s = normalise(expression)
        p = 0
        if (s.isBlank()) throw CalcError("Syntax ERROR")
        val v = parseExpr()
        skip()
        if (p < s.length) throw CalcError("Syntax ERROR")
        if (v.isNaN() || v.isInfinite()) throw CalcError("Math ERROR")
        return v
    }

    private fun normalise(text: String): String {
        var t = text.replace('−', '-').replace('×', '*').replace('÷', '/').replace(" ", "")
        for (name in listOf("sinh", "cosh", "tanh", "sin", "cos", "tan")) t = t.replace("$name⁻¹(", "a$name(")
        // 10P4 and 10C4 from older keypads: P or C between a number and a number is nPr / nCr
        t = Regex("(?<=[0-9)!²³])P(?=[0-9(])").replace(t, "Ｐ")
        t = Regex("(?<=[0-9)!²³])C(?=[0-9(])").replace(t, "Ｃ")
        return t
    }

    private fun skip() {
        while (p < s.length && s[p] == ' ') p++
    }

    private fun peek(): Char = if (p < s.length) s[p] else '\u0000'

    private fun accept(c: Char): Boolean {
        skip()
        if (peek() == c) {
            p++
            return true
        }
        return false
    }

    private fun accept(text: String): Boolean {
        skip()
        if (s.startsWith(text, p)) {
            p += text.length
            return true
        }
        return false
    }

    private fun parseExpr(): Double {
        var left = parseTerm()
        while (true) {
            skip()
            val c = peek()
            if (c != '+' && c != '-') return left
            p++
            val start = p
            var right = parseTerm()
            if (percentOfBase && Regex("[0-9.]+%").matches(s.substring(start, p))) right *= left
            left = if (c == '+') left + right else left - right
        }
    }

    private fun parseTerm(): Double {
        var left = parseImplicit()
        while (true) {
            skip()
            val c = peek()
            if (c != '*' && c != '/') return left
            p++
            val right = parseImplicit()
            if (c == '/' && right == 0.0) throw CalcError("Math ERROR")
            left = if (c == '*') left * right else left / right
        }
    }

    /** 2π, 3sin(x), 2(3+4): written next to each other means multiply, and binds tighter than ÷. */
    private fun parseImplicit(): Double {
        var left = parseNpr()
        while (startsOperand()) left *= parseNpr()
        return left
    }

    private fun startsOperand(): Boolean {
        skip()
        val c = peek()
        return c.isDigit() || c == '.' || c == '(' || c == 'π' || c == 'ℯ' || c == '√' || c == '∛' ||
                c.isLowerCase() || c in "ABCDEFXYM" || (c == 'R' && s.startsWith("Ran#", p))
    }

    private fun parseNpr(): Double {
        var left = parseUnary()
        while (true) {
            skip()
            val c = peek()
            if (c != 'Ｐ' && c != 'Ｃ') return left
            p++
            val right = parseUnary()
            left = if (c == 'Ｐ') permutations(left, right) else combinations(left, right)
        }
    }

    private fun parseUnary(): Double {
        skip()
        if (accept('-')) return -parseUnary()
        if (accept('+')) return parseUnary()
        return parsePower()
    }

    private fun parsePower(): Double {
        val base = parsePostfix()
        skip()
        if (accept('^')) {
            val exponent = parseUnary()
            return power(base, exponent)
        }
        if (accept("ˣ√")) {
            val radicand = parseUnary()
            if (base == 0.0) throw CalcError("Math ERROR")
            return root(radicand, base)
        }
        return base
    }

    private fun parsePostfix(): Double {
        var v = parsePrimary()
        while (true) {
            skip()
            v = when {
                accept('!') -> factorial(v)
                accept('%') -> v / 100.0
                accept("⁻¹") -> if (v == 0.0) throw CalcError("Math ERROR") else 1.0 / v
                accept('²') -> v * v
                accept('³') -> v * v * v
                accept('ʳ') -> toUnit(v, "RAD")
                accept('ᵍ') -> toUnit(v, "GRAD")
                else -> return v
            }
        }
    }

    private fun parsePrimary(): Double {
        skip()
        val c = peek()
        if (c == '\u0000') throw CalcError("Syntax ERROR")
        if (c.isDigit() || c == '.') return number()
        if (accept('(')) {
            val v = parseExpr()
            accept(')')
            return v
        }
        if (accept('π')) return PI
        if (accept('ℯ')) return E
        if (accept("Ans")) return ans
        if (accept('√')) return sqrtOf(operandAfterRoot())
        if (accept('∛')) return cbrt(operandAfterRoot())
        if (accept("Ran#")) return floor(Math.random() * 1000) / 1000
        if (c in "ABCDEFXYM") {
            p++
            return vars[c] ?: 0.0
        }
        if (c.isLowerCase()) {
            val start = p
            while (p < s.length && s[p].isLowerCase()) p++
            val name = s.substring(start, p)
            if (!accept('(')) throw CalcError("Syntax ERROR")
            if (name == "integ" || name == "deriv" || name == "sigma") return calculus(name)
            val args = mutableListOf(parseExpr())
            while (accept(',')) args.add(parseExpr())
            accept(')')
            return call(name, args)
        }
        throw CalcError("Syntax ERROR")
    }

    /** The text of the first argument, up to the comma that ends it, worked out later for many values of X. */
    private fun calculus(name: String): Double {
        val start = p
        var depth = 0
        while (p < s.length) {
            val ch = s[p]
            if (ch == '(') depth++
            if (ch == ')') { if (depth == 0) break; depth-- }
            if (ch == ',' && depth == 0) break
            p++
        }
        val body = s.substring(start, p)
        if (!accept(',')) throw CalcError("Syntax ERROR")
        val first = parseExpr()
        val second = if (name == "deriv") 0.0 else { if (!accept(',')) throw CalcError("Syntax ERROR"); parseExpr() }
        accept(')')
        val child = CalcEngine().also { it.angle = angle; it.ans = ans; it.vars.putAll(vars) }
        fun f(x: Double): Double { child.vars['X'] = x; return child.evaluate(body) }
        return when (name) {
            "integ" -> {
                val a = first
                val b = second
                if (a == b) return 0.0
                val n = 2000
                val h = (b - a) / n
                var sum = f(a) + f(b)
                for (i in 1 until n) sum += f(a + i * h) * (if (i % 2 == 0) 2 else 4)
                clean(sum * h / 3)
            }
            "deriv" -> {
                val x = first
                val h = 1e-4 * max(1.0, abs(x))
                clean((-f(x + 2 * h) + 8 * f(x + h) - 8 * f(x - h) + f(x - 2 * h)) / (12 * h))
            }
            else -> {
                val a = Math.round(first)
                val b = Math.round(second)
                if (b - a > 100000) throw CalcError("Math ERROR")
                var sum = 0.0
                for (k in a..b) sum += f(k.toDouble())
                sum
            }
        }
    }

    /** Takes away the tiny noise of numerical methods: 1.9999999999 becomes 2. */
    private fun clean(v: Double): Double {
        val r = Math.round(v)
        if (abs(v - r) < 1e-9 * max(1.0, abs(v))) return r.toDouble()
        return BigDecimal(v).round(MathContext(11)).toDouble()
    }

    private fun operandAfterRoot(): Double {
        skip()
        if (accept('(')) {
            val v = parseExpr()
            accept(')')
            return v
        }
        return parsePostfix()
    }

    private fun number(): Double {
        val start = p
        while (p < s.length && (s[p].isDigit() || s[p] == '.')) p++
        var v = s.substring(start, p).toDoubleOrNull() ?: throw CalcError("Syntax ERROR")
        if (peek() == '°') {
            // 2°20′30″ is two degrees, twenty minutes and thirty seconds
            p++
            if (peek().isDigit()) {
                val m = plain()
                v += m / 60
                if (accept('′')) {
                    if (peek().isDigit()) {
                        val sec = plain()
                        v += sec / 3600
                        accept('″')
                    }
                }
            }
            return toUnit(v, "DEG")
        }
        return v
    }

    private fun plain(): Double {
        val start = p
        while (p < s.length && (s[p].isDigit() || s[p] == '.')) p++
        return s.substring(start, p).toDoubleOrNull() ?: throw CalcError("Syntax ERROR")
    }

    /** A value written in degrees, radians or grads, as a number in the calculator's current unit. */
    private fun toUnit(v: Double, from: String): Double {
        val rad = when (from) { "DEG" -> v * PI / 180; "GRAD" -> v * PI / 200; else -> v }
        return fromRadians(rad).let { if (angle == from) v else it }
    }

    // ---------------------------------------------------------------- working out

    private fun toRadians(x: Double) = when (angle) {
        "DEG" -> x * PI / 180.0
        "GRAD" -> x * PI / 200.0
        else -> x
    }

    private fun fromRadians(x: Double) = when (angle) {
        "DEG" -> x * 180.0 / PI
        "GRAD" -> x * 200.0 / PI
        else -> x
    }

    /** Whole turns are taken out first, so sin(180) is exactly 0 and not 1.2e-16. */
    private fun trig(name: String, x: Double): Double {
        val quarter = when (angle) { "DEG" -> 90.0; "GRAD" -> 100.0; else -> PI / 2 }
        val full = quarter * 4
        val turns = x - floor(x / full) * full
        val q = turns / quarter
        val exact = abs(q - q.roundToLong()) < 1e-12 && angle != "RAD"
        if (exact) {
            val k = ((q.roundToLong() % 4) + 4) % 4
            return when (name) {
                "sin" -> doubleArrayOf(0.0, 1.0, 0.0, -1.0)[k.toInt()]
                "cos" -> doubleArrayOf(1.0, 0.0, -1.0, 0.0)[k.toInt()]
                else -> if (k % 2L == 0L) 0.0 else throw CalcError("Math ERROR")
            }
        }
        val r = toRadians(x)
        val v = when (name) {
            "sin" -> sin(r)
            "cos" -> cos(r)
            else -> tan(r)
        }
        return if (abs(v) < 1e-15) 0.0 else v
    }

    /** Last pair from Pol( or Rec(, for showing r and θ together. */
    var pair: Pair<Pair<String, Double>, Pair<String, Double>>? = null

    /** Rnd( uses this to round to what the display shows. */
    var rounder: (Double) -> Double = { it }

    private fun call(name: String, args: List<Double>): Double {
        val a = args[0]
        val b = args.getOrNull(1)
        return when (name) {
            "logb" -> {
                val x = b ?: throw CalcError("Syntax ERROR")
                if (a <= 0 || a == 1.0 || x <= 0) throw CalcError("Math ERROR")
                ln(x) / ln(a)
            }
            "rnd" -> rounder(a)
            "ranint" -> {
                val hi = b ?: throw CalcError("Syntax ERROR")
                val lo = a
                if (hi < lo) throw CalcError("Math ERROR")
                lo + floor(Math.random() * (hi - lo + 1))
            }
            "pol" -> {
                val y = b ?: throw CalcError("Syntax ERROR")
                val r = hypot(a, y)
                val t = fromRadians(atan2(y, a))
                vars['X'] = r; vars['Y'] = t
                pair = ("r" to r) to ("θ" to t)
                r
            }
            "rec" -> {
                val t = b ?: throw CalcError("Syntax ERROR")
                val x = a * cos(toRadians(t))
                val y = a * sin(toRadians(t))
                vars['X'] = x; vars['Y'] = y
                pair = ("x" to x) to ("y" to y)
                x
            }
            else -> callSimple(name, a, b)
        }
    }

    private fun callSimple(name: String, a: Double, b: Double?): Double = when (name) {
        "sin", "cos", "tan" -> trig(name, a)
        "asin" -> if (abs(a) > 1) throw CalcError("Math ERROR") else fromRadians(asin(a))
        "acos" -> if (abs(a) > 1) throw CalcError("Math ERROR") else fromRadians(acos(a))
        "atan" -> fromRadians(atan(a))
        "sinh" -> sinh(a)
        "cosh" -> cosh(a)
        "tanh" -> tanh(a)
        "asinh" -> ln(a + sqrt(a * a + 1))
        "acosh" -> if (a < 1) throw CalcError("Math ERROR") else ln(a + sqrt(a * a - 1))
        "atanh" -> if (abs(a) >= 1) throw CalcError("Math ERROR") else 0.5 * ln((1 + a) / (1 - a))
        "log" -> if (a <= 0) throw CalcError("Math ERROR") else log10(a)
        "ln" -> if (a <= 0) throw CalcError("Math ERROR") else ln(a)
        "abs" -> abs(a)
        "gcd" -> gcd(a, b ?: throw CalcError("Syntax ERROR"))
        "lcm" -> {
            val other = b ?: throw CalcError("Syntax ERROR")
            val g = gcd(a, other)
            if (g == 0.0) 0.0 else abs(a / g * other)
        }
        else -> throw CalcError("Syntax ERROR")
    }

    private fun sqrtOf(x: Double) = if (x < 0) throw CalcError("Math ERROR") else sqrt(x)

    private fun power(a: Double, b: Double): Double {
        if (a == 0.0 && b <= 0.0) throw CalcError("Math ERROR")
        if (a < 0 && b != floor(b)) {
            // an odd root of a negative number is fine: (-8)^(1/3)
            val inverse = 1.0 / b
            if (abs(inverse - inverse.roundToLong()) < 1e-12 && inverse.roundToLong() % 2L != 0L) {
                return -a.absoluteValue.pow(b)
            }
            throw CalcError("Math ERROR")
        }
        return a.pow(b)
    }

    private fun root(x: Double, n: Double): Double {
        if (x < 0) {
            if (n == floor(n) && n.toLong() % 2L != 0L) return -(-x).pow(1.0 / n)
            throw CalcError("Math ERROR")
        }
        return x.pow(1.0 / n)
    }

    private fun wholeNumber(x: Double): Long {
        if (x != floor(x) || x < 0 || x > 1e9) throw CalcError("Math ERROR")
        return x.toLong()
    }

    private fun factorial(x: Double): Double {
        val n = wholeNumber(x)
        if (n > 170) throw CalcError("Math ERROR")
        var r = 1.0
        for (i in 2..n) r *= i
        return r
    }

    private fun permutations(n: Double, r: Double): Double {
        val a = wholeNumber(n)
        val b = wholeNumber(r)
        if (b > a) throw CalcError("Math ERROR")
        var v = 1.0
        for (i in 0 until b) v *= (a - i)
        return v
    }

    private fun combinations(n: Double, r: Double): Double {
        val a = wholeNumber(n)
        var b = wholeNumber(r)
        if (b > a) throw CalcError("Math ERROR")
        if (b > a - b) b = a - b
        var v = 1.0
        for (i in 1..b) v = v * (a - b + i) / i
        return Math.round(v).toDouble()
    }

    private fun gcd(a: Double, b: Double): Double {
        var x = wholeNumber(abs(a)).toLong()
        var y = wholeNumber(abs(b)).toLong()
        while (y != 0L) {
            val t = x % y
            x = y
            y = t
        }
        return x.toDouble()
    }

    companion object {
        private const val SUPER = "⁰¹²³⁴⁵⁶⁷⁸⁹"

        private fun superscript(n: Int): String =
            (if (n < 0) "⁻" else "") + abs(n).toString().map { SUPER[it - '0'] }.joinToString("")

        /**
         * How a result is shown. [mode] is NORM, FIX, SCI or ENG, and [digits] is the number
         * of decimals (FIX) or of digits after the first (SCI).
         */
        fun format(value: Double, mode: String = "NORM", digits: Int = 2): String {
            if (mode == "NORM1" && value != 0.0) {
                val a = abs(value)
                return if (a >= 1e10 || a < 1e-2) scientific(BigDecimal(value), 9, 1)
                else BigDecimal(value).round(MathContext(10)).stripTrailingZeros().toPlainString()
            }
            if (value == 0.0) return if (mode == "FIX") BigDecimal.ZERO.setScale(digits).toPlainString() else "0"
            val v = BigDecimal(value)
            return when (mode) {
                "FIX" -> v.setScale(digits, RoundingMode.HALF_UP).toPlainString()
                "SCI" -> scientific(v, digits, 1)
                "ENG" -> scientific(v, 9, 3)
                else -> {
                    val a = abs(value)
                    if (a >= 1e10 || a < 1e-9) scientific(v, 9, 1)
                    else v.round(MathContext(10)).stripTrailingZeros().toPlainString()
                }
            }
        }

        private fun scientific(v: BigDecimal, digits: Int, step: Int): String {
            val rounded = v.round(MathContext(digits + 1))
            var exponent = rounded.precision() - rounded.scale() - 1
            if (step > 1) exponent = Math.floorDiv(exponent, step) * step
            val mantissa = rounded.movePointLeft(exponent)
            val text = if (step == 1 && digits < 9) mantissa.setScale(digits, RoundingMode.HALF_UP).toPlainString()
            else mantissa.stripTrailingZeros().toPlainString()
            return "$text×10${superscript(exponent)}"
        }

        /** 0.75 → 3/4. Null when the number has no neat fraction. */
        fun fraction(value: Double): String? {
            if (value.isNaN() || abs(value) > 1e10) return null
            val negative = value < 0
            val x = abs(value)
            if (x == floor(x)) return (if (negative) "-" else "") + x.toLong()
            var h1 = 1L; var h0 = 0L; var k1 = 0L; var k0 = 1L
            var b = x
            repeat(30) {
                val a = floor(b).toLong()
                val h2 = a * h1 + h0
                val k2 = a * k1 + k0
                if (k2 > 99999) return null
                h0 = h1; h1 = h2; k0 = k1; k1 = k2
                if (abs(x - h1.toDouble() / k1) < 1e-11 * max(1.0, x)) {
                    val whole = h1 / k1
                    val rest = h1 % k1
                    val sign = if (negative) "-" else ""
                    return if (whole > 0) "$sign$whole ${rest}/$k1" else "$sign$h1/$k1"
                }
                val frac = b - a
                if (frac < 1e-15) return null
                b = 1.0 / frac
            }
            return null
        }
    }
}