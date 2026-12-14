package com.w10m.launcher

import android.annotation.SuppressLint
import android.app.Activity
import android.bluetooth.BluetoothManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.location.LocationManager
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import android.os.BatteryManager
import android.os.Build
import android.provider.Settings
import android.telephony.TelephonyManager
import android.text.TextPaint
import android.text.TextUtils
import android.text.format.DateFormat
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import java.util.Date
import kotlin.math.abs

/**
 * Shared chrome for every screen of the launcher: the W10M status bar (replacing the system one),
 * the Action Center pulled down from it, and the Back / Start / Search key bar.
 *
 * [overlay] screens (Start) draw under the status bar and get their insets through [onInsets];
 * other screens are simply padded.
 */
class Shell(private val a: Activity, val prefs: Prefs, val p: Palette, private val overlay: Boolean = false) {

    val root = Root(a)
    private val holder = FrameLayout(a)
    val status: StatusBarView? = if (prefs.statusBar) StatusBarView(a, p, !overlay) else null
    val nav: NavBar? = if (prefs.navKeys) NavBar(a, p.accent) else null
    val center: ActionCenter? = if (status != null) ActionCenter(a, p) else null
    var onInsets: ((top: Int, bottom: Int, ime: Int) -> Unit)? = null
    var statusHeight = 0
        private set
    private var navTotal = 0
    private var barsBottom = 0

    init {
        a.window.statusBarColor = 0; a.window.navigationBarColor = 0
        IconPack.load(a)   // every screen draws glyphs; the pack may not be loaded in a fresh process
        WindowCompat.setDecorFitsSystemWindows(a.window, false)
        root.addView(holder, FrameLayout.LayoutParams(-1, -1))
        center?.let { root.addView(it, FrameLayout.LayoutParams(-1, -1)) }
        // The status bar stays on top of the Action Center, as on W10M; it goes transparent while the panel is down.
        status?.let { root.addView(it, FrameLayout.LayoutParams(-1, a.dpi(StatusBarView.HEIGHT), Gravity.TOP)) }
        center?.onOpenChanged = { open ->
            status?.setBackgroundColor(if (open || overlay) 0 else p.bg)
            // As on W10M, the nav keys get out of the way while the Action Center is down; the panel then
            // runs to the bottom of the screen.
            nav?.visibility = if (open) View.GONE else View.VISIBLE
            center?.setInsets(statusHeight, if (open) barsBottom else navTotal)
        }
        nav?.let { NavBar.wire(it, a); root.addView(it, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM)) }
        root.setOnApplyWindowInsetsListener { _, ins -> applyInsets(ins); ins }
    }

    fun setContent(v: View) {
        holder.removeAllViews()
        holder.addView(v, FrameLayout.LayoutParams(-1, -1))
        a.setContentView(root)
        val c = WindowCompat.getInsetsController(a.window, root)
        c.isAppearanceLightStatusBars = !p.dark
        c.isAppearanceLightNavigationBars = !p.dark && nav == null
        if (status != null || nav != null) {
            // The W10M status bar and nav keys replace the system ones inside the launcher's own screens.
            if (status != null) c.hide(WindowInsetsCompat.Type.statusBars())
            if (nav != null) c.hide(WindowInsetsCompat.Type.navigationBars())
            c.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }

    private fun applyInsets(ins: WindowInsets) {
        val withCutout = ins.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
        // Our own status bar is a fixed 24 epx like W10M; a top cut-out only pushes its icons sideways.
        val bars = if (status != null) android.graphics.Insets.of(withCutout.left, 0, withCutout.right, withCutout.bottom) else withCutout
        val ime = ins.getInsets(WindowInsets.Type.ime()).bottom
        // Optional extra space above the status bar for rounded screen corners (the bar's content stays at its bottom).
        statusHeight = if (status != null) a.dpi(StatusBarView.HEIGHT + prefs.statusTop) else bars.top
        status?.let { s ->
            s.layoutParams.height = statusHeight
            // Keep the icons clear of corner camera cut-outs.
            var l = 0; var r = 0
            ins.displayCutout?.boundingRects?.forEach { rc ->
                if (rc.top > statusHeight) return@forEach
                if (rc.centerX() < root.width / 3) l = maxOf(l, rc.right)
                else if (rc.centerX() > root.width * 2 / 3) r = maxOf(r, root.width - rc.left)
            }
            val extra = a.dpi(prefs.statusSide.toFloat())
            s.setSidePadding(l + extra, r + extra); s.requestLayout()
        }
        navTotal = (if (nav != null) a.dpi(NavBar.HEIGHT) else 0) + bars.bottom
        barsBottom = bars.bottom
        nav?.bottomInset = bars.bottom
        center?.setInsets(statusHeight, if (center.isOpen) barsBottom else navTotal)
        // Optional blank space at both sides of the screen's content (rounded corners).
        val edge = a.dpi(prefs.edgeMargin.toFloat())
        val cb = onInsets
        if (cb != null) { holder.setPadding(edge, 0, edge, 0); cb(statusHeight, navTotal, ime) }
        else holder.setPadding(edge, if (overlay) 0 else statusHeight, edge, maxOf(navTotal, ime))
    }

    /** Back closes the Action Center first. */
    fun handleBack(): Boolean = center?.takeIf { it.isOpen }?.let { it.close(); true } ?: false

    fun closeCenter() { center?.takeIf { it.isOpen }?.close() }

    /** Root layout: a downward drag that starts on the status bar pulls the Action Center open. */
    @SuppressLint("ViewConstructor")
    inner class Root(c: Context) : FrameLayout(c) {
        private val slop = ViewConfiguration.get(c).scaledTouchSlop
        private var downY = 0f; private var tracking = false; private var pulling = false

        override fun onInterceptTouchEvent(e: MotionEvent): Boolean {
            val ac = center ?: return false
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downY = e.y; pulling = false
                    tracking = !ac.isOpen && e.y <= statusHeight + context.dp(8f)
                }
                MotionEvent.ACTION_MOVE -> if (tracking && e.y - downY > slop) { pulling = true; ac.beginPull(); return true }
            }
            return false
        }

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(e: MotionEvent): Boolean {
            val ac = center ?: return false
            if (!pulling) return tracking
            when (e.actionMasked) {
                MotionEvent.ACTION_MOVE -> ac.pullTo(e.y)
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { pulling = false; tracking = false; ac.endPull(e.y > height / 5f) }
            }
            return true
        }
    }
}

