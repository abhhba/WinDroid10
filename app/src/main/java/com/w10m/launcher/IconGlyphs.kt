package com.w10m.launcher

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.RectF
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.Drawable
import java.io.File
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Windows Phone style tile art made from an app's own icon: the logo becomes a white glyph and the tile
 * takes the brand colour, the way third-party W10M tiles looked.
 *
 * The icon is rendered at 192 px and segmented:
 *  1. the background colour is the commonest colour on the outer ring (transparent counts as a colour);
 *  2. pixels clearly different from it form the glyph (soft edges kept for anti-aliasing);
 *  3. if that glyph is really a solid "plate" (a coloured circle or rounded square drawn on a white icon),
 *     the plate is peeled off and the mark inside it becomes the glyph, with the plate colour as the tile;
 *  4. the tile colour is the background colour, or, when that is white / transparent / grey, the commonest
 *     saturated colour of the glyph. Very light colours are darkened so a white glyph stays readable.
 * Results are cached in memory and on disk (keyed by package and app version).
 */
object IconGlyphs {

    class Art(val mask: Bitmap, val color: Int)

    private const val S = 192
    private val cache = HashMap<String, Art?>()
    private val tint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

    private val worker = java.util.concurrent.Executors.newSingleThreadExecutor()
    private val main = android.os.Handler(android.os.Looper.getMainLooper())
    private val waiting = HashMap<String, MutableList<java.lang.ref.WeakReference<android.view.View>>>()

    /**
     * Art for [a], or null while it is being made (the first time an app is seen) or when its icon gives none.
     * Making it runs on a background thread; [requester] is redrawn when it is ready.
     */
    fun get(c: Context, a: AppEntry, requester: android.view.View? = null): Art? {
        val key = a.component.packageName
        cache[key]?.let { return it }
        if (cache.containsKey(key)) return null
        requester?.let { v -> waiting.getOrPut(key) { mutableListOf() }.add(java.lang.ref.WeakReference(v)) }
        if (waiting[key]?.size?.let { it > 1 } == true) return null      // already being made
        if (requester == null) waiting.getOrPut(key) { mutableListOf() }
        val app = c.applicationContext
        worker.execute {
            val art = load(app, key, a.icon)
            main.post {
                cache[key] = art
                waiting.remove(key)?.forEach { it.get()?.invalidate() }
            }
        }
        return null
    }

    private fun load(c: Context, key: String, icon: Drawable): Art? {
        val ver = try { c.packageManager.getPackageInfo(key, 0).lastUpdateTime } catch (_: Exception) { 0L }
        val dir = File(c.cacheDir, "tileart").apply { mkdirs() }
        val file = File(dir, "$key-$ver.png")
        val meta = File(dir, "$key-$ver.txt")
        val cached = try {
            if (file.exists() && meta.exists())
                android.graphics.BitmapFactory.decodeFile(file.path)?.let { Art(it.extractAlpha(), meta.readText().trim().toLong(16).toInt()) }
            else null
        } catch (_: Exception) { null }
        if (cached != null) return cached
        // Drawables are not thread-safe: draw a private copy.
        val d = icon.constantState?.newDrawable(c.resources)?.mutate() ?: icon
        val art = make(d)
        try {
            dir.listFiles { f -> f.name.startsWith("$key-") }?.forEach { it.delete() }
            if (art != null) {
                val out = Bitmap.createBitmap(art.mask.width, art.mask.height, Bitmap.Config.ARGB_8888)
                Canvas(out).drawBitmap(art.mask, 0f, 0f, Paint().apply { color = Color.WHITE })
                file.outputStream().use { out.compress(Bitmap.CompressFormat.PNG, 100, it) }
                meta.writeText(Integer.toHexString(art.color))
            }
        } catch (_: Exception) {}
        return art
    }

    fun clear() = cache.clear()

    /** Draws [art] as a white glyph whose longer side is [ink] px, centred on ([cx], [cy]). */
    fun draw(c: Canvas, art: Art, cx: Float, cy: Float, ink: Float, color: Int = Color.WHITE) {
        val m = art.mask
        val s = ink / max(m.width, m.height)
        val w = m.width * s; val h = m.height * s
        tint.colorFilter = PorterDuffColorFilter(color, PorterDuff.Mode.SRC_IN)
        c.drawBitmap(m, null, RectF(cx - w / 2, cy - h / 2, cx + w / 2, cy + h / 2), tint)
    }

