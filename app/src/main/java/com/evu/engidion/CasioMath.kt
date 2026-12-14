package com.evu.engidion

import java.math.BigDecimal
import java.math.MathContext
import kotlin.math.*

/** A complex number a + bi. */
class Cx(val re: Double, val im: Double = 0.0) {
    operator fun plus(o: Cx) = Cx(re + o.re, im + o.im)
    operator fun minus(o: Cx) = Cx(re - o.re, im - o.im)
    operator fun times(o: Cx) = Cx(re * o.re - im * o.im, re * o.im + im * o.re)
    operator fun div(o: Cx): Cx {
        val d = o.re * o.re + o.im * o.im
        if (d == 0.0) throw CalcError("Math ERROR")
        return Cx((re * o.re + im * o.im) / d, (im * o.re - re * o.im) / d)
    }
    operator fun unaryMinus() = Cx(-re, -im)
    fun abs() = hypot(re, im)
    fun arg() = atan2(im, re)
    fun conj() = Cx(re, -im)
    fun exp() = Cx(E.pow(re) * cos(im), E.pow(re) * sin(im))
    fun ln(): Cx {
        if (abs() == 0.0) throw CalcError("Math ERROR")
        return Cx(ln(abs()), arg())
    }
    fun sqrt(): Cx {
        val r = sqrt(abs())
        val t = arg() / 2
        return Cx(r * cos(t), r * sin(t))
    }
    fun sin() = Cx(sin(re) * cosh(im), cos(re) * sinh(im))
    fun cos() = Cx(cos(re) * cosh(im), -sin(re) * sinh(im))
    fun pow(o: Cx): Cx {
        if (o.im == 0.0 && o.re == Math.rint(o.re) && abs(o.re) <= 999) {
            var n = abs(o.re).toInt()
            var result = Cx(1.0)
            var b = this
            while (n > 0) { if (n and 1 == 1) result = result * b; b = b * b; n = n shr 1 }
            return if (o.re < 0) Cx(1.0) / result else result
        }
        if (re == 0.0 && im == 0.0) {
            if (o.re > 0) return Cx(0.0)
            throw CalcError("Math ERROR")
        }
        return (o * ln()).exp()
    }
}

/** Works out expressions with i in them, for CMPLX mode. */
class ComplexEval(private val angle: String, private val ans: Cx, private val vars: Map<Char, Double>) {
    private var s = ""
    private var p = 0

    private fun toRad(x: Double) = when (angle) { "RAD" -> x; "GRAD" -> x * PI / 200; else -> x * PI / 180 }
    private fun fromRad(x: Double) = when (angle) { "RAD" -> x; "GRAD" -> x * 200 / PI; else -> x * 180 / PI }
    fun argIn(c: Cx) = fromRad(c.arg())

    fun eval(text: String): Cx {
        s = text.replace('−', '-').replace('×', '*').replace('÷', '/').replace(" ", "")
        p = 0
        if (s.isEmpty()) throw CalcError("Syntax ERROR")
        val v = expr()
        if (p < s.length) throw CalcError("Syntax ERROR")
        return clean(v)
    }

    private fun clean(c: Cx): Cx {
        fun f(x: Double): Double {
            if (x.isNaN() || x.isInfinite()) throw CalcError("Math ERROR")
            val r = BigDecimal(x).round(MathContext(12)).toDouble()
            return if (abs(r) < 1e-13) 0.0 else r
        }
        return Cx(f(c.re), f(c.im))
    }

    private fun peek() = if (p < s.length) s[p] else '\u0000'
    private fun accept(c: Char): Boolean { if (peek() == c) { p++; return true }; return false }
    private fun accept(t: String): Boolean { if (s.startsWith(t, p)) { p += t.length; return true }; return false }

    private fun expr(): Cx {
        var v = term()
        while (true) {
            v = if (accept('+')) v + term() else if (accept('-')) v - term() else return v
        }
    }

    private fun startsFactor(): Boolean {
        val c = peek()
        return c.isDigit() || c == '.' || c == '(' || c == 'i' || c == 'π' || c == 'ℯ' || c == '√' || c.isLowerCase() || c in "ABCDEFXYM" || s.startsWith("Ans", p)
    }

    private fun term(): Cx {
        var v = polar()
        while (true) {
            v = if (accept('*')) v * polar() else if (accept('/')) v / polar() else if (startsFactor()) v * polar() else return v
        }
    }

