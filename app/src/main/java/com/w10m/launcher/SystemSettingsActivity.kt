package com.w10m.launcher

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Paint
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.text.Editable
import android.text.TextPaint
import android.text.TextUtils
import android.text.TextWatcher
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import java.util.Locale

/**
 * Settings in the W10M layout, measured on a Lumia 950 XL (1440x2560, 4 px = 1 epx):
 * #171717 page; accent gear + "设置" header; "查找设置" box 28 epx tall 49 epx below the status bar;
 * the home page lists 11 categories (28 epx accent glyph, title, grey summary) on a 56 epx pitch;
 * a category page keeps the header and box, shows the category name in grey and its entries
 * (16 epx white glyph, title) on a 41.94 epx pitch. Entries open the closest Android settings screen.
 */
class SystemSettingsActivity : Activity() {

    private class Entry(val glyph: String, val title: String, val actions: List<String> = emptyList(),
                        val own: Class<*>? = null, val pkgUri: Boolean = false)
    private class Category(val glyph: String, val title: String, val desc: String, val entries: List<Entry>, val own: Class<*>? = null)

    private val zh = Locale.getDefault().language == "zh"
    private fun t(c: String, e: String) = if (zh) c else e

    private val categories by lazy { listOf(
        Category("set_system", t("系统", "System"), t("显示、通知、电池", "Display, notifications, battery"), listOf(
            Entry("si_display", t("显示", "Display"), listOf(Settings.ACTION_DISPLAY_SETTINGS)),
            Entry("si_notify", t("通知和操作", "Notifications & actions"), listOf("android.settings.NOTIFICATION_SETTINGS", Settings.ACTION_APPLICATION_SETTINGS)),
            Entry("si_phone", t("电话", "Phone"), listOf(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS)),
            Entry("si_message", t("消息", "Messaging"), listOf(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS)),
            Entry("si_storage", t("存储", "Storage"), listOf(Settings.ACTION_INTERNAL_STORAGE_SETTINGS)),
            Entry("si_battery", t("电池", "Battery"), listOf(Intent.ACTION_POWER_USAGE_SUMMARY, Settings.ACTION_BATTERY_SAVER_SETTINGS)),
            Entry("si_drive", t("驾驶模式", "Driving mode"), listOf("android.settings.ZEN_MODE_SETTINGS")),
            Entry("si_about", t("关于", "About"), listOf(Settings.ACTION_DEVICE_INFO_SETTINGS)),
        )),
        Category("set_devices", t("设备", "Devices"), t("蓝牙、相机", "Bluetooth, camera"), listOf(
            Entry("si_camera", t("默认相机", "Default camera"), listOf(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS)),
            Entry("si_bluetooth", t("蓝牙和其他设备", "Bluetooth & other devices"), listOf(Settings.ACTION_BLUETOOTH_SETTINGS)),
            Entry("si_nfc", "NFC", listOf(Settings.ACTION_NFC_SETTINGS)),
            Entry("si_mouse", t("鼠标", "Mouse"), listOf("android.settings.HARD_KEYBOARD_SETTINGS", Settings.ACTION_INPUT_METHOD_SETTINGS)),
            Entry("si_usb", "USB", listOf("android.settings.USB_SETTINGS", "android.settings.CONNECTED_DEVICE_SETTINGS")),
        )),
        Category("set_network", t("网络和无线设置", "Network & wireless"), t("WLAN、飞行模式、手机网络", "Wi-Fi, airplane mode, cellular"), listOf(
            Entry("si_data", t("数据使用量", "Data usage"), listOf(Settings.ACTION_DATA_USAGE_SETTINGS, Settings.ACTION_WIRELESS_SETTINGS)),
            Entry("si_cellular", t("手机网络和 SIM 卡", "Cellular & SIM"), listOf(Settings.ACTION_DATA_ROAMING_SETTINGS, Settings.ACTION_WIRELESS_SETTINGS)),
            Entry("si_wifi", "WLAN", listOf(Settings.ACTION_WIFI_SETTINGS)),
            Entry("si_airplane", t("飞行模式", "Airplane mode"), listOf(Settings.ACTION_AIRPLANE_MODE_SETTINGS)),
            Entry("si_hotspot", t("移动热点", "Mobile hotspot"), listOf("android.settings.TETHER_SETTINGS", Settings.ACTION_WIRELESS_SETTINGS)),
            Entry("si_vpn", "VPN", listOf(Settings.ACTION_VPN_SETTINGS)),
        )),
        Category("set_personal", t("个性化", "Personalization"), t("开始、锁屏界面、声音", "Start, lock screen, sounds"), listOf(
            Entry("set_personal", t("开始", "Start"), own = SettingsActivity::class.java),
            Entry("qa_brightness", t("颜色", "Colors"), own = SettingsActivity::class.java),
            Entry("si_encrypt", t("锁屏界面", "Lock screen"), listOf(Settings.ACTION_SECURITY_SETTINGS)),
            Entry("si_speech", t("声音", "Sounds"), listOf(Settings.ACTION_SOUND_SETTINGS)),
        )),
        Category("set_apps", t("应用", "Apps"), t("卸载、网站应用、离线地图", "Uninstall, apps for websites, maps"), listOf(
            Entry("si_apps", t("应用和功能", "Apps & features"), listOf(Settings.ACTION_APPLICATION_SETTINGS)),
            Entry("si_maps", t("离线地图", "Offline maps"), listOf(Settings.ACTION_APPLICATION_SETTINGS)),
            Entry("si_weblinks", t("用于打开网站的应用", "Apps for websites"), listOf("android.settings.MANAGE_DOMAIN_URLS", Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS)),
        )),
        Category("set_accounts", t("帐户", "Accounts"), t("你的帐户、电子邮件、同步", "Your accounts, email, sync"), listOf(
            Entry("si_info", t("你的信息", "Your info"), listOf(Settings.ACTION_SYNC_SETTINGS)),
            Entry("si_email", t("电子邮件和应用帐户", "Email & app accounts"), listOf(Settings.ACTION_SYNC_SETTINGS)),
            Entry("si_signin", t("登录选项", "Sign-in options"), listOf(Settings.ACTION_SECURITY_SETTINGS)),
            Entry("si_work", t("从工作单位或学校访问", "Access work or school"), listOf("android.settings.ENTERPRISE_PRIVACY_SETTINGS", Settings.ACTION_SECURITY_SETTINGS)),
            Entry("si_sync", t("同步你的设置", "Sync your settings"), listOf(Settings.ACTION_SYNC_SETTINGS)),
        )),
        Category("set_time", t("时间和语言", "Time & language"), t("语言、区域、键盘", "Language, region, keyboard"), listOf(
            Entry("si_datetime", t("日期和时间", "Date & time"), listOf(Settings.ACTION_DATE_SETTINGS)),
            Entry("si_language", t("语言", "Language"), listOf(Settings.ACTION_LOCALE_SETTINGS)),
            Entry("si_region", t("区域", "Region"), listOf("android.settings.REGIONAL_PREFERENCES_SETTINGS", Settings.ACTION_LOCALE_SETTINGS)),
            Entry("si_keyboard", t("键盘", "Keyboard"), listOf(Settings.ACTION_INPUT_METHOD_SETTINGS)),
            Entry("si_speech", t("语音", "Speech"), listOf(Settings.ACTION_VOICE_INPUT_SETTINGS, "com.android.settings.TTS_SETTINGS")),
        )),
        Category("set_ease", t("轻松使用", "Ease of access"), t("文本大小、讲述人、高对比度", "Text size, narrator, high contrast"), listOf(
            Entry("si_narrator", t("讲述人", "Narrator"), listOf(Settings.ACTION_ACCESSIBILITY_SETTINGS)),
            Entry("si_magnifier", t("放大镜", "Magnifier"), listOf(Settings.ACTION_ACCESSIBILITY_SETTINGS)),
            Entry("si_contrast", t("高对比度", "High contrast"), listOf(Settings.ACTION_ACCESSIBILITY_SETTINGS)),
            Entry("si_captions", t("隐藏式字幕", "Closed captions"), listOf(Settings.ACTION_CAPTIONING_SETTINGS)),
            Entry("si_more", t("更多选项", "More options"), listOf(Settings.ACTION_ACCESSIBILITY_SETTINGS)),
        )),
        Category("set_privacy", t("隐私", "Privacy"), t("位置、反馈", "Location, feedback"), listOf(
            Entry("si_location", t("位置", "Location"), listOf(Settings.ACTION_LOCATION_SOURCE_SETTINGS)),
            Entry("si_cam2", t("相机", "Camera"), PERMS),
            Entry("si_mic", t("麦克风", "Microphone"), PERMS),
            Entry("si_motion", t("运动", "Motion"), PERMS),
            Entry("si_notifications", t("通知", "Notifications"), listOf("android.settings.NOTIFICATION_SETTINGS")),
            Entry("si_inking", t("语音、墨迹书写和键入", "Speech, inking & typing"), listOf(Settings.ACTION_INPUT_METHOD_SETTINGS)),
            Entry("si_accinfo", t("帐户信息", "Account info"), PERMS),
            Entry("si_contacts", t("联系人", "Contacts"), PERMS),
            Entry("si_calendar", t("日历", "Calendar"), PERMS),
            Entry("si_calls", t("电话呼叫", "Phone calls"), PERMS),
            Entry("si_callhistory", t("通话记录", "Call history"), PERMS),
        )),
        Category("set_update", t("更新和安全", "Update & security"), t("备份、查找我的手机", "Backup, find my phone"), listOf(
            Entry("si_update", t("手机更新", "Phone update"), listOf("android.settings.SYSTEM_UPDATE_SETTINGS", Settings.ACTION_DEVICE_INFO_SETTINGS)),
            Entry("si_backup", t("备份", "Backup"), listOf("android.settings.BACKUP_AND_RESET_SETTINGS", Settings.ACTION_PRIVACY_SETTINGS)),
            Entry("si_encrypt", t("设备加密", "Device encryption"), listOf(Settings.ACTION_SECURITY_SETTINGS)),
            Entry("si_find", t("查找我的手机", "Find my phone"), listOf(Settings.ACTION_SECURITY_SETTINGS)),
            Entry("si_dev", t("针对开发人员", "For developers"), listOf(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS, Settings.ACTION_DEVICE_INFO_SETTINGS)),
        )),
        Category("set_extras", t("附加程序", "Extras"), "", emptyList(), own = SettingsActivity::class.java),
    ) }