    // ---------------------------------------------------------------- segmentation

    private fun render(d: Drawable): IntArray {
        val b = Bitmap.createBitmap(S, S, Bitmap.Config.ARGB_8888)
        val cv = Canvas(b)
        if (d is AdaptiveIconDrawable) {
            // Layers are 108 dp with the visible icon in the middle 72 dp: draw them 1.5x and keep the centre.
            val big = (S * 1.5f).toInt(); val off = (big - S) / 2
            cv.translate(-off.toFloat(), -off.toFloat())
            d.background?.let { it.setBounds(0, 0, big, big); it.draw(cv) }
            d.foreground?.let { it.setBounds(0, 0, big, big); it.draw(cv) }
        } else { d.setBounds(0, 0, S, S); d.draw(cv) }
        val px = IntArray(S * S); b.getPixels(px, 0, S, 0, 0, S, S); b.recycle()
        return px
    }

    private fun dist(a: Int, b: Int): Float {
        val aa = Color.alpha(a); val ab = Color.alpha(b)
        if (aa < 128 || ab < 128) return if ((aa < 128) == (ab < 128)) 0f else 255f
        val dr = Color.red(a) - Color.red(b); val dg = Color.green(a) - Color.green(b); val db = Color.blue(a) - Color.blue(b)
        return sqrt((dr * dr * 0.3f + dg * dg * 0.59f + db * db * 0.11f))
    }

    private fun quant(c: Int) = if (Color.alpha(c) < 128) 0 else (0xFF shl 24) or ((Color.red(c) shr 4) shl 20) or ((Color.green(c) shr 4) shl 12) or ((Color.blue(c) shr 4) shl 4)

    /** Commonest colour (by 16-level quantisation) among the given pixels, averaged within its bucket. */
    private fun dominant(px: IntArray, pick: (Int) -> Boolean): Int? {
        val counts = HashMap<Int, IntArray>()   // bucket -> [n, r, g, b]
        for (i in px.indices) if (pick(i)) {
            val c = px[i]; val q = quant(c)
            val a = counts.getOrPut(q) { IntArray(4) }
            a[0]++; a[1] += Color.red(c); a[2] += Color.green(c); a[3] += Color.blue(c)
        }
        val best = counts.maxByOrNull { it.value[0] } ?: return null
        if (best.key == 0) return Color.TRANSPARENT
        val a = best.value
        return Color.rgb(a[1] / a[0], a[2] / a[0], a[3] / a[0])
    }

    private fun lum(c: Int) = (0.299 * Color.red(c) + 0.587 * Color.green(c) + 0.114 * Color.blue(c)) / 255.0
    private fun sat(c: Int): Float { val hsv = FloatArray(3); Color.colorToHSV(c, hsv); return hsv[1] }
    private fun plain(c: Int) = Color.alpha(c) < 128 || (sat(c) < 0.18f && lum(c) > 0.82)   // white / transparent

    internal fun make(d: Drawable): Art? = try { segment(render(d)) } catch (_: Exception) { null }

