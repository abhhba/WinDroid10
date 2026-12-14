package com.w10m.launcher

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.drawable.GradientDrawable
import android.icu.text.AlphabeticIndex
import android.text.Editable
import android.text.TextPaint
import android.text.TextUtils
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import java.util.Locale

/** "All apps" page: search box, "Recently added", letter groups and the letter jump grid. */
@SuppressLint("ViewConstructor")
class AppListPage(context: Context, private var palette: Palette, private val look: TileLook) : FrameLayout(context) {

    interface Host {
        fun onAppClick(a: AppEntry, from: View)
        fun onAppLongClick(a: AppEntry, from: View)
    }

    var host: Host? = null
    private var apps: List<AppEntry> = emptyList()
    private val search = MetroSearchBox(context, palette)
    private val list = RecyclerView(context)
    private val adapter = Adapter()
    private val jump = JumpGrid(context)
    private var topInset = 0

    private sealed class Item {
        class Header(val label: String) : Item()
        class App(val app: AppEntry) : Item()
    }

    private var items: List<Item> = emptyList()
    // Chinese collation buckets Han names under their pinyin initial; Latin names bucket as usual.
    private val index = AlphabeticIndex<AppEntry>(Locale.CHINA).addLabels(Locale.ENGLISH).addLabels(Locale.getDefault())
        .setMaxLabelCount(300).buildImmutableIndex()
    private val recentLabel = context.getString(R.string.recently_added)