    private lateinit var p: Palette
    private lateinit var shell: Shell
    private lateinit var col: LinearLayout
    private lateinit var scroll: ScrollView
    private lateinit var search: MetroSearchBox
    private var open: Category? = null
    private val sub = 0xFFA2A2A2.toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = Prefs(this); p = prefs.palette()
        IconPack.load(this)
        val bg = if (p.dark) BG_DARK else BG_LIGHT
        shell = Shell(this, prefs, p)
        shell.status?.setBackgroundColor(bg)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(bg); isFocusableInTouchMode = true }
        root.addView(Header(), LinearLayout.LayoutParams(-1, dpi(49f)))
        search = MetroSearchBox(this, p).apply { edit.setHint(R.string.find_setting) }
        search.edit.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) { if (open == null) showHome() }
        })
        root.addView(search, LinearLayout.LayoutParams(-1, dpi(28f)).apply { val m = dpi(10.5f); leftMargin = m; rightMargin = m })
        col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, 0, 0, dpi(24f)) }
        scroll = ScrollView(this).apply { addView(col); overScrollMode = View.OVER_SCROLL_NEVER; isVerticalScrollBarEnabled = false }
        root.addView(scroll, LinearLayout.LayoutParams(-1, -1))
        shell.setContent(root)
        root.requestFocus()
        showHome()
    }

    /** Accent gear (21 epx ink, 10.5 epx in, centred 20.9 epx below the status bar) and "设置" in SemiBold 12. */
    private inner class Header : View(this@SystemSettingsActivity) {
        private val gp = Paint(Paint.ANTI_ALIAS_FLAG)
        private val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = sp(12f); typeface = Metro.semibold(context) }
        override fun onDraw(c: Canvas) {
            val cy = dp(20.9f)
            IconPack.glyph("set_gear")?.drawInk(c, dp(10.5f + 10.5f), cy, dp(21f), gp, p.accent)
            tp.color = p.fg
            c.drawText(getString(R.string.settings_app), dp(42f), cy - (tp.ascent() + tp.descent()) / 2, tp)
        }
    }

    private fun showHome() {
        open = null
        col.removeAllViews()
        col.addView(View(this), LinearLayout.LayoutParams(-1, dpi(6.1f)))
        val q = search.edit.text.toString().trim()
        if (q.isEmpty()) {
            for (c in categories) col.addView(CategoryRow(c), LinearLayout.LayoutParams(-1, dpi(56f)))
        } else {
            // Search matches entry titles across every category.
            val hits = categories.flatMap { c -> c.entries.map { c to it } }.filter { (c, e) -> e.title.contains(q, true) || c.title.contains(q, true) }
            if (hits.isEmpty()) col.addView(SectionLabel(getString(R.string.no_setting_found)), LinearLayout.LayoutParams(-1, dpi(47.3f)))
            for ((_, e) in hits) col.addView(EntryRow(e), LinearLayout.LayoutParams(-1, dpi(41.94f)))
        }
        scroll.scrollTo(0, 0)
    }

    private fun showCategory(c: Category) {
        if (c.own != null) { startActivity(Intent(this, c.own)); return }
        open = c
        col.removeAllViews()
        col.addView(View(this), LinearLayout.LayoutParams(-1, dpi(6.1f)))
        col.addView(SectionLabel(c.title), LinearLayout.LayoutParams(-1, dpi(47.3f)))
        for (e in c.entries) col.addView(EntryRow(e), LinearLayout.LayoutParams(-1, dpi(41.94f)))
        scroll.scrollTo(0, 0)
        col.post { Motion.drillIn(col) }
    }

    private fun pressable(v: View) {
        v.isClickable = true
        v.background = android.graphics.drawable.StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_pressed), android.graphics.drawable.ColorDrawable(if (p.dark) 0x22FFFFFF else 0x22000000))
        }
    }

    /** Home row, 56 epx: 28 epx accent glyph at 10.5 epx; title (12.25, white) 6.6 epx above centre, summary (10.5, #A2A2A2) 8.5 below. */
    private inner class CategoryRow(val c: Category) : View(this@SystemSettingsActivity) {
        private val gp = Paint(Paint.ANTI_ALIAS_FLAG)
        private val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = sp(12.25f); typeface = Metro.regular(context) }
        private val dp2 = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = sp(10.5f); typeface = Metro.regular(context) }
        init { pressable(this); setOnClickListener { showCategory(c) } }
        override fun onDraw(cv: Canvas) {
            val cy = height / 2f
            IconPack.glyph(c.glyph)?.draw(cv, dp(10.5f), cy - dp(14f), dp(28f), gp, p.accent)
            val x = dp(49f); val w = width - x - dp(10.5f)
            tp.color = p.fg; dp2.color = sub
            val ty = if (c.desc.isEmpty()) cy else cy - dp(6.6f)
            val t1 = TextUtils.ellipsize(c.title, tp, w, TextUtils.TruncateAt.END)
            cv.drawText(t1, 0, t1.length, x, ty - (tp.ascent() + tp.descent()) / 2, tp)
            if (c.desc.isNotEmpty()) {
                val t2 = TextUtils.ellipsize(c.desc, dp2, w, TextUtils.TruncateAt.END)
                cv.drawText(t2, 0, t2.length, x, cy + dp(8.5f) - (dp2.ascent() + dp2.descent()) / 2, dp2)
            }
        }
    }

    /** Category name in grey 12.25 at 10.75 epx, centred 33.15 epx into a 47.3 epx row. */
    private inner class SectionLabel(val text: String) : View(this@SystemSettingsActivity) {
        private val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = sp(12.25f); typeface = Metro.regular(context) }
        override fun onDraw(cv: Canvas) {
            tp.color = sub
            cv.drawText(text, dp(10.75f), dp(33.15f) - (tp.ascent() + tp.descent()) / 2, tp)
        }
    }

    /** Entry row, 41.94 epx: white 16 epx glyph box centred 17.5 epx in; title 12.25 at 35 epx. */
    private inner class EntryRow(val e: Entry) : View(this@SystemSettingsActivity) {
        private val gp = Paint(Paint.ANTI_ALIAS_FLAG)
        private val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = sp(12.25f); typeface = Metro.regular(context) }
        init { pressable(this); setOnClickListener { launch(e) } }
        override fun onDraw(cv: Canvas) {
            val cy = height / 2f
            IconPack.glyph(e.glyph)?.draw(cv, dp(17.5f - 8f), cy - dp(8f), dp(16f), gp, p.fg)
            tp.color = p.fg
            val x = dp(35f)
            val t = TextUtils.ellipsize(e.title, tp, width - x - dp(10.5f), TextUtils.TruncateAt.END)
            cv.drawText(t, 0, t.length, x, cy - (tp.ascent() + tp.descent()) / 2, tp)
        }
    }

    private fun launch(e: Entry) {
        if (e.own != null) { startActivity(Intent(this, e.own)); return }
        for (a in e.actions + Settings.ACTION_SETTINGS) {
            val i = Intent(a).apply { if (e.pkgUri) data = Uri.fromParts("package", packageName, null) }
            try { startActivity(i); return } catch (_: Exception) {}
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        when {
            shell.handleBack() -> Unit
            open != null -> { showHome(); Motion.drillBackIn(col) }
            search.edit.text.isNotEmpty() -> search.edit.setText("")
            else -> @Suppress("DEPRECATION") super.onBackPressed()
        }
    }

    companion object {
        const val BG_DARK = 0xFF171717.toInt()
        const val BG_LIGHT = 0xFFF2F2F2.toInt()
        private val PERMS = listOf("android.settings.PRIVACY_SETTINGS", Settings.ACTION_APPLICATION_SETTINGS)
        fun intent(c: Context) = Intent(c, SystemSettingsActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
}
