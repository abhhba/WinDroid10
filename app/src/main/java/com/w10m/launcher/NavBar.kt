package com.w10m.launcher

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View

/**
 * The Windows Phone on-screen navigation bar: Back, Start, Search. 48 epx tall, black, white line glyphs;
 * the pressed key lights up in the accent colour. Extends under the system gesture area via [bottomInset].
 */
@SuppressLint("ViewConstructor")
class NavBar(context: Context, private var accent: Int) : View(context) {

    var onBack: (() -> Unit)? = null
    var onStart: (() -> Unit)? = null
    var onSearch: (() -> Unit)? = null
    /** Long press on Back: the task switcher. */
    var onBackLong: (() -> Unit)? = null
    private var longFired = false
    private val longPress = Runnable {
        if (pressedKey == 0) { longFired = true; performHapticFeedback(HapticFeedbackConstants.LONG_PRESS); onBackLong?.invoke() }
    }
    var bottomInset = 0
        set(v) { if (field != v) { field = v; requestLayout() } }

    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeCap = Paint.Cap.SQUARE; strokeJoin = Paint.Join.MITER
    }
    private val path = Path()
    private var pressedKey = -1

    init { setBackgroundColor(Color.BLACK) }

    fun setAccent(a: Int) { accent = a; invalidate() }

    override fun onMeasure(w: Int, h: Int) =
        setMeasuredDimension(MeasureSpec.getSize(w), context.dpi(HEIGHT) + bottomInset)

    override fun onDraw(c: Canvas) {
        // Geometry traced from a Lumia 950 XL screenshot (1440x2560, 4 px = 1 epx): glyphs are #BFBFBF,
        // centred 98 epx either side of the middle, 1 epx strokes.
        val cy = context.dp(HEIGHT) / 2
        val u = context.dp(1f)
        p.strokeWidth = u
        p.strokeCap = Paint.Cap.BUTT
        for (k in 0..2) {
            val cx = width / 2f + (k - 1) * 98 * u
            p.color = if (k == pressedKey) accent else IDLE
            path.reset()
            when (k) {
                0 -> { // Back: left arrow
                    path.moveTo(cx + 8.75f * u, cy); path.lineTo(cx - 8.2f * u, cy)
                    path.moveTo(cx - 0.75f * u, cy - 7.75f * u); path.lineTo(cx - 8.5f * u, cy); path.lineTo(cx - 0.75f * u, cy + 7.75f * u)
                }
                1 -> { // WinDroid Start tiles
                    path.addRect(cx-8*u,cy-8*u,cx-u,cy+8*u,Path.Direction.CW)
                    path.addRect(cx+u,cy-8*u,cx+8*u,cy-u,Path.Direction.CW)
                    path.addRect(cx+u,cy+u,cx+8*u,cy+8*u,Path.Direction.CW)
                }
                else -> { // Search: magnifier, handle to the bottom-left
                    val rx = cx + 2.75f * u; val ry = cy - 2.75f * u; val r = 5.5f * u
                    path.addCircle(rx, ry, r, Path.Direction.CW)
                    val d = r * 0.7071f
                    path.moveTo(rx - d, ry + d); path.lineTo(cx - 8.1f * u, cy + 8.1f * u)
                }
            }
            p.style = if (k == 1) Paint.Style.FILL else Paint.Style.STROKE
            c.drawPath(path, p)
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        val k = (e.x / (width / 3f)).toInt().coerceIn(0, 2)  // touch targets stay as thirds
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                pressedKey = k; longFired = false; performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY); invalidate()
                if (k == 0) postDelayed(longPress, 500)
            }
            MotionEvent.ACTION_MOVE -> if (k != pressedKey || e.y < 0) { pressedKey = -1; invalidate() }
            MotionEvent.ACTION_UP -> {
                removeCallbacks(longPress)
                val hit = if (longFired) -1 else pressedKey; pressedKey = -1; invalidate()
                when (hit) { 0 -> onBack?.invoke(); 1 -> onStart?.invoke(); 2 -> onSearch?.invoke() }
            }
            MotionEvent.ACTION_CANCEL -> { removeCallbacks(longPress); pressedKey = -1; invalidate() }
        }
        return true
    }

    companion object {
        const val IDLE = 0xFFBFBFBF.toInt()
        const val HEIGHT = 42f  // 168 px on a 950 XL
        const val EXTRA_SEARCH = "w10m.search"

        /** Default wiring for secondary screens: Back = back, Start = Start screen, Search = app search. */
        fun wire(bar: NavBar, a: Activity) {
            @Suppress("DEPRECATION")
            bar.onBack = { a.onBackPressed() }
            bar.onBackLong = { KeysService.recents(a) }
            bar.onStart = { a.startActivity(Intent(a, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            bar.onSearch = {
                a.startActivity(Intent(a, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra(EXTRA_SEARCH, true))
            }
        }
    }
}
