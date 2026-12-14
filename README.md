# WinDroid 10

**Windows 10 Mobile–style launcher for Android · 把 Windows 10 Mobile 的磁贴桌面带到 Android**

[**下载 APK · Download for Android 8.0+**](https://github.com/abhhba/WinDroid10/releases/download/v1.0-preview.1/WinDroid10-1.0-preview.1.apk) · [Release notes](https://github.com/abhhba/WinDroid10/releases/tag/v1.0-preview.1)

Debug-signed preview · 调试签名预览版，尚未真机验证。

Pin your apps, resize live tiles, and let one wallpaper flow across the entire Start screen. Swipe left to find an app by name or jump to a letter.

<p align="center">
  <img src="docs/start_6col.png" width="30%" alt="Start screen with six tile columns">
  <img src="docs/start_edit.png" width="30%" alt="Resizing a pinned tile">
  <img src="docs/app_list.png" width="30%" alt="All apps with alphabetic navigation">
</p>

*Previews rendered with sample data using Robolectric. Physical device testing is still needed.*

## Component gallery · 组件预览

点击图片查看原图。以下为示例数据离屏渲染，文件管理展示首次授权界面。

### Browser · 浏览器

起始页 | 浏览器菜单 | 标签页概览
:---: | :---: | :---:
[![起始页](docs/browser.png)](docs/browser.png) | [![浏览器菜单](docs/browser_menu.png)](docs/browser_menu.png) | [![标签页概览](docs/browser_tabs.png)](docs/browser_tabs.png)

### Calls & messages · 通信

拨号键盘 | 短信列表 | 会话详情
:---: | :---: | :---:
[![拨号键盘](docs/dialer.png)](docs/dialer.png) | [![短信列表](docs/messaging_list.png)](docs/messaging_list.png) | [![会话详情](docs/messaging_thread.png)](docs/messaging_thread.png)

### Everyday tools · 日常工具

联系人 | 月历 | 标准计算器
:---: | :---: | :---:
[![联系人](docs/people.png)](docs/people.png) | [![月历](docs/calendar.png)](docs/calendar.png) | [![标准计算器](docs/calculator.png)](docs/calculator.png)

### Music & recording · 音乐与录音

音乐库 | 录音机 | 相册分组（占位缩略图）
:---: | :---: | :---:
[![音乐库](docs/music.png)](docs/music.png) | [![录音机](docs/recorder.png)](docs/recorder.png) | [![相册分组（占位缩略图）](docs/photos.png)](docs/photos.png)

### Clock · 时钟

闹钟 | 世界时钟 | 计时器 | 秒表
:---: | :---: | :---: | :---:
[![闹钟](docs/clock_alarms.png)](docs/clock_alarms.png) | [![世界时钟](docs/clock_world.png)](docs/clock_world.png) | [![计时器](docs/clock_timer.png)](docs/clock_timer.png) | [![秒表](docs/clock_stopwatch.png)](docs/clock_stopwatch.png)

### Personalization · 个性化

动态磁贴 | 浅色主题 | 八列布局
:---: | :---: | :---:
[![动态磁贴](docs/start_live.png)](docs/start_live.png) | [![浅色主题](docs/start_light.png)](docs/start_light.png) | [![八列布局](docs/start_8col.png)](docs/start_8col.png)

### System · 系统界面

操作中心 | 设置首页 | 开始屏幕设置 | 文件访问授权
:---: | :---: | :---: | :---:
[![操作中心](docs/action_center.png)](docs/action_center.png) | [![设置首页](docs/settings.png)](docs/settings.png) | [![开始屏幕设置](docs/start_settings.png)](docs/start_settings.png) | [![文件访问授权](docs/files.png)](docs/files.png)

## 从这里开始

- **固定应用**　向左滑到所有应用，长按应用并选择固定到开始屏幕。
- **整理磁贴**　长按磁贴拖动排序，用角落按钮切换小、中、宽三种尺寸或取消固定。
- **设置壁纸**　长按开始屏幕空白处进入设置。可让整张壁纸横跨磁贴，也可以把它放在磁贴背后。
- **切换桌面**　在 Android 的默认应用设置中选择 WinDroid 10。要恢复原桌面，在同一位置切回即可。

## Build and test

Use JDK 17 or 21 and Android SDK Platform 35. Set ANDROID_HOME or configure sdk.dir in local.properties. The minimum device version is Android 8.0 (API 26).

~~~sh
git clone https://github.com/abhhba/WinDroid10.git
cd WinDroid10
./gradlew assembleDebug testDebugUnitTest
~~~

On Windows, run ` .\gradlew.bat assembleDebug testDebugUnitTest `. The debug APK is in `app/build/outputs/apk/debug/`. Install it on a test device and select WinDroid 10 as the default Home app. The package ID is `com.w10m.launcher`. Builds signed with different keys cannot update each other in place.

## Permissions and testing

The project includes a dialer, messaging, contacts, photos, calendar, files, recorder, alarms and a browser. These features may request sensitive permissions. Review the [manifest](app/src/main/AndroidManifest.xml) and enable only the features you want. Notification access supports live tiles. The optional accessibility service supports navigation keys.

When reporting a bug, include your Android version, device model, reproduction steps and the expected result. Redact personal information in screenshots.

## License and credits

Original project code is available under the [MIT License](LICENSE). Bundled Selawik fonts use the [SIL Open Font License](research/SELAWIK-LICENSE.txt). Brand artwork from Simple Icons uses [CC0](research/SIMPLE-ICONS-LICENSE.md). The Gradle wrapper is distributed under [Apache 2.0](https://github.com/gradle/gradle/blob/master/LICENSE).

WinDroid 10 is an independent community project, unaffiliated with Microsoft or Google. Trademarks belong to their respective owners.
