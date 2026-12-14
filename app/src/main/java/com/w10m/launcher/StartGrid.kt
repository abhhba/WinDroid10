package com.w10m.launcher

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.animation.AccelerateInterpolator
import android.view.animation.DecelerateInterpolator
import kotlin.math.abs

/**
 * The Start tile grid. Lays tiles out on the W10M small-cell grid, handles edit mode
 * (long press → others shrink/dim, unpin + resize buttons, drag to reorder) and turnstile animations.
 */
@SuppressLint("ViewConstructor")
class StartGrid(context: Context, val look: TileLook) : ViewGroup(context) {

    interface Host {
        fun onTileClick(t: TileView)
        fun onTilesChanged(tiles: List<TileSpec>)
        fun onEditModeChanged(editing: Boolean)
        /** The "All apps →" link under the tiles. */
        fun onAllApps() {}
    }

    var host: Host? = null
    var columns = Metro.COLUMNS_DEFAULT
        set(v) { field = v; requestLayout() }
    var topInset = 0
    var bottomInset = 0

    private val tiles = ArrayList<TileView>()
    private var cells: List<Packer.Cell> = emptyList()
    private var cell = 0f
    private val gutter = context.dp(Metro.GUTTER)
    private val side = context.dp(Metro.SIDE_MARGIN)

    // Edit mode
    var selected: TileView? = null
        private set
    val editing get() = selected != null
    private val unpinBtn = CircleButton(context, CircleButton.UNPIN)
    private val resizeBtn = CircleButton(context, CircleButton.RESIZE)
    /** "All apps →" under the last row, right-aligned, as on W10M. */
    private val allApps = AllAppsLink(context, look)
    private var floatAnim: android.animation.ValueAnimator? = null

    init {
        clipChildren = false
        clipToPadding = false
        unpinBtn.setOnClickListener { selected?.let { unpin(it) } }
        resizeBtn.setOnClickListener { selected?.let { resize(it) } }
        setOnClickListener { if (editing) exitEdit() }
        allApps.setOnClickListener { if (editing) exitEdit() else host?.onAllApps() }
    }

    val specs: List<TileSpec> get() = tiles.map { it.spec }
    val tileViews: List<TileView> get() = tiles

    fun setTiles(list: List<TileView>) {
        exitEdit()
        removeAllViews(); tiles.clear()
        list.forEach { addTile(it) }
        addView(allApps); addView(unpinBtn); addView(resizeBtn)
        unpinBtn.visibility = GONE; resizeBtn.visibility = GONE
        selected = null
        requestLayout()
    }

