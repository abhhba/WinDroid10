package com.w10m.launcher

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.os.Bundle
import android.text.TextPaint
import android.text.TextUtils
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.widget.Toast
import java.util.Locale

/**
 * Calculator, measured on a Lumia 950 XL (1440x2560, 4 px = 1 epx; y from the bottom of the 21 epx status bar).
 *
 * Shared: title bar (hamburger at 12.25 epx, mode name SemiBold 12.25 at 52.75 epx, #333 history glyph),
 * result SemiBold 40 right-aligned 13 epx in with baseline 113.75 epx, expression above it.
 *
 * Standard: memory row centred 177.9 epx; six rows of four 90 epx keys from 197.25 epx — the first on
 * black, the rest on #1F1F1F. Digits SemiBold 24, word keys Regular 17.5, operators drawn.
 *
 * Scientific: DEG / HYP / F-E row centred 177.75 epx, a rule at 196.5, memory row at 217.25, a rule at
 * 236.75; seven rows of five 72 epx keys from 237.75 epx — two 48 epx rows on black (functions), then five
 * on #1F1F1F. ↑ swaps in the second functions (x³, ʸ√x, sin⁻¹ …, ³√x, eˣ, ln).
 *
 * The hamburger opens the mode pane: 224 epx, #2B2B2B, 42 epx rows (label at 52.75 epx), the current mode
 * on the accent at 65 %; "About" sits at the bottom.
 */
class CalculatorActivity : Activity() {

    private companion object { val MATH: android.graphics.Typeface = android.graphics.Typeface.create(android.graphics.Typeface.SERIF, android.graphics.Typeface.ITALIC) }

