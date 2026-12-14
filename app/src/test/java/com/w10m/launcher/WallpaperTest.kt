package com.w10m.launcher

import android.app.Activity
import android.graphics.*
import android.view.View
import android.widget.ScrollView
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w360dp-h640dp-xxhdpi")
class WallpaperTest {
    private val a = Robolectric.buildActivity(Activity::class.java).setup().get()
    private val bitmap = Bitmap.createBitmap(1080, 2400, Bitmap.Config.ARGB_8888)
    private val look = TileLook(Palette(true, Metro.DEFAULT_ACCENT), Background.ON_TILES, 0, true, wallpaper = bitmap)
    private val grid = StartGrid(a, look)
    private val scroll = ScrollView(a).apply { addView(grid) }
    private val tiles = List(15) {
        TileView(a, TileSpec("t$it", TileKind.APP, null, TileSize.MEDIUM), look)
    }
    private fun layout() {
        fun exact(n: Int) = View.MeasureSpec.makeMeasureSpec(n, View.MeasureSpec.EXACTLY)
        scroll.measure(exact(1080), exact(900))
        scroll.layout(0, 0, 1080, 900)
    }
    private fun sample(t: TileView): Int {
        val b = Bitmap.createBitmap(t.width,t.height,Bitmap.Config.ARGB_8888)
        t.draw(Canvas(b))
        return b.getPixel(5,5)
    }
    @Test fun firstLayoutAndReorderingWithoutScroll() {
        bitmap.eraseColor(Color.RED)
        Canvas(bitmap).drawRect(350f,0f,1080f,2400f,Paint().apply { color = Color.BLUE })
        grid.setTiles(tiles)
        layout()
        assertEquals(204, Color.red(sample(tiles[0])))
        assertEquals(204, Color.blue(sample(tiles[1])))
        grid.setTiles(tiles.reversed())
        layout()
        assertEquals(204, Color.red(sample(tiles.last())))
        assertEquals(204, Color.blue(sample(tiles.first())))
    }
    @Test fun rebuildingWhileScrolledKeepsTheSameCrop() {
        bitmap.eraseColor(Color.RED)
        Canvas(bitmap).drawRect(0f,180f,1080f,2400f,Paint().apply { color = Color.BLUE })
        grid.setTiles(tiles)
        layout()
        scroll.scrollTo(0,250)
        grid.onScrolled(scroll.scrollY)
        assertEquals(204, Color.red(sample(tiles[3])))
        assertEquals(204, Color.blue(sample(tiles[6])))
        val rebuilt = tiles.map { TileView(a, it.spec, look) }
        grid.setTiles(rebuilt)
        layout()
        assertEquals(204, Color.red(sample(rebuilt[3])))
        assertEquals(204, Color.blue(sample(rebuilt[6])))
    }
}