    private fun addTile(t: TileView) {
        tiles += t
        addView(t)
        t.setOnClickListener {
            if (editing) { if (selected !== t) select(t) } else host?.onTileClick(t)
        }
        t.setOnLongClickListener {
            if (!editing) { t.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS); enterEdit(t) }
            true
        }
    }

    fun appendTile(t: TileView) {
        removeView(allApps); removeView(unpinBtn); removeView(resizeBtn)
        addTile(t); addView(allApps); addView(unpinBtn); addView(resizeBtn)
        requestLayout(); host?.onTilesChanged(specs)
    }

    // ---------------------------------------------------------------- layout

    fun cellSize(width: Int, cols: Int = columns) = (width - 2 * side - (cols - 1) * gutter) / cols

    private fun span(n: Int) = n * cell + (n - 1) * gutter

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        cell = cellSize(w)
        cells = Packer.pack(tiles.map { it.spec }, columns)
        var rows = 0
        tiles.forEachIndexed { i, t ->
            val sz = t.spec.size
            val tw = span(minOf(sz.w, columns)).toInt(); val th = span(sz.h).toInt()
            t.measure(MeasureSpec.makeMeasureSpec(tw, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(th, MeasureSpec.EXACTLY))
            rows = maxOf(rows, cells[i].row + sz.h)
        }
        val b = context.dpi(28f / Metro.EDIT_GRID_SCALE)  // 28 epx on screen once the grid is at 0.9
        unpinBtn.measure(MeasureSpec.makeMeasureSpec(b, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(b, MeasureSpec.EXACTLY))
        resizeBtn.measure(MeasureSpec.makeMeasureSpec(b, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(b, MeasureSpec.EXACTLY))
        val contentH = topInset + context.dp(Metro.TOP_MARGIN) + rows * cell + maxOf(0, rows - 1) * gutter
        allApps.measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(context.dpi(AllAppsLink.HEIGHT), MeasureSpec.EXACTLY))
        linkTop = contentH + gutter
        // Leave room so the last row can scroll up comfortably (W10M has ~1/3 screen of slack at the bottom).
        val minH = MeasureSpec.getSize(heightMeasureSpec)
        val h = maxOf(linkTop + context.dp(AllAppsLink.HEIGHT) + context.dp(48f) + bottomInset, minH.toFloat())
        setMeasuredDimension(w, h.toInt())
    }

    private var linkTop = 0f

    fun cellLeft(c: Int) = side + c * (cell + gutter)
    fun cellTop(r: Int) = topInset + context.dp(Metro.TOP_MARGIN) + r * (cell + gutter)

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        tiles.forEachIndexed { i, v ->
            if (v === dragging) return@forEachIndexed
            val x = cellLeft(cells[i].col).toInt(); val y = cellTop(cells[i].row).toInt()
            v.layout(x, y, x + v.measuredWidth, y + v.measuredHeight)
        }
        dragging?.let { it.layout(it.left, it.top, it.left + it.measuredWidth, it.top + it.measuredHeight) }
        allApps.layout(0, linkTop.toInt(), r - l, linkTop.toInt() + allApps.measuredHeight)
        placeButtons()
        onScrolled((parent as? View)?.scrollY ?: 0)
    }

    private fun placeButtons() {
        val s = selected ?: return
        val b = unpinBtn.measuredWidth
        // Buttons straddle the tile corners like on W10M.
        // 950 XL: both buttons are centred exactly on the selected tile's right corners.
        val k = s.scaleX
        val cx = s.left + s.translationX + s.width / 2f; val cy = s.top + s.translationY + s.height / 2f
        val ex = cx + s.width * k / 2f
        val ux = (ex - b / 2f).toInt(); val uy = (cy - s.height * k / 2f - b / 2f).toInt()
        unpinBtn.layout(ux, uy, ux + b, uy + b)
        val rx = ux; val ry = (cy + s.height * k / 2f - b / 2f).toInt()
        resizeBtn.layout(rx, ry, rx + b, ry + b)
        resizeBtn.rotation = when (s.spec.size) { TileSize.MEDIUM -> 0f; TileSize.SMALL -> 180f; TileSize.WIDE -> 270f }  // base glyph points up-left
    }

    /** Called by the scroll container; keeps picture-on-tiles in sync. */
    fun onScrolled(scrollY: Int) {
        if (look.background != Background.ON_TILES) return
        // One shared origin, moving down through the extra image area.
        val viewport = (parent as? View)?.height ?: rootView.height
        val maxOff = ((look.wallpaper?.height ?: 0) - viewport).coerceAtLeast(0).toFloat()
        val offset = scrollY - (scrollY * 0.18f).coerceIn(0f, maxOff)
        if (look.wallpaperOffsetY == offset) return
        look.wallpaperOffsetY = offset
        tiles.forEach { it.invalidate() }
    }

    /** Layout positions changed: animate every tile from its old spot to its new one (167 ms). */
    private fun relayoutAnimated() {
        val before = tiles.associateWith { it.left to it.top }
        requestLayout()
        post {
            tiles.forEach { v ->
                if (v === dragging) return@forEach
                val (ol, ot) = before[v] ?: return@forEach
                val dx = (ol - v.left).toFloat(); val dy = (ot - v.top).toFloat()
                if (dx != 0f || dy != 0f) {
                    v.translationX = dx; v.translationY = dy
                    v.animate().translationX(0f).translationY(0f).setDuration(Metro.DUR_FAST)
                        .setInterpolator(DecelerateInterpolator()).withEndAction { placeButtons() }
                }
            }
            placeButtons()
        }
    }

    // ---------------------------------------------------------------- edit mode

    fun enterEdit(t: TileView) {
        parent?.requestDisallowInterceptTouchEvent(true)
        host?.onEditModeChanged(true)
        select(t)
    }

    private fun select(t: TileView) {
        selected = t
        // 950 XL: the whole grid shrinks to 0.9 around the middle of the screen; inside it the other tiles
        // shrink further (0.833 overall) and the selected one grows back to full size.
        (parent as? View)?.let { sv -> pivotX = width / 2f; pivotY = sv.scrollY + sv.height / 2f }
        animate().scaleX(Metro.EDIT_GRID_SCALE).scaleY(Metro.EDIT_GRID_SCALE).setDuration(Metro.DUR_FAST)
            .setUpdateListener { placeButtons() }
        val selScale = 1f / Metro.EDIT_GRID_SCALE
        tiles.forEach { v ->
            v.tiltEnabled = false
            v.untilt()
            val sel = v === t
            v.animate().scaleX(if (sel) selScale else Metro.EDIT_OTHERS_SCALE).scaleY(if (sel) selScale else Metro.EDIT_OTHERS_SCALE)
                .alpha(if (sel) 1f else Metro.EDIT_OTHERS_ALPHA).rotationX(0f).rotationY(0f).setDuration(Metro.DUR_FAST)
        }
        t.bringToFront(); unpinBtn.bringToFront(); resizeBtn.bringToFront()
        unpinBtn.visibility = VISIBLE; resizeBtn.visibility = VISIBLE
        allApps.animate().alpha(Metro.EDIT_OTHERS_ALPHA).setDuration(Metro.DUR_FAST)
        requestLayout()
        startFloat(t)
    }

    /**
     * The tile being edited drifts freely: a slow 3D sway on two incommensurate periods so it never
     * looks looped (about ±3° around each axis).
     */
    private fun startFloat(t: TileView) {
        floatAnim?.cancel()
        floatAnim = android.animation.ValueAnimator.ofFloat(0f, (Math.PI * 2 * 1000).toFloat()).apply {
            duration = 1000L * 2600
            interpolator = android.view.animation.LinearInterpolator()
            addUpdateListener {
                if (selected !== t || dragging === t) return@addUpdateListener
                val a = it.animatedValue as Float
                t.pivotX = t.width / 2f; t.pivotY = t.height / 2f
                t.rotationX = 3f * kotlin.math.sin(a)
                t.rotationY = 3f * kotlin.math.sin(a * 0.73f + 1.3f)
            }
            start()
        }
    }

    private fun stopFloat() {
        floatAnim?.cancel(); floatAnim = null
    }

    fun exitEdit() {
        if (!editing) return
        if (dragging != null) {
            dragging = null
            requestLayout()
            host?.onTilesChanged(specs)
        }
        parent?.requestDisallowInterceptTouchEvent(false)
        selected = null
        stopFloat()
        unpinBtn.visibility = GONE; resizeBtn.visibility = GONE
        allApps.animate().alpha(1f).setDuration(Metro.DUR_FAST)
        animate().scaleX(1f).scaleY(1f).setDuration(Metro.DUR_FAST).setUpdateListener(null)
        tiles.forEach { v ->
            v.tiltEnabled = true
            v.animate().scaleX(1f).scaleY(1f).alpha(1f).rotationX(0f).rotationY(0f).setDuration(Metro.DUR_FAST)
        }
        host?.onEditModeChanged(false)
    }

    private fun unpin(t: TileView) {
        val idx = tiles.indexOf(t)
        tiles.remove(t); removeView(t)
        host?.onTilesChanged(specs)
        val next = tiles.getOrNull(idx) ?: tiles.lastOrNull()
        if (next != null) select(next) else exitEdit()
        relayoutAnimated()
    }

    private fun resize(t: TileView) {
        t.spec.size = t.spec.size.next()
        if (t.spec.size == TileSize.WIDE && columns < 4) t.spec.size = t.spec.size.next()
        host?.onTilesChanged(specs)
        t.invalidate()
        relayoutAnimated()
    }

    // ---------------------------------------------------------------- drag to reorder

    private var dragging: TileView? = null
    private var downX = 0f; private var downY = 0f
    private var grabDx = 0f; private var grabDy = 0f
    private var lastX = 0f; private var lastY = 0f; private var lastT = 0L
    private val slop = ViewConfiguration.get(context).scaledTouchSlop

    override fun onInterceptTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked == MotionEvent.ACTION_DOWN) {
            // Long press selects the tile partway through the same gesture.
            downX = e.x; downY = e.y
        }
        val s = selected ?: return false
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (hit(s, e.x, e.y)) parent.requestDisallowInterceptTouchEvent(true)
            }
            MotionEvent.ACTION_MOVE -> if (dragging == null && hit(s, downX, downY) &&
                (abs(e.x - downX) > slop || abs(e.y - downY) > slop)) {
                startDrag(s); return true
            }
        }
        return false
    }

    private fun hit(v: View, x: Float, y: Float) = x >= v.left && x < v.right && y >= v.top && y < v.bottom

    private fun startDrag(s: TileView) {
        dragging = s
        grabDx = downX - s.left; grabDy = downY - s.top
        parent.requestDisallowInterceptTouchEvent(true)
        unpinBtn.visibility = INVISIBLE; resizeBtn.visibility = INVISIBLE
        lastX = downX; lastY = downY; lastT = android.os.SystemClock.uptimeMillis()
        s.pivotX = s.width / 2f; s.pivotY = s.height / 2f
        s.animate().scaleX(1.05f / Metro.EDIT_GRID_SCALE).scaleY(1.05f / Metro.EDIT_GRID_SCALE).setDuration(Metro.DUR_FAST)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        val d = dragging ?: return super.onTouchEvent(e)
        when (e.actionMasked) {
            MotionEvent.ACTION_MOVE -> {
                val nl = (e.x - grabDx).toInt(); val nt = (e.y - grabDy).toInt()
                d.layout(nl, nt, nl + d.measuredWidth, nt + d.measuredHeight)
                // The tile leans into its motion: velocity (px/ms) mapped to up to 18° and eased toward it.
                val now = android.os.SystemClock.uptimeMillis(); val dt = (now - lastT).coerceAtLeast(1)
                val vx = (e.x - lastX) / dt; val vy = (e.y - lastY) / dt
                val k = 9f / resources.displayMetrics.density
                val ry = (vx * k * 10).coerceIn(-18f, 18f); val rx = (-vy * k * 10).coerceIn(-18f, 18f)
                d.rotationY += (ry - d.rotationY) * 0.35f; d.rotationX += (rx - d.rotationX) * 0.35f
                lastX = e.x; lastY = e.y; lastT = now
                reorderUnder(d, e.x, e.y)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                dragging = null
                val ol = d.left; val ot = d.top
                requestLayout()
                post {
                    if (selected !== d || dragging != null) return@post
                    d.translationX = (ol - d.left).toFloat(); d.translationY = (ot - d.top).toFloat()
                    val k = if (editing) 1f / Metro.EDIT_GRID_SCALE else 1f
                    d.animate().translationX(0f).translationY(0f).scaleX(k).scaleY(k).rotationX(0f).rotationY(0f)
                        .setDuration(Metro.DUR_NORMAL).setInterpolator(Motion.DECELERATE)
                        .withEndAction {
                            if (selected === d && dragging == null) {
                                placeButtons(); unpinBtn.visibility = VISIBLE; resizeBtn.visibility = VISIBLE
                            }
                        }
                }
                host?.onTilesChanged(specs)
            }
        }
        return true
    }

    private fun reorderUnder(d: TileView, x: Float, y: Float) {
        val target = tiles.firstOrNull { it !== d && hit(it, x, y) } ?: return
        val from = tiles.indexOf(d); val to = tiles.indexOf(target)
        if (from == to) return
        tiles.removeAt(from); tiles.add(to, d)
        relayoutAnimated()
    }

    // ---------------------------------------------------------------- turnstile

    /**
     * Turnstile feather out/in. Tiles rotate about the screen's left edge; rows nearer the top go first,
     * [last] (the tapped tile) goes last. [visibleTop]/[visibleBottom] limit the work to on-screen tiles.
     */
    fun turnstile(out: Boolean, last: View?, visibleTop: Int, visibleBottom: Int, done: () -> Unit) {
        val vis = tiles.filter { it.bottom > visibleTop && it.top < visibleBottom }
        if (vis.isEmpty()) { done(); return }
        val ordered = vis.sortedWith(compareBy<TileView> { if (it === last) 1 else 0 }.thenBy { it.top }.thenBy { it.left })
        val step = 18L
        var maxEnd = 0L
        ordered.forEachIndexed { i, v ->
            v.pivotX = -v.left.toFloat(); v.pivotY = v.height / 2f
            val delay = if (v === last) (ordered.size - 1) * step + 40 else i * step
            val dur = Metro.DUR_NORMAL + if (out) 0L else 80L
            if (out) {
                v.rotationY = 0f; v.alpha = 1f
                v.animate().rotationY(-80f).alpha(0f).setStartDelay(delay).setDuration(dur)
                    .setInterpolator(AccelerateInterpolator(1.6f)).setListener(null)
            } else {
                v.rotationY = 80f; v.alpha = 0f
                v.animate().rotationY(0f).alpha(1f).setStartDelay(delay).setDuration(dur)
                    .setInterpolator(DecelerateInterpolator(2f)).setListener(null)
            }
            maxEnd = maxOf(maxEnd, delay + dur)
        }
        postDelayed({
            tiles.forEach { it.animate().setStartDelay(0) }
            done()
        }, maxEnd)
    }

    override fun onDetachedFromWindow() {
        stopFloat()
        super.onDetachedFromWindow()
    }

    fun resetTransforms() = tiles.forEach {
        it.animate().cancel(); it.animate().startDelay = 0; it.rotationY = 0f; it.rotationX = 0f; it.alpha = 1f; it.scaleX = 1f; it.scaleY = 1f
        it.pivotX = it.width / 2f; it.pivotY = it.height / 2f
    }
}

