package com.w10m.launcher

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * Icon art on synthetic icons shaped like common Chinese app icons. The resulting tiles (brand colour +
 * white glyph) are written to build/tileart/ for a visual check.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class IconGlyphsTest {

    /** A legacy (non-adaptive) icon drawn by [paint] on a 192 px canvas. */
    private class Icon(val paint: (Canvas, Float) -> Unit) : Drawable() {
        override fun draw(c: Canvas) { c.save(); c.translate(bounds.left.toFloat(), bounds.top.toFloat()); paint(c, bounds.width().toFloat()); c.restore() }
        override fun setAlpha(alpha: Int) {}
        override fun setColorFilter(cf: ColorFilter?) {}
        @Deprecated("Deprecated in Java") override fun getOpacity() = PixelFormat.TRANSLUCENT
    }

    private fun text(c: Canvas, s: Float, t: String, color: Int, size: Float, cx: Float = s / 2, cy: Float = s / 2) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color; textSize = size * s; typeface = Typeface.DEFAULT_BOLD; textAlign = Paint.Align.CENTER }
        c.drawText(t, cx, cy - (p.ascent() + p.descent()) / 2, p)
    }

    private fun rounded(c: Canvas, s: Float, color: Int, inset: Float = 0f) =
        c.drawRoundRect(RectF(inset * s, inset * s, s - inset * s, s - inset * s), 0.22f * s, 0.22f * s, Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color })

    private val icons = linkedMapOf(
        // Full-bleed brand colour with a white character (支付宝 / 淘宝 style).
        "alipay_like" to Icon { c, s -> rounded(c, s, 0xFF1677FF.toInt()); text(c, s, "支", Color.WHITE, 0.6f) },
        "taobao_like" to Icon { c, s -> rounded(c, s, 0xFFFF5000.toInt()); text(c, s, "淘", Color.WHITE, 0.6f) },
        // White icon with a coloured emblem holding a white mark (bank style: red ring + square).
        "bank_like" to Icon { c, s ->
            rounded(c, s, Color.WHITE)
            val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFC7000B.toInt() }
            c.drawCircle(s / 2, s / 2, 0.36f * s, p)
            p.color = Color.WHITE; c.drawRect(0.36f * s, 0.36f * s, 0.64f * s, 0.64f * s, p)
            p.color = 0xFFC7000B.toInt(); c.drawRect(0.44f * s, 0.44f * s, 0.56f * s, 0.56f * s, p)
        },
        // White icon with a coloured mark directly on it (university emblem style).
        "emblem_like" to Icon { c, s -> rounded(c, s, Color.WHITE); text(c, s, "北大", 0xFF94070A.toInt(), 0.4f) },
        // Coloured plate on a white icon, with a white character inside.
        "plate_like" to Icon { c, s -> rounded(c, s, Color.WHITE); rounded(c, s, 0xFF00894B.toInt(), 0.14f); text(c, s, "邮", Color.WHITE, 0.4f) },
        // Very light brand colour (美团 style yellow) with a dark character.
        "yellow_like" to Icon { c, s -> rounded(c, s, 0xFFFFC300.toInt()); text(c, s, "美团", 0xFF222222.toInt(), 0.32f) },
    )

    @Test fun makesArt() {
        val out = File("build/tileart").apply { mkdirs() }
        for ((name, icon) in icons) {
            val art = IconGlyphs.make(icon)
            assertNotNull("$name: no art", art)
            art!!
            // Glyph must be white-on-colour friendly: a saturated, not-too-light tile.
            val hsv = FloatArray(3); Color.colorToHSV(art.color, hsv)
            assertTrue("$name: tile colour too pale ${Integer.toHexString(art.color)}", hsv[1] > 0.3f)
            // Render a 115 epx (460 px) medium tile for inspection.
            val tile = Bitmap.createBitmap(460, 460, Bitmap.Config.ARGB_8888)
            val c = Canvas(tile); c.drawColor(art.color)
            IconGlyphs.draw(c, art, 230f, 230f, 146f)
            File(out, "$name.png").outputStream().use { tile.compress(Bitmap.CompressFormat.PNG, 100, it) }
            val src = Bitmap.createBitmap(192, 192, Bitmap.Config.ARGB_8888)
            icon.setBounds(0, 0, 192, 192); icon.draw(Canvas(src))
            File(out, "${name}_icon.png").outputStream().use { src.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }
}
