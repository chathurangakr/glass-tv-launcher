<a id="top"></a>

# Simple Launcher: a glass-style home screen for Android TV and Google TV

A clean, ad-free **Android TV launcher** with frosted-glass panels, a live
**weather widget**, an analogue clock, **wallpapers that follow the time of
day**, and an **ambient clock mode**. Written in plain Kotlin with no
third-party libraries.

![Platform: Android TV](https://img.shields.io/badge/platform-Android%20TV%20%7C%20Google%20TV-3ddc84)
![Language: Kotlin](https://img.shields.io/badge/language-Kotlin-7f52ff)
![Min SDK 26](https://img.shields.io/badge/minSdk-26%20(Android%208)-blue)
![Licence: MIT](https://img.shields.io/badge/licence-MIT-lightgrey)
![No ads, no tracking](https://img.shields.io/badge/ads%20%26%20tracking-none-success)

![Simple Launcher demo: moving through the home screen, ambient mode, and the wallpapers for each time of day](docs/screenshots/demo.gif)

**Jump to:** [Features](#features) · [Screenshots](#screenshots) ·
[Install](#install) · [Make it the home screen](#make-it-the-home-screen) ·
[Remote control](#remote-control) · [Customise](#customise) ·
[FAQ](#faq) · [Credits](#credits)

## Features

| | |
| --- | --- |
| 🪟 **Frosted-glass panels** | Sidebar, top bar and cards blur the wallpaper behind them, and switch to smoked glass on bright pictures so text stays readable. |
| 🌦️ **Weather widget** | Temperature, "feels like", condition, sunrise and sunset, humidity, wind, pressure, UV, and a five-day forecast. |
| 🕒 **Clock card** | An analogue clock with the city name, plus the time and date in the top bar. |
| 🌅 **Time-of-day wallpapers** | Forest in the morning, red leaves towards evening, northern lights at night, stars after midnight, with a slow fade between them. |
| 🌙 **Ambient mode** | After three idle minutes the panels fade away and a large clock stays over a slowly drifting wallpaper. |
| ✨ **Glowing focus** | The app in focus gets a bright edge, a glow and its name. Panels rise into place when the home screen opens. |
| 🙈 **Hide apps** | Hide any app from the row. The list of hidden apps opens with a secret key sequence, so there is no button to find by accident. |
| 🎛️ **Remote button remap** | Optional: make the remote's YouTube button open the app you choose. |
| 🔒 **Private** | No ads, no analytics, no account. The only network request is the weather lookup. |
| 🪶 **Small** | Plain Android views, no libraries. About 2.3 MB, most of it the four wallpapers. |

## Screenshots

| Night | Morning |
| --- | --- |
| ![Android TV launcher home screen at night with northern lights wallpaper, weather widget and app row](docs/screenshots/night.jpg) | ![Launcher home screen in the morning with a bluebell forest wallpaper](docs/screenshots/morning.jpg) |

| Ambient mode | Evening |
| --- | --- |
| ![Ambient mode: a large clock, date and weather over the wallpaper](docs/screenshots/ambient.jpg) | ![Launcher home screen in the evening with a red maple leaf wallpaper](docs/screenshots/evening.jpg) |

<details>
<summary><b>More screenshots</b> (sidebar, app menu, after midnight)</summary>

| Sidebar in focus | App menu |
| --- | --- |
| ![Sidebar with the TV button in focus](docs/screenshots/sidebar.jpg) | ![Long-press menu for an app: Open, Hide from this screen, App info](docs/screenshots/menu.jpg) |

| After midnight |
| --- |
| ![Launcher home screen after midnight with a starry sea wallpaper](docs/screenshots/late.jpg) |

</details>

Screenshots are from a Xiaomi TV Box (Android 14, 1080p).

## Install

You need a computer with `adb`, and **USB debugging** (or Wireless debugging)
switched on in the TV device's Developer options.

<details open>
<summary><b>Install the ready-made APK</b></summary>

1. Download `simple-launcher-1.0.0.apk` from the
   [latest release](https://github.com/chathurangakr/glass-tv-launcher/releases/latest).
2. Install it from your computer:

```bash
adb connect <device-ip>:5555
adb install simple-launcher-1.0.0.apk
```

Simple Launcher now shows up as a normal app. Open it to look around before
making it the home screen.

The ready-made APK shows the weather for Colombo, Sri Lanka, and its TV button
looks for an app that is not public. To set your own city and TV app, build it
yourself; both are one-line changes (see [Customise](#customise)).

</details>

<details>
<summary><b>Build it yourself</b></summary>

Needs JDK 17 and the Android SDK (platform 34, build-tools 34).

```bash
git clone https://github.com/chathurangakr/glass-tv-launcher.git
cd glass-tv-launcher
echo "sdk.dir=$HOME/Android/Sdk" > local.properties
./gradlew assembleDebug

adb connect <device-ip>:5555
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

To build a signed release APK instead, add `release.storeFile`,
`release.storePassword`, `release.keyAlias` and `release.keyPassword` for your
own keystore to `local.properties` and run `./gradlew assembleRelease`.

</details>

## Make it the home screen

Google TV sends the Home button to its own launcher, and setting the home role
is not enough to change that: the stock launcher has to be switched off. This
is reversible.

<details>
<summary><b>Show the commands</b></summary>

```bash
adb shell cmd package set-home-activity lk.simplelauncher/.HomeActivity
adb shell pm disable-user --user 0 com.google.android.apps.tv.launcherx
# only if Home then opens a "recovery" screen instead of Simple Launcher:
adb shell pm disable-user --user 0 com.google.android.tungsten.setupwraith
```

The device may drop off the network for a minute or two while its interface
restarts, and Wireless debugging may need pairing again.

**To go back to the stock home screen:**

```bash
adb shell pm enable com.google.android.apps.tv.launcherx
adb shell pm enable com.google.android.tungsten.setupwraith
adb shell cmd package set-home-activity com.google.android.apps.tv.launcherx/.home.HomeActivity
```

Keep debugging switched on while the stock launcher is disabled: adb is the
way back. A factory reset also restores everything.

</details>

<details>
<summary><b>Optional: make the remote's YouTube button open your TV app</b></summary>

On many Google TV remotes the YouTube button arrives as `KEYCODE_BUTTON_3`,
and the stock launcher is what handles it, so the button goes dead once that
launcher is disabled. `KeyService.kt` takes the button over and opens the app
named in `Look.TV_APP`. It is an accessibility service that looks at that one
key and nothing else. Turn it on with:

```bash
adb shell settings put secure enabled_accessibility_services lk.simplelauncher/lk.simplelauncher.KeyService
adb shell settings put secure accessibility_enabled 1
```

Android switches the service off again if the launcher is force-stopped; run
the two commands again if that happens.

</details>

<details>
<summary><b>Optional: remove preinstalled apps you never use</b></summary>

Preinstalled apps cannot be truly deleted without root, but they can be removed
for the current user, which takes them off every screen and stops them running:

```bash
adb shell pm uninstall --user 0 <package>          # remove
adb shell cmd package install-existing <package>   # bring it back
```

List what is installed with `adb shell pm list packages`. Leave the Play
Store, Settings, Google Play services and anything named `com.android.*` alone.

</details>

## Remote control

| Key | What it does |
| --- | --- |
| **OK** | Open the app in focus |
| **Hold OK** or **Menu** | App menu: Open, Hide from this screen, App info, Uninstall |
| **Left / Right** | Move along the app row |
| **Up** | Go to the top bar (Settings, Network) |
| **Left** from the first app | Go to the sidebar |
| **Home** | Back to the first app |
| **Up five times** on the top bar | Show the hidden apps |
| Any key in ambient mode | Bring the panels back |

## Customise

Everything is a constant near the top of a file:

| To change | Where |
| --- | --- |
| Weather city | `Place` in [`Weather.kt`](app/src/main/java/lk/simplelauncher/Weather.kt): city name, latitude, longitude |
| Colours, glass tint, focus colour | `Look` in [`Glass.kt`](app/src/main/java/lk/simplelauncher/Glass.kt) |
| The app pinned first and opened by the TV button | `Look.TV_APP` in `Glass.kt` |
| Wallpapers | Replace `wall_morning.jpg`, `wall_evening.jpg`, `wall_night.jpg`, `wall_late.jpg` in `app/src/main/res/drawable-nodpi/` (1920 x 1080) |
| Which hours use which wallpaper | `wallpaperForNow()` in [`HomeActivity.kt`](app/src/main/java/lk/simplelauncher/HomeActivity.kt) |
| Ambient mode delay | `AMBIENT_AFTER_MS` in `HomeActivity.kt` |
| Panel positions | `buildLayout()` in `HomeActivity.kt`, on a 960 x 540 dp screen |

<details>
<summary><b>Preview another time of day without waiting</b></summary>

```bash
adb shell am start -n lk.simplelauncher/.HomeActivity --ei hour 9     # morning
adb shell am start -n lk.simplelauncher/.HomeActivity --ei hour 21    # night
adb shell am start -n lk.simplelauncher/.HomeActivity --ez ambient true
adb shell am start -n lk.simplelauncher/.HomeActivity --ei hour -1    # real time again
```

</details>

<details>
<summary><b>How the code is laid out</b></summary>

| File | What is in it |
| --- | --- |
| `HomeActivity.kt` | The screen: layout, app row, focus, wallpaper, ambient mode |
| `Glass.kt` | The frosted-glass panel and the `Look` constants |
| `ClockView.kt` | The clock card |
| `Weather.kt` | Weather lookup and the `Place` constants |
| `KeyService.kt` | The optional YouTube-button remap |

The glass effect is not a live blur. The wallpaper is shrunk and smoothed once,
and each panel draws the part of that small picture that lies behind it.

</details>

## FAQ

<details>
<summary><b>Which devices does it work on?</b></summary>

It is built for Android TV and Google TV on Android 8 or newer. It has been
used on a Xiaomi TV Box (Android 14), and an earlier version was installed and
set as the home screen on a Chromecast with Google TV. It has not been tried on
Fire TV. The layout is designed for a 1080p screen.

</details>

<details>
<summary><b>How do I replace the Google TV home screen?</b></summary>

Install the launcher, then follow [Make it the home screen](#make-it-the-home-screen).
The short version: Google TV keeps the Home button for its own launcher, so
that launcher has to be disabled over adb. It can be enabled again at any time.

</details>

<details>
<summary><b>Where does the weather come from, and what does the app send?</b></summary>

From [Open-Meteo](https://open-meteo.com/), a free weather service that needs
no account or key. The request contains the latitude and longitude set in
`Weather.kt` and nothing else. It is refreshed every 30 minutes. That is the
app's only network request.

</details>

<details>
<summary><b>Can I use my own wallpaper?</b></summary>

Yes. Replace any of the four `wall_*.jpg` files with a 1920 x 1080 picture and
rebuild. Use the same picture four times if you do not want it to change
through the day.

</details>

<details>
<summary><b>How do I get a hidden app back?</b></summary>

Press Up until the focus is on the top bar, then press Up five more times.
Pick the app from the list that appears.

</details>

<details>
<summary><b>Is there an APK to download?</b></summary>

Yes, on the [releases page](https://github.com/chathurangakr/glass-tv-launcher/releases/latest).
Its weather city is fixed to Colombo; build from source to change it.

</details>

## Credits

- **Wallpapers** come from the Ubuntu wallpaper collection and are licensed
  [CC BY-SA 4.0](https://creativecommons.org/licenses/by-sa/4.0/). They were
  cropped and resized to 1920 x 1080.
  - *Bluebells Suspended In Time* and *Red Acer* by mendhak
  - *Big Dipper* and *Winter Grand Triangle* by mizuno-as
- **Icons** in the sidebar and top bar are from Google's
  [Material Icons](https://fonts.google.com/icons), Apache License 2.0.
- **Weather data** by [Open-Meteo](https://open-meteo.com/).

## Licence

The code is under the [MIT licence](LICENSE). The wallpapers, and the
screenshots that show them, keep their own licence, CC BY-SA 4.0; see
[NOTICE](NOTICE).

<p align="right"><a href="#top">Back to top ↑</a></p>