    init {
        list.layoutManager = LinearLayoutManager(context)
        list.adapter = adapter
        list.itemAnimator = null
        list.clipToPadding = false
        addView(list, LayoutParams(-1, -1))
        addView(search, LayoutParams(-1, context.dpi(Metro.SEARCH_H)).apply {
            val m = context.dpi(Metro.LIST_MARGIN); leftMargin = m; rightMargin = m
        })
        addView(jump, LayoutParams(-1, -1))
        jump.visibility = GONE
        search.edit.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) = rebuild()
        })
        applyPalette(palette)
    }

    fun applyPalette(p: Palette) {
        palette = p; search.palette = p; search.restyle()
        jump.invalidate(); adapter.notifyDataSetChanged()
    }

    fun setInsets(top: Int, bottom: Int) {
        topInset = top
        (search.layoutParams as LayoutParams).topMargin = top + context.dpi(Metro.SEARCH_TOP)
        search.requestLayout()
        list.setPadding(0, top + context.dpi(Metro.LIST_TOP), 0, bottom + context.dpi(24f))
        jump.setPadding(0, top, 0, bottom)
    }

    fun setApps(a: List<AppEntry>) { apps = a; rebuild() }

    /** Swiping over to the list: rows slide in from the right one after another. */
    fun playEntrance() {
        if (jump.visibility == VISIBLE) return
        list.post { Motion.staggerIn(list, context.dp(80f), 14L) }
    }

    fun turnstileOut(from: View, done: () -> Unit) = Motion.turnstileOut(list, from, done)

    fun resetRows() { for (i in 0 until list.childCount) list.getChildAt(i).apply { animate().cancel(); animate().startDelay = 0; rotationY = 0f; alpha = 1f; translationX = 0f } }

    fun resetState() {
        if (search.edit.text.isNotEmpty()) search.edit.setText("")
        hideKeyboard()
        jump.visibility = GONE
        list.scrollToPosition(0)
    }

    /** Back: close jump grid or clear search first. */
    fun handleBack(): Boolean {
        if (jump.visibility == VISIBLE) { jump.hide(); return true }
        if (search.edit.text.isNotEmpty()) { search.edit.setText(""); hideKeyboard(); return true }
        return false
    }

    fun focusSearch() {
        jump.visibility = GONE
        list.scrollToPosition(0)
        search.edit.requestFocus()
        (context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).showSoftInput(search.edit, 0)
    }

    fun hideKeyboard() {
        search.edit.clearFocus()
        (context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(windowToken, 0)
    }

    private fun bucketOf(label: String): String {
        val b = index.getBucket(index.getBucketIndex(label))
        return if (b.labelType == AlphabeticIndex.Bucket.LabelType.NORMAL) b.label else "#"
    }

    private fun rebuild() {
        val q = search.edit.text.toString().trim()
        val out = ArrayList<Item>()
        if (q.isNotEmpty()) {
            apps.filter { it.label.contains(q, ignoreCase = true) }.forEach { out += Item.App(it) }
        } else {
            val now = System.currentTimeMillis()
            val recent = apps.filter { now - it.installTime < 3L * 24 * 3600 * 1000 }.sortedByDescending { it.installTime }.take(3)
            if (recent.isNotEmpty()) {
                out += Item.Header(recentLabel); recent.forEach { out += Item.App(it) }
            }
            // Group by AlphabeticIndex bucket — this also maps Chinese names to pinyin initials.
            val groups = LinkedHashMap<String, MutableList<AppEntry>>()
            val sorted = apps.map { it to bucketOf(it.label) }
            val order = jumpLabels()
            for (l in order) groups[l] = mutableListOf()
            for ((a, b) in sorted) groups.getOrPut(b) { mutableListOf() } += a
            for ((l, g) in groups) if (g.isNotEmpty()) { out += Item.Header(l); g.forEach { out += Item.App(it) } }
        }
        items = out
        adapter.notifyDataSetChanged()
    }

    private fun jumpLabels(): List<String> {
        val l = ArrayList<String>(); l += "#"
        for (b in index) if (b.labelType == AlphabeticIndex.Bucket.LabelType.NORMAL && b.label !in l) l += b.label
        return l
    }

    private fun scrollToHeader(label: String) {
        val i = items.indexOfFirst { it is Item.Header && it.label == label }
        if (i >= 0) (list.layoutManager as LinearLayoutManager).scrollToPositionWithOffset(i, list.paddingTop)
    }

    // ---------------------------------------------------------------- adapter

    private inner class Adapter : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        override fun getItemCount() = items.size
        override fun getItemViewType(position: Int) = if (items[position] is Item.Header) 0 else 1
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            val v = if (viewType == 0) HeaderRow(context) else AppRow(context)
            v.layoutParams = RecyclerView.LayoutParams(-1, context.dpi(if (viewType == 0) Metro.LIST_HEADER_H else Metro.LIST_ROW_H))
            return object : RecyclerView.ViewHolder(v) {}
        }

        override fun onBindViewHolder(h: RecyclerView.ViewHolder, position: Int) {
            // A recycled row may still carry its previous exit animation.
            h.itemView.apply {
                animate().cancel()
                animate().startDelay = 0
                rotationY = 0f; translationX = 0f; alpha = 1f
            }
            when (val it = items[position]) {
                is Item.Header -> (h.itemView as HeaderRow).apply {
                    label = it.label
                    setOnClickListener { _ -> if (it.label != recentLabel) { hideKeyboard(); jump.show(jumpLabels(), items) } }
                    invalidate()
                }
                is Item.App -> (h.itemView as AppRow).apply {
                    app = it.app
                    setOnClickListener { v -> host?.onAppClick(it.app, v) }
                    setOnLongClickListener { v -> host?.onAppLongClick(it.app, v); true }
                    invalidate()
                }
            }
        }
    }

    private inner class HeaderRow(c: Context) : View(c) {
        var label = ""
        private val p = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = c.sp(21f); typeface = Metro.light(c) }
        private val small = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = c.sp(15.5f); typeface = Metro.semilight(c) }
        init { isClickable = true; background = pressedBg(c) }
        override fun onDraw(cv: Canvas) {
            val x = context.dp(Metro.LIST_MARGIN)
            val tp = if (label == recentLabel) small else p
            tp.color = palette.fg
            cv.drawText(label, x, context.dp(Metro.LIST_HEADER_BASELINE), tp)
        }
    }

    private inner class AppRow(c: Context) : View(c) {
        var app: AppEntry? = null
        private val tile = Paint()
        private val gp = Paint(Paint.ANTI_ALIAS_FLAG)
        private val p = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = c.sp(15.5f); typeface = Metro.semilight(c) }
        private val white = PorterDuffColorFilter(Color.WHITE, PorterDuff.Mode.SRC_IN)
        init { isClickable = true; isLongClickable = true; background = pressedBg(c) }
        override fun onDraw(cv: Canvas) {
            val a = app ?: return
            val m = context.dp(Metro.LIST_MARGIN); val s = context.dp(Metro.LIST_ICON)
            val top = (height - s) / 2
            val g = look.packGlyph(a)
            val art = if (g == null) look.artFor(context, a, this) else null
            tile.color = if (g != null) IconPack.tileColor(g, palette.accent, look.brandColors)
                else art?.takeIf { look.brandColors }?.color ?: palette.accent
            cv.drawRect(m, top, m + s, top + s, tile)
            if (g != null) {
                g.drawInk(cv, m + s / 2, top + s / 2, s * Metro.GLYPH_INK_SMALL, gp)
            } else if (art != null && !(look.monoIcons && a.mono != null)) {
                IconGlyphs.draw(cv, art, m + s / 2, top + s / 2, s * Metro.GLYPH_INK_SMALL)
            } else {
                val mono = if (look.monoIcons) a.mono else null
                val isz = if (mono != null) s * 0.9f else s * 0.75f
                val ix = m + (s - isz) / 2; val iy = top + (s - isz) / 2
                val d = mono ?: a.icon
                d.setBounds(ix.toInt(), iy.toInt(), (ix + isz).toInt(), (iy + isz).toInt())
                d.colorFilter = if (mono != null) white else null
                d.draw(cv)
            }
            p.color = palette.fg
            val tx = m + s + context.dp(Metro.LIST_TEXT_GAP)
            val t = TextUtils.ellipsize(a.label, p, width - tx - m, TextUtils.TruncateAt.END)
            cv.drawText(t, 0, t.length, tx, height / 2f - (p.ascent() + p.descent()) / 2, p)
        }
    }

    private fun pressedBg(c: Context): android.graphics.drawable.Drawable {
        val tv = TypedValue()
        c.theme.resolveAttribute(android.R.attr.selectableItemBackground, tv, true)
        return c.getDrawable(tv.resourceId)!!
    }

    // ---------------------------------------------------------------- jump grid

    private inner class JumpGrid(c: Context) : View(c) {
        private var labels: List<String> = emptyList()
        private var active: Set<String> = emptySet()
        // 950 XL: five columns of bare Light 29 epx letters on a 56 epx pitch, centred on the screen, the first
        // row centred 137.75 epx below the status bar; a 22 epx globe follows the letters; list dimmed to 10%.
        private val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = c.sp(29f); typeface = Metro.light(c); textAlign = Paint.Align.CENTER }
        private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
        private val cols = 5
        private val pitch = c.dp(56f)
        private var scroll = 0f
        private var lastY = 0f
        private var moved = false

        private fun col0() = width / 2f - context.dp(0.5f) - 2 * pitch
        private fun row0() = paddingTop + context.dp(137.75f) - scroll

        fun show(l: List<String>, its: List<Item>) {
            labels = l; active = its.filterIsInstance<Item.Header>().map { it.label }.toSet()
            scroll = 0f; visibility = VISIBLE
            alpha = 0f; scaleX = 1.1f; scaleY = 1.1f
            animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(Metro.DUR_FAST).setListener(null)
        }

        fun hide() {
            animate().alpha(0f).scaleX(1.1f).scaleY(1.1f).setDuration(Metro.DUR_FAST).withEndAction { visibility = GONE }
        }

        override fun onDraw(cv: Canvas) {
            cv.drawColor(if (palette.dark) 0xE6000000.toInt() else 0xE6FFFFFF.toInt())
            val cap = -tp.fontMetrics.ascent * 0.7f
            labels.forEachIndexed { i, l ->
                val x = col0() + (i % cols) * pitch; val y = row0() + (i / cols) * pitch
                tp.color = if (l in active) palette.fg else palette.fgLow
                cv.drawText(l, x, y + cap / 2, tp)
            }
            // Globe ("other scripts") after the letters, drawn as a 22 epx circle with meridians.
            val i = labels.size
            val gx = col0() + (i % cols) * pitch; val gy = row0() + (i / cols) * pitch
            val u = context.dp(1f); val r = 10.5f * u
            fill.style = Paint.Style.STROKE; fill.strokeWidth = u; fill.color = if (palette.dark) 0xFF333333.toInt() else 0xFFCCCCCC.toInt()
            cv.drawCircle(gx, gy, r, fill)
            cv.drawOval(gx - r * 0.45f, gy - r, gx + r * 0.45f, gy + r, fill)
            cv.drawLine(gx, gy - r, gx, gy + r, fill)
            cv.drawLine(gx - r, gy, gx + r, gy, fill)
            val dy = r * 0.5f; val dx = r * 0.866f
            cv.drawLine(gx - dx, gy - dy, gx + dx, gy - dy, fill); cv.drawLine(gx - dx, gy + dy, gx + dx, gy + dy, fill)
        }

        private fun maxScroll(): Float {
            val rows = (labels.size + cols) / cols
            return (paddingTop + context.dp(137.75f) + rows * pitch + paddingBottom - height).coerceAtLeast(0f)
        }

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(e: MotionEvent): Boolean {
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { lastY = e.y; moved = false }
                MotionEvent.ACTION_MOVE -> {
                    val dy = lastY - e.y
                    if (moved || kotlin.math.abs(dy) > context.dp(8f)) {
                        moved = true; scroll = (scroll + dy).coerceIn(0f, maxScroll()); lastY = e.y; invalidate()
                    }
                }
                MotionEvent.ACTION_UP -> if (!moved) {
                    val col = Math.round((e.x - col0()) / pitch)
                    val row = Math.round((e.y - row0()) / pitch)
                    val i = row * cols + col
                    val l = labels.getOrNull(i)
                    if (col in 0 until cols && l != null && l in active) { scrollToHeader(l); hide() }
                    else if (l == null) hide()
                }
            }
            return true
        }
    }
}