    private fun polar(): Cx {
        val r = unary()
        if (accept('∠')) {
            val t = unary()
            if (r.im != 0.0 || t.im != 0.0) throw CalcError("Math ERROR")
            val a = toRad(t.re)
            return Cx(r.re * cos(a), r.re * sin(a))
        }
        return r
    }

    private fun unary(): Cx {
        if (accept('-')) return -unary()
        if (accept('+')) return unary()
        return power()
    }

    private fun power(): Cx {
        var b = postfix()
        if (accept('^')) b = b.pow(unary())
        return b
    }

    private fun postfix(): Cx {
        var v = primary()
        while (true) {
            v = when {
                accept('²') -> v * v
                accept('³') -> v * v * v
                accept("⁻¹") -> Cx(1.0) / v
                else -> return v
            }
        }
    }

    private fun group(): Cx {
        val v = expr()
        accept(')')
        return v
    }

    private fun primary(): Cx {
        val c = peek()
        if (c.isDigit() || c == '.') {
            val start = p
            while (p < s.length && (s[p].isDigit() || s[p] == '.')) p++
            val n = s.substring(start, p).toDoubleOrNull() ?: throw CalcError("Syntax ERROR")
            return Cx(n)
        }
        if (accept('(')) return group()
        if (accept('i')) return Cx(0.0, 1.0)
        if (accept('π')) return Cx(PI)
        if (accept('ℯ')) return Cx(E)
        if (accept("Ans")) return ans
        if (accept('√')) return (if (accept('(')) group() else primary()).sqrt()
        if (c in "ABCDEFXYM") { p++; return Cx(vars[c] ?: 0.0) }
        if (c.isLowerCase()) {
            val start = p
            while (p < s.length && s[p].isLetter() && s[p].isLowerCase()) p++
            val name = s.substring(start, p)
            if (!accept('(')) throw CalcError("Syntax ERROR")
            val a = group()
            return when (name) {
                "abs" -> Cx(a.abs())
                "arg" -> Cx(fromRad(a.arg()))
                "conj" -> a.conj()
                "re" -> Cx(a.re)
                "im" -> Cx(a.im)
                "sqrt" -> a.sqrt()
                "ln" -> a.ln()
                "log" -> a.ln() / Cx(ln(10.0))
                "exp" -> a.exp()
                "sin" -> a.sin()
                "cos" -> a.cos()
                "tan" -> a.sin() / a.cos()
                else -> throw CalcError("Syntax ERROR")
            }
        }
        throw CalcError("Syntax ERROR")
    }
}

/** BASE-N mode: whole numbers in binary, octal, decimal or hexadecimal, with logic. */
class BaseEval(private val base: Int) {
    private var s = ""
    private var p = 0
    private val bits = if (base == 2) 16 else 32

    fun eval(text: String): Long {
        s = text.replace('−', '-').replace('×', '*').replace('÷', '/').replace(" ", "")
        p = 0
        if (s.isEmpty()) throw CalcError("Syntax ERROR")
        val v = orExpr()
        if (p < s.length) throw CalcError("Syntax ERROR")
        return check(v)
    }

    private fun min() = -(1L shl (bits - 1))
    private fun max() = (1L shl (bits - 1)) - 1
    private fun check(v: Long): Long {
        if (v < min() || v > max()) throw CalcError("Math ERROR")
        return v
    }

    private fun accept(t: String): Boolean { if (s.startsWith(t, p)) { p += t.length; return true }; return false }

    private fun orExpr(): Long {
        var v = andExpr()
        while (true) {
            v = if (accept("xnor")) (v xor andExpr()).inv() else if (accept("xor")) v xor andExpr() else if (accept("or")) v or andExpr() else return v
        }
    }

    private fun andExpr(): Long {
        var v = add()
        while (accept("and")) v = v and add()
        return v
    }

    private fun add(): Long {
        var v = mul()
        while (true) {
            v = if (accept("+")) check(v + mul()) else if (accept("-")) check(v - mul()) else return v
        }
    }

    private fun mul(): Long {
        var v = unary()
        while (true) {
            if (accept("*")) v = check(v * unary())
            else if (accept("/")) { val d = unary(); if (d == 0L) throw CalcError("Math ERROR"); v = v / d }
            else return v
        }
    }

