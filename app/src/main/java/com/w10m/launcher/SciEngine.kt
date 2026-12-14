package com.w10m.launcher

import java.math.BigDecimal
import java.math.MathContext
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.atan
import kotlin.math.cbrt
import kotlin.math.cos
import kotlin.math.cosh
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sinh
import kotlin.math.sqrt
import kotlin.math.tan
import kotlin.math.tanh

/**
 * Scientific calculator in the Windows 10 manner: binary operators obey precedence (× ÷ Mod above + −,
 * xʸ above both), parentheses group, and functions (sin, log, n!, x², …) apply to the number on screen at
 * once. Angles in degrees, radians or gradians; HYP switches trig to the hyperbolic forms; F-E shows the
 * result in scientific notation. Results are doubles shown to 15 significant digits.
 */
class SciEngine {
    enum class Angle { DEG, RAD, GRAD }

    var entry = "0"; private set
    var error = false; private set
    var angle = Angle.DEG
    var hyp = false
    var fe = false
    var memory: Double? = null; private set

    private val tokens = ArrayList<String>()   // numbers, operators (+ − × ÷ ^ r m) and parentheses
    private var fresh = true

    /** The pending expression, as shown above the result. */
    val expression: String get() = tokens.joinToString(" ") { when (it) { "^" -> "^"; "r" -> "yroot"; "m" -> "Mod"; else -> it.toDoubleOrNull()?.let { v -> fmt(v) } ?: it } }

    private fun value(): Double = entry.replace(",", "").toDoubleOrNull() ?: 0.0
    private fun show(v: Double) {
        if (v.isNaN() || v.isInfinite()) { fail(); return }
        entry = plain(v); fresh = true
    }
    private fun fail() { clear(); error = true }

    fun clear() { entry = "0"; tokens.clear(); fresh = true; error = false }
    fun clearEntry() { if (error) clear() else { entry = "0"; fresh = true } }

    fun digit(d: Char) {
        if (error) clear()
        if (fresh) { entry = d.toString(); fresh = false; return }
        if (entry.count { it.isDigit() } >= 32) return
        entry = if (entry == "0") d.toString() else if (entry == "-0") "-$d" else entry + d
    }

    fun dot() {
        if (error) clear()
        if (fresh) { entry = "0."; fresh = false; return }
        if (!entry.contains('.') && !entry.contains('e')) entry += "."
    }

    /** Exp: start typing a power-of-ten exponent. */
    fun exp() { if (error) return; if (fresh) { entry = "1"; fresh = false }; if (!entry.contains('e')) entry += "e+" }

    fun backspace() {
        if (error) { clear(); return }
        if (fresh) return
        entry = entry.dropLast(1).let { if (it.endsWith("e+") || it.endsWith("e-")) it.dropLast(2) else it }
        if (entry.isEmpty() || entry == "-") { entry = "0"; fresh = true }
    }

    fun negate() {
        if (error) return
        if (entry.contains("e+")) entry = entry.replace("e+", "e-") else if (entry.contains("e-")) entry = entry.replace("e-", "e+")
        else if (entry != "0") entry = if (entry.startsWith("-")) entry.drop(1) else "-$entry"
    }

    fun pi() { if (!error) show(PI) }

    fun operator(o: String) {
        if (error) return
        // A second operator in a row replaces the first.
        if (fresh && tokens.isNotEmpty() && tokens.last() in OPS) { tokens[tokens.size - 1] = o; return }
        tokens += entry.replace(",", ""); tokens += o; fresh = true
        // Show the running value of everything that can already be worked out, as Windows does.
        partial()?.let { entry = plain(it) }
    }

    fun open() { if (error) return; if (!fresh) return; tokens += "("; entry = "0" }

    fun close() {
        if (error) return
        val i = tokens.lastIndexOf("(")
        if (i < 0) return
        val sub = tokens.subList(i + 1, tokens.size).toMutableList().apply { add(entry.replace(",", "")) }
        val v = evaluate(sub) ?: return fail()
        while (tokens.size > i) tokens.removeAt(tokens.size - 1)
        show(v)
    }

    fun equals() {
        if (error) return
        val all = tokens.toMutableList().apply { add(entry.replace(",", "")) }
        repeat(all.count { it == "(" } - all.count { it == ")" }) { all += ")" }
        val v = evaluate(all) ?: return fail()
        tokens.clear(); show(v)
    }

