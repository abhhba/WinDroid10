# WinDroid 10

**A Windows 10 Mobile–style launcher for Android**

[**Download APK for Android 8.0+**](https://github.com/abhhba/WinDroid10/releases/download/v1.0-preview.2/WinDroid10-1.0-preview.2.apk) · [Release notes](https://github.com/abhhba/WinDroid10/releases/tag/v1.0-preview.2)

Debug-signed preview. Physical device testing is still needed.

Pin your apps, resize live tiles, and let one wallpaper flow across the entire Start screen. Swipe left to find an app by name or jump to a letter.

<p align="center">
  <img src="docs/start_6col.png" width="30%" alt="Start screen with six tile columns">
  <img src="docs/start_edit.png" width="30%" alt="Resizing a pinned tile">
  <img src="docs/app_list.png" width="30%" alt="All apps with alphabetic navigation">
</p>

## Component gallery

Select an image to see it at full size. These previews use sample data rendered with Robolectric.

### Browser

Start page | Browser menu | Tabs
:---: | :---: | :---:
[![Start page](docs/browser.png)](docs/browser.png) | [![Browser menu](docs/browser_menu.png)](docs/browser_menu.png) | [![Tabs](docs/browser_tabs.png)](docs/browser_tabs.png)

### Calls & messages

Dial pad | Messages | Conversation
:---: | :---: | :---:
[![Dial pad](docs/dialer.png)](docs/dialer.png) | [![Messages](docs/messaging_list.png)](docs/messaging_list.png) | [![Conversation](docs/messaging_thread.png)](docs/messaging_thread.png)

### Everyday tools

Contacts | Calendar | Calculator
:---: | :---: | :---:
[![Contacts](docs/people.png)](docs/people.png) | [![Calendar](docs/calendar.png)](docs/calendar.png) | [![Calculator](docs/calculator.png)](docs/calculator.png)

### Music & recording

Music library | Voice recorder | Photos (placeholder images)
:---: | :---: | :---:
[![Music library](docs/music.png)](docs/music.png) | [![Voice recorder](docs/recorder.png)](docs/recorder.png) | [![Photos (placeholder images)](docs/photos.png)](docs/photos.png)

### Clock

Alarms | World clock | Timer | Stopwatch
:---: | :---: | :---: | :---:
[![Alarms](docs/clock_alarms.png)](docs/clock_alarms.png) | [![World clock](docs/clock_world.png)](docs/clock_world.png) | [![Timer](docs/clock_timer.png)](docs/clock_timer.png) | [![Stopwatch](docs/clock_stopwatch.png)](docs/clock_stopwatch.png)

### Personalization

Live tiles | Light theme | Eight columns
:---: | :---: | :---:
[![Live tiles](docs/start_live.png)](docs/start_live.png) | [![Light theme](docs/start_light.png)](docs/start_light.png) | [![Eight columns](docs/start_8col.png)](docs/start_8col.png)

### System

Action center | Settings | Start settings | File access prompt
:---: | :---: | :---: | :---:
[![Action center](docs/action_center.png)](docs/action_center.png) | [![Settings](docs/settings.png)](docs/settings.png) | [![Start settings](docs/start_settings.png)](docs/start_settings.png) | [![File access prompt](docs/files.png)](docs/files.png)

## Getting started

- **Pin an app.** Swipe left, press and hold an app, then select Pin to Start.
- **Arrange tiles.** Press and hold a tile to drag it. Use the corner buttons to resize or unpin it.
- **Set a wallpaper.** Press and hold an empty area on Start. Choose a picture to span the tiles or sit behind them.
- **Switch launchers.** Choose WinDroid 10 as your default Home app in Android settings. Select your previous launcher there to switch back.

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