    private lateinit var p: Palette
    private lateinit var shell: Shell
    private lateinit var view: CalcView
    private val std = CalcEngine()
    private val sci = SciEngine()
    private var mode = 0           // 0 standard, 1 scientific
    private var second = false     // ↑
    private var menuOpen = false
    private val zh = Locale.getDefault().language == "zh"
    private fun t(c: String, e: String) = if (zh) c else e
    private val modes get() = listOf(getString(R.string.calc_standard), t("科学", "Scientific"))

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = Prefs(this); p = prefs.palette()
        mode = getSharedPreferences("w10m_calc", MODE_PRIVATE).getInt("mode", 0)
        shell = Shell(this, prefs, p)
        view = CalcView(this)
        shell.setContent(view)
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        when {
            shell.handleBack() -> Unit
            menuOpen -> { menuOpen = false; view.invalidate() }
            else -> @Suppress("DEPRECATION") super.onBackPressed()
        }
    }

    private fun setMode(m: Int) {
        mode = m; second = false; menuOpen = false
        getSharedPreferences("w10m_calc", MODE_PRIVATE).edit().putInt("mode", m).apply()
        view.invalidate()
        Motion.pageRefresh(view)
    }

    private inner class CalcView(c: Context) : View(c) {
        private val stdKeys = listOf(
            "%", "√", "x²", "¹/x",
            "CE", "C", "⌫", "÷",
            "7", "8", "9", "×",
            "4", "5", "6", "−",
            "1", "2", "3", "+",
            "±", "0", ".", "=",
        )
        private fun sciKeys() = listOf(
            if (second) "x³" else "x²", if (second) "ʸ√x" else "xʸ", if (second) "sin⁻¹" else "sin", if (second) "cos⁻¹" else "cos", if (second) "tan⁻¹" else "tan",
            if (second) "³√" else "√", if (second) "eˣ" else "10ˣ", if (second) "ln" else "log", "Exp", "Mod",
            "↑", "CE", "C", "⌫", "÷",
            "π", "7", "8", "9", "×",
            "n!", "4", "5", "6", "−",
            "±", "1", "2", "3", "+",
            "(", ")", "0", ".", "=",
        )
        private val mem = listOf("MC", "MR", "M+", "M-", "MS", "M▾")
        private val title = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = c.sp(12.25f); typeface = Metro.semibold(c) }
        private val expr = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = c.sp(12f); typeface = Metro.regular(c); textAlign = Paint.Align.RIGHT }
        private val big = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Metro.semibold(c); textAlign = Paint.Align.RIGHT }
        private val lp = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.BUTT }
        private val memP = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = c.sp(10.5f); typeface = Metro.regular(c); textAlign = Paint.Align.CENTER }
        private val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
        private val mp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = c.sp(12.25f); typeface = Metro.regular(c) }
        private val fill = Paint()
        private val gp = Paint(Paint.ANTI_ALIAS_FLAG)
        private var pressedKey = -1
        private var pressedMem = -1
        private var pressedTop = -1

        private val padBg get() = if (p.dark) 0xFF1F1F1F.toInt() else 0xFFE6E6E6.toInt()
        private val rule get() = if (p.dark) 0xFF191919.toInt() else 0xFFE6E6E6.toInt()
        private val dim get() = if (p.dark) 0xFF333333.toInt() else 0xFFCCCCCC.toInt()
        private val mid get() = if (p.dark) 0xFF999999.toInt() else 0xFF666666.toInt()

        private val keys get() = if (mode == 0) stdKeys else sciKeys()
        private val cols get() = if (mode == 0) 4 else 5
        private val keysTop get() = dp(if (mode == 0) 197.25f else 237.75f)
        private fun memY() = dp(if (mode == 0) 177.9f else 217.25f)
        private fun colW() = width / cols.toFloat()
        /** Row tops: standard = six equal rows; scientific = two 48 epx rows then five equal rows. */
        private fun rowTop(r: Int): Float = if (mode == 0) keysTop + r * (height - keysTop) / 6f
            else if (r <= 2) keysTop + r * dp(48f) else keysTop + dp(96f) + (r - 2) * (height - keysTop - dp(96f)) / 5f
        private fun rowCount() = if (mode == 0) 6 else 7

        private val memory get() = if (mode == 0) std.memory != null else sci.memory != null
        private fun numeric(k: String) = k.length == 1 && (k[0].isDigit() || k in "±.÷×−+=")

        override fun onDraw(cv: Canvas) {
            cv.drawColor(p.bg)
            val u = dp(1f)
            // Title bar.
            val ty = dp(21.5f)
            fill.color = p.fg
            for (i in -1..1) cv.drawRect(dp(12.25f), ty + i * 4.75f * u - 0.5f * u, dp(29.5f), ty + i * 4.75f * u + 0.5f * u, fill)
            title.color = p.fg
            cv.drawText(modes[mode], dp(52.75f), ty - (title.ascent() + title.descent()) / 2, title)
            IconPack.glyph("calc_history")?.drawInk(cv, width - dp(20.1f), dp(23.6f), dp(14f), gp, dim)

            // Expression and result.
            val right = width - dp(13f)
            expr.color = p.fgMedium
            cv.drawText(if (mode == 0) std.expression else sci.expression, right, dp(67f), expr)
            val err = if (mode == 0) std.error else sci.error
            val text = if (err) getString(R.string.calc_error) else if (mode == 0) CalcEngine.format(std.entry) else sci.display()
            var size = sp(if (err) 24f else 40f)
            big.textSize = size
            val room = right - dp(13f)
            val tw = big.measureText(text)
            if (tw > room) { size = (size * room / tw).coerceAtLeast(sp(16f)); big.textSize = size }   // long results shrink to fit
            big.color = p.fg
            val tt = TextUtils.ellipsize(text, big, room, TextUtils.TruncateAt.START)
            cv.drawText(tt, 0, tt.length, right, dp(113.75f), big)

            // Scientific: angle unit, hyperbolic, F-E toggles, then rules around the memory row.
            if (mode == 1) {
                val ay = dp(177.75f)
                listOf(sci.angle.name, "HYP", "F-E").forEachIndexed { i, s ->
                    val on = i == 0 || (i == 1 && sci.hyp) || (i == 2 && sci.fe)
                    memP.color = if (i == pressedTop) p.fg else if (on) p.accent else mid
                    cv.drawText(s, dp(30f) + i * dp(60f), ay - (memP.ascent() + memP.descent()) / 2, memP)
                }
                fill.color = rule
                cv.drawRect(0f, dp(196.5f), width.toFloat(), dp(197.5f), fill)
                cv.drawRect(0f, dp(236.75f), width.toFloat(), dp(237.75f), fill)
            }

            // Memory row.
            mem.forEachIndexed { i, m ->
                val on = when (m) { "MC", "MR", "M▾" -> memory; else -> true }
                memP.color = when { !on -> dim; i == pressedMem -> p.accent; else -> mid }
                cv.drawText(m, dp(30f) + i * dp(60f), memY() - (memP.ascent() + memP.descent()) / 2, memP)
            }

            // Keys.
            val w = colW()
            val blackRows = if (mode == 0) 1 else 2
            fill.color = padBg
            cv.drawRect(0f, rowTop(blackRows), width.toFloat(), height.toFloat(), fill)
            if (mode == 0) { fill.color = rule; cv.drawRect(0f, keysTop, width.toFloat(), keysTop + u, fill) }
            val k = if (mode == 0) 1f else 0.8f        // scientific keys are smaller
            keys.forEachIndexed { i, key ->
                val r = i / cols
                val x = (i % cols) * w; val y = rowTop(r); val h = rowTop(r + 1) - y
                if (i == pressedKey || (key == "↑" && second)) {
                    fill.color = if (key == "↑" && second) p.accent else if (p.dark) 0xFF4C4C4C.toInt() else 0xFFBFBFBF.toInt()
                    cv.drawRect(x, y, x + w, y + h, fill)
                }
                drawKey(cv, key, x + w / 2, y + h / 2, u, k)
                // Scientific function rows carry a small grey up-arrow 16.25 epx below centre: they have a ↑ form.
                if (mode == 1 && r < 2) {
                    lp.color = 0xFF666666.toInt(); lp.strokeWidth = 0.75f * u
                    val ax = x + w / 2; val ay = y + h / 2 + 16.25f * u
                    cv.drawLine(ax, ay - 2.5f * u, ax, ay + 2.5f * u, lp)
                    cv.drawLine(ax - 1.5f * u, ay - 1f * u, ax, ay - 2.5f * u, lp); cv.drawLine(ax + 1.5f * u, ay - 1f * u, ax, ay - 2.5f * u, lp)
                }
            }

            if (menuOpen) drawMenu(cv, u)
        }

        private fun drawKey(cv: Canvas, key: String, cx: Float, cy: Float, u: Float, k: Float) {
            fill.color = p.fg
            val s = 1.5f * u * k; val half = 8.375f * u * k
            when (key) {
                "⌫" -> IconPack.glyph("calc_back")?.drawInk(cv, cx, cy, dp(17.5f) * k, gp, p.fg)
                // Operators are drawn: 16.75 epx wide, 1.5 epx strokes (950 XL).
                "÷" -> { cv.drawRect(cx - half, cy - s / 2, cx + half, cy + s / 2, fill)
                    gp.color = p.fg; cv.drawCircle(cx, cy - 6f * u * k, 1.25f * u * k, gp); cv.drawCircle(cx, cy + 6f * u * k, 1.25f * u * k, gp) }
                "−" -> cv.drawRect(cx - half, cy - s / 2, cx + half, cy + s / 2, fill)
                "+" -> { cv.drawRect(cx - half, cy - s / 2, cx + half, cy + s / 2, fill); cv.drawRect(cx - s / 2, cy - half, cx + s / 2, cy + half, fill) }
                "=" -> { cv.drawRect(cx - half, cy - 3.25f * u * k - s / 2, cx + half, cy - 3.25f * u * k + s / 2, fill)
                    cv.drawRect(cx - half, cy + 3.25f * u * k - s / 2, cx + half, cy + 3.25f * u * k + s / 2, fill) }
                "×" -> { lp.color = p.fg; lp.strokeWidth = s; val d = 7.375f * u * k
                    cv.drawLine(cx - d, cy - d, cx + d, cy + d, lp); cv.drawLine(cx - d, cy + d, cx + d, cy - d, lp) }
                "." -> { gp.color = p.fg; cv.drawCircle(cx, cy + 4.5f * u * k, 1.75f * u * k, gp) }
                "x²", "x³", "¹/x", "√", "³√", "xʸ", "ʸ√x", "10ˣ", "eˣ", "π" -> {
                    tp.color = p.fg; tp.typeface = MATH; tp.textSize = sp(if (mode == 0) 17.5f else 15f)
                    cv.drawText(key, cx, cy - (tp.ascent() + tp.descent()) / 2, tp)
                }
                "↑" -> { lp.color = p.fg; lp.strokeWidth = 1.25f * u
                    cv.drawLine(cx, cy - 7 * u, cx, cy + 7 * u, lp); cv.drawLine(cx - 5 * u, cy - 2 * u, cx, cy - 7 * u, lp); cv.drawLine(cx + 5 * u, cy - 2 * u, cx, cy - 7 * u, lp) }
                else -> {
                    // Digits and ± SemiBold; word keys Regular.
                    tp.color = p.fg
                    val num = numeric(key)
                    tp.typeface = if (num) Metro.semibold(context) else Metro.regular(context)
                    tp.textSize = sp(if (num) 24f * k else if (mode == 0) 17.5f else 13.5f)
                    cv.drawText(key, cx, cy - (tp.ascent() + tp.descent()) / 2, tp)
                }
            }
        }

        // ---------------------------------------------------------------- mode pane

        private val paneW get() = dp(224f)
        private fun menuItemY(i: Int) = dp(63.75f) + i * dp(42f)

        private fun drawMenu(cv: Canvas, u: Float) {
            fill.color = if (p.dark) 0xFF2B2B2B.toInt() else 0xFFF2F2F2.toInt()
            cv.drawRect(0f, 0f, paneW, height.toFloat(), fill)
            val ty = dp(21.5f)
            fill.color = p.fg
            for (i in -1..1) cv.drawRect(dp(12.25f), ty + i * 4.75f * u - 0.5f * u, dp(29.5f), ty + i * 4.75f * u + 0.5f * u, fill)
            title.color = p.fg
            cv.drawText(t("计算器", "Calculator"), dp(52.75f), ty - (title.ascent() + title.descent()) / 2, title)
            modes.forEachIndexed { i, s ->
                val cy = menuItemY(i)
                if (i == mode) { fill.color = (p.accent and 0x00FFFFFF) or 0xA6000000.toInt(); cv.drawRect(0f, cy - dp(20.9f), paneW, cy + dp(20.9f), fill) }
                mp.color = p.fg
                cv.drawText(s, dp(52.75f), cy - (mp.ascent() + mp.descent()) / 2, mp)
            }
            // About: an "i" in a circle at the bottom.
            val ay = height - dp(21.5f)
            lp.color = p.fg; lp.strokeWidth = u
            cv.drawCircle(dp(20.9f), ay, dp(7f), lp)
            fill.color = p.fg
            cv.drawRect(dp(20.4f), ay - dp(1.5f), dp(21.4f), ay + dp(3.5f), fill); cv.drawRect(dp(20.4f), ay - dp(4f), dp(21.4f), ay - dp(3f), fill)
            mp.color = p.fg
            cv.drawText(t("关于", "About"), dp(52.75f), ay - (mp.ascent() + mp.descent()) / 2, mp)
        }

        private fun menuTap(x: Float, y: Float) {
            if (x > paneW || y < dp(42f)) { menuOpen = false; invalidate(); return }
            if (y > height - dp(42f)) {
                Toast.makeText(context, t("计算器 · 标准和科学计算", "Calculator · standard and scientific"), Toast.LENGTH_SHORT).show(); return
            }
            val i = Math.round((y - dp(63.75f)) / dp(42f))
            if (i in modes.indices) setMode(i)
        }

        // ---------------------------------------------------------------- touch

        private fun keyAt(x: Float, y: Float): Int {
            if (y < keysTop) return -1
            var r = 0
            while (r < rowCount() - 1 && y >= rowTop(r + 1)) r++
            return r * cols + (x / colW()).toInt().coerceIn(0, cols - 1)
        }

        private fun memAt(x: Float, y: Float) = if (y in memY() - dp(12f)..memY() + dp(12f)) (x / dp(60f)).toInt().coerceIn(0, 5) else -1
        private fun topAt(x: Float, y: Float) = if (mode == 1 && y in dp(165f)..dp(190f)) (x / dp(60f)).toInt().takeIf { it in 0..2 } ?: -1 else -1

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(e: MotionEvent): Boolean {
            if (menuOpen) { if (e.actionMasked == MotionEvent.ACTION_UP) menuTap(e.x, e.y); return true }
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    pressedKey = keyAt(e.x, e.y); pressedMem = memAt(e.x, e.y); pressedTop = topAt(e.x, e.y)
                    if (pressedKey >= 0 || pressedMem >= 0 || pressedTop >= 0) performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                    invalidate()
                }
                MotionEvent.ACTION_UP -> {
                    val k = pressedKey; val m = pressedMem; val tp0 = pressedTop
                    pressedKey = -1; pressedMem = -1; pressedTop = -1
                    if (e.y < dp(43f) && e.x < dp(44f)) { menuOpen = true; invalidate(); return true }
                    if (k >= 0 && k == keyAt(e.x, e.y)) press(keys[k])
                    if (m >= 0 && m == memAt(e.x, e.y)) memory(mem[m])
                    if (tp0 >= 0 && tp0 == topAt(e.x, e.y)) when (tp0) {
                        0 -> sci.angle = SciEngine.Angle.entries[(sci.angle.ordinal + 1) % 3]
                        1 -> sci.hyp = !sci.hyp
                        2 -> sci.fe = !sci.fe
                    }
                    invalidate()
                }
                MotionEvent.ACTION_CANCEL -> { pressedKey = -1; pressedMem = -1; pressedTop = -1; invalidate() }
            }
            return true
        }

        private fun memory(m: String) {
            if (mode == 0) when (m) { "MC" -> std.memClear(); "MR" -> std.memRecall(); "M+" -> std.memAdd(); "M-" -> std.memSub(); "MS" -> std.memStore() }
            else when (m) { "MC" -> sci.memClear(); "MR" -> sci.memRecall(); "M+" -> sci.memAdd(); "M-" -> sci.memSub(); "MS" -> sci.memStore() }
        }

        private fun press(k: String) {
            if (mode == 0) when (k) {
                "%" -> std.percent(); "√" -> std.sqrt(); "x²" -> std.square(); "¹/x" -> std.reciprocal()
                "CE" -> std.clearEntry(); "C" -> std.clear(); "⌫" -> std.backspace()
                "÷", "×", "−", "+" -> std.operator(k[0])
                "±" -> std.negate(); "." -> std.dot(); "=" -> std.equals()
                else -> std.digit(k[0])
            } else {
                when (k) {
                    "↑" -> { second = !second; return }
                    "CE" -> sci.clearEntry(); "C" -> sci.clear(); "⌫" -> sci.backspace()
                    "÷", "×", "−", "+" -> sci.operator(k)
                    "xʸ" -> sci.operator("^"); "ʸ√x" -> sci.operator("r"); "Mod" -> sci.operator("m")
                    "(" -> sci.open(); ")" -> sci.close()
                    "±" -> sci.negate(); "." -> sci.dot(); "=" -> sci.equals()
                    "π" -> sci.pi(); "Exp" -> sci.exp()
                    "x²", "x³", "√", "³√", "10ˣ", "eˣ", "log", "ln", "n!", "sin", "cos", "tan", "sin⁻¹", "cos⁻¹", "tan⁻¹" -> sci.function(k)
                    else -> sci.digit(k[0])
                }
                if (second && k != "↑") second = false   // the shift applies to one key, as on Windows
            }
        }
    }
}