/** "All apps →": 15 epx label with a circled arrow, in the theme foreground (W10M Start, bottom right). */
@SuppressLint("ViewConstructor")
class AllAppsLink(context: Context, private val look: TileLook) : View(context) {
    companion object { const val HEIGHT = 38.5f }
    // 950 XL: full-width 38.5 epx row one gutter below the tiles, #333 while pressed; 13 epx text,
    // a plain 1 epx arrow 13.75 epx wide ending 4.25 epx from the edge, 11.75 epx after the text.
    private val tp = android.text.TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = context.sp(13f); typeface = Metro.regular(context) }
    private val lp = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = context.dp(1.1f) }
    private val path = Path()
    private val bgPaint = Paint()

    init {
        isClickable = true
        contentDescription = context.getString(R.string.all_apps)
    }

    override fun onDraw(c: Canvas) {
        val u = context.dp(1f)
        // Paint only this row: the grid draws its children unclipped (tilt, edit buttons), so drawColor would
        // flood every tile with grey while the link is pressed.
        if (isPressed) { bgPaint.color = if (look.palette.dark) 0xFF333333.toInt() else 0xFFCCCCCC.toInt(); c.drawRect(0f, 0f, width.toFloat(), height.toFloat(), bgPaint) }
        val fg = look.palette.fg
        val text = context.getString(R.string.all_apps)
        val cy = height / 2f
        tp.color = fg; lp.color = fg
        val ax1 = width - 4.25f * u; val ax0 = ax1 - 13.75f * u
        tp.textAlign = Paint.Align.RIGHT
        c.drawText(text, ax0 - 11.75f * u, cy - (tp.ascent() + tp.descent()) / 2, tp)
        path.reset()
        path.moveTo(ax0, cy); path.lineTo(ax1 - 0.4f * u, cy)
        path.moveTo(ax1 - 6.5f * u, cy - 6.25f * u); path.lineTo(ax1 - 0.4f * u, cy); path.lineTo(ax1 - 6.5f * u, cy + 6.25f * u)
        c.drawPath(path, lp)
    }

    override fun drawableStateChanged() { super.drawableStateChanged(); invalidate() }
}

