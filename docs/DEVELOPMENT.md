# Developing Quiet

## Build

You need [JDK 17](https://adoptium.net/temurin/releases/?version=17) and the
[Android SDK](https://developer.android.com/studio). Gradle finds the SDK through `ANDROID_HOME`, or
`sdk.dir` in `local.properties`. On macOS or Linux, use `./gradlew`.

```powershell
.\gradlew.bat assembleRelease
```

The app is written to `app/build/outputs/apk/release/app-release.apk`. It is signed with your
computer's debug key (`debug.keystore` in the `.android` folder of your user account). Keep that
file: with a different key, you have to uninstall Quiet before you can update it, which clears your
favourites and order.

## Code

Everything is in `app/src/main/java/dev/quiet/launcher`.

| File | What it does |
| --- | --- |
| `Home.kt` | Layout, tiles, hold-OK menu, move mode, pivot scrolling |
| `Apps.kt` | Loads apps, bakes icons and banners, favourites, order, hidden apps and "last opened" (SharedPreferences) |
| `Inputs.kt` | Lists the TV's HDMI and other inputs and draws their icon |
| `Theme.kt` | Palette, type, baked background |
| `MainActivity.kt` | State and actions: launching (scaling up from the tile), favourites, app info, uninstall |
| `HomeSwitchService.kt` | Optional accessibility service that makes the Home button open Quiet on Google TV |
| `UiSounds.kt` | Tick and select sounds |

## Tests

```powershell
.\gradlew.bat testDebugUnitTest
```

These run on the computer, without a TV or emulator.

`tools/qtest.ps1` builds Quiet, installs it on an emulator, sends key presses and saves screenshots
to `tools/out`:

```powershell
.\tools\qtest.ps1 -Build -Start "--ei quiet_demo 4" -Steps "k:20 k:20","shot:home","long:23"
```

`--ei quiet_demo N` repeats the app list N times, to test scrolling with many apps. Nothing is
saved in this mode.

`tools/gen_sounds.py` regenerates the interface sounds in `app/src/main/res/raw`.

## The Home button on Google TV

Google TV ignores the usual "default home app" setting, and disabling its launcher can make the TV
loop at boot. Instead, `HomeSwitchService` watches for Google's home screen coming to the front and
opens Quiet on top of it. It gets window changes from Google's launcher package only. If Quiet
repeatedly fails to come up, the service backs off, so the TV never gets stuck.

To turn it on with adb, first see which accessibility services are already on:

```powershell
adb shell settings get secure enabled_accessibility_services
```

The next command **replaces that list**. If it wasn't empty, add the others to the value, separated
by `:`.

```powershell
adb shell settings put secure enabled_accessibility_services dev.quiet.launcher/.HomeSwitchService
```

```powershell
adb shell settings put secure accessibility_enabled 1
```

To turn it off, put the list back without Quiet. If Quiet was the only service in it:

```powershell
adb shell settings delete secure enabled_accessibility_services
```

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
