# Hass Tiles

**Live** Android home-screen widgets for [Home Assistant](https://www.home-assistant.io/): many entities in one widget, updated the moment something changes in your home.

<p align="center">
  <a href="docs/showcase.md"><img src="fastlane/metadata/android/en-US/images/phoneScreenshots/1.png" width="200" alt="A Hass Tiles widget with chips and tiles"></a>
  <a href="docs/showcase.md"><img src="fastlane/metadata/android/en-US/images/phoneScreenshots/2.png" width="200" alt="The thermostat control sheet"></a>
  <a href="docs/showcase.md"><img src="fastlane/metadata/android/en-US/images/phoneScreenshots/5.png" width="200" alt="A sensor history graph"></a>
</p>

<p align="center"><a href="docs/showcase.md"><b>See all screenshots</b></a></p>

- Pick any entities per widget, put several widgets on your home screen, each with its own set.
- Tiles with a round colored icon, name and state, sized to fill the widget. Compact chips in rows above them: the name for lights and switches, the reading for sensors like temperature. When they take up most of the widget, they scroll together with the tiles. Tiles get smaller until they all fit, and scroll only when even icons wouldn't. You can choose how much they show: the state, the name, just the icon with its name like an app, or just the icon. The widget's background can be transparent, with the wallpaper between the tiles.
- **Real-time:** while the screen is on, the app keeps a WebSocket open to Home Assistant, so a light switched anywhere changes on the widget at once. It disconnects when the screen turns off.
- Tap a tile to open its controls over the home screen: a thermostat dial with modes, brightness, color temperature and colors for lights, fan speed, cover and valve position, open and close, lock and unlock, media buttons and volume, for robot vacuums start, pause, return home, fan speed and cleaning chosen areas with the battery level, and for sensors a history graph of the last day, week or month. **Open in Home Assistant** goes straight to the entity's details in the Home Assistant app.
- Tap a tile's icon to toggle lights, switches and fans, run scenes and scripts, press buttons. Per entity you can make the whole tile do that instead, or have the tile or its icon run another entity: a garage door's sensor shows whether it's open, and a tap presses the button or runs the script that opens it. Chips toggle or run by default. Locks, alarms and thermostats have no one-tap action, so an accidental tap can't unlock a door. Anything that triggers something, like a garage door, a lock or a button, can be set to ask before it does.
- **Groups:** a group tile sums up entities you pick: how many lights are on, the temperature, the humidity, and any sensor you make a chip. Or it stands for one main entity, such as the lock or the garage door. Tap it for a panel with its chips and entities, where buttons have a **Press** button and lights their switch, or tap its icon to switch its lights. Each entity in the panel can have its own tap action too, such as running another entity. Fill a group in from a Home Assistant area, then change it as you like.
- **Show only when:** a tile, chip, group or a group's entity can show only while your conditions hold. See [A widget that fits the moment](#a-widget-that-fits-the-moment).
- An entity deleted in Home Assistant, or given another ID, says **Not in Home Assistant** on the widget, and the widget's settings mark it wherever it is used, conditions included (a condition on it is ignored).
- Entities that are on (a light shining, a door open) get a tile tinted in their color, the light's own color for RGB lights.
- Home and away address: connects directly at home and through Nabu Casa or your own domain elsewhere, switching by itself when the phone changes network. A plain-http home address is used only where the Home Assistant found at setup answers, so the token doesn't go to whoever answers to that address on a stranger's Wi-Fi.
- Any `mdi:` icon, exactly as in Home Assistant, picked from a searchable grid (by name or everyday words, in English or Czech), plus your own names.
- Material You colors, light and dark mode. English and Czech.

Hass Tiles is an independent community project, not affiliated with Home Assistant, Nabu Casa or the Open Home Foundation.

## A widget that fits the moment

<p align="center">
  <a href="docs/conditions.md"><img src="docs/images/conditions-home.png" width="240" alt="A widget while somebody is home: lights, the TV and the heating"></a>
  <a href="docs/conditions.md"><img src="docs/images/conditions-away.png" width="240" alt="The same widget once everyone has left: the alarm, the front door, the open garage door and the vacuum"></a>
</p>

Tiles can show only when they matter, and the rest of the widget takes their room. The two pictures are one widget, while somebody is home and once everyone has left. Conditions go by:

- **an entity's state or attribute:** `person.anna` is `home`, the garage door is not `closed`, `sun.sun` is `below_horizon`,
- **how this phone reaches Home Assistant:** at its home or its away address.

They work for tiles, chips, groups and the entities in a group's panel, and the widget follows them live. For a time of day, a limit or "any of", show by a helper made in Home Assistant.

**[Guide to conditions, with examples](docs/conditions.md)**

## Setup

1. Install the app (see [Install](#install)).
2. Create a long-lived access token in Home Assistant. **Recommended: make it for a separate user without admin rights**, so the token can't change your Home Assistant even if it ever leaks:
   1. **Settings** → **People** → **Add person**, turn on **Allow login** and leave **Administrator** off.

      > **Leave Local access only off as well**, or the widget works only at home: from anywhere else Home Assistant refuses this user's token as invalid.
   2. Log in as that user, open its profile → **Security** → **Long-lived access tokens** and create the token.

   Everything Hass Tiles does works without admin rights. More in [Your access token](#your-access-token).
3. Long-press the home screen → **Widgets** → **Hass Tiles**. Paste the token, preferably while you're at home.
   - **Home address** is optional: left empty, the app uses `http://homeassistant.local:8123`. Enter it if your Home Assistant runs elsewhere, e.g. `http://192.168.1.10:8123`. On saving, the app finds your Home Assistant on the network and remembers it; an `http://` home address is then used only where that same instance answers.
   - **Away address** is optional too: your Nabu Casa or own-domain URL (`https://`), so the widget keeps working when you're out. On your home Wi-Fi the home address is tried first, elsewhere the away one.
4. Search for entities to add. Things you control (lights, switches, covers, scenes, ...) come first; words match in any order, and an area or a type works too: "kitchen lights". The filters that show under the search once you tap it narrow the list to an area or a type, and stay on while you add more.
5. Drag entities by their handle (or hold a row) to set the order. Tap one to rename it, pick another icon, choose what tapping it and its icon does (open the controls, toggle / run, run another entity, or for the tile nothing), make it ask before triggering, or show it only when [conditions](docs/conditions.md) hold. Turn on **Chip** to show it in the compact rows at the top, of the widget or of a group's panel. **Add a group of entities** adds a group tile.

To change a widget later, open the Hass Tiles app and pick it under **Your widgets**. On Android 12+ you can also long-press the widget and choose **Reconfigure**.

### About the live connection

Android only lets an app keep a connection open in a *foreground service*. Hass Tiles doesn't ask for permission to post notifications, so on Android 13 and newer the service shows no notification: Android lists it under **Active apps** at the bottom of Quick Settings, where you can also stop it. On Android 12 and older it shows a silent notification at the bottom of the shade; to hide it, long-press it → turn off **Live updates** notifications. Either way live updates keep working, and you can turn them off in the app.

## Your access token

The widget logs in to Home Assistant with your long-lived access token. This is what the app does with it; the file names point into `app/src/main/java/io/github/kopecmi8/hasstiles/`, so you can check.

- **Stored encrypted** with an AES-GCM key that never leaves the Android Keystore of your phone (`data/TokenCipher.kt`). It is left out of Android backups and transfers to a new phone, and uninstalling the app deletes it.
- **Sent only to your Home Assistant:** in the `Authorization` header of REST calls and in the WebSocket login message, to the addresses you entered. That is the away address, and the home address when it is `https://` or when the Home Assistant found at setup, recognized by its instance ID over mDNS, answers there (`ha/HaEndpoint.kt`). Redirects to another address (host, port, or between `http` and `https`) are not followed; the app tells you where they lead instead.
- **Entered carefully:** while the form with the token is open, Android keeps the screen out of screenshots, screen recordings and the recent-apps preview. A pasted token is removed from the clipboard right away (your keyboard's own clipboard history may still keep a copy). What you type stays in memory only. The saved token is reused only with the addresses it was saved with: change an address and it asks for the token again. When the app finds your Home Assistant on a network for the first time, or the home address has never worked yet, it asks whether you are at home before it sends the saved token there. A new token is asked about too when the home address has never worked yet.
- **Never logged and never sent anywhere else.** The app has no analytics, no crash reporting and no servers of its own. See the [privacy policy](PRIVACY.md).

**Use a separate user without admin rights.** This matters more than anything the app can do: a token can do whatever its user can. In Home Assistant, go to **Settings** → **People**, add a person who can log in and leave **Administrator** and **Local access only** off (with the latter on, the token is refused away from home). Log in as that user and create the token in its profile. Everything Hass Tiles uses works without admin rights. Such a user still sees and controls all your entities (Home Assistant has no per-entity permissions), but can't change the configuration, integrations, users or add-ons. Deleting the token in the profile's **Security** tab cuts the widget off at once.

**Good to know:**
- If the widget works at home but says the token is invalid when you're out, check the token's user in Home Assistant (**Settings** → **People**): with **Local access only** on, Home Assistant refuses its token from outside your home network. Turn it off, then tap **Try again** in the app.
- Over a plain `http://` home address the token travels unencrypted on your home network, as it does for any Home Assistant client. Use an `https://` home address if you don't trust everyone on that network.
- An `http://` home address that didn't answer when you saved it (you were away, say) isn't used until you save the settings again where it works. Otherwise the token could go to another device with the same address on a stranger's Wi-Fi. Until then the app uses the away address. A typed IP address is always tried as typed, even when the app finds a Home Assistant elsewhere on the network.
- If you typed an `http://` home address that works and the app didn't find your Home Assistant there over mDNS when you saved it (a VPN address, zeroconf turned off), it uses that address as you typed it, on whatever network the phone is on. The app warns about this when you save and in its settings.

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

To try the app without a Home Assistant of your own, run it on an emulator against the fake one in [tools/fake-ha](tools/fake-ha/README.md).

### Releases

Pushing a tag like `v0.1.1` builds a signed APK with a build provenance attestation and publishes a GitHub release; the same tag builds the Google Play bundle and can upload it to a testing track. Secrets and setup: [docs/releasing.md](docs/releasing.md).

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
| Group tile and its panel | `widget/GroupPresenter.kt`, `ui/GroupControlActivity.kt` |
| Entity picker and its ordering (entity registry for config / diagnostic entities) | `ui/ConfigureActivity.kt`, `ui/ConfigureViewModel.kt`, `ha/HaRegistry.kt` |
| Icon picker | `ui/IconPicker.kt`, `ui/IconCatalog.kt` |
| Asking before triggering | `ui/ConfirmTrigger.kt` |
| Tap actions (run another entity, do nothing) | `data/WidgetConfig.kt` (`ItemAction`), `widget/HassTilesWidget.kt`, `ui/EditItemDialog.kt` |
| Show only when (visibility conditions) | `data/Visibility.kt`, `ui/VisibilityEditor.kt`, `ha/ConnectionPlace.kt` |
| Token encryption (Android Keystore) | `data/TokenCipher.kt`, `data/Settings.kt` |

## Credits

- Look inspired by [Mushroom](https://github.com/piitaya/lovelace-mushroom) by Paul Bottein.
- Icons: [Material Design Icons](https://pictogrammers.com/library/mdi/) by Pictogrammers (Pictogrammers Free License; the font is Apache-2.0).
- Drag and drop: [Reorderable](https://github.com/Calvin-LL/Reorderable) by Calvin Liang (Apache-2.0).
- Charts: [Vico](https://github.com/patrykandpatrick/vico) by Patryk Goworowski and Patrick Michalik (Apache-2.0).

## License

MIT