/** White circular edit button with an MDL2-style glyph (unpin / resize arrow). */
@SuppressLint("ViewConstructor")
class CircleButton(context: Context, private val kind: Int) : View(context) {
    companion object { const val UNPIN = 0; const val RESIZE = 1 }

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.BLACK; style = Paint.Style.STROKE; strokeWidth = context.dp(1.5f)
        strokeCap = Paint.Cap.SQUARE; strokeJoin = Paint.Join.MITER
    }
    private val path = Path()

    init { isClickable = true }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val r = w / 2
        c.drawCircle(r, r, r, fill)
        // Glyphs traced from the 950 XL (112 px circle): unpin ink 54 px, resize arrow 41 px sitting 3 px high.
        IconPack.load(context)
        val g = IconPack.glyph(if (kind == UNPIN) "edit_unpin" else "edit_resize")
        if (g != null) {
            if (kind == UNPIN) g.drawInk(c, r, r, w * 54f / 112f, fill, Color.BLACK)
            else g.drawInk(c, r, r - w * 3f / 112f, w * 41f / 112f, fill, Color.BLACK)
            fill.color = Color.WHITE
            return
        }
        val u = w / 32f
        path.reset()
        if (kind == UNPIN) {
            path.moveTo(9 * u, 9 * u); path.lineTo(23 * u, 23 * u)
        } else {
            path.moveTo(22 * u, 22 * u); path.lineTo(10 * u, 10 * u)
            path.moveTo(10 * u, 18 * u); path.lineTo(10 * u, 10 * u); path.lineTo(18 * u, 10 * u)
        }
        c.drawPath(path, stroke)
    }
}