    private fun segment(px: IntArray): Art? {
        val ring = { i: Int -> val x = i % S; val y = i / S; x < 6 || y < 6 || x >= S - 6 || y >= S - 6 }
        var bg = dominant(px, ring) ?: return null
        var inside = BooleanArray(S * S) { true }
        var soft = FloatArray(S * S)
        // Transparent pixels (the icon's own rounded corners or shape) are never part of the glyph.
        fun build() { for (i in px.indices) soft[i] = if (!inside[i] || Color.alpha(px[i]) < 128) 0f else ((dist(px[i], bg) - 40f) / 50f).coerceIn(0f, 1f) }
        build()
        var plateColor: Int? = null
        // Peel at most two plates (e.g. white icon -> coloured circle -> white mark).
        repeat(2) {
            val on = soft.indices.filter { soft[it] > 0.5f }
            if (on.size < S * S / 20) return@repeat
            var x0 = S; var y0 = S; var x1 = 0; var y1 = 0
            for (i in on) { val x = i % S; val y = i / S; x0 = min(x0, x); y0 = min(y0, y); x1 = max(x1, x); y1 = max(y1, y) }
            val boxArea = (x1 - x0 + 1) * (y1 - y0 + 1)
            if (boxArea < S * S * 0.42f || on.size < boxArea * 0.62f) return@repeat
            val plate = dominant(px) { soft[it] > 0.5f } ?: return@repeat
            val share = on.count { dist(px[it], plate) < 40f }.toFloat() / on.size
            if (share < 0.55f) return@repeat
            // The plate becomes the background; its inside is what we keep.
            plateColor = plate; bg = plate
            inside = BooleanArray(S * S) { i -> soft[i] > 0.5f || (i % S in x0..x1 && i / S in y0..y1 && soft[i] > 0f) }
            // Fill the plate's holes (the mark itself) so they count as inside.
            for (y in y0..y1) for (x in x0..x1) inside[y * S + x] = inside[y * S + x] || insidePlate(soft, x, y, x0, x1)
            // Pull 4 px in from the plate's rim so its anti-aliased edge does not trace a faint outline.
            repeat(4) {
                val prev = inside.copyOf()
                for (i in inside.indices) if (prev[i]) {
                    val x = i % S; val y = i / S
                    if (x == 0 || y == 0 || x == S - 1 || y == S - 1 || !prev[i - 1] || !prev[i + 1] || !prev[i - S] || !prev[i + S]) inside[i] = false
                }
            }
            build()
        }
        val on = soft.count { it > 0.5f }
        if (on < S * S / 200 || on > S * S * 0.85f) return null
        // Tile colour.
        var tile = plateColor ?: bg
        if (plain(tile) || sat(tile) < 0.12f) {
            tile = dominant(px) { soft[it] > 0.5f && !plain(px[it]) && sat(px[it]) > 0.2f } ?: return null
        }
        if (Color.alpha(tile) < 128) return null
        if (lum(tile) > 0.62) tile = darken(tile, 0.62)
        // Trim to the glyph's box.
        var x0 = S; var y0 = S; var x1 = -1; var y1 = -1
        for (i in soft.indices) if (soft[i] > 0.05f) { val x = i % S; val y = i / S; x0 = min(x0, x); y0 = min(y0, y); x1 = max(x1, x); y1 = max(y1, y) }
        if (x1 < x0) return null
        val w = x1 - x0 + 1; val h = y1 - y0 + 1
        val out = IntArray(w * h) { k -> val i = (y0 + k / w) * S + x0 + k % w; Color.argb((soft[i] * 255).toInt(), 255, 255, 255) }
        val bmp = Bitmap.createBitmap(out, w, h, Bitmap.Config.ARGB_8888).extractAlpha()
        return Art(bmp, tile)
    }

    /** A pixel inside the plate's box counts as inside if plate pixels lie on both sides of it horizontally and vertically. */
    private fun insidePlate(soft: FloatArray, x: Int, y: Int, x0: Int, x1: Int): Boolean {
        var l = false; var r = false
        for (k in x0 until x) if (soft[y * S + k] > 0.5f) { l = true; break }
        for (k in x + 1..x1) if (soft[y * S + k] > 0.5f) { r = true; break }
        if (!l || !r) return false
        var u = false; var dn = false
        for (k in 0 until y) if (soft[k * S + x] > 0.5f) { u = true; break }
        for (k in y + 1 until S) if (soft[k * S + x] > 0.5f) { dn = true; break }
        return u && dn
    }

    private fun darken(c: Int, target: Double): Int {
        val f = target / lum(c).coerceAtLeast(0.01)
        return Color.rgb((Color.red(c) * f).toInt().coerceIn(0, 255), (Color.green(c) * f).toInt().coerceIn(0, 255), (Color.blue(c) * f).toInt().coerceIn(0, 255))
    }

    @Suppress("unused") private fun near(a: Int, b: Int) = abs(a - b) < 8
}