/** W10M TextBox: 32 epx tall, 2 epx border, placeholder, magnifier glyph on the right. */
@SuppressLint("ViewConstructor")
class MetroSearchBox(context: Context, var palette: Palette) : FrameLayout(context) {
    val edit = EditText(context)
    private val glyph = object : View(context) {
        private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = context.dp(1.3f) }
        private val path = Path()
        override fun onDraw(c: Canvas) {
            p.color = palette.fgMedium
            // 950 XL: 10.5 epx magnifier, ink ending 9.5 epx from the box's outer edge, vertically centred.
            val u = context.dp(1f); p.strokeWidth = 0.75f * u
            val k = 0.6f
            val cx = width - 9.5f * u - 5.25f * u; val cy = height / 2f
            val rx = cx + 2.75f * k * u; val ry = cy - 2.75f * k * u; val r = 5.5f * k * u
            c.drawCircle(rx, ry, r, p)
            path.reset(); path.moveTo(rx - r * 0.7071f, ry + r * 0.7071f); path.lineTo(cx - 8.1f * k * u, cy + 8.1f * k * u)
            c.drawPath(path, p)
        }
    }

    init {
        edit.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)   // 950 XL: "搜索" ink 51 px
        edit.typeface = Metro.regular(context)
        edit.isSingleLine = true
        edit.setHint(R.string.search)
        edit.gravity = Gravity.CENTER_VERTICAL
        edit.setPadding(context.dpi(10f), 0, context.dpi(32f), 0)
        edit.background = null
        edit.includeFontPadding = false
        addView(edit, LayoutParams(-1, -1))
        addView(glyph, LayoutParams(context.dpi(32f), -1, Gravity.END))
        edit.setOnFocusChangeListener { _, _ -> restyle() }
        restyle()
    }

    fun restyle() {
        val focused = edit.hasFocus()
        background = GradientDrawable().apply {
            // UWP TextBox: translucent fill at rest, opaque white when focused.
            setColor(if (focused) Color.WHITE else if (palette.dark) 0x66000000 else 0x66FFFFFF)
            setStroke(context.dpi(2f), if (focused) palette.accent else palette.inputBorder)
        }
        edit.setTextColor(if (focused) Color.BLACK else palette.fg)
        edit.setHintTextColor(if (focused) 0x99000000.toInt() else palette.fgMedium)
        glyph.invalidate()
    }
}
