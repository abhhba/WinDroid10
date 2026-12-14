package com.w10m.launcher

import android.app.Activity
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class HomeInteractionTest {
    private val a = Robolectric.buildActivity(Activity::class.java).setup().get()
    private val look = TileLook(Palette(true, Metro.DEFAULT_ACCENT), Background.SOLID, 0, true)
    private val grid = StartGrid(a, look)
    private val tile = TileView(a, TileSpec("cal", TileKind.CALENDAR, null, TileSize.MEDIUM), look)
    private fun prepare() {
        FrameLayout(a).addView(grid)
        grid.setTiles(listOf(tile))
        grid.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY), 0)
        grid.layout(0, 0, 1080, grid.measuredHeight)
    }

    @Test fun longPressCanContinueDirectlyIntoDrag() {
        prepare()
        val x = tile.left + tile.width / 2f
        val y = tile.top + tile.height / 2f
        grid.onInterceptTouchEvent(MotionEvent.obtain(0,0,MotionEvent.ACTION_DOWN,x,y,0))
        tile.performLongClick()
        assertTrue(grid.onInterceptTouchEvent(MotionEvent.obtain(0,600,MotionEvent.ACTION_MOVE,x+150,y,0)))
        grid.exitEdit()
        val left = tile.left
        grid.onTouchEvent(MotionEvent.obtain(0,650,MotionEvent.ACTION_MOVE,x+160,y,0))
        assertEquals(left, tile.left)
    }

    @Test fun rebuildingDuringEditUnlocksPaging() {
        prepare()
        val events = mutableListOf<Boolean>()
        grid.host = object: StartGrid.Host {
            override fun onTileClick(t: TileView) {}
            override fun onTilesChanged(tiles: List<TileSpec>) {}
            override fun onEditModeChanged(editing: Boolean) { events.add(editing) }
        }
        grid.enterEdit(tile)
        grid.setTiles(emptyList())
        assertEquals(listOf(true,false), events)
        assertFalse(grid.editing)
    }

    @Test fun resizeDoesNotResumeAnOldPageAnimation() {
        val pager = Pager(a)
        repeat(2) { pager.addView(View(a)) }
        pager.layout(0,0,500,800)
        pager.snapTo(1)
        pager.layout(0,0,700,800)
        pager.computeScroll()
        assertEquals(700,pager.scrollX)
    }

    @Test fun immediateNavigationOverridesAnAnimatedSnap() {
        val pager = Pager(a)
        repeat(2) { pager.addView(View(a)) }
        pager.layout(0,0,500,800)
        pager.snapTo(1)
        pager.snapTo(1,false)
        pager.computeScroll()
        assertEquals(500,pager.scrollX)
    }
}