/**
 * W10M status bar: signal bars, Wi-Fi fan, airplane / vibrate indicators on the left;
 * battery and clock on the right. 24 epx tall, 12 epx text, drawn in the theme's foreground colour.
 */
@SuppressLint("ViewConstructor")
class StatusBarView(context: Context, private val p: Palette, opaque: Boolean) : View(context) {

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = context.sp(11f); typeface = Metro.light(context) }
    private val path = Path()
    private val rect = RectF()
    private var padL = 0; private var padR = 0
    private var battery = 100; private var charging = false

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context?, i: Intent?) {
            if (i?.action == Intent.ACTION_BATTERY_CHANGED) {
                val scale = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
                battery = i.getIntExtra(BatteryManager.EXTRA_LEVEL, 100) * 100 / scale
                val st = i.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
                charging = st == BatteryManager.BATTERY_STATUS_CHARGING || st == BatteryManager.BATTERY_STATUS_FULL
            }
            invalidate()
        }
    }

    init { if (opaque) setBackgroundColor(p.bg) }

    fun setSidePadding(l: Int, r: Int) { padL = l; padR = r; invalidate() }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        val f = IntentFilter().apply {
            addAction(Intent.ACTION_BATTERY_CHANGED); addAction(Intent.ACTION_TIME_TICK); addAction(Intent.ACTION_TIME_CHANGED)
            addAction(Intent.ACTION_TIMEZONE_CHANGED); addAction(Intent.ACTION_AIRPLANE_MODE_CHANGED)
            addAction(AudioManager.RINGER_MODE_CHANGED_ACTION); addAction(WifiManager.RSSI_CHANGED_ACTION)
            addAction(WifiManager.WIFI_STATE_CHANGED_ACTION); addAction("android.net.conn.CONNECTIVITY_CHANGE")
        }
        try { context.registerReceiver(receiver, f) } catch (_: Exception) {}
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        try { context.unregisterReceiver(receiver) } catch (_: Exception) {}
    }

    private fun airplane() = Settings.Global.getInt(context.contentResolver, Settings.Global.AIRPLANE_MODE_ON, 0) == 1

    private fun cellLevel(): Int = try {
        if (Build.VERSION.SDK_INT >= 28) (context.getSystemService(Context.TELEPHONY_SERVICE) as TelephonyManager).signalStrength?.level ?: -1 else -1
    } catch (_: Exception) { -1 }

    /** Wi-Fi level 0..4, or -1 when Wi-Fi is not the active network. */
    private fun wifiLevel(): Int = try {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val caps = cm.getNetworkCapabilities(cm.activeNetwork)
        if (caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) != true) -1 else {
            @Suppress("DEPRECATION")
            val rssi = (context.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager).connectionInfo.rssi
            @Suppress("DEPRECATION") WifiManager.calculateSignalLevel(rssi, 5)
        }
    } catch (_: Exception) { -1 }

    override fun onDraw(c: Canvas) {
        val u = context.dp(1f)
        val barH = context.dp(HEIGHT)
        val cy = height - barH / 2            // content sits in the bottom 24 epx when a cut-out makes the bar taller
        val fg = if (p.dark) 0xFFBFBFBF.toInt() else 0xFF404040.toInt()
        val dim = (fg and 0x00FFFFFF) or 0x55000000
        var x = padL + 14 * u

        if (airplane()) {
            IconPack.glyph("plane")?.draw(c, x, cy - 6 * u, 12 * u, line, fg); x += 18 * u
        } else {
            // Signal: five rising bars, the first [level+1] lit.
            val lvl = cellLevel()
            for (i in 0..4) {
                val h = (3 + i * 2) * u
                fill.color = if (lvl >= 0 && i <= lvl) fg else dim
                c.drawRect(x + i * 3 * u, cy + 5.5f * u - h, x + i * 3 * u + 2 * u, cy + 5.5f * u, fill)
            }
            x += 21 * u
        }
        val wl = wifiLevel()
        if (wl >= 0) {
            // Wi-Fi: a 90° fan of three arcs above a dot.
            line.strokeWidth = 1.5f * u
            val bx = x + 7 * u; val by = cy + 5 * u
            fill.color = fg; c.drawCircle(bx, by - 1 * u, 1.2f * u, fill)
            for (i in 1..3) {
                val r = (1 + i * 3.2f) * u
                line.color = if (wl >= i) fg else dim
                rect.set(bx - r, by - 1 * u - r, bx + r, by - 1 * u + r)
                c.drawArc(rect, -135f, 90f, false, line)
            }
            x += 20 * u
        }
        val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        if (am.ringerMode != AudioManager.RINGER_MODE_NORMAL) {
            // Vibrate / silent: a small phone outline with motion ticks (vibrate) or a slash (silent).
            line.color = fg; line.strokeWidth = 1.2f * u
            c.drawRect(x + 3 * u, cy - 5 * u, x + 9 * u, cy + 5 * u, line)
            if (am.ringerMode == AudioManager.RINGER_MODE_VIBRATE) {
                c.drawLine(x + 0.5f * u, cy - 2 * u, x + 0.5f * u, cy + 2 * u, line)
                c.drawLine(x + 11.5f * u, cy - 2 * u, x + 11.5f * u, cy + 2 * u, line)
            } else c.drawLine(x, cy + 6 * u, x + 12 * u, cy - 6 * u, line)
        }

        // Right side: clock, then battery to its left. Traced from a 950 XL (4 px = 1 epx): Segoe UI Light 11,
        // ink ends 11 epx from the edge, baseline 14.5 epx down; battery body 17.5 x 8.75 epx, 7.5 epx before the clock.
        val top = cy - barH / 2
        tp.color = fg; tp.textAlign = Paint.Align.RIGHT
        val time = DateFormat.getTimeFormat(context).format(Date())
        val right = width - padR - 11 * u
        c.drawText(time, right, top + 14.5f * u, tp)
        val nubR = right - tp.measureText(time) - 7.5f * u
        val bx = nubR - 1.5f * u - 17.5f * u
        val bt = top + 6.125f * u; val bb = top + 14.875f * u
        line.color = fg; line.strokeWidth = 0.875f * u
        val h2 = 0.4375f * u
        c.drawRect(bx + h2, bt + h2, nubR - 1.5f * u - h2, bb - h2, line)
        fill.color = fg
        c.drawRect(nubR - 1.5f * u, top + 9.5f * u, nubR, top + 11.375f * u, fill)
        val inner = 14f * u * battery / 100f
        c.drawRect(bx + 1.75f * u, bt + 1.75f * u, bx + 1.75f * u + inner, bb - 1.75f * u, fill)
        if (charging) {
            // Charging: a small plug-style bolt to the left of the battery.
            path.reset()
            path.moveTo(bx - 4 * u, cy - 5 * u); path.lineTo(bx - 8 * u, cy + 0.5f * u); path.lineTo(bx - 5.5f * u, cy + 0.5f * u)
            path.lineTo(bx - 7 * u, cy + 5 * u); path.lineTo(bx - 3 * u, cy - 0.5f * u); path.lineTo(bx - 5.5f * u, cy - 0.5f * u); path.close()
            c.drawPath(path, fill)
        }
    }

    companion object { const val HEIGHT = 21f }  // 84 px on a 950 XL: app chrome starts at y = 84
}