    private fun unary(): Long {
        if (accept("-")) return check(-unary())
        if (accept("Neg(")) { val v = orExpr(); accept(")"); return check(-v) }
        if (accept("Not(")) { val v = orExpr(); accept(")"); return v.inv() }
        if (accept("(")) { val v = orExpr(); accept(")"); return v }
        val start = p
        while (p < s.length && (s[p].isDigit() || s[p] in 'A'..'F')) p++
        if (start == p) throw CalcError("Syntax ERROR")
        val digits = s.substring(start, p)
        val v = digits.toLongOrNull(base) ?: throw CalcError("Syntax ERROR")
        if (base == 10) return check(v)
        if (v >= (1L shl bits)) throw CalcError("Math ERROR")
        return if (v > max()) v - (1L shl bits) else v
    }

    companion object {
        fun show(v: Long, base: Int): String {
            if (base == 10) return v.toString()
            val bits = if (base == 2) 16 else 32
            val mask = (1L shl bits) - 1
            return java.lang.Long.toString(v and mask, base).uppercase()
        }
    }
}

/** Statistics for STAT mode. */
class StatResult(val lines: List<Pair<String, String>>, val regression: Regression?)

class Regression(val kind: String, val a: Double, val b: Double, val c: Double, val r: Double) {
    fun yHat(x: Double): Double = when (kind) {
        "A+BX" -> a + b * x
        "_+CX²" -> a + b * x + c * x * x
        "ln X" -> a + b * ln(x)
        "e^X" -> a * E.pow(b * x)
        "A·B^X" -> a * b.pow(x)
        "A·X^B" -> a * x.pow(b)
        else -> a + b / x
    }
    fun xHat(y: Double): List<Double> = when (kind) {
        "A+BX" -> listOf((y - a) / b)
        "_+CX²" -> {
            val d = b * b - 4 * c * (a - y)
            if (d < 0) emptyList() else listOf((-b + sqrt(d)) / (2 * c), (-b - sqrt(d)) / (2 * c))
        }
        "ln X" -> listOf(E.pow((y - a) / b))
        "e^X" -> listOf(ln(y / a) / b)
        "A·B^X" -> listOf(ln(y / a) / ln(b))
        "A·X^B" -> listOf((y / a).pow(1 / b))
        else -> listOf(b / (y - a))
    }
}

object StatMath {
    private fun g(v: Double): String = BigDecimal(v).round(MathContext(10)).stripTrailingZeros().let {
        val t = if (it.scale() < -9 || it.precision() - it.scale() > 11) it.toEngineeringString() else it.toPlainString()
        if (t == "-0") "0" else t.replace("E+", "×10^").replace("E", "×10^")
    }

    fun oneVar(x: List<Double>, f: List<Double>): StatResult {
        val n = f.sum()
        if (n <= 0) throw CalcError("Math ERROR")
        val sx = x.indices.sumOf { x[it] * f[it] }
        val sx2 = x.indices.sumOf { x[it] * x[it] * f[it] }
        val mean = sx / n
        val sigma = sqrt(max(0.0, sx2 / n - mean * mean))
        val s = if (n > 1) sqrt(max(0.0, (sx2 - n * mean * mean) / (n - 1))) else Double.NaN
        val expanded = ArrayList<Double>()
        x.indices.sortedBy { x[it] }.forEach { i -> repeat(f[i].toInt().coerceAtMost(100000)) { expanded.add(x[i]) } }
        fun median(a: List<Double>): Double = if (a.isEmpty()) Double.NaN else if (a.size % 2 == 1) a[a.size / 2] else (a[a.size / 2 - 1] + a[a.size / 2]) / 2
        val half = expanded.size / 2
        val lower = expanded.subList(0, half)
        val upper = expanded.subList(if (expanded.size % 2 == 1) half + 1 else half, expanded.size)
        val lines = mutableListOf(
            "n" to g(n), "x̄" to g(mean), "Σx" to g(sx), "Σx²" to g(sx2), "σx" to g(sigma),
            "sx" to (if (s.isNaN()) "Math ERROR" else g(s)),
            "minX" to g(x.min()), "Q1" to g(median(lower)), "Med" to g(median(expanded)), "Q3" to g(median(upper)), "maxX" to g(x.max())
        )
        return StatResult(lines, null)
    }

