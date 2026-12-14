package com.w10m.launcher

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.ContactsContract
import android.telephony.SmsManager
import android.text.InputType
import android.text.TextPaint
import android.text.TextUtils
import android.text.format.DateUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/**
 * Messaging in the W10M layout: conversation list (avatar, name, preview, time) with a bottom command bar,
 * and a thread view with notched bubbles (outgoing in the accent colour on the right) and a compose box.
 * Reads and sends plain SMS through the system provider; it does not need to be the default SMS app.
 */
class MessagingActivity : Activity() {

    private class Msg(val thread: Long, val address: String, val body: String, val date: Long, val out: Boolean, val read: Boolean)

    private lateinit var prefs: Prefs
    private lateinit var p: Palette
    private lateinit var shell: Shell
    private lateinit var listPage: LinearLayout
    private lateinit var listBox: LinearLayout
    private lateinit var threadPage: LinearLayout
    private lateinit var threadTitle: TextView
    private lateinit var recipient: EditText
    private lateinit var bubbles: LinearLayout
    private lateinit var bubbleScroll: ScrollView
    private lateinit var compose: EditText
    private var threads: Map<Long, List<Msg>> = emptyMap()
    private var openThread: Long? = null
    private var openAddress: String? = null
    private val names = HashMap<String, String>()
    private val ui = Handler(Looper.getMainLooper())
    private val observer = object : ContentObserver(ui) { override fun onChange(selfChange: Boolean) { load() } }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this); p = prefs.palette()
        shell = Shell(this, prefs, p)
        val root = FrameLayout(this).apply { setBackgroundColor(p.bg) }
        buildList(); buildThread()
        root.addView(listPage, FrameLayout.LayoutParams(-1, -1))
        root.addView(threadPage, FrameLayout.LayoutParams(-1, -1))
        threadPage.visibility = View.GONE
        shell.setContent(root)
        handleIntent(intent)
    }

    override fun onNewIntent(intent: Intent?) { super.onNewIntent(intent); handleIntent(intent) }

    private fun handleIntent(i: Intent?) {
        val d = i?.data ?: return
        if (d.scheme != "sms" && d.scheme != "smsto") return
        val addr = d.schemeSpecificPart.substringBefore('?')
        showThread(threads.entries.firstOrNull { same(it.value.first().address, addr) }?.key, addr)
        i.getStringExtra("sms_body")?.let { compose.setText(it) }
    }

    override fun onStart() {
        super.onStart()
        if (has(Manifest.permission.READ_SMS)) try { contentResolver.registerContentObserver(Uri.parse("content://sms"), true, observer) } catch (_: Exception) {}
        load()
    }

    override fun onStop() { super.onStop(); try { contentResolver.unregisterContentObserver(observer) } catch (_: Exception) {} }

    private fun has(perm: String) = checkSelfPermission(perm) == PackageManager.PERMISSION_GRANTED

    private fun same(a: String, b: String): Boolean {
        val x = a.filter { it.isDigit() }; val y = b.filter { it.isDigit() }
        return if (x.length >= 7 && y.length >= 7) x.takeLast(7) == y.takeLast(7) else a == b
    }

    // ---------------------------------------------------------------- data

    private fun load() {
        if (!has(Manifest.permission.READ_SMS)) { fillList(); return }
        val all = ArrayList<Msg>()
        try {
            contentResolver.query(Uri.parse("content://sms"), arrayOf("thread_id", "address", "body", "date", "type", "read"),
                null, null, "date DESC")?.use { c ->
                while (c.moveToNext() && all.size < 3000) {
                    all += Msg(c.getLong(0), c.getString(1).orEmpty(), c.getString(2).orEmpty(), c.getLong(3), c.getInt(4) != 1, c.getInt(5) == 1)
                }
            }
        } catch (_: Exception) {}
        threads = all.groupBy { it.thread }   // insertion order = newest thread first
        fillList()
        if (threadPage.visibility == View.VISIBLE) {
            if (openThread == null) openThread = threads.entries.firstOrNull { same(it.value.first().address, openAddress.orEmpty()) }?.key
            fillThread()
        }
    }

    private fun nameOf(address: String): String {
        names[address]?.let { return it }
        var n = address
        if (has(Manifest.permission.READ_CONTACTS) && address.isNotEmpty()) try {
            contentResolver.query(Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(address)),
                arrayOf(ContactsContract.PhoneLookup.DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) n = c.getString(0) ?: address }
        } catch (_: Exception) {}
        names[address] = n
        return n
    }

    // ---------------------------------------------------------------- conversation list

    // 950 XL: SemiBold 12.75 page title at 10.75 epx, centred 21.75 epx below the status bar (accent in a thread).
    private fun pageTitle(text: String) = TextView(this).apply {
        this.text = text; textSize = 12.75f; typeface = Metro.semibold(context); setTextColor(p.fg); includeFontPadding = false
        gravity = Gravity.CENTER_VERTICAL; setPadding(dpi(10.75f), 0, dpi(10.75f), 0)
        layoutParams = LinearLayout.LayoutParams(-1, dpi(43.5f))
    }

    private val barPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    /** 950 XL app bar: #1F1F1F, 42 epx, 59.5 epx glyph buttons right-aligned before "...". */
    private fun commandBar(vararg buttons: Pair<String, () -> Unit>) = LinearLayout(this).apply {
        setBackgroundColor(if (p.dark) 0xFF1F1F1F.toInt() else 0xFFE6E6E6.toInt()); gravity = Gravity.END
        for ((g, tap) in buttons) addView(GlyphButton(context, p.fg) { c, _, cx, cy, u ->
            IconPack.glyph(g)?.draw(c, cx - 10 * u, cy - 10 * u, 20 * u, barPaint, p.fg)
        }.apply { setOnClickListener { tap() } }, LinearLayout.LayoutParams(dpi(59.5f), -1))
        addView(GlyphButton(context, p.fg) { c, _, cx, cy, u ->
            barPaint.color = p.fg; for (k in -1..1) c.drawCircle(cx + k * 7.5f * u, cy + 2.5f * u, 1.125f * u, barPaint)
        }, LinearLayout.LayoutParams(dpi(42f), -1))
    }

    private fun buildList() {
        listPage = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        listPage.addView(pageTitle(if (java.util.Locale.getDefault().language == "zh") "对话" else "Conversations"))
        listPage.addView(View(this), LinearLayout.LayoutParams(-1, dpi(6f)))
        listBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        listPage.addView(ScrollView(this).apply { addView(listBox); overScrollMode = View.OVER_SCROLL_NEVER }, LinearLayout.LayoutParams(-1, 0, 1f))
        listPage.addView(commandBar("bar_add" to { showThread(null, null) }), LinearLayout.LayoutParams(-1, dpi(42f)))
    }

    private fun fillList() {
        listBox.removeAllViews()
        val m = dpi(Metro.PAGE_MARGIN)
        if (!has(Manifest.permission.READ_SMS)) {
            listBox.setPadding(m, dpi(12f), m, 0)
            listBox.addView(TextView(this).apply {
                text = getString(R.string.sms_permission); textSize = 15f; typeface = Metro.regular(context); setTextColor(p.fgMedium)
            })
            listBox.addView(metroButton(this, p, getString(R.string.grant)) {
                requestPermissions(arrayOf(Manifest.permission.READ_SMS, Manifest.permission.SEND_SMS, Manifest.permission.READ_CONTACTS), 1)
            }, LinearLayout.LayoutParams(-2, dpi(32f)).apply { topMargin = dpi(12f) })
            return
        }
        listBox.setPadding(0, 0, 0, 0)
        if (threads.isEmpty()) listBox.addView(TextView(this).apply {
            text = getString(R.string.no_messages); textSize = 15f; typeface = Metro.regular(context); setTextColor(p.fgMedium)
            setPadding(m, dpi(12f), m, 0)
        })
        for ((id, msgs) in threads) {
            val last = msgs.first()
            listBox.addView(ThreadRow(nameOf(last.address), last.body, last.date, msgs.any { !it.read && !it.out }).apply {
                setOnClickListener { showThread(id, last.address) }
            }, LinearLayout.LayoutParams(-1, dpi(71.75f)))
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        if (has(Manifest.permission.READ_SMS)) try { contentResolver.registerContentObserver(Uri.parse("content://sms"), true, observer) } catch (_: Exception) {}
        names.clear(); load()
    }

    /**
     * Row, 950 XL: 71.75 epx; #999 42 epx avatar (3 epx down, 10.5 epx in) with a person glyph; name Regular
     * 15.25 at 63.25 epx (baseline 17.75 epx); date M/d Regular 11.25, right edge 18 epx in; two preview lines
     * Regular 11.25 (baselines 34.25 / 49.75 epx).
     */
    private inner class ThreadRow(val name: String, val preview: String, val date: Long, val unread: Boolean) : View(this) {
        private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
        private val np = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = sp(15.25f); typeface = Metro.regular(context) }
        private val pp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = sp(11.25f); typeface = Metro.regular(context) }
        private val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = sp(11.25f); typeface = Metro.regular(context); textAlign = Paint.Align.RIGHT }
        init { isClickable = true }
        override fun onDraw(c: Canvas) {
            val u = dp(1f); val r = 21 * u; val ax = 10.5f * u + r; val ay = 3 * u + r
            fill.color = 0xFF999999.toInt(); c.drawCircle(ax, ay, r, fill)
            IconPack.glyph("ph_avatar")?.draw(c, ax - 11.25f * u, ay - 11.25f * u, 22.5f * u, fill, p.bg)
            val tx = 63.25f * u; val right = width - 18 * u
            tp.color = p.fg
            val time = java.text.SimpleDateFormat("M/d", java.util.Locale.getDefault()).format(java.util.Date(date))
            c.drawText(time, right, 17.75f * u, tp)
            np.color = p.fg
            val n = TextUtils.ellipsize(name, np, right - tx - tp.measureText(time) - 8 * u, TextUtils.TruncateAt.END)
            c.drawText(n, 0, n.length, tx, 17.75f * u, np)
            pp.color = if (unread) p.fg else p.fgMedium
            // Two lines of preview, wrapped by the text layout and clipped on the second line.
            val sl = android.text.StaticLayout.Builder.obtain(preview.replace('\n', ' '), 0, preview.length, pp, (right - tx).toInt())
                .setMaxLines(2).setEllipsize(TextUtils.TruncateAt.END).build()
            for (i in 0 until minOf(2, sl.lineCount)) {
                val s0 = sl.getLineStart(i); val e0 = sl.getLineEnd(i)
                c.drawText(preview.replace('\n', ' '), s0, minOf(e0, preview.length), tx, (34.25f + i * 15.5f) * u, pp)
            }
        }
    }

    // ---------------------------------------------------------------- thread

    private fun textBox(hint: Int) = EditText(this).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f); typeface = Metro.regular(context)
        setHint(hint); setTextColor(p.fg); setHintTextColor(p.fgMedium)
        setPadding(dpi(10f), dpi(5f), dpi(10f), dpi(5f)); includeFontPadding = false; minHeight = dpi(32f)
        background = GradientDrawable().apply { setColor(if (p.dark) 0x66000000 else 0x66FFFFFF); setStroke(dpi(2f), p.inputBorder) }
        setOnFocusChangeListener { v, f ->
            (v.background as GradientDrawable).apply { setColor(if (f) Color.WHITE else if (p.dark) 0x66000000 else 0x66FFFFFF); setStroke(dpi(2f), if (f) p.accent else p.inputBorder) }
            setTextColor(if (f) Color.BLACK else p.fg); setHintTextColor(if (f) 0x99000000.toInt() else p.fgMedium)
        }
    }

    private fun buildThread() {
        val m = dpi(Metro.PAGE_MARGIN)
        threadPage = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(p.bg) }
        threadTitle = pageTitle("").apply { setTextColor(p.accent) }
        threadPage.addView(threadTitle)
        recipient = textBox(R.string.sms_to).apply { inputType = InputType.TYPE_CLASS_PHONE; isSingleLine = true }
        threadPage.addView(recipient, LinearLayout.LayoutParams(-1, -2).apply { setMargins(m, 0, m, dpi(8f)) })
        bubbles = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(m, dpi(4f), m, dpi(8f)) }
        bubbleScroll = ScrollView(this).apply { addView(bubbles); overScrollMode = View.OVER_SCROLL_NEVER; isFillViewport = true }
        threadPage.addView(bubbleScroll, LinearLayout.LayoutParams(-1, 0, 1f))
        bubbleScroll.addOnLayoutChangeListener { _, _, _, _, b, _, _, _, ob -> if (b != ob) bubbleScroll.post { bubbleScroll.fullScroll(View.FOCUS_DOWN) } }
        // Compose row (950 XL): 1 epx rule, then a 41 epx borderless box and the send glyph on the page colour.
        threadPage.addView(View(this).apply { setBackgroundColor(if (p.dark) 0xFF333333.toInt() else 0xFFCCCCCC.toInt()) }, LinearLayout.LayoutParams(-1, dpi(1f)))
        val row = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(m, 0, 0, 0); minimumHeight = dpi(41f) }
        compose = textBox(R.string.sms_hint).apply {
            maxLines = 4; inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.25f); background = null; onFocusChangeListener = null
        }
        row.addView(compose, LinearLayout.LayoutParams(0, -2, 1f))
        val gp = Paint(Paint.ANTI_ALIAS_FLAG)
        row.addView(GlyphButton(this, p.fg) { c, _, cx, cy, u -> IconPack.glyph("send")?.draw(c, cx - 10 * u, cy - 10 * u, 20 * u, gp, p.fg) }
            .apply { setOnClickListener { send() } }, LinearLayout.LayoutParams(dpi(48f), dpi(32f)))
        threadPage.addView(row, LinearLayout.LayoutParams(-1, -2))
        threadPage.addView(commandBar("ph_call" to { openAddress?.let { a -> try { startActivity(android.content.Intent(android.content.Intent.ACTION_DIAL, Uri.fromParts("tel", a, null))) } catch (_: Exception) {} } }),
            LinearLayout.LayoutParams(-1, dpi(42f)))
    }

    private fun showThread(id: Long?, address: String?) {
        openThread = id; openAddress = address
        recipient.visibility = if (address == null) View.VISIBLE else View.GONE
        recipient.setText("")
        threadTitle.text = if (address == null) getString(R.string.new_message) else nameOf(address)
        compose.setText("")
        listPage.visibility = View.GONE; threadPage.visibility = View.VISIBLE
        fillThread()
        threadPage.post { Motion.drillIn(threadPage) }
        // Mark-as-read needs the default-SMS role, so unread state follows the system app.
    }

    private fun fillThread() {
        bubbles.removeAllViews()
        val msgs = threads[openThread]?.take(300)?.reversed() ?: emptyList()
        // Push short threads to the bottom, next to the compose box.
        bubbles.addView(View(this), LinearLayout.LayoutParams(-1, 0, 1f))
        for (msg in msgs) addBubble(msg.body, msg.date, msg.out)
        bubbleScroll.post { bubbleScroll.fullScroll(View.FOCUS_DOWN) }
    }

    /** Received bubbles on the device are a deeper shade of the accent ((62,101,255) -> (36,80,255)). */
    private fun deepAccent(): Int = Color.rgb((Color.red(p.accent) * 0.58f).toInt(), (Color.green(p.accent) * 0.79f).toInt(), Color.blue(p.accent))

    private fun addBubble(body: String, date: Long, out: Boolean) {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = BubbleDrawable(if (out) p.accent else deepAccent(), out, dp(6f))
            // 950 XL: 5 epx side padding, text 2 epx under the notch.
            setPadding(dpi(5f), dpi(if (out) 2f else 8f), dpi(5f), dpi(if (out) 14f else 8f))
        }
        val fg = Color.WHITE
        box.addView(TextView(this).apply { autoLinkMask = android.text.util.Linkify.WEB_URLS or android.text.util.Linkify.PHONE_NUMBERS; setLinkTextColor(Color.WHITE)
            text = body; textSize = 12.25f; typeface = Metro.regular(context); setTextColor(fg); setTextIsSelectable(true) })
        box.addView(TextView(this).apply {
            // 950 XL: "2019/5/19, 12:22" under the text.
            text = java.text.SimpleDateFormat("yyyy/M/d, HH:mm", java.util.Locale.getDefault()).format(java.util.Date(date))
            textSize = 9.5f; typeface = Metro.regular(context); setTextColor((fg and 0x00FFFFFF) or 0xCC000000.toInt())
        })
        bubbles.addView(box, LinearLayout.LayoutParams(-2, -2).apply {
            gravity = if (out) Gravity.END else Gravity.START
            topMargin = dpi(6f)
            if (out) marginStart = dpi(82.5f) else marginEnd = dpi(82.5f)   // 950 XL: bubbles stop 82.5 epx from the far edge
        })
    }

    /** Flat rectangle with a small triangular notch: top-left for incoming, bottom-right for outgoing. */
    private class BubbleDrawable(color: Int, private val out: Boolean, private val notch: Float) : Drawable() {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }
        private val path = Path()
        override fun draw(c: Canvas) {
            val b = bounds; val l = b.left.toFloat(); val t = b.top.toFloat(); val r = b.right.toFloat(); val bt = b.bottom.toFloat()
            path.reset()
            if (out) {
                path.addRect(l, t, r, bt - notch, Path.Direction.CW)
                path.moveTo(r - 2.5f * notch, bt - notch); path.lineTo(r - notch, bt - notch); path.lineTo(r - notch, bt); path.close()
            } else {
                path.addRect(l, t + notch, r, bt, Path.Direction.CW)
                path.moveTo(l + notch, t + notch); path.lineTo(l + notch, t); path.lineTo(l + 2.5f * notch, t + notch); path.close()
            }
            c.drawPath(path, paint)
        }
        override fun setAlpha(alpha: Int) { paint.alpha = alpha }
        override fun setColorFilter(cf: ColorFilter?) { paint.colorFilter = cf }
        @Deprecated("Deprecated in Java") override fun getOpacity() = PixelFormat.TRANSLUCENT
    }

    // ---------------------------------------------------------------- send

    private fun send() {
        val body = compose.text.toString()
        val to = openAddress ?: recipient.text.toString().trim()
        if (body.isBlank() || to.isEmpty()) return
        if (!has(Manifest.permission.SEND_SMS)) { requestPermissions(arrayOf(Manifest.permission.SEND_SMS), 2); return }
        try {
            @Suppress("DEPRECATION")
            val sm = if (Build.VERSION.SDK_INT >= 31) getSystemService(SmsManager::class.java) else SmsManager.getDefault()
            sm.sendMultipartTextMessage(to, null, sm.divideMessage(body), null, null)
        } catch (_: Exception) { return }
        compose.setText("")
        if (openAddress == null) { openAddress = to; recipient.visibility = View.GONE; threadTitle.text = nameOf(to) }
        addBubble(body, System.currentTimeMillis(), true)
        // The system writes the sent message to the provider; pick it up from there.
        ui.postDelayed({ load() }, 1500)
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        when {
            shell.handleBack() -> Unit
            threadPage.visibility == View.VISIBLE -> {
                (getSystemService(Context.INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager).hideSoftInputFromWindow(compose.windowToken, 0)
                Motion.drillOut(threadPage) { threadPage.visibility = View.GONE }
                listPage.visibility = View.VISIBLE; Motion.drillBackIn(listPage)
            }
            else -> @Suppress("DEPRECATION") super.onBackPressed()
        }
    }
}
