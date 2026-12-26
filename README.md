# Quiet

A calm home screen for Android TV / Google TV, written in Kotlin with Jetpack Compose.

Quiet puts the focused app's name front and centre as the page's headline, with your apps below
on one quiet, warm-dark page. It doesn't use glass, blur or colour washes. The only colour on
screen comes from the apps' own icons.

## Features

- **Favourites** and **All apps**. Favourites starts with common streaming apps and fills up to
  five from A–Z. All apps is A–Z with Settings last.
- **Hold OK** on an app for options: Open, Add to / Remove from Favourites, Move, Sort all apps
  A–Z, Hide, App info, Uninstall.
- **Hide** puts an app away without uninstalling it. To bring it back, hold OK on Settings and
  choose Hidden apps; it returns to its old place.
- **Inputs**: a TV's HDMI and other sockets are listed among the apps, under the name of the
  console or box in them if it gives one. Sticks and boxes have no inputs, so none are shown.
- **Move**: lift an app, then use the arrows to move it through its section. OK places it and
  Back cancels. Your order is saved, and newly installed apps go at the end.
- The line under the headline shows the app's category and when you last opened it from Quiet.
- Soft interface sounds that follow the TV's "system sounds" setting.
- Back, or Home while already home, returns to the first tile. Home from an app keeps your place.
- On Google TV, Quiet offers once to set up the **Home button** so it opens Quiet. To find this
  again, hold OK on Settings and choose Home button.

## Design

- **The launcher owns the look.** Every icon is baked once at its exact on-screen size into one
  shared rounded square, with light from above and a fine bevel.
  - Old square icons have their gaps filled with their own colour.
  - Round icons sit on a light plate.
  - Banner-only TV apps get their banner set into the shape.
- **Type leads.** Inter (variable, with the optical-size axis). The headline is 60 sp SemiBold
  with tight tracking. The date is in spaced small caps.
- **Focus** brings the icon 35 % forward with a deep soft shadow and a glint. Icons are baked at
  their focused size, so the focused icon is drawn 1:1 and stays sharp.
- **Calm motion.** Critically damped springs. The focused row always comes to rest at the same
  height, and rows fade out under the headline.
- **Cheap to draw.** Each icon is one bitmap draw. The background (warm charcoal, a soft lamp
  from the top left, vignette and grain) is baked once. The top fade is a pre-baked strip, not
  an offscreen layer.

## Project layout

| File | What it does |
| --- | --- |
| `Home.kt` | Layout, tiles, hold-OK menu, move mode, pivot scrolling |
| `Apps.kt` | Loads apps, bakes icons and banners, favourites, order, hidden apps and "last opened" (SharedPreferences) |
| `Inputs.kt` | Lists the TV's HDMI and other inputs and draws their icon |
| `Theme.kt` | Palette, type, baked background |
| `MainActivity.kt` | State and actions: launching (scaling up from the tile), favourites, app info, uninstall |
| `HomeSwitchService.kt` | Optional accessibility service that makes the Home button open Quiet on Google TV |
| `UiSounds.kt` | Tick and select sounds |

## Building

You need JDK 17 and the Android SDK (compileSdk 35, minSdk 26). Point `ANDROID_HOME` at the SDK,
or put `sdk.dir` in `local.properties`. On macOS and Linux use `./gradlew`.

```powershell
.\gradlew.bat assembleRelease
```

The APK is written to `app/build/outputs/apk/release/app-release.apk`. To install it on a TV with
USB or wireless debugging on:

```powershell
adb install -r app/build/outputs/apk/release/app-release.apk
```

Release builds are signed
with the debug key for convenience. Set up your own signing config before you distribute it.

## Making the Home button open Quiet (Google TV)

Google TV ignores the usual "default home app" setting, and disabling its launcher can make the
TV loop at boot. Instead, `HomeSwitchService` watches for Google TV's home screen coming to the
front and opens Quiet on top of it. You may see Google's home screen for a moment.

The service only listens to window changes from Google's launcher package and reads nothing on
screen. If Quiet repeatedly fails to come up, the service backs off, so the TV never gets stuck.

To turn it on or off with the remote, hold OK on Settings in Quiet, choose **Home button**, then
**Open Accessibility settings**. Under Services, open **Quiet Home button** and choose Enable.
Android warns that the service can collect the text you type. It shows the same warning for every
accessibility service; this one only gets the events described above.

To turn it on with adb instead, run the commands below. If other accessibility services are
already enabled, merge the value with theirs, separated by `:`.

```powershell
adb shell settings put secure enabled_accessibility_services dev.quiet.launcher/.HomeSwitchService
```

```powershell
adb shell settings put secure accessibility_enabled 1
```

To turn it off again, take Quiet out of that list. If it was the only service in it:

```powershell
adb shell settings delete secure enabled_accessibility_services
```

## Tests

```powershell
.\gradlew.bat testDebugUnitTest
```

These run on the PC, without a TV or emulator.

## Testing on an emulator

`tools/qtest.ps1` builds, installs on the emulator, restarts Quiet, sends key presses and saves
screenshots to `tools/out`:

```powershell
.\tools\qtest.ps1 -Build -Start "--ei quiet_demo 4" -Steps "k:20 k:20","shot:home","long:23"
```

`--ei quiet_demo N` repeats the app list N times so you can test scrolling with many apps.
Nothing is saved in this mode.

`tools/gen_sounds.py` regenerates the interface sounds in `app/src/main/res/raw`.

## Credits

Inter, by Rasmus Andersson, is licensed under the SIL Open Font License 1.1
(`app/src/main/assets/licenses/Inter-OFL.txt`).