    fun twoVar(kind: String, x: List<Double>, y: List<Double>, f: List<Double>): StatResult {
        val n = f.sum()
        if (n <= 0) throw CalcError("Math ERROR")
        val sx = x.indices.sumOf { x[it] * f[it] }
        val sy = y.indices.sumOf { y[it] * f[it] }
        val sx2 = x.indices.sumOf { x[it] * x[it] * f[it] }
        val sy2 = y.indices.sumOf { y[it] * y[it] * f[it] }
        val sxy = x.indices.sumOf { x[it] * y[it] * f[it] }
        val sx3 = x.indices.sumOf { x[it] * x[it] * x[it] * f[it] }
        val sx4 = x.indices.sumOf { x[it] * x[it] * x[it] * x[it] * f[it] }
        val sx2y = x.indices.sumOf { x[it] * x[it] * y[it] * f[it] }
        val mx = sx / n
        val my = sy / n
        val lines = mutableListOf(
            "n" to g(n), "x̄" to g(mx), "Σx" to g(sx), "Σx²" to g(sx2), "σx" to g(sqrt(max(0.0, sx2 / n - mx * mx))),
            "sx" to (if (n > 1) g(sqrt(max(0.0, (sx2 - n * mx * mx) / (n - 1)))) else "Math ERROR"),
            "ȳ" to g(my), "Σy" to g(sy), "Σy²" to g(sy2), "σy" to g(sqrt(max(0.0, sy2 / n - my * my))),
            "sy" to (if (n > 1) g(sqrt(max(0.0, (sy2 - n * my * my) / (n - 1)))) else "Math ERROR"),
            "Σxy" to g(sxy), "Σx³" to g(sx3), "Σx²y" to g(sx2y), "Σx⁴" to g(sx4)
        )
        val reg: Regression
        if (kind == "_+CX²") {
            val m = arrayOf(doubleArrayOf(n, sx, sx2, sy), doubleArrayOf(sx, sx2, sx3, sxy), doubleArrayOf(sx2, sx3, sx4, sx2y))
            val sol = gauss(m) ?: throw CalcError("Math ERROR")
            val ssTot = sy2 - n * my * my
            var ssRes = 0.0
            for (i in x.indices) { val e = y[i] - (sol[0] + sol[1] * x[i] + sol[2] * x[i] * x[i]); ssRes += f[i] * e * e }
            reg = Regression(kind, sol[0], sol[1], sol[2], if (ssTot == 0.0) 1.0 else sqrt(max(0.0, 1 - ssRes / ssTot)))
            lines.add("a" to g(reg.a)); lines.add("b" to g(reg.b)); lines.add("c" to g(reg.c))
            return StatResult(lines, reg)
        }
        // everything else becomes a straight line after a change of variable
        val u = x.map {
            when (kind) {
                "ln X", "A·X^B" -> { if (it <= 0) throw CalcError("Math ERROR"); ln(it) }
                "1/X" -> { if (it == 0.0) throw CalcError("Math ERROR"); 1 / it }
                else -> it
            }
        }
        val v = y.map {
            when (kind) {
                "e^X", "A·B^X", "A·X^B" -> { if (it <= 0) throw CalcError("Math ERROR"); ln(it) }
                else -> it
            }
        }
        val su = u.indices.sumOf { u[it] * f[it] }
        val sv = v.indices.sumOf { v[it] * f[it] }
        val suu = u.indices.sumOf { u[it] * u[it] * f[it] }
        val svv = v.indices.sumOf { v[it] * v[it] * f[it] }
        val suv = u.indices.sumOf { u[it] * v[it] * f[it] }
        val den = n * suu - su * su
        if (den == 0.0) throw CalcError("Math ERROR")
        val slope = (n * suv - su * sv) / den
        val intercept = (sv - slope * su) / n
        val rd = sqrt((n * suu - su * su) * (n * svv - sv * sv))
        val r = if (rd == 0.0) Double.NaN else (n * suv - su * sv) / rd
        reg = when (kind) {
            "e^X", "A·X^B" -> Regression(kind, E.pow(intercept), slope, 0.0, r)
            "A·B^X" -> Regression(kind, E.pow(intercept), E.pow(slope), 0.0, r)
            else -> Regression(kind, intercept, slope, 0.0, r)
        }
        lines.add("a" to g(reg.a)); lines.add("b" to g(reg.b)); lines.add("r" to (if (r.isNaN()) "Math ERROR" else g(r)))
        return StatResult(lines, reg)
    }

