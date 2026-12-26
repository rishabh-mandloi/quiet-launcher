# Quiet

**A home screen for Android TV and Google TV that shows your apps and nothing else.**
No ads, no recommendations, no account.

![Quiet's home screen: the selected app's name in large type, a row of favourites, and all apps below](docs/images/home.jpg)

- **Your apps, your order.** Pin favourites, move apps around, and hide the ones you never open.
- **HDMI inputs beside your apps.** Switch to a console or set-top box from the same screen.
- **The Home button can open Quiet**, even on Google TV, which normally doesn't allow it.
- **Private.** Quiet has no internet permission, so the app can't go online.

## Install

You need a TV, stick or box running Android 8 or later.

### From a computer (recommended)

1. Download [quiet-launcher.apk](https://github.com/rishabh-mandloi/quiet-launcher/releases/latest/download/quiet-launcher.apk)
   and Google's [platform tools](https://developer.android.com/tools/releases/platform-tools),
   which contain `adb`.
2. On the TV, turn on **Developer options**, then USB or network debugging.
3. Connect to the TV, using its own IP address, and accept the prompt on its screen.

   ```powershell
   adb connect 192.168.1.50
   ```

4. Install Quiet, then open it from the TV's app list.

   ```powershell
   adb install -r quiet-launcher.apk
   ```

Turn debugging off again when you're done.

### On the TV itself

Open the same download link in a browser or downloader app on the TV, and allow that app to install
unknown apps. Everything works except, on Android 13 and later, possibly the Home button: Android
can block that switch for apps installed this way. The switch then turns itself back off without
saying why. To allow it, run this once from a computer connected as above:

```powershell
adb shell appops set dev.quiet.launcher ACCESS_RESTRICTED_SETTINGS allow
```

### Updating

Install the new version over the old one; your favourites and order are kept. If you built Quiet
yourself, uninstall it before you switch to the download, because the two are signed with different
keys. To build it, see [docs/DEVELOPMENT.md](docs/DEVELOPMENT.md#build).

## Make the Home button open Quiet

On Google TV, Quiet offers to set this up the first time you open it. To do it later, hold **OK**
on **Settings** and choose **Home button**.

![Holding OK on Settings opens its options, with Home button at the end](docs/images/home-button.jpg)

It uses an accessibility service, because Google TV ignores the usual home app setting. Android warns
that the service could collect what you type, as it does for every accessibility service. This one
is told only when Google's home screen opens, and can't read what is on screen. You may see
Google's home screen for a moment before Quiet appears.

## Using it

Hold **OK** on any app for its options.

| To do this | Do this |
| --- | --- |
| Add or remove a favourite | Hold OK → Add to Favourites / Remove from Favourites |
| Rearrange apps | Hold OK → Move, use the arrows, then OK to place it or Back to cancel |
| Go back to A–Z order | Hold OK on an app in All apps → Sort all apps A–Z |
| Hide an app | Hold OK → Hide |
| Bring back a hidden app | Hold OK on Settings → Hidden apps |
| Uninstall an app | Hold OK → Uninstall (not offered for apps built into the TV) |
| Jump to the first app | Press Back |

![Moving an app: it is lifted above the others, with the controls shown under its name](docs/images/move.jpg)

## Good to know

- Quiet is in English only.
- HDMI inputs appear only on TVs, as sticks and boxes have none. The TV's own app shows the
  picture, so this depends on the TV's maker.

## For developers

Quiet is written in Kotlin with Jetpack Compose. [docs/DEVELOPMENT.md](docs/DEVELOPMENT.md) covers
the code, the design, the tests and the adb commands.

## Licence and credits

Quiet is released under the [MIT License](LICENSE).

The typeface is [Inter](https://rsms.me/inter/) by Rasmus Andersson, under the
[SIL Open Font License 1.1](app/src/main/assets/licenses/Inter-OFL.txt).
