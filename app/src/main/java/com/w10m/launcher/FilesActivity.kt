package com.w10m.launcher

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.provider.Settings
import android.text.TextPaint
import android.text.TextUtils
import android.util.Size
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.webkit.MimeTypeMap
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.content.FileProvider
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * File Explorer, measured on a Lumia 950 XL (1440x2560, 4 px = 1 epx):
 *  - 42 epx #1F1F1F title bar: hamburger at 12.5 epx, location in SemiBold 13 at 52.75 epx, an "up" glyph
 *    20.5 epx from the right while inside a folder;
 *  - black list, 56 epx rows: 42 epx thumbnail / type glyph at 10.5 epx; name Regular 13 at 63 epx
 *    (9.75 epx above centre), date Regular 11.5 #999 (9.6 epx below);
 *  - navigation pane (hamburger): 224 epx, #171717, 41.25 epx rows (Recent · This device · SD card), glyph
 *    centred 20.9 epx in, label at 52.5 epx; the current place on an accent at 65 %;
 *  - 42 epx app bar: select · view · search · "…".
 * "Recent" lists the newest media the app may read; "This device" browses storage once all-files access is
 * granted. Files open in the matching app.
 */
class FilesActivity : Activity() {

    private class Entry(val name: String, val date: Long, val dir: Boolean, val file: File?, val uri: Uri?, val mime: String?, val mediaId: Long, val video: Boolean)