    fun gauss(m: Array<DoubleArray>): DoubleArray? {
        val n = m.size
        for (c in 0 until n) {
            var piv = c
            for (r in c + 1 until n) if (abs(m[r][c]) > abs(m[piv][c])) piv = r
            if (abs(m[piv][c]) < 1e-12) return null
            val t = m[c]; m[c] = m[piv]; m[piv] = t
            for (r in 0 until n) {
                if (r == c) continue
                val k = m[r][c] / m[c][c]
                for (j in c until n + 1) m[r][j] -= k * m[c][j]
            }
        }
        return DoubleArray(n) { m[it][n] / m[it][it] }
    }

    fun format(v: Double) = g(v)
}

/** Equations for EQN mode. */
object EqnMath {
    private fun fmt(c: Cx): String {
        fun g(x: Double) = StatMath.format(x)
        if (abs(c.im) < 1e-9 * max(1.0, abs(c.re))) return g(c.re)
        val re = if (abs(c.re) < 1e-9 * max(1.0, abs(c.im))) "" else g(c.re)
        val im = g(abs(c.im))
        val sign = if (c.im < 0) "−" else if (re.isEmpty()) "" else "+"
        return "$re$sign${if (im == "1") "" else im}i"
    }

    fun simultaneous(m: Array<DoubleArray>): List<Pair<String, String>> {
        val names = listOf("X", "Y", "Z")
        val sol = StatMath.gauss(m.map { it.clone() }.toTypedArray()) ?: throw CalcError("Math ERROR")
        return sol.indices.map { names[it] to StatMath.format(BigDecimal(sol[it]).round(MathContext(11)).toDouble()) }
    }

    fun polynomial(coef: DoubleArray): List<Pair<String, String>> {
        // coef = highest power first
        if (coef[0] == 0.0) throw CalcError("Math ERROR")
        if (coef.size == 3) {
            val (a, b, c) = coef.toList()
            val d = b * b - 4 * a * c
            val roots = if (d >= 0) listOf(Cx((-b + sqrt(d)) / (2 * a)), Cx((-b - sqrt(d)) / (2 * a)))
            else listOf(Cx(-b / (2 * a), sqrt(-d) / (2 * a)), Cx(-b / (2 * a), -sqrt(-d) / (2 * a)))
            return roots.mapIndexed { i, r -> "X${i + 1}" to fmt(r) }
        }
        val n = coef.size - 1
        val monic = coef.map { it / coef[0] }
        var roots = List(n) { Cx(0.4, 0.9).pow(Cx(it.toDouble())) }
        fun f(z: Cx): Cx { var r = Cx(1.0); for (i in 1..n) r = r * z + Cx(monic[i]); return r }
        repeat(500) {
            roots = roots.indices.map { i ->
                var den = Cx(1.0)
                for (j in roots.indices) if (j != i) den = den * (roots[i] - roots[j])
                roots[i] - f(roots[i]) / den
            }
        }
        val sorted = roots.map { Cx(BigDecimal(it.re).round(MathContext(11)).toDouble(), BigDecimal(it.im).round(MathContext(11)).toDouble()) }
            .sortedWith(compareBy({ abs(it.im) > 1e-9 }, { -it.re }))
        return sorted.mapIndexed { i, r -> "X${i + 1}" to fmt(r) }
    }
}

