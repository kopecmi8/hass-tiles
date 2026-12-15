# Hass Tiles

**Live** Android home-screen widgets for [Home Assistant](https://www.home-assistant.io/): many entities in one widget, styled after the [Mushroom](https://github.com/piitaya/lovelace-mushroom) dashboard cards, and updated the moment something changes in your home.

- Pick any entities per widget, put several widgets on your home screen, each with its own set.
- Tiles with a round colored icon, name and state; compact chips for things like temperature or who's home.
- **Real-time:** while the screen is on, the app keeps a WebSocket open to Home Assistant, so a light switched anywhere changes on the widget at once. It disconnects when the screen turns off.
- Tap to toggle lights, switches and fans, run scenes and scripts, press buttons. Locks, alarms and thermostats open the Home Assistant app instead, so an accidental tap can't unlock a door.
- Entities that are on (a light shining, a door open) get a tile tinted in their color, the light's own color for RGB lights.
- Home and away address: connects directly at home and through Nabu Casa or your own domain elsewhere, switching by itself when the phone changes network.
- Any `mdi:` icon, exactly as in Home Assistant, plus your own names.
- Material You colors, light and dark mode. English and Czech.

Hass Tiles is an independent community project, not affiliated with Home Assistant, Nabu Casa or the Open Home Foundation.

## Setup

1. Install the app (see [Install](#install)).
2. In Home Assistant, open your profile → **Security** → **Long-lived access tokens** and create a token.
3. Long-press the home screen → **Widgets** → **Hass Tiles**. Paste the token and choose entities.
   - **Home address** is optional: left empty, the app uses `http://homeassistant.local:8123`. Enter it if your Home Assistant runs elsewhere, e.g. `http://192.168.1.10:8123`.
   - **Away address** is optional too: your Nabu Casa or own-domain URL, so the widget keeps working when you're out. On Wi-Fi the home address is tried first, on mobile data the away one.
4. Tap an entity in the list to rename it or give it another icon. Turn on **Chip** to show it in the compact top row.

To change a widget later, open the Hass Tiles app and pick it under **Your widgets**. On Android 12+ you can also long-press the widget and choose **Reconfigure**.

### About the notification

Android only lets an app keep a connection open in a *foreground service*, and those must show a notification. It uses the lowest priority, so it sits silently at the bottom of the shade. You can hide it entirely: long-press it → turn off **Live updates** notifications. Live updates keep working.

## Install

- **GitHub Releases:** download the APK from [Releases](https://github.com/kopecmi8/hass-tiles/releases). For automatic updates, add `https://github.com/kopecmi8/hass-tiles` to [Obtainium](https://github.com/ImranR98/Obtainium).
- F-Droid / IzzyOnDroid and Google Play: planned.

## Building

Requirements: Android Studio (latest stable), which brings its own JDK and Android SDK.

1. Clone `https://github.com/kopecmi8/hass-tiles`, open the folder in Android Studio and let Gradle sync.
2. Connect a phone with USB debugging on (or start an emulator) and press **Run**.

The first build downloads the Material Design Icons font (`downloadMdi` task) from jsDelivr.

From the command line: `./gradlew :app:assembleDebug` (uses Android Studio's JDK if you set `JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home"` on macOS).

### Releases

Pushing a tag like `v0.1.0` builds a signed APK and publishes a GitHub release, with that version's section of [CHANGELOG.md](CHANGELOG.md) as the notes. Add these repository secrets first:

| Secret | Value |
| --- | --- |
| `SIGNING_KEYSTORE_BASE64` | your release keystore, `base64 -i release.jks` |
| `SIGNING_KEYSTORE_PASSWORD` | keystore password |
| `SIGNING_KEY_ALIAS` | key alias |
| `SIGNING_KEY_PASSWORD` | key password |

Keep the keystore safe: every future update must be signed with the same key.

## How it works

| Part | File |
| --- | --- |
| Widget layout (Jetpack Glance) | `widget/HassTilesWidget.kt` |
| Icons, colors and state texts per domain | `widget/EntityPresenter.kt` |
| Live connection (`subscribe_entities`) | `ha/HaLiveConnection.kt`, `ha/LiveUpdateService.kt` |
| REST calls and 15-minute fallback refresh | `ha/HaRestClient.kt`, `ha/RefreshWorker.kt` |
| Entity picker | `ui/ConfigureActivity.kt` |

The token is stored encrypted with a key from the Android Keystore and is only ever sent to your Home Assistant addresses. The app has no analytics and no other servers.

## Credits

- Look inspired by [Mushroom](https://github.com/piitaya/lovelace-mushroom) by Paul Bottein.
- Icons: [Material Design Icons](https://pictogrammers.com/library/mdi/) by Pictogrammers (Pictogrammers Free License).

## License

MIT