/**
 * W10M Action Center: quick-action tiles on top (one row, expandable), then notifications grouped by app
 * with "Clear all". Slides down over the screen; the nav keys stay visible below it.
 */
@SuppressLint("ViewConstructor")
class ActionCenter(context: Context, private val p: Palette) : FrameLayout(context) {

    var isOpen = false
        private set(v) { if (field != v) { field = v; onOpenChanged?.invoke(v) } }
    var onOpenChanged: ((Boolean) -> Unit)? = null
    // Layout traced from a Lumia 950 XL (1440x2560, 4 px = 1 epx): black panel; under the status bar a second
    // line with battery % and the short date; quick actions start 56.25 epx down; "clear all" / "expand"
    // links centred 24.9 epx below them; notifications; a 14 epx accent grip with a "=" glyph at the bottom.
    private val panel = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(p.bg); isClickable = true }
    private val header = InfoLine(context)
    private val quick = QuickActions(context)
    private val expand = TextView(context)
    private val clearAll = TextView(context)
    private val list = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    private var bottomInset = 0
    private val refresh: () -> Unit = { if (isOpen) fill() }
    private val linkGray = if (p.dark) 0xFF999999.toInt() else 0xFF666666.toInt()

    init {
        visibility = GONE
        panel.addView(header, LinearLayout.LayoutParams(-1, context.dpi(56.25f - StatusBarView.HEIGHT)))
        panel.addView(quick, LinearLayout.LayoutParams(-1, -2))
        val links = FrameLayout(context)
        fun link(t: TextView, g: Int) = t.apply {
            textSize = 10f; typeface = Metro.regular(context); setTextColor(linkGray); includeFontPadding = false
            gravity = Gravity.CENTER_VERTICAL; setPadding(context.dpi(10.25f), 0, context.dpi(11f), 0)
            links.addView(this, LayoutParams(-2, -1, g))
        }
        link(expand, Gravity.END).apply {
            setOnClickListener { quick.expanded = !quick.expanded; text = context.getString(if (quick.expanded) R.string.collapse else R.string.expand) }
            text = context.getString(R.string.expand)
        }
        link(clearAll, Gravity.START).apply {
            text = context.getString(R.string.clear_all)
            setOnClickListener { BadgeService.dismissAll() }
        }
        panel.addView(links, LinearLayout.LayoutParams(-1, context.dpi(49.75f)))
        panel.addView(ScrollView(context).apply { addView(list); overScrollMode = OVER_SCROLL_NEVER; isVerticalScrollBarEnabled = false },
            LinearLayout.LayoutParams(-1, 0, 1f))
        // Bottom grip: 14 epx accent bar with a 14 x 3.5 epx double line; drag or tap it to close.
        val grip = object : View(context) {
            private val gp = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
            override fun onDraw(c: Canvas) {
                c.drawColor(p.accent)
                val u = context.dp(1f); val cx = width / 2f; val cy = height / 2f
                c.drawRect(cx - 7 * u, cy - 1.75f * u, cx + 7 * u, cy - 0.75f * u, gp)
                c.drawRect(cx - 7 * u, cy + 0.75f * u, cx + 7 * u, cy + 1.75f * u, gp)
            }
        }
        var gy = 0f
        grip.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> gy = e.rawY
                MotionEvent.ACTION_MOVE -> panel.translationY = (e.rawY - gy).coerceAtMost(0f)
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL ->
                    if (abs(e.rawY - gy) < context.dp(8f) || panel.translationY < -panel.height / 6f) close() else settle(true)
            }
            true
        }
        panel.addView(grip, LinearLayout.LayoutParams(-1, context.dpi(14f)))
        addView(panel, LayoutParams(-1, -1))
    }

    /** Second status line: battery % under the battery, short date under the clock (#BFBFBF, 9 epx). */
    private inner class InfoLine(c: Context) : View(c) {
        private val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = c.sp(9f); typeface = Metro.regular(c); textAlign = Paint.Align.RIGHT }
        private val clock = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = c.sp(11f); typeface = Metro.light(c) }
        override fun onDraw(cv: Canvas) {
            val u = context.dp(1f)
            tp.color = if (p.dark) 0xFFBFBFBF.toInt() else 0xFF404040.toInt()
            val now = Date()
            val right = width - 11 * u
            val base = (32.75f - StatusBarView.HEIGHT) * u
            cv.drawText(DateFormat.format(DateFormat.getBestDateTimePattern(java.util.Locale.getDefault(), "Md"), now).toString(), right, base, tp)
            val bm = context.getSystemService(Context.BATTERY_SERVICE) as BatteryManager
            val pct = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
            val clockW = clock.measureText(DateFormat.getTimeFormat(context).format(now))
            cv.drawText("$pct%", right - clockW - 7.5f * u, base, tp)
        }
    }

    fun setInsets(top: Int, bottom: Int) {
        bottomInset = bottom
        panel.setPadding(0, top, 0, 0)
        header.invalidate()
        (panel.layoutParams as LayoutParams).bottomMargin = bottom
        panel.requestLayout()
    }

    override fun onAttachedToWindow() { super.onAttachedToWindow(); BadgeService.addListener(refresh) }
    override fun onDetachedFromWindow() { super.onDetachedFromWindow(); BadgeService.removeListener(refresh) }

    // ---------------------------------------------------------------- open / close

    fun beginPull() {
        fill(); quick.refreshState(); header.invalidate()
        visibility = VISIBLE; isOpen = true
        panel.animate().cancel()
        panel.translationY = -height.toFloat()
    }

    fun pullTo(y: Float) { panel.translationY = (y - (height - bottomInset)).coerceAtMost(0f) }

    fun endPull(open: Boolean) = settle(open)

    fun open() { beginPull(); settle(true) }

    fun close() = settle(false)

    private fun settle(open: Boolean) {
        panel.animate().translationY(if (open) 0f else -height.toFloat()).setDuration(Metro.DUR_NORMAL)
            .setInterpolator(DecelerateInterpolator(2f)).withEndAction { if (!open) { visibility = GONE; isOpen = false } }
    }

    // ---------------------------------------------------------------- notifications

    private fun fill() {
        list.removeAllViews()
        val all = BadgeService.all
        clearAll.visibility = if (all.any { it.clearable }) VISIBLE else INVISIBLE
        val m = context.dpi(10.5f)
        if (all.isEmpty()) {
            list.addView(TextView(context).apply {
                text = context.getString(if (BadgeService.connected) R.string.no_notifications else R.string.notifications_need_access)
                textSize = 12f; typeface = Metro.regular(context); setTextColor(linkGray)
                setPadding(m, context.dpi(3.25f), m, context.dpi(12f))
                if (!BadgeService.connected) setOnClickListener {
                    try { context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Exception) {}
                }
            })
            return
        }
        val pm = context.packageManager
        var first = true
        for ((pkg, notes) in all.groupBy { it.pkg }) {
            if (!first) list.addView(View(context).apply { setBackgroundColor(if (p.dark) 0xFF333333.toInt() else 0xFFCCCCCC.toInt()) },
                LinearLayout.LayoutParams(-1, context.dpi(1f)).apply { leftMargin = m; rightMargin = m; topMargin = context.dpi(13f) })
            val label = try { pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString() } catch (_: Exception) { pkg }
            val icon = try { pm.getApplicationIcon(pkg) } catch (_: Exception) { null }
            // Group header: 17.5 epx app square at 10.5 epx, name in SemiBold 13 at 38.5 epx, centred on the square.
            list.addView(LinearLayout(context).apply {
                gravity = Gravity.CENTER_VERTICAL
                setPadding(m, context.dpi(if (first) 3.25f else 21f), m, 0)
                addView(object : View(context) {
                    override fun onDraw(c: Canvas) {
                        c.drawColor(p.accent)
                        icon?.let { d -> val i = (width * 0.15f).toInt(); d.setBounds(i, i, width - i, height - i); d.draw(c) }
                    }
                }, LinearLayout.LayoutParams(context.dpi(17.5f), context.dpi(17.5f)))
                addView(TextView(context).apply {
                    text = label; textSize = 13f; typeface = Metro.semibold(context); setTextColor(p.fg); includeFontPadding = false
                    isSingleLine = true; ellipsize = TextUtils.TruncateAt.END; setPadding(context.dpi(10.5f), 0, 0, 0)
                })
            }, LinearLayout.LayoutParams(-1, -2))
            for ((i, n) in notes.withIndex()) list.addView(NoteRow(n, i == 0), LinearLayout.LayoutParams(-1, -2))
            first = false
        }
    }

    /**
     * One notification, 950 XL metrics: title Regular 12.25 (white), body Regular 12 (#999, one line with a
     * chevron at the right), time Regular 10 (#999); lines on a 17.75 epx pitch. Swipe right to dismiss.
     */
    private inner class NoteRow(val n: Note, firstInGroup: Boolean) : LinearLayout(context) {
        private var downX = 0f; private var dragging = false
        private val slop = ViewConfiguration.get(context).scaledTouchSlop

        private fun line(t: String, size: Float, color: Int) = TextView(context).apply {
            text = t; textSize = size; typeface = Metro.regular(context); setTextColor(color); includeFontPadding = false
            isSingleLine = true; ellipsize = TextUtils.TruncateAt.END; gravity = Gravity.CENTER_VERTICAL
        }

        init {
            orientation = VERTICAL
            val m = context.dpi(10.5f); val lh = context.dpi(17.75f)
            setPadding(m, context.dpi(if (firstInGroup) 14.75f else 6f), m, 0)
            if (n.title.isNotEmpty()) addView(line(n.title, 12.25f, p.fg), LayoutParams(-1, lh))
            if (n.text.isNotEmpty()) addView(LinearLayout(context).apply {
                gravity = Gravity.CENTER_VERTICAL
                // W10M clips the body at the chevron instead of adding an ellipsis.
                addView(line(n.text, 12f, linkGray).apply { ellipsize = null; setHorizontallyScrolling(true) }, LayoutParams(0, -1, 1f))
                // Chevron: 10.25 x 5.5 epx, thin stroke, ending 11.75 epx from the edge.
                addView(object : View(context) {
                    private val cp = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = linkGray }
                    override fun onDraw(c: Canvas) {
                        val u = context.dp(1f); cp.strokeWidth = 0.75f * u
                        val r = width - 1.25f * u; val cy = height / 2f
                        c.drawLine(r - 10.25f * u, cy - 2.75f * u, r - 5.125f * u, cy + 2.75f * u, cp)
                        c.drawLine(r - 5.125f * u, cy + 2.75f * u, r, cy - 2.75f * u, cp)
                    }
                }, LayoutParams(context.dpi(22f), -1))
            }, LayoutParams(-1, lh))
            addView(line(DateFormat.getTimeFormat(context).format(Date(n.time)), 10f, linkGray), LayoutParams(-1, context.dpi(17f)))
        }

        override fun onInterceptTouchEvent(e: MotionEvent) = true

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(e: MotionEvent): Boolean {
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { downX = e.rawX; dragging = false }
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - downX
                    if (!dragging && dx > slop && n.clearable) { dragging = true; parent.requestDisallowInterceptTouchEvent(true) }
                    if (dragging) { translationX = dx.coerceAtLeast(0f); alpha = 1f - (translationX / width).coerceIn(0f, 1f) }
                }
                MotionEvent.ACTION_UP -> when {
                    dragging && translationX > width / 3f ->
                        animate().translationX(width.toFloat()).alpha(0f).setDuration(Metro.DUR_FAST).withEndAction { BadgeService.dismiss(n.key) }
                    dragging -> animate().translationX(0f).alpha(1f).setDuration(Metro.DUR_FAST)
                    else -> { try { n.intent?.send() } catch (_: Exception) {}; close() }
                }
                MotionEvent.ACTION_CANCEL -> animate().translationX(0f).alpha(1f).setDuration(Metro.DUR_FAST)
            }
            return true
        }
    }

    // ---------------------------------------------------------------- quick actions

    private class Action(val glyph: String, val label: Int, val state: () -> Boolean, val detail: (() -> String)? = null, val tap: () -> Unit)
    private companion object { const val COLS = 5 }

    /** Four quick-action tiles per row: accent when on, grey when off; glyph top-left, label bottom-left. */
    private inner class QuickActions(c: Context) : View(c) {
        var expanded = false
            set(v) { field = v; requestLayout(); invalidate() }
        // 950 XL: five 67.6 x 52.25 epx tiles per row, 3.75 epx gaps, 3.5 epx side margins.
        private val gap = c.dp(3.75f)
        private val side = c.dp(3.5f)
        private val tileH = c.dp(52.25f)
        private val fill = Paint()
        private val gp = Paint(Paint.ANTI_ALIAS_FLAG)
        private val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = c.sp(10f); typeface = Metro.regular(c) }
        private var torchOn = false
        private var pressedIdx = -1
        private val cam = c.getSystemService(Context.CAMERA_SERVICE) as CameraManager
        private val torchCb = object : CameraManager.TorchCallback() {
            override fun onTorchModeChanged(id: String, enabled: Boolean) { torchOn = enabled; invalidate() }
        }

        private fun go(action: String) {
            try { context.startActivity(Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Exception) {}
            close()
        }

        private fun canWrite() = Settings.System.canWrite(context)
        private fun askWrite() {
            try {
                context.startActivity(Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, android.net.Uri.parse("package:" + context.packageName))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            } catch (_: Exception) {}
            close()
        }
        private fun brightness() = Settings.System.getInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS, 128)

        private fun system(action: String): () -> Unit = { go(action) }

        // Extra rows (shown when expanded, above the primary row), then the primary row, as on W10M.
        private val extras = listOf(
            Action("qa_battery", R.string.qa_battery, {
                try { (context.getSystemService(Context.POWER_SERVICE) as android.os.PowerManager).isPowerSaveMode } catch (_: Exception) { false }
            }, tap = system(Settings.ACTION_BATTERY_SAVER_SETTINGS)),
            Action("qa_flashlight", R.string.qa_flashlight, { torchOn }) {
                try {
                    val id = cam.cameraIdList.firstOrNull { cam.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true }
                    if (id != null) cam.setTorchMode(id, !torchOn)
                } catch (_: Exception) {}
            },
            Action("qa_location", R.string.qa_location, {
                try { Build.VERSION.SDK_INT >= 28 && (context.getSystemService(Context.LOCATION_SERVICE) as LocationManager).isLocationEnabled } catch (_: Exception) { false }
            }, tap = system(Settings.ACTION_LOCATION_SOURCE_SETTINGS)),
            Action("qa_hotspot", R.string.qa_hotspot, { false }, tap = system("android.settings.TETHER_SETTINGS")),
            Action("qa_cellular", R.string.qa_cellular, { false }, tap = system(Settings.ACTION_DATA_ROAMING_SETTINGS)),
            Action("qa_quiet", R.string.qa_quiet, {
                try { (context.getSystemService(Context.NOTIFICATION_SERVICE) as android.app.NotificationManager).currentInterruptionFilter > 1 } catch (_: Exception) { false }
            }, tap = system("android.settings.ZEN_MODE_SETTINGS")),
            Action("qa_connect", R.string.qa_connect, { false }, tap = system(Settings.ACTION_CAST_SETTINGS)),
            // Brightness steps 25 -> 50 -> 75 -> 100 %, like the W10M quick action.
            Action("qa_brightness", R.string.qa_brightness, { false }, { "${Math.round(brightness() / 255f * 4) * 25}%" }) {
                if (!canWrite()) askWrite() else {
                    val step = (Math.round(brightness() / 255f * 4) % 4) + 1
                    Settings.System.putInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
                    Settings.System.putInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS, (255 * step / 4f).toInt())
                    invalidate()
                }
            },
        )
        private val primary = listOf(
            Action("qa_bluetooth", R.string.qa_bluetooth, {
                try { (context.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager).adapter?.isEnabled == true } catch (_: Exception) { false }
            }, tap = system(Settings.ACTION_BLUETOOTH_SETTINGS)),
            Action("qa_wifi", R.string.qa_wifi, {
                try { (context.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager).isWifiEnabled } catch (_: Exception) { false }
            }, tap = system(if (Build.VERSION.SDK_INT >= 29) Settings.Panel.ACTION_WIFI else Settings.ACTION_WIFI_SETTINGS)),
            Action("qa_airplane", R.string.qa_airplane, {
                Settings.Global.getInt(context.contentResolver, Settings.Global.AIRPLANE_MODE_ON, 0) == 1
            }, tap = system(Settings.ACTION_AIRPLANE_MODE_SETTINGS)),
            Action("qa_rotation", R.string.qa_rotation, {
                Settings.System.getInt(context.contentResolver, Settings.System.ACCELEROMETER_ROTATION, 0) == 0
            }) {
                if (!canWrite()) askWrite() else {
                    val on = Settings.System.getInt(context.contentResolver, Settings.System.ACCELEROMETER_ROTATION, 0)
                    Settings.System.putInt(context.contentResolver, Settings.System.ACCELEROMETER_ROTATION, 1 - on); invalidate()
                }
            },
            Action("qa_settings", R.string.qa_settings, { false }) {
                try { context.startActivity(SystemSettingsActivity.intent(context)) } catch (_: Exception) {}
                close()
            },
        )

        /** Tiles currently shown, each with its grid slot. */
        private fun slots(): List<Triple<Action, Int, Int>> {
            val out = ArrayList<Triple<Action, Int, Int>>()
            var row = 0
            if (expanded) { extras.chunked(COLS).forEach { r -> r.forEachIndexed { c, a -> out += Triple(a, row, c) }; row++ } }
            primary.forEachIndexed { c, a -> out += Triple(a, row, c) }
            return out
        }

        fun refreshState() = invalidate()

        override fun onAttachedToWindow() { super.onAttachedToWindow(); try { cam.registerTorchCallback(torchCb, null) } catch (_: Exception) {} }
        override fun onDetachedFromWindow() { super.onDetachedFromWindow(); try { cam.unregisterTorchCallback(torchCb) } catch (_: Exception) {} }

        private fun rows() = if (expanded) (extras.size + COLS - 1) / COLS + 1 else 1
        private fun tileW() = (width - 2 * side - (COLS - 1) * gap) / COLS

        override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(MeasureSpec.getSize(w), (rows() * (tileH + gap) - gap).toInt())

        override fun onDraw(c: Canvas) {
            val tw = tileW()
            slots().forEachIndexed { i, (a, row, col) ->
                val x = side + col * (tw + gap); val y = row * (tileH + gap)
                val on = a.state()
                fill.color = if (i == pressedIdx) p.chromeHigh else if (on) p.accent else if (p.dark) 0xFF333333.toInt() else 0xFFCCCCCC.toInt()
                c.drawRect(x, y, x + tw, y + tileH, fill)
                val fg = if (on || p.dark) Color.WHITE else Color.BLACK
                // Traced glyphs keep their position inside a 16 epx box 2 epx into the tile.
                IconPack.glyph(a.glyph)?.draw(c, x + context.dp(2f), y + context.dp(2f), context.dp(16f), gp, fg)
                tp.color = fg
                val label = a.detail?.invoke() ?: context.getString(a.label)
                val t = TextUtils.ellipsize(label, tp, tw - context.dp(5f), TextUtils.TruncateAt.END)
                c.drawText(t, 0, t.length, x + context.dp(3.5f), y + tileH - context.dp(5f), tp)
            }
        }

        private fun indexAt(x: Float, y: Float): Int {
            val col = ((x - side) / (tileW() + gap)).toInt().coerceIn(0, COLS - 1)
            val row = (y / (tileH + gap)).toInt().coerceIn(0, rows() - 1)
            return slots().indexOfFirst { it.second == row && it.third == col }
        }

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(e: MotionEvent): Boolean {
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { pressedIdx = indexAt(e.x, e.y); invalidate() }
                MotionEvent.ACTION_UP -> {
                    val i = pressedIdx; pressedIdx = -1; invalidate()
                    if (i >= 0 && i == indexAt(e.x, e.y)) { slots()[i].first.tap(); postDelayed({ invalidate() }, 400) }
                }
                MotionEvent.ACTION_CANCEL -> { pressedIdx = -1; invalidate() }
            }
            return true
        }
    }
}