/** Small matrix and vector helpers, for MATRIX and VECTOR modes. */
object MatMath {
    fun mul(a: Array<DoubleArray>, b: Array<DoubleArray>): Array<DoubleArray> {
        if (a[0].size != b.size) throw CalcError("Dimension ERROR")
        return Array(a.size) { i -> DoubleArray(b[0].size) { j -> a[i].indices.sumOf { k -> a[i][k] * b[k][j] } } }
    }
    fun add(a: Array<DoubleArray>, b: Array<DoubleArray>, sign: Double): Array<DoubleArray> {
        if (a.size != b.size || a[0].size != b[0].size) throw CalcError("Dimension ERROR")
        return Array(a.size) { i -> DoubleArray(a[0].size) { j -> a[i][j] + sign * b[i][j] } }
    }
    fun trn(a: Array<DoubleArray>) = Array(a[0].size) { j -> DoubleArray(a.size) { i -> a[i][j] } }
    fun scale(a: Array<DoubleArray>, k: Double) = Array(a.size) { i -> DoubleArray(a[0].size) { j -> a[i][j] * k } }
    fun det(a: Array<DoubleArray>): Double {
        if (a.size != a[0].size) throw CalcError("Dimension ERROR")
        val n = a.size
        val m = a.map { it.clone() }.toMutableList()
        var d = 1.0
        for (c in 0 until n) {
            var piv = c
            for (r in c + 1 until n) if (abs(m[r][c]) > abs(m[piv][c])) piv = r
            if (abs(m[piv][c]) < 1e-14) return 0.0
            if (piv != c) { val t = m[c]; m[c] = m[piv]; m[piv] = t; d = -d }
            d *= m[c][c]
            for (r in c + 1 until n) { val k = m[r][c] / m[c][c]; for (j in c until n) m[r][j] -= k * m[c][j] }
        }
        return BigDecimal(d).round(MathContext(12)).toDouble()
    }
    fun inverse(a: Array<DoubleArray>): Array<DoubleArray> {
        if (a.size != a[0].size) throw CalcError("Dimension ERROR")
        val n = a.size
        val m = Array(n) { i -> DoubleArray(2 * n) { j -> if (j < n) a[i][j] else if (j - n == i) 1.0 else 0.0 } }
        for (c in 0 until n) {
            var piv = c
            for (r in c + 1 until n) if (abs(m[r][c]) > abs(m[piv][c])) piv = r
            if (abs(m[piv][c]) < 1e-12) throw CalcError("Math ERROR")
            val t = m[c]; m[c] = m[piv]; m[piv] = t
            val k = m[c][c]
            for (j in 0 until 2 * n) m[c][j] /= k
            for (r in 0 until n) if (r != c) { val f = m[r][c]; for (j in 0 until 2 * n) m[r][j] -= f * m[c][j] }
        }
        return Array(n) { i -> DoubleArray(n) { j -> BigDecimal(m[i][n + j]).round(MathContext(11)).toDouble() } }
    }
}

/** A matrix, or a vector kept as one row. */
class Mx(val rows: Int, val cols: Int, val v: Array<DoubleArray>, val vector: Boolean = false) {
    companion object {
        fun zeros(r: Int, c: Int, vector: Boolean = false) = Mx(r, c, Array(r) { DoubleArray(c) }, vector)
        fun encode(m: Mx) = "${m.rows},${m.cols};" + m.v.joinToString(",") { row -> row.joinToString(",") }
        fun decode(text: String, vector: Boolean): Mx? = try {
            val (dims, data) = text.split(";")
            val (r, c) = dims.split(",").map { it.toInt() }
            val values = data.split(",").map { it.toDouble() }
            Mx(r, c, Array(r) { i -> DoubleArray(c) { j -> values[i * c + j] } }, vector)
        } catch (e: Exception) { null }
    }
}

/** MATRIX and VECTOR mode expressions: MatA×MatB, Det(MatA), VctA×VctB, Dot(VctA,VctB) and so on. */
class MatVecEval(private val vector: Boolean, private val named: Map<String, Mx>, private val ans: Mx?, private val angle: String) {
    private var s = ""
    private var p = 0

    private fun dim() = CalcError("Dimension ERROR")
    private fun peek() = if (p < s.length) s[p] else '\u0000'
    private fun accept(t: String): Boolean { if (s.startsWith(t, p)) { p += t.length; return true }; return false }

    private fun clean(x: Double): Double {
        if (x.isNaN() || x.isInfinite()) throw CalcError("Math ERROR")
        val r = BigDecimal(x).round(MathContext(12)).toDouble()
        return if (abs(r) < 1e-13) 0.0 else r
    }

    private fun tidy(a: Any): Any = when (a) {
        is Mx -> Mx(a.rows, a.cols, Array(a.rows) { i -> DoubleArray(a.cols) { j -> clean(a.v[i][j]) } }, a.vector)
        is Double -> clean(a)
        else -> a
    }

    /** Returns a Double or an Mx. */
    fun eval(text: String): Any {
        s = text.replace('−', '-').replace('×', '*').replace('÷', '/').replace(" ", "")
        p = 0
        if (s.isEmpty()) throw CalcError("Syntax ERROR")
        val r = expr()
        if (p < s.length) throw CalcError("Syntax ERROR")
        return tidy(r)
    }

    private fun expr(): Any {
        var l = term()
        while (true) {
            l = if (accept("+")) add(l, term(), 1.0) else if (accept("-")) add(l, term(), -1.0) else return l
        }
    }

    private fun startsOperand(): Boolean {
        val c = peek()
        return c.isDigit() || c == '.' || c == '(' || c == 'π' || s.startsWith("Mat", p) || s.startsWith("Vct", p) ||
                s.startsWith("Det(", p) || s.startsWith("Trn(", p) || s.startsWith("Identity(", p) || s.startsWith("Dot(", p) ||
                s.startsWith("Unitv(", p) || s.startsWith("Angle(", p) || s.startsWith("abs(", p) || s.startsWith("Ans", p)
    }

