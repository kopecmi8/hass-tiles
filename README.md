# Hass Tiles

**Live** Android home-screen widgets for [Home Assistant](https://www.home-assistant.io/): many entities in one widget, updated the moment something changes in your home.

<p align="center">
  <a href="docs/showcase.md"><img src="fastlane/metadata/android/en-US/images/phoneScreenshots/1.png" width="200" alt="A Hass Tiles widget with chips and tiles"></a>
  <a href="docs/showcase.md"><img src="fastlane/metadata/android/en-US/images/phoneScreenshots/2.png" width="200" alt="The thermostat control sheet"></a>
  <a href="docs/showcase.md"><img src="fastlane/metadata/android/en-US/images/phoneScreenshots/5.png" width="200" alt="A sensor history graph"></a>
</p>

<p align="center"><a href="docs/showcase.md"><b>See all screenshots</b></a></p>

- Pick any entities per widget, put several widgets on your home screen, each with its own set.
- Tiles with a round colored icon, name and state, sized to fill the widget. Compact chips in rows above them: the name for lights and switches, the reading for sensors like temperature.
- **Real-time:** while the screen is on, the app keeps a WebSocket open to Home Assistant, so a light switched anywhere changes on the widget at once. It disconnects when the screen turns off.
- Tap a tile to open its controls over the home screen: a thermostat dial with modes, brightness, color temperature and colors for lights, fan speed, cover and valve position, open and close, lock and unlock, media buttons and volume, for robot vacuums start, pause, return home and fan speed with the battery level, and for sensors a history graph of the last day, week or month. **Open in Home Assistant** goes straight to the entity's details in the Home Assistant app.
- Tap a tile's icon to toggle lights, switches and fans, run scenes and scripts, press buttons. Per entity you can make the whole tile do that instead; chips do it by default. Locks, alarms and thermostats have no one-tap action, so an accidental tap can't unlock a door.
- Entities that are on (a light shining, a door open) get a tile tinted in their color, the light's own color for RGB lights.
- Home and away address: connects directly at home and through Nabu Casa or your own domain elsewhere, switching by itself when the phone changes network. A plain-http home address is used only where the Home Assistant found at setup answers, so the token doesn't go to whoever answers to that address on a stranger's Wi-Fi.
- Any `mdi:` icon, exactly as in Home Assistant, plus your own names.
- Material You colors, light and dark mode. English and Czech.

Hass Tiles is an independent community project, not affiliated with Home Assistant, Nabu Casa or the Open Home Foundation.

## Setup

1. Install the app (see [Install](#install)).
2. Create a long-lived access token in Home Assistant. **Recommended: make it for a separate user without admin rights**, so the token can't change your Home Assistant even if it ever leaks:
   1. **Settings** → **People** → **Add person**, turn on **Allow login** and leave **Administrator** off.
   2. Log in as that user, open its profile → **Security** → **Long-lived access tokens** and create the token.

   Everything Hass Tiles does works without admin rights. More in [Your access token](#your-access-token).
3. Long-press the home screen → **Widgets** → **Hass Tiles**. Paste the token, preferably while you're at home.
   - **Home address** is optional: left empty, the app uses `http://homeassistant.local:8123`. Enter it if your Home Assistant runs elsewhere, e.g. `http://192.168.1.10:8123`. On saving, the app finds your Home Assistant on the network and remembers it; an `http://` home address is then used only where that same instance answers.
   - **Away address** is optional too: your Nabu Casa or own-domain URL (`https://`), so the widget keeps working when you're out. On your home Wi-Fi the home address is tried first, elsewhere the away one.
4. Search for entities to add. Things you control (lights, switches, covers, scenes, ...) come first; words match in any order.
5. Drag entities by their handle (or hold a row) to set the order. Tap one to rename it, give it another icon or choose what tapping it does (open the controls, or toggle / run). Turn on **Chip** to show it in the compact rows at the top.

To change a widget later, open the Hass Tiles app and pick it under **Your widgets**. On Android 12+ you can also long-press the widget and choose **Reconfigure**.

### About the live connection

Android only lets an app keep a connection open in a *foreground service*. Hass Tiles doesn't ask for permission to post notifications, so on Android 13 and newer the service shows no notification: Android lists it under **Active apps** at the bottom of Quick Settings, where you can also stop it. On Android 12 and older it shows a silent notification at the bottom of the shade; to hide it, long-press it → turn off **Live updates** notifications. Either way live updates keep working, and you can turn them off in the app.

## Your access token

The widget logs in to Home Assistant with your long-lived access token. This is what the app does with it; the file names point into `app/src/main/java/io/github/kopecmi8/hasstiles/`, so you can check.

- **Stored encrypted** with an AES-GCM key that never leaves the Android Keystore of your phone (`data/TokenCipher.kt`). It is left out of Android backups and transfers to a new phone, and uninstalling the app deletes it.
- **Sent only to your Home Assistant:** in the `Authorization` header of REST calls and in the WebSocket login message, to the addresses you entered. That is the away address, and the home address when it is `https://` or when the Home Assistant found at setup, recognized by its instance ID over mDNS, answers there (`ha/HaEndpoint.kt`). Redirects from `https` to `http` are not followed.
- **Entered carefully:** while the form with the token is open, Android keeps the screen out of screenshots, screen recordings and the recent-apps preview. A pasted token is removed from the clipboard right away (your keyboard's own clipboard history may still keep a copy). What you type stays in memory only. The saved token is reused only with the addresses it was saved with: change an address, or let the app find a Home Assistant on a network for the first time, and it asks for the token again, so nobody holding your unlocked phone can point it at their own server.
- **Never logged and never sent anywhere else.** The app has no analytics, no crash reporting and no servers of its own. See the [privacy policy](PRIVACY.md).

**Use a separate user without admin rights.** This matters more than anything the app can do: a token can do whatever its user can. In Home Assistant, go to **Settings** → **People**, add a person who can log in and leave **Administrator** off. Log in as that user and create the token in its profile. Everything Hass Tiles uses works without admin rights. Such a user still sees and controls all your entities (Home Assistant has no per-entity permissions), but can't change the configuration, integrations, users or add-ons. Deleting the token in the profile's **Security** tab cuts the widget off at once.

**Good to know:**
- Over a plain `http://` home address the token travels unencrypted on your home network, as it does for any Home Assistant client. Use an `https://` home address if you don't trust everyone on that network.
- If you typed an `http://` home address and the app didn't find your Home Assistant there over mDNS when you saved it (a VPN address, zeroconf turned off), it uses that address as you typed it, on whatever network the phone is on. The app warns about this when you save and in its settings.

To check that a downloaded APK is the real one, or to report a security problem, see [SECURITY.md](SECURITY.md).

## Install

- **GitHub Releases:** download the APK from [Releases](https://github.com/kopecmi8/hass-tiles/releases). For automatic updates, add `https://github.com/kopecmi8/hass-tiles` to [Obtainium](https://github.com/ImranR98/Obtainium).
- **Google Play (closed test):** Hass Tiles is in testing before its public release, and Google needs at least 12 testers for 14 days. To help:
  1. Join the [Hass Tiles testers](https://groups.google.com/g/hass-tiles-testers) group with the Google account you use on your phone.
  2. [Opt in to the test](https://play.google.com/apps/testing/io.github.kopecmi8.hasstiles) (**Become a tester**).
  3. Install it from [Google Play](https://play.google.com/store/apps/details?id=io.github.kopecmi8.hasstiles) and keep it for the 14 days.

  If you have the GitHub build installed and Play refuses to install, uninstall it first.
- F-Droid: on the way.

## Building

Requirements: Android Studio (latest stable), which brings its own JDK and Android SDK.

1. Clone `https://github.com/kopecmi8/hass-tiles`, open the folder in Android Studio and let Gradle sync.
2. Connect a phone with USB debugging on (or start an emulator) and press **Run**.

The build needs no network beyond Gradle dependencies: the Material Design Icons font and its codepoints are committed in `app/src/main/assets/mdi`. To move to a newer MDI version, change `mdiFont` in `gradle/libs.versions.toml` and run `./gradlew :app:updateMdi`.

From the command line: `./gradlew :app:assembleDebug` (uses Android Studio's JDK if you set `JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home"` on macOS).

### Releases

Pushing a tag like `v0.1.1` builds a signed APK and publishes a GitHub release, with that version's section of [CHANGELOG.md](CHANGELOG.md) as the notes. The APK comes with a signed build provenance attestation, so anyone can check that it was built by this repository's workflow from the tagged commit: `gh attestation verify hass-tiles-v0.1.1.apk -R kopecmi8/hass-tiles`. Only the release job, in the `release` environment, sees the signing secrets. Add these repository secrets first:

| Secret | Value |
| --- | --- |
| `SIGNING_KEYSTORE_BASE64` | your release keystore, `base64 -i release.jks` |
| `SIGNING_KEYSTORE_PASSWORD` | keystore password |
| `SIGNING_KEY_ALIAS` | key alias |
| `SIGNING_KEY_PASSWORD` | key password |

Keep the keystore safe: every future update must be signed with the same key.

For Google Play, the same tag also builds an App Bundle, signed with a separate **upload key**, and keeps it as a workflow artifact (`hass-tiles-vX.Y.Z-play-bundle`) to upload in Play Console. Play re-signs it with the app signing key, which is the release key above, so Play and GitHub builds share one signature. The step is skipped until these secrets exist:

| Secret | Value |
| --- | --- |
| `UPLOAD_KEYSTORE_BASE64` | the upload keystore, `base64 -i upload.jks` |
| `UPLOAD_KEYSTORE_PASSWORD` | its password |
| `UPLOAD_KEY_ALIAS` | its key alias |
| `UPLOAD_KEY_PASSWORD` | its key password |

Store listing texts, changelogs (`changelogs/<versionCode>.txt`) and graphics live in `fastlane/metadata/android`, where F-Droid reads them. Add a changelog for the new versionCode before tagging.

## How it works

| Part | File |
| --- | --- |
| Widget layout (Jetpack Glance) | `widget/HassTilesWidget.kt` |
| Icons, colors and state texts per domain | `widget/EntityPresenter.kt` |
| Control sheet (thermostat dial, light, cover, ... controls) | `ui/EntityControlActivity.kt`, `ui/Controls.kt` |
| Sensor history graph (history and long-term statistics) | `ui/SensorHistory.kt`, `ha/HaHistory.kt` |
| Live connection (`subscribe_entities`) | `ha/HaLiveConnection.kt`, `ha/LiveUpdateService.kt` |
| Home or away address, finding Home Assistant via mDNS | `ha/HaEndpoint.kt`, `ha/HaDiscovery.kt` |
| REST calls and 15-minute fallback refresh | `ha/HaRestClient.kt`, `ha/RefreshWorker.kt` |
| Entity picker and its ordering (entity registry for config / diagnostic entities) | `ui/ConfigureActivity.kt`, `ha/HaRegistry.kt` |
| Token encryption (Android Keystore) | `data/TokenCipher.kt`, `data/Settings.kt` |

## Credits

- Look inspired by [Mushroom](https://github.com/piitaya/lovelace-mushroom) by Paul Bottein.
- Icons: [Material Design Icons](https://pictogrammers.com/library/mdi/) by Pictogrammers (Pictogrammers Free License; the font is Apache-2.0).
- Drag and drop: [Reorderable](https://github.com/Calvin-LL/Reorderable) by Calvin Liang (Apache-2.0).
- Charts: [Vico](https://github.com/patrykandpatrick/vico) by Patryk Goworowski and Patrick Michalik (Apache-2.0).

## License

MIT
