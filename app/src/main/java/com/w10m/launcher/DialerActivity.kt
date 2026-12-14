package com.w10m.launcher

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.media.AudioManager
import android.media.ToneGenerator
import android.net.Uri
import android.os.Bundle
import android.provider.CallLog
import android.provider.ContactsContract
import android.telecom.TelecomManager
import android.telephony.TelephonyManager
import android.text.TextPaint
import android.text.TextUtils
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Phone, measured on a Lumia 950 XL (1440x2560, 4 px = 1 epx; y from the bottom of the 21 epx status bar):
 *  - #1F1F1F page; three icon tabs (history · speed dial · keypad) 65 epx apart, glyphs centred 23.6 epx
 *    down, a 61.5 x 1.75 epx accent bar under the selected one; "无 SIM 卡" right-aligned 61.75 epx down;
 *  - history: 63.25 epx rows from 75.6 epx; #A5A5A5 42 epx avatar at 15 epx; name SemiBold 12.25 at
 *    71.5 epx (10.6 epx above the row centre), "date, kind" Regular 12.25 #A5A5A5 (9.4 epx below); card glyph at
 *    the right; app bar voicemail · people · search · "…";
 *  - keypad: recent / matching numbers on a 56 epx pitch from 143.5 epx, a "=" grip at 272.5 epx, four key
 *    rows (56.1 epx) of three 120 epx cells — Light 25 digit at 38.75 epx, #A5A5A5 letters at 53.5 epx on the
 *    same baseline — and a 63 epx call bar (#333, accent once a number is typed).
 */
class DialerActivity : Activity() {

    private lateinit var p: Palette
    private lateinit var prefs: Prefs
    private lateinit var shell: Shell
    private lateinit var tabs: Tabs
    private lateinit var historyPage: FrameLayout
    private lateinit var history: LinearLayout
    private lateinit var speedPage: FrameLayout
    private lateinit var speedList: LinearLayout
    private lateinit var keypad: Keypad
    private var number = ""
    private var tone: ToneGenerator? = null
    private var pendingCall: String? = null
    private var calls: List<Call> = emptyList()

    private class Call(val number: String, val name: String?, val type: Int, val date: Long, val count: Int)

    private val zh = Locale.getDefault().language == "zh"
    private fun t(c: String, e: String) = if (zh) c else e
    private val bg get() = if (p.dark) 0xFF1F1F1F.toInt() else 0xFFF2F2F2.toInt()
    private val sub get() = if (p.dark) 0xFFA5A5A5.toInt() else 0xFF5A5A5A.toInt()
    private val speedPrefs by lazy { getSharedPreferences("w10m_speed", MODE_PRIVATE) }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() { if (!shell.handleBack()) @Suppress("DEPRECATION") super.onBackPressed() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this); p = prefs.palette()
        shell = Shell(this, prefs, p)
        shell.status?.setBackgroundColor(bg)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(bg) }
        tabs = Tabs(this)
        root.addView(tabs, LinearLayout.LayoutParams(-1, dpi(47.25f)))
        val content = FrameLayout(this)

        history = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        historyPage = page(ScrollView(this).apply { addView(history); overScrollMode = View.OVER_SCROLL_NEVER; isVerticalScrollBarEnabled = false },
            listOf("ph_voicemail" to { voicemail() }, "ph_people" to { openPeople() }, "ph_search" to { showTab(2) }))
        content.addView(historyPage, FrameLayout.LayoutParams(-1, -1))

        speedList = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        speedPage = page(ScrollView(this).apply { addView(speedList); overScrollMode = View.OVER_SCROLL_NEVER },
            listOf("ph_voicemail" to { voicemail() }, "ph_people" to { openPeople() }, "bar_add" to { pickSpeed() }))
        content.addView(speedPage, FrameLayout.LayoutParams(-1, -1))

        keypad = Keypad(this)
        content.addView(keypad, FrameLayout.LayoutParams(-1, -1))
        root.addView(content, LinearLayout.LayoutParams(-1, 0, 1f))
        shell.setContent(root)

        intent?.data?.takeIf { it.scheme == "tel" }?.schemeSpecificPart?.let { number = it }
        showTab(if (number.isEmpty() && has(Manifest.permission.READ_CALL_LOG)) 0 else 2)
        try { tone = ToneGenerator(AudioManager.STREAM_DTMF, 60) } catch (_: Exception) {}
    }

    override fun onDestroy() { super.onDestroy(); tone?.release() }
    override fun onResume() { super.onResume(); loadHistory(); loadSpeed() }

    private fun has(perm: String) = checkSelfPermission(perm) == PackageManager.PERMISSION_GRANTED

    private fun showTab(i: Int) {
        tabs.selected = i; tabs.invalidate()
        historyPage.visibility = if (i == 0) View.VISIBLE else View.GONE
        speedPage.visibility = if (i == 1) View.VISIBLE else View.GONE
        keypad.visibility = if (i == 2) View.VISIBLE else View.GONE
    }

    /** A page with the "无 SIM 卡" line above its list and a 42 epx app bar (59.5 epx buttons + "…"). */
    private fun page(list: View, buttons: List<Pair<String, () -> Unit>>): FrameLayout = FrameLayout(this).apply {
        val col = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        col.addView(SimLine(context), LinearLayout.LayoutParams(-1, dpi(28.35f)))
        col.addView(list, LinearLayout.LayoutParams(-1, 0, 1f))
        val bar = LinearLayout(context).apply { gravity = android.view.Gravity.END }
        val gp = Paint(Paint.ANTI_ALIAS_FLAG)
        for ((g, tap) in buttons) bar.addView(GlyphButton(context, p.fg) { c, _, cx, cy, u ->
            IconPack.glyph(g)?.draw(c, cx - 10 * u, cy - 10 * u, 20 * u, gp, p.fg)
        }.apply { setOnClickListener { tap() } }, LinearLayout.LayoutParams(dpi(59.5f), -1))
        bar.addView(GlyphButton(context, p.fg) { c, _, cx, cy, u ->
            gp.color = p.fg; for (k in -1..1) c.drawCircle(cx + k * 7.5f * u, cy + 2.5f * u, 1.125f * u, gp)
        }, LinearLayout.LayoutParams(dpi(42f), -1))
        col.addView(bar, LinearLayout.LayoutParams(-1, dpi(42f)))
        addView(col, FrameLayout.LayoutParams(-1, -1))
    }

    private fun noSim(): Boolean = try {
        (getSystemService(Context.TELEPHONY_SERVICE) as TelephonyManager).simState != TelephonyManager.SIM_STATE_READY
    } catch (_: Exception) { false }

    /** "无 SIM 卡", Regular 10.5 #A5A5A5, right edge 14.5 epx in, centred 14.5 epx below the tabs. */
    private inner class SimLine(c: Context) : View(c) {
        private val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = sp(10.5f); typeface = Metro.regular(c); textAlign = Paint.Align.RIGHT }
        override fun onDraw(cv: Canvas) {
            if (!noSim()) return
            tp.color = sub
            cv.drawText(t("无 SIM 卡", "No SIM"), width - dp(14.5f), dp(14.5f) - (tp.ascent() + tp.descent()) / 2, tp)
        }
    }

    // ---------------------------------------------------------------- calling

    private fun call(num: String) {
        if (num.isEmpty()) return
        if (has(Manifest.permission.CALL_PHONE)) {
            try { startActivity(Intent(Intent.ACTION_CALL, Uri.fromParts("tel", num, null))); return } catch (_: Exception) {}
        } else { pendingCall = num; requestPermissions(arrayOf(Manifest.permission.CALL_PHONE), REQ_CALL); return }
        handOff(num)
    }

    /** Without the call permission, hand the number to the system phone app. */
    private fun handOff(num: String) {
        val i = Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", num, null))
        (getSystemService(Context.TELECOM_SERVICE) as? TelecomManager)?.defaultDialerPackage
            ?.takeIf { it != packageName }?.let { i.setPackage(it) }
        try { startActivity(i) } catch (_: Exception) {}
    }

    private fun voicemail() {
        try { startActivity(Intent(Intent.ACTION_CALL, Uri.parse("voicemail:"))) } catch (_: Exception) { handOff("") }
    }

    private fun openPeople() { try { startActivity(Intent(this, PeopleActivity::class.java)) } catch (_: Exception) {} }

    private fun contactCard(num: String) {
        val i = Intent(Intent.ACTION_INSERT_OR_EDIT).setType(ContactsContract.Contacts.CONTENT_ITEM_TYPE)
            .putExtra(ContactsContract.Intents.Insert.PHONE, num)
        try { startActivity(i) } catch (_: Exception) {}
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        val ok = grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED
        when (requestCode) {
            REQ_CALL -> pendingCall?.let { if (ok) call(it) else handOff(it) }.also { pendingCall = null }
            REQ_LOG -> loadHistory()
        }
    }

    // ---------------------------------------------------------------- history

    private fun loadHistory() {
        history.removeAllViews()
        val m = dpi(14.25f)
        if (!has(Manifest.permission.READ_CALL_LOG)) {
            history.addView(textRow(getString(R.string.history_permission)))
            history.addView(metroButton(this, p, getString(R.string.grant)) {
                requestPermissions(arrayOf(Manifest.permission.READ_CALL_LOG), REQ_LOG)
            }, LinearLayout.LayoutParams(-2, dpi(32f)).apply { leftMargin = m; topMargin = dpi(12f) })
            calls = emptyList(); keypad.invalidate()
            return
        }
        val raw = ArrayList<Call>()
        try {
            contentResolver.query(CallLog.Calls.CONTENT_URI,
                arrayOf(CallLog.Calls.NUMBER, CallLog.Calls.CACHED_NAME, CallLog.Calls.TYPE, CallLog.Calls.DATE),
                null, null, CallLog.Calls.DATE + " DESC")?.use { c ->
                while (c.moveToNext() && raw.size < 300) raw += Call(c.getString(0).orEmpty(), c.getString(1), c.getInt(2), c.getLong(3), 1)
            }
        } catch (_: Exception) {}
        // Consecutive calls with the same number and kind collapse into one row with a count, as on W10M.
        val grouped = ArrayList<Call>()
        for (c in raw) {
            val last = grouped.lastOrNull()
            if (last != null && last.number == c.number && last.type == c.type) grouped[grouped.size - 1] = Call(last.number, last.name, last.type, last.date, last.count + 1)
            else grouped += c
        }
        calls = grouped
        for (c in grouped.take(100)) history.addView(HistoryRow(c), LinearLayout.LayoutParams(-1, dpi(63.25f)))
        if (grouped.isEmpty()) history.addView(textRow(getString(R.string.no_history)))
        keypad.invalidate()
    }

    private fun textRow(s: String) = android.widget.TextView(this).apply {
        text = s; textSize = 12.25f; typeface = Metro.regular(context); setTextColor(p.fg)
        setPadding(dpi(14.25f), dpi(96f - 28.35f - 47.25f - 8f), dpi(14.25f), 0)
    }

    private fun formatNumber(n: String): String {
        val d = n.filter { it.isDigit() }
        // Mainland mobile numbers read 3-4-4, as the device shows them.
        return if (d.length == 11 && d.startsWith("1")) "${d.substring(0, 3)} ${d.substring(3, 7)} ${d.substring(7)}" else n
    }

    private fun kind(type: Int) = when (type) {
        CallLog.Calls.OUTGOING_TYPE -> t("拨出", "outgoing")
        CallLog.Calls.MISSED_TYPE, CallLog.Calls.REJECTED_TYPE -> t("未接", "missed")
        else -> t("来电", "incoming")
    }

    private inner class HistoryRow(val c: Call) : View(this@DialerActivity) {
        private val name = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = sp(12.25f); typeface = Metro.semibold(context) }
        private val detail = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = sp(12.25f); typeface = Metro.regular(context) }
        private val fp = Paint(Paint.ANTI_ALIAS_FLAG)
        init {
            isClickable = true
            setOnClickListener { _ -> call(c.number) }
        }
        override fun onDraw(cv: Canvas) {
            val u = dp(1f); val cy = height / 2f
            fp.color = sub; cv.drawCircle(15 * u + 21 * u, cy, 21 * u, fp)
            IconPack.glyph("ph_avatar")?.draw(cv, 36 * u - 11.25f * u, cy - 11.25f * u, 22.5f * u, fp, bg)
            val x = 71.5f * u; val room = width - x - 48 * u
            val missed = c.type == CallLog.Calls.MISSED_TYPE || c.type == CallLog.Calls.REJECTED_TYPE
            name.color = if (missed) p.accent else p.fg
            val label = (c.name?.takeIf { it.isNotEmpty() } ?: formatNumber(c.number).ifEmpty { getString(R.string.unknown_number) }) +
                if (c.count > 1) " (${c.count})" else ""
            val t1 = TextUtils.ellipsize(label, name, room, TextUtils.TruncateAt.END)
            cv.drawText(t1, 0, t1.length, x, cy - 10.6f * u - (name.ascent() + name.descent()) / 2, name)
            detail.color = sub
            val d = SimpleDateFormat("yyyy/M/d", Locale.getDefault()).format(Date(c.date)) + t("，", ", ") + kind(c.type)
            val t2 = TextUtils.ellipsize(d, detail, room, TextUtils.TruncateAt.END)
            cv.drawText(t2, 0, t2.length, x, cy + 9.4f * u - (detail.ascent() + detail.descent()) / 2, detail)
            IconPack.glyph("ph_card")?.draw(cv, width - 22 * u - 8 * u, cy - 8 * u, 16 * u, fp, p.fg)
        }
        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(e: MotionEvent): Boolean {
            if (e.actionMasked == MotionEvent.ACTION_UP && e.x > width - dp(44f)) { contactCard(c.number); return true }
            return super.onTouchEvent(e)
        }
    }

    // ---------------------------------------------------------------- speed dial

    private fun loadSpeed() {
        speedList.removeAllViews()
        val entries = speedPrefs.getString("list", "")!!.split('\n').filter { it.contains('\t') }.map { it.substringBefore('\t') to it.substringAfter('\t') }
        if (entries.isEmpty()) speedList.addView(textRow(t("选择加号(+)以将你经常呼叫的联系人添加到快速拨号。", "Select add (+) to put people you call often on speed dial.")))
        for ((n, num) in entries) speedList.addView(HistoryRow(Call(num, n, CallLog.Calls.OUTGOING_TYPE, 0, 1)).apply {
            setOnLongClickListener {
                speedPrefs.edit().putString("list", entries.filter { it.second != num }.joinToString("\n") { "${it.first}\t${it.second}" }).apply(); loadSpeed(); true
            }
        }, LinearLayout.LayoutParams(-1, dpi(63.25f)))
    }

    private fun pickSpeed() {
        try { startActivityForResult(Intent(Intent.ACTION_PICK, ContactsContract.CommonDataKinds.Phone.CONTENT_URI), REQ_PICK) } catch (_: Exception) {}
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION") super.onActivityResult(requestCode, resultCode, data)
        val uri = data?.data ?: return
        if (requestCode != REQ_PICK || resultCode != RESULT_OK) return
        try {
            contentResolver.query(uri, arrayOf(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME, ContactsContract.CommonDataKinds.Phone.NUMBER), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val old = speedPrefs.getString("list", "")!!
                    speedPrefs.edit().putString("list", (if (old.isEmpty()) "" else "$old\n") + "${c.getString(0)}\t${c.getString(1)}").apply()
                }
            }
        } catch (_: Exception) {}
        loadSpeed()
    }

    // ---------------------------------------------------------------- tabs

    private inner class Tabs(c: Context) : View(c) {
        var selected = 2
        private val gp = Paint(Paint.ANTI_ALIAS_FLAG)
        private val names = listOf("ph_history", "ph_speed", "ph_keypad")
        private fun cx(i: Int) = width / 2f + (i - 1) * dp(65f)
        override fun onDraw(cv: Canvas) {
            for (i in 0..2) IconPack.glyph(names[i])?.draw(cv, cx(i) - dp(9f), dp(23.6f) - dp(9f), dp(18f), gp, if (i == selected) p.accent else sub)
            gp.color = p.accent
            cv.drawRect(cx(selected) - dp(30.75f), height - dp(1.75f), cx(selected) + dp(30.75f), height.toFloat(), gp)
        }
        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(e: MotionEvent): Boolean {
            if (e.actionMasked == MotionEvent.ACTION_UP) showTab(Math.round((e.x - cx(0)) / dp(65f)).coerceIn(0, 2))
            return true
        }
    }

    // ---------------------------------------------------------------- keypad

    private inner class Keypad(c: Context) : View(c) {
        private val keys = listOf("1" to "ꝏ", "2" to "ABC", "3" to "DEF", "4" to "GHI", "5" to "JKL", "6" to "MNO",
            "7" to "PQRS", "8" to "TUV", "9" to "WXYZ", "*" to "", "0" to "+", "#" to "")
        private val tones = intArrayOf(ToneGenerator.TONE_DTMF_1, ToneGenerator.TONE_DTMF_2, ToneGenerator.TONE_DTMF_3,
            ToneGenerator.TONE_DTMF_4, ToneGenerator.TONE_DTMF_5, ToneGenerator.TONE_DTMF_6, ToneGenerator.TONE_DTMF_7,
            ToneGenerator.TONE_DTMF_8, ToneGenerator.TONE_DTMF_9, ToneGenerator.TONE_DTMF_S, ToneGenerator.TONE_DTMF_0, ToneGenerator.TONE_DTMF_P)
        private val digit = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = sp(25f); typeface = Metro.light(context) }
        private val letters = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = sp(10.5f); typeface = Metro.regular(context) }
        private val sugg = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = sp(12.25f); typeface = Metro.semibold(context) }
        private val typed = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = sp(25f); typeface = Metro.light(context); textAlign = Paint.Align.CENTER }
        private val callLabel = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = sp(10f); typeface = Metro.regular(context); textAlign = Paint.Align.CENTER }
        private val fp = Paint(Paint.ANTI_ALIAS_FLAG)
        private var pressed = -1
        private var longFired = false
        private val plus = Runnable {
            if (pressed == 10) { longFired = true; number += "+"; invalidate(); performHapticFeedback(HapticFeedbackConstants.LONG_PRESS) }
        }
        // Offsets below the tab bar (47.25 epx under the status bar).
        private val top0 = 47.25f
        private fun y(epxFromStatus: Float) = dp(epxFromStatus - top0)
        private fun rowCy(r: Int) = y(307.5f + r * 56.125f)
        private val callTop get() = height - dp(63f)

        private fun suggestions(): List<Call> {
            val digits = number.filter { it.isDigit() }
            return calls.distinctBy { it.number }.filter { digits.isEmpty() || it.number.filter { d -> d.isDigit() }.contains(digits) }.take(3)
        }

        override fun onDraw(cv: Canvas) {
            val u = dp(1f)
            // Recent / matching numbers.
            suggestions().forEachIndexed { i, c ->
                val cy = y(143.5f + i * 56f)
                sugg.color = p.fg
                val label = c.name?.takeIf { it.isNotEmpty() } ?: formatNumber(c.number)
                val tt = TextUtils.ellipsize(label, sugg, width - 64 * u, TextUtils.TruncateAt.END)
                cv.drawText(tt, 0, tt.length, 15.5f * u, cy - (sugg.ascent() + sugg.descent()) / 2, sugg)
                IconPack.glyph("ph_card")?.draw(cv, width - 22 * u - 8 * u, cy - 8 * u, 16 * u, fp, p.fg)
            }
            // Typed number, centred just above the grip.
            if (number.isNotEmpty()) {
                typed.color = p.fg
                val tt = TextUtils.ellipsize(number, typed, width - 80 * u, TextUtils.TruncateAt.START)
                cv.drawText(tt, 0, tt.length, width / 2f, y(256f), typed)
                IconPack.glyph("calc_back")?.drawInk(cv, width - 24 * u, y(248f), 17.5f * u, fp, p.fg)
            }
            // Grip.
            fp.color = p.fg
            val gy = y(272.5f)
            cv.drawRect(width / 2f - 7 * u, gy - 1.75f * u, width / 2f + 7 * u, gy - 0.75f * u, fp)
            cv.drawRect(width / 2f - 7 * u, gy + 0.75f * u, width / 2f + 7 * u, gy + 1.75f * u, fp)
            // Keys.
            val cw = dp(120f)
            keys.forEachIndexed { i, (d, l) ->
                val x = (i % 3) * cw; val cy = rowCy(i / 3)
                if (i == pressed) { fp.color = if (p.dark) 0xFF333333.toInt() else 0xFFCCCCCC.toInt(); cv.drawRect(x, cy - dp(28f), x + cw, cy + dp(28f), fp) }
                digit.color = p.fg
                val base = cy + 9 * u
                cv.drawText(d, x + 38.75f * u, if (d == "*") base + 4 * u else base, digit)
                letters.color = sub
                // "1" carries the voicemail glyph (13 x 6 epx, centred 60 epx in) instead of letters.
                if (l == "ꝏ") IconPack.glyph("ph_voicemail")?.draw(cv, x + 60 * u - 9.3f * u, base - 2.6f * u - 9.3f * u, 18.6f * u, fp, sub)
                else if (l.isNotEmpty()) cv.drawText(l, x + 53.5f * u, base, letters)
            }
            // Call bar.
            val active = number.isNotEmpty()
            fp.color = if (pressed == 12) darken(p.accent) else if (active) p.accent else if (p.dark) 0xFF333333.toInt() else 0xFFCCCCCC.toInt()
            cv.drawRect(0f, callTop, width.toFloat(), height.toFloat(), fp)
            val col = if (active) Color.WHITE else 0xFF5C5C5C.toInt()
            IconPack.glyph("ph_call")?.draw(cv, width / 2f - 8 * u, callTop + 20.9f * u - 8 * u, 16 * u, fp, col)
            callLabel.color = col
            cv.drawText(getString(R.string.call), width / 2f, callTop + 38.6f * u - (callLabel.ascent() + callLabel.descent()) / 2, callLabel)
        }

        private fun darken(c: Int) = Color.rgb((Color.red(c) * 0.8f).toInt(), (Color.green(c) * 0.8f).toInt(), (Color.blue(c) * 0.8f).toInt())

        private fun keyAt(x: Float, yy: Float): Int {
            if (yy >= callTop) return 12
            val r = Math.round((yy - rowCy(0)) / dp(56.125f))
            if (r !in 0..3 || kotlin.math.abs(yy - rowCy(r)) > dp(28f)) return -1
            return r * 3 + (x / dp(120f)).toInt().coerceIn(0, 2)
        }

        private fun suggestionAt(yy: Float): Int {
            val i = Math.round((yy - y(143.5f)) / dp(56f))
            return if (i in 0..2 && kotlin.math.abs(yy - y(143.5f + i * 56f)) < dp(28f)) i else -1
        }

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(e: MotionEvent): Boolean {
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    pressed = keyAt(e.x, e.y); longFired = false
                    if (pressed in 0..11) {
                        performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                        try { tone?.startTone(tones[pressed], 120) } catch (_: Exception) {}
                        if (pressed == 10) postDelayed(plus, 500)
                    }
                    invalidate()
                }
                MotionEvent.ACTION_UP -> {
                    removeCallbacks(plus)
                    val k = pressed; pressed = -1; invalidate()
                    if (longFired) return true
                    when {
                        k == 12 && keyAt(e.x, e.y) == 12 -> call(number)
                        k in 0..11 && k == keyAt(e.x, e.y) -> number += keys[k].first
                        number.isNotEmpty() && e.x > width - dp(48f) && kotlin.math.abs(e.y - y(248f)) < dp(20f) -> number = number.dropLast(1)
                        number.isNotEmpty() && kotlin.math.abs(e.y - y(248f)) < dp(20f) -> contactCard(number)
                        else -> suggestionAt(e.y).takeIf { it >= 0 }?.let { i ->
                            val s = suggestions().getOrNull(i) ?: return@let
                            if (e.x > width - dp(44f)) contactCard(s.number) else call(s.number)
                        }
                    }
                    invalidate()
                }
                MotionEvent.ACTION_CANCEL -> { removeCallbacks(plus); pressed = -1; invalidate() }
            }
            return true
        }
    }

    companion object { private const val REQ_CALL = 1; private const val REQ_LOG = 2; private const val REQ_PICK = 3 }
}