    private fun term(): Any {
        var l = unary()
        while (true) {
            l = if (accept("*")) mul(l, unary()) else if (accept("/")) div(l, unary()) else if (startsOperand()) mul(l, unary()) else return l
        }
    }

    private fun unary(): Any {
        if (accept("-")) return scale(unary(), -1.0)
        return power()
    }

    private fun power(): Any {
        var b = postfix()
        if (accept("^")) b = pow(b, scalar(unary()))
        return b
    }

    private fun postfix(): Any {
        var v = primary()
        while (true) {
            v = if (accept("²")) pow(v, 2.0) else if (accept("³")) pow(v, 3.0) else if (accept("⁻¹")) pow(v, -1.0) else return v
        }
    }

    private fun scalar(a: Any): Double = a as? Double ?: throw dim()

    private fun arg(): Any {
        val v = expr()
        return v
    }

    private fun primary(): Any {
        val c = peek()
        if (c.isDigit() || c == '.') {
            val start = p
            while (p < s.length && (s[p].isDigit() || s[p] == '.')) p++
            return s.substring(start, p).toDoubleOrNull() ?: throw CalcError("Syntax ERROR")
        }
        if (accept("(")) { val v = expr(); accept(")"); return v }
        if (accept("π")) return PI
        if (accept("Ans")) return ans ?: throw CalcError("Syntax ERROR")
        val ansName = if (vector) "VctAns" else "MatAns"
        if (accept(ansName)) return ans ?: throw CalcError("Syntax ERROR")
        for ((name, m) in named) if (accept(name)) return m
        if (accept("Det(")) { val m = arg() as? Mx ?: throw dim(); accept(")"); return MatMath.det(m.v) }
        if (accept("Trn(")) { val m = arg() as? Mx ?: throw dim(); accept(")"); return Mx(m.cols, m.rows, MatMath.trn(m.v)) }
        if (accept("Identity(")) {
            val n = scalar(arg()).toInt(); accept(")")
            if (n < 1 || n > 3) throw CalcError("Math ERROR")
            return Mx(n, n, Array(n) { i -> DoubleArray(n) { j -> if (i == j) 1.0 else 0.0 } })
        }
        if (accept("abs(")) {
            val m = arg(); accept(")")
            return if (m is Double) abs(m) else norm(m as Mx)
        }
        if (accept("Dot(")) {
            val a = arg() as? Mx ?: throw dim(); accept(","); val b = arg() as? Mx ?: throw dim(); accept(")")
            return dot(a, b)
        }
        if (accept("Unitv(")) {
            val a = arg() as? Mx ?: throw dim(); accept(")")
            val n = norm(a); if (n == 0.0) throw CalcError("Math ERROR")
            return scale(a, 1 / n)
        }
        if (accept("Angle(")) {
            val a = arg() as? Mx ?: throw dim(); accept(","); val b = arg() as? Mx ?: throw dim(); accept(")")
            val d = norm(a) * norm(b); if (d == 0.0) throw CalcError("Math ERROR")
            val rad = acos((dot(a, b) / d).coerceIn(-1.0, 1.0))
            return when (angle) { "RAD" -> rad; "GRAD" -> rad * 200 / PI; else -> rad * 180 / PI }
        }
        throw CalcError("Syntax ERROR")
    }

    private fun norm(m: Mx): Double = sqrt(m.v.sumOf { r -> r.sumOf { it * it } })

    private fun dot(a: Mx, b: Mx): Double {
        if (a.rows != b.rows || a.cols != b.cols) throw dim()
        var t = 0.0
        for (i in 0 until a.rows) for (j in 0 until a.cols) t += a.v[i][j] * b.v[i][j]
        return t
    }

    private fun scale(a: Any, k: Double): Any = when (a) {
        is Double -> a * k
        is Mx -> Mx(a.rows, a.cols, MatMath.scale(a.v, k), a.vector)
        else -> throw dim()
    }

    private fun add(a: Any, b: Any, sign: Double): Any {
        if (a is Double && b is Double) return a + sign * b
        if (a is Mx && b is Mx) {
            if (a.rows != b.rows || a.cols != b.cols) throw dim()
            return Mx(a.rows, a.cols, MatMath.add(a.v, b.v, sign), a.vector)
        }
        throw dim()
    }