    private lateinit var p: Palette
    private lateinit var shell: Shell
    private lateinit var list: LinearLayout
    private lateinit var scroll: ScrollView
    private lateinit var title: TitleBar
    private lateinit var pane: Pane
    private var place = 0            // 0 recent, 1 this device, 2 SD card
    private var dir: File? = null
    private val zh = Locale.getDefault().language == "zh"
    private fun t(c: String, e: String) = if (zh) c else e
    private val chrome get() = if (p.dark) 0xFF1F1F1F.toInt() else 0xFFE6E6E6.toInt()
    private val sub = 0xFF999999.toInt()
    private val thumbs = HashMap<Long, Bitmap?>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = Prefs(this); p = prefs.palette()
        shell = Shell(this, prefs, p)
        val root = FrameLayout(this).apply { setBackgroundColor(p.bg) }
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        title = TitleBar(this)
        col.addView(title, LinearLayout.LayoutParams(-1, dpi(42f)))
        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        scroll = ScrollView(this).apply { addView(list); overScrollMode = View.OVER_SCROLL_NEVER; isVerticalScrollBarEnabled = false }
        col.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        val gp = Paint(Paint.ANTI_ALIAS_FLAG)
        col.addView(LinearLayout(this).apply {
            setBackgroundColor(chrome); gravity = Gravity.END
            for (g in listOf("bar_select", "files_view", "ph_search")) addView(GlyphButton(context, p.fg) { c, _, cx, cy, u ->
                IconPack.glyph(g)?.draw(c, cx - 10 * u, cy - 10 * u, 20 * u, gp, if (g == "bar_select") p.fg else p.fg)
            }.apply { isEnabled = g != "bar_select" }, LinearLayout.LayoutParams(dpi(59.5f), -1))
            addView(GlyphButton(context, p.fg) { c, _, cx, cy, u ->
                gp.color = p.fg; for (k in -1..1) c.drawCircle(cx + k * 7.5f * u, cy + 2.5f * u, 1.125f * u, gp)
            }, LinearLayout.LayoutParams(dpi(42f), -1))
        }, LinearLayout.LayoutParams(-1, dpi(42f)))
        root.addView(col, FrameLayout.LayoutParams(-1, -1))
        pane = Pane(this).apply { visibility = View.GONE }
        root.addView(pane, FrameLayout.LayoutParams(-1, -1))   // the pane covers the title too, as on the device
        shell.status?.setBackgroundColor(p.bg)
        shell.setContent(root)
    }

    override fun onResume() { super.onResume(); load() }

    private fun mediaPerms() = if (Build.VERSION.SDK_INT >= 33)
        arrayOf(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO, Manifest.permission.READ_MEDIA_AUDIO)
    else arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)

    private fun allFiles() = Build.VERSION.SDK_INT < 30 || Environment.isExternalStorageManager()

    private fun placeName() = when {
        dir != null && place != 0 && dir != rootOf(place) -> dir!!.name
        place == 1 -> t("此设备", "This device")
        place == 2 -> t("SD 卡", "SD card")
        else -> t("最近", "Recent")
    }

    private fun sdRoot(): File? = getExternalFilesDirs(null).drop(1).firstOrNull()?.let { var f = it; repeat(4) { f = f.parentFile ?: f }; f }
    private fun rootOf(pl: Int): File? = if (pl == 2) sdRoot() else Environment.getExternalStorageDirectory()

    private fun load() {
        title.invalidate()
        list.removeAllViews()
        val entries = ArrayList<Entry>()
        if (place == 0) {
            if (mediaPerms().any { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }) {
                ask(t("需要媒体权限才能显示最近的文件。", "Allow access to media to see recent files.")) { requestPermissions(mediaPerms(), 1) }
                return
            }
            try {
                contentResolver.query(MediaStore.Files.getContentUri("external"),
                    arrayOf(MediaStore.Files.FileColumns._ID, MediaStore.Files.FileColumns.DISPLAY_NAME, MediaStore.Files.FileColumns.DATE_MODIFIED,
                        MediaStore.Files.FileColumns.MIME_TYPE, MediaStore.Files.FileColumns.MEDIA_TYPE),
                    "${MediaStore.Files.FileColumns.MEDIA_TYPE} != ${MediaStore.Files.FileColumns.MEDIA_TYPE_NONE}", null,
                    "${MediaStore.Files.FileColumns.DATE_MODIFIED} DESC")?.use { c ->
                    while (c.moveToNext() && entries.size < 200) {
                        val id = c.getLong(0); val type = c.getInt(4)
                        val base = when (type) {
                            MediaStore.Files.FileColumns.MEDIA_TYPE_IMAGE -> MediaStore.Images.Media.EXTERNAL_CONTENT_URI
                            MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO -> MediaStore.Video.Media.EXTERNAL_CONTENT_URI
                            MediaStore.Files.FileColumns.MEDIA_TYPE_AUDIO -> MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
                            else -> MediaStore.Files.getContentUri("external")
                        }
                        entries += Entry(c.getString(1) ?: "", c.getLong(2) * 1000, false, null, ContentUris.withAppendedId(base, id), c.getString(3),
                            if (type == MediaStore.Files.FileColumns.MEDIA_TYPE_IMAGE || type == MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO) id else -1,
                            type == MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO)
                    }
                }
            } catch (_: Exception) {}
        } else {
            if (!allFiles()) {
                ask(t("需要“所有文件访问权限”才能浏览此设备。", "Allow access to all files to browse this device.")) {
                    try { startActivity(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:$packageName"))) }
                    catch (_: Exception) { try { startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)) } catch (_: Exception) {} }
                }
                return
            }
            val d = dir ?: rootOf(place) ?: return
            val kids = (d.listFiles() ?: emptyArray()).filter { !it.name.startsWith(".") }
                .sortedWith(compareBy<File>({ !it.isDirectory }, { it.name.lowercase() }))
            for (f in kids) entries += Entry(f.name, f.lastModified(), f.isDirectory, f, null,
                MimeTypeMap.getSingleton().getMimeTypeFromExtension(f.extension.lowercase()), -1, false)
        }
        if (entries.isEmpty()) list.addView(TextView(this).apply {
            text = t("此处没有内容。", "Nothing here."); textSize = 12.25f; typeface = Metro.regular(context); setTextColor(p.fg)
            setPadding(dpi(10.5f), dpi(12f), dpi(10.5f), 0)
        })
        for (e in entries) list.addView(Row(e), LinearLayout.LayoutParams(-1, dpi(56f)))
        scroll.scrollTo(0, 0)
    }

    private fun ask(msg: String, grant: () -> Unit) {
        list.addView(TextView(this).apply {
            text = msg; textSize = 12.25f; typeface = Metro.regular(context); setTextColor(p.fg); setPadding(dpi(10.5f), dpi(12f), dpi(10.5f), 0)
        })
        list.addView(metroButton(this, p, getString(R.string.grant)) { grant() },
            LinearLayout.LayoutParams(-2, dpi(32f)).apply { leftMargin = dpi(10.5f); topMargin = dpi(12f) })
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) = load()

    private fun open(e: Entry) {
        if (e.dir) { dir = e.file; load(); Motion.drillIn(list); return }
        val uri = e.uri ?: e.file?.let { try { FileProvider.getUriForFile(this, "$packageName.files", it) } catch (_: Exception) { null } } ?: return
        val i = Intent(Intent.ACTION_VIEW).setDataAndType(uri, e.mime ?: "*/*").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        try { startActivity(i) } catch (_: Exception) {}
    }

    private fun up(): Boolean {
        val d = dir ?: return false
        if (place == 0 || d == rootOf(place)) return false
        dir = d.parentFile; load(); Motion.drillBackIn(list); return true
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        when {
            shell.handleBack() -> Unit
            pane.visibility == View.VISIBLE -> pane.visibility = View.GONE
            up() -> Unit
            else -> @Suppress("DEPRECATION") super.onBackPressed()
        }
    }

    private fun thumb(id: Long, video: Boolean): Bitmap? = thumbs.getOrPut(id) {
        if (Build.VERSION.SDK_INT < 29) null else try {
            val base = if (video) MediaStore.Video.Media.EXTERNAL_CONTENT_URI else MediaStore.Images.Media.EXTERNAL_CONTENT_URI
            contentResolver.loadThumbnail(ContentUris.withAppendedId(base, id), Size(168, 168), null)
        } catch (_: Exception) { null }
    }

    private inner class TitleBar(c: Context) : View(c) {
        private val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = c.sp(13f); typeface = Metro.semibold(c) }
        private val gp = Paint(Paint.ANTI_ALIAS_FLAG)
        init { setBackgroundColor(chrome) }
        override fun onDraw(cv: Canvas) {
            val u = dp(1f); val cy = height / 2f
            gp.color = p.fg
            for (i in -1..1) cv.drawRect(12.5f * u, cy + i * 4.75f * u - 0.5f * u, 30f * u, cy + i * 4.75f * u + 0.5f * u, gp)
            tp.color = p.fg
            val name = TextUtils.ellipsize(placeName(), tp, width - 100 * u, TextUtils.TruncateAt.END)
            cv.drawText(name, 0, name.length, 52.75f * u, cy - (tp.ascent() + tp.descent()) / 2, tp)
            IconPack.glyph("files_up")?.draw(cv, width - 20.5f * u - 8 * u, cy - 8 * u, 16 * u, gp,
                if (place != 0 && dir != null && dir != rootOf(place)) p.fg else 0xFF4C4C4C.toInt())
        }
        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(e: MotionEvent): Boolean {
            if (e.actionMasked == MotionEvent.ACTION_UP) {
                if (e.x < dp(44f)) pane.visibility = if (pane.visibility == View.VISIBLE) View.GONE else View.VISIBLE
                else if (e.x > width - dp(44f)) up()
            }
            return true
        }
    }

    private inner class Row(val e: Entry) : View(this@FilesActivity) {
        private val np = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = sp(13f); typeface = Metro.regular(context) }
        private val dp2 = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = sp(11.5f); typeface = Metro.regular(context) }
        private val gp = Paint(Paint.ANTI_ALIAS_FLAG)
        init { isClickable = true; setOnClickListener { open(e) } }
        override fun onDraw(cv: Canvas) {
            val u = dp(1f); val cy = height / 2f
            val l = 10.5f * u; val top = cy - 21 * u; val s = 42 * u
            val b = if (e.mediaId >= 0) thumb(e.mediaId, e.video) else null
            if (b != null) {
                val src = android.graphics.Rect(0, 0, b.width, b.height)
                val side = minOf(b.width, b.height); src.set((b.width - side) / 2, (b.height - side) / 2, (b.width + side) / 2, (b.height + side) / 2)
                cv.drawBitmap(b, src, android.graphics.RectF(l, top, l + s, top + s), gp)
            } else {
                val g = when {
                    e.dir -> "folder"
                    e.mime?.startsWith("audio") == true -> "music"
                    e.mime?.startsWith("image") == true -> "photos"
                    e.mime?.startsWith("video") == true -> "video"
                    else -> "notes"
                }
                IconPack.glyph(g)?.drawInk(cv, l + s / 2, cy, 28 * u, gp, p.fg)
            }
            val x = 63 * u; val room = width - x - 10.5f * u
            np.color = p.fg
            val n = TextUtils.ellipsize(e.name, np, room, TextUtils.TruncateAt.MIDDLE)
            cv.drawText(n, 0, n.length, x, cy - 9.75f * u - (np.ascent() + np.descent()) / 2, np)
            dp2.color = sub
            cv.drawText(SimpleDateFormat("yyyy/M/d", Locale.getDefault()).format(Date(e.date)), x, cy + 9.6f * u - (dp2.ascent() + dp2.descent()) / 2, dp2)
        }
    }

    private inner class Pane(c: Context) : View(c) {
        private val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = c.sp(12.25f); typeface = Metro.regular(c) }
        private val fp = Paint(Paint.ANTI_ALIAS_FLAG)
        private fun items() = listOfNotNull("files_recent" to t("最近", "Recent"), "files_device" to t("此设备", "This device"),
            if (sdRoot() != null) "files_sd" to t("SD 卡", "SD card") else null)
        override fun onDraw(cv: Canvas) {
            val u = dp(1f); val w = 224 * u; val rh = 41.25f * u; val bar = 42 * u
            fp.color = chrome; cv.drawRect(0f, 0f, w, bar, fp)
            fp.color = p.fg
            for (k in -1..1) cv.drawRect(12.5f * u, bar / 2 + k * 4.75f * u - 0.5f * u, 30f * u, bar / 2 + k * 4.75f * u + 0.5f * u, fp)
            fp.color = if (p.dark) 0xFF171717.toInt() else 0xFFF2F2F2.toInt(); cv.drawRect(0f, bar, w, height.toFloat(), fp)
            items().forEachIndexed { i, (g, label) ->
                val top = bar + i * rh; val cy = top + rh / 2
                if (i == place) { fp.color = (p.accent and 0x00FFFFFF) or 0xA6000000.toInt(); cv.drawRect(0f, top, w, top + rh, fp) }
                IconPack.glyph(g)?.draw(cv, 20.9f * u - 8 * u, cy - 8 * u, 16 * u, fp, p.fg)
                tp.color = p.fg
                cv.drawText(label, 52.5f * u, cy - (tp.ascent() + tp.descent()) / 2, tp)
            }
        }
        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(e: MotionEvent): Boolean {
            if (e.actionMasked != MotionEvent.ACTION_UP) return true
            if (e.x > dp(224f)) { visibility = View.GONE; return true }
            if (e.y < dp(42f)) { visibility = View.GONE; return true }
            val i = ((e.y - dp(42f)) / dp(41.25f)).toInt()
            if (i < items().size) { place = i; dir = null; visibility = View.GONE; load() }
            return true
        }
    }
}
