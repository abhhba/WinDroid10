# WinDroid 10

**Windows 10 Mobile–style launcher for Android · 把 Windows 10 Mobile 的磁贴桌面带到 Android**

Pin your apps, resize live tiles, and let one wallpaper flow across the entire Start screen. Swipe left to find an app by name or jump to a letter.

<p align="center">
  <img src="docs/start_6col.png" width="30%" alt="Start screen with six tile columns">
  <img src="docs/start_edit.png" width="30%" alt="Resizing a pinned tile">
  <img src="docs/app_list.png" width="30%" alt="All apps with alphabetic navigation">
</p>

*Previews rendered with sample data using Robolectric. Physical device testing is still needed.*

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