    /** Functions applied to the number on screen. [second] selects the shifted (↑) form. */
    fun function(name: String) {
        if (error) return
        val x = value()
        val r = when (name) {
            "x²" -> x * x
            "x³" -> x * x * x
            "√" -> if (x < 0) Double.NaN else sqrt(x)
            "³√" -> cbrt(x)
            "10ˣ" -> 10.0.pow(x)
            "eˣ" -> exp(x)
            "log" -> if (x <= 0) Double.NaN else log10(x)
            "ln" -> if (x <= 0) Double.NaN else ln(x)
            "n!" -> factorial(x)
            "1/x" -> if (x == 0.0) Double.NaN else 1 / x
            "sin" -> if (hyp) sinh(x) else sin(toRad(x))
            "cos" -> if (hyp) cosh(x) else cos(toRad(x))
            "tan" -> if (hyp) tanh(x) else tan(toRad(x))
            "sin⁻¹" -> if (hyp) kotlin.math.asinh(x) else fromRad(asin(x))
            "cos⁻¹" -> if (hyp) kotlin.math.acosh(x) else fromRad(acos(x))
            "tan⁻¹" -> if (hyp) kotlin.math.atanh(x) else fromRad(atan(x))
            "%" -> x / 100
            else -> x
        }
        // Clean up the floating-point noise of exact trig values (sin 180° = 0, tan 45° = 1).
        show(if (abs(r) < 1e-15) 0.0 else r)
    }

    private fun factorial(x: Double): Double {
        if (x < 0 || x != floor(x) || x > 170) return Double.NaN
        var r = 1.0; for (i in 2..x.toInt()) r *= i; return r
    }

    private fun toRad(x: Double) = when (angle) { Angle.DEG -> x * PI / 180; Angle.RAD -> x; Angle.GRAD -> x * PI / 200 }
    private fun fromRad(x: Double) = when (angle) { Angle.DEG -> x * 180 / PI; Angle.RAD -> x; Angle.GRAD -> x * 200 / PI }

    // Memory
    fun memClear() { memory = null }
    fun memStore() { if (!error) { memory = value(); fresh = true } }
    fun memRecall() { memory?.let { show(it) } }
    fun memAdd() { if (!error) { memory = (memory ?: 0.0) + value(); fresh = true } }
    fun memSub() { if (!error) { memory = (memory ?: 0.0) - value(); fresh = true } }

    // ---------------------------------------------------------------- evaluation

    private fun prec(o: String) = when (o) { "+", "−" -> 1; "×", "÷", "m" -> 2; "^", "r" -> 3; else -> 0 }

    private fun apply(a: Double, o: String, b: Double): Double = when (o) {
        "+" -> a + b; "−" -> a - b; "×" -> a * b
        "÷" -> if (b == 0.0) Double.NaN else a / b
        "m" -> if (b == 0.0) Double.NaN else a - b * floor(a / b)
        "^" -> a.pow(b)
        "r" -> if (b == 0.0) Double.NaN else if (a < 0 && b % 2.0 == 1.0) -(-a).pow(1 / b) else a.pow(1 / b)
        else -> Double.NaN
    }

    /** Shunting-yard over the token list; null on a malformed expression. */
    private fun evaluate(t: List<String>): Double? {
        val out = ArrayList<Double>(); val ops = ArrayList<String>()
        fun reduce(): Boolean {
            val o = ops.removeAt(ops.size - 1); if (out.size < 2) return false
            val b = out.removeAt(out.size - 1); val a = out.removeAt(out.size - 1)
            out += apply(a, o, b); return true
        }
        for (k in t) when {
            k == "(" -> ops += k
            k == ")" -> { while (ops.isNotEmpty() && ops.last() != "(") if (!reduce()) return null; if (ops.isNotEmpty()) ops.removeAt(ops.size - 1) }
            k in OPS -> {
                // xʸ is right-associative; the rest associate left.
                while (ops.isNotEmpty() && ops.last() != "(" && (prec(ops.last()) > prec(k) || (prec(ops.last()) == prec(k) && k != "^" && k != "r"))) if (!reduce()) return null
                ops += k
            }
            else -> out += (k.toDoubleOrNull() ?: return null)
        }
        while (ops.isNotEmpty()) { if (ops.last() == "(") { ops.removeAt(ops.size - 1); continue }; if (!reduce()) return null }
        return out.singleOrNull()
    }

    /** Value of the expression so far when the last operator binds no tighter than those before it. */
    private fun partial(): Double? {
        if (tokens.contains("(")) return null
        val body = tokens.dropLast(1)
        val last = tokens.last()
        if (body.any { it in OPS && prec(it) < prec(last) }) return null
        return evaluate(body)
    }

    fun display(): String = if (fe) sci(value()) else entry.let { e -> if (e.contains('e')) e else CalcEngine.format(e) }

    private fun plain(v: Double): String {
        if (v == 0.0) return "0"
        val a = abs(v)
        if (a >= 1e16 || a < 1e-15) return sci(v)
        return BigDecimal(v).round(MathContext(15)).stripTrailingZeros().toPlainString()
    }

    private fun fmt(v: Double) = if (fe) sci(v) else CalcEngine.format(plain(v))

    private fun sci(v: Double): String {
        if (v == 0.0) return "0.e+0"
        val e = floor(log10(abs(v))).toInt()
        val m = BigDecimal(v / 10.0.pow(e)).round(MathContext(15)).stripTrailingZeros().toPlainString()
        return (if (m.contains('.')) m else "$m.") + "e" + (if (e >= 0) "+" else "") + e
    }

    companion object { val OPS = setOf("+", "−", "×", "÷", "^", "r", "m") }
}