    private fun mul(a: Any, b: Any): Any {
        if (a is Double && b is Double) return a * b
        if (a is Double && b is Mx) return scale(b, a)
        if (a is Mx && b is Double) return scale(a, b)
        a as Mx; b as Mx
        if (vector) {
            // two vectors multiplied make the cross product
            if (a.cols != 3 || b.cols != 3) throw dim()
            val x = a.v[0]; val y = b.v[0]
            return Mx(1, 3, arrayOf(doubleArrayOf(x[1] * y[2] - x[2] * y[1], x[2] * y[0] - x[0] * y[2], x[0] * y[1] - x[1] * y[0])), true)
        }
        return Mx(a.rows, b.cols, MatMath.mul(a.v, b.v))
    }

    private fun div(a: Any, b: Any): Any {
        val d = b as? Double ?: throw dim()
        if (d == 0.0) throw CalcError("Math ERROR")
        return scale(a, 1 / d)
    }

    private fun pow(a: Any, e: Double): Any {
        if (a is Double) {
            if (e == -1.0) { if (a == 0.0) throw CalcError("Math ERROR"); return 1 / a }
            return a.pow(e)
        }
        a as Mx
        if (a.vector || a.rows != a.cols) throw dim()
        if (e == -1.0) return Mx(a.rows, a.cols, MatMath.inverse(a.v))
        if (e != Math.rint(e) || e < 1 || e > 9) throw CalcError("Math ERROR")
        var r: Mx = a
        repeat(e.toInt() - 1) { r = Mx(a.rows, a.cols, MatMath.mul(r.v, a.v)) }
        return r
    }
}

/** The numbers that STAT mode hands to expressions: x̄, σx, Σx², A, B, r and the rest. */
fun statValues(kind: String, x: List<Double>, y: List<Double>, f: List<Double>): Pair<Map<String, Double>, Regression?> {
    val n = f.sum()
    if (n <= 0) throw CalcError("Math ERROR")
    val out = LinkedHashMap<String, Double>()
    fun sum(g: (Int) -> Double) = x.indices.sumOf { g(it) * f[it] }
    val sx = sum { x[it] }; val sx2 = sum { x[it] * x[it] }
    val mean = sx / n
    out["Ñ"] = n; out["x̄"] = mean; out["Σx"] = sx; out["Σx²"] = sx2
    out["σx"] = sqrt(max(0.0, sx2 / n - mean * mean))
    out["sx"] = if (n > 1) sqrt(max(0.0, (sx2 - n * mean * mean) / (n - 1))) else Double.NaN
    out["minX"] = x.min(); out["maxX"] = x.max()
    val sorted = ArrayList<Double>()
    x.indices.sortedBy { x[it] }.forEach { i -> repeat(f[i].toInt().coerceAtMost(100000)) { sorted.add(x[i]) } }
    fun median(a: List<Double>): Double = if (a.isEmpty()) Double.NaN else if (a.size % 2 == 1) a[a.size / 2] else (a[a.size / 2 - 1] + a[a.size / 2]) / 2
    val half = sorted.size / 2
    out["Q1"] = median(sorted.subList(0, half)); out["Med"] = median(sorted)
    out["Q3"] = median(sorted.subList(if (sorted.size % 2 == 1) half + 1 else half, sorted.size))
    if (kind == "1-VAR") return out to null
    val sy = sum { y[it] }; val sy2 = sum { y[it] * y[it] }
    val my = sy / n
    out["ȳ"] = my; out["Σy"] = sy; out["Σy²"] = sy2
    out["σy"] = sqrt(max(0.0, sy2 / n - my * my))
    out["sy"] = if (n > 1) sqrt(max(0.0, (sy2 - n * my * my) / (n - 1))) else Double.NaN
    out["Σxy"] = sum { x[it] * y[it] }
    out["Σx³"] = sum { x[it] * x[it] * x[it] }
    out["Σx²y"] = sum { x[it] * x[it] * y[it] }
    out["Σx⁴"] = sum { x[it] * x[it] * x[it] * x[it] }
    out["minY"] = y.min(); out["maxY"] = y.max()
    val reg = StatMath.twoVar(kind, x, y, f).regression
    if (reg != null) {
        out["Ⓐ"] = reg.a; out["Ⓑ"] = reg.b
        if (kind == "_+CX²") out["Ⓒ"] = reg.c
        out["Ⓡ"] = reg.r
    }
    return out to reg
}