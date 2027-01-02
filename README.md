# Hass Tiles

**Live** Android home-screen widgets for [Home Assistant](https://www.home-assistant.io/): many entities in one widget, updated the moment something changes in your home. Website: [hasstiles.app](https://hasstiles.app/).

<p align="center">
  <a href="docs/showcase.md"><img src="fastlane/metadata/android/en-US/images/phoneScreenshots/1.png" width="200" alt="A Hass Tiles widget with chips and tiles"></a>
  <a href="docs/showcase.md"><img src="fastlane/metadata/android/en-US/images/phoneScreenshots/2.png" width="200" alt="Tiles that look like the apps around them, on a transparent background"></a>
  <a href="docs/showcase.md"><img src="fastlane/metadata/android/en-US/images/phoneScreenshots/5.png" width="200" alt="The thermostat control sheet"></a>
</p>

<p align="center"><a href="docs/showcase.md"><b>See all screenshots</b></a></p>

## What it does

**See your home without opening an app**

- One widget holds as many entities as you like, as tiles and as small chips above them. Put several widgets on your home screens, each with its own set.
- States are live while the screen is on: a light switched anywhere changes on the widget at once.
- What's on stands out in its color, an RGB light in its own.
- A **group** sums up a whole room in one tile: lights on, temperature, humidity. Or it shows one main entity, such as the garage door.

**Control it from there**

- Tap a tile's icon to switch a light, open the blinds, run a scene or press a button.
- Tap the tile for its controls: a thermostat dial, brightness and colors, blinds, fans, locks, alarms, media, robot vacuums and mowers, and a history graph for sensors.
- A tap can run another entity too: the garage door's sensor shows whether it's open, and a tap presses the button that opens it.
- Tap a group for its panel, where each row has a button for what you'd do next: play, open, lock, or turn the heating up a little.
- On the widget, a lock, a robot vacuum or a mower acts on one tap only if you set it to, alarms and thermostats never act on one, and anything that triggers something can ask first.

**Make it yours**

- Tiles shrink so that all of them fit. Show them with states, with names only, as round icons that look like the apps around them, or as bare icons.
- Turn the background off to let your wallpaper through. Colors follow Material You, in light and dark mode.
- Show an attribute instead of the state: a thermostat's target temperature, a player's volume.
- Use any `mdi:` icon and your own names, and drag things into order.
- [Save the settings](docs/guide.md#backup) of all your widgets to a file and load them on a new phone.
- [Let an AI agent](docs/guide.md#let-an-ai-agent-put-a-widget-together) put a widget together from what you tell it.
- Show a tile [only when it matters](#a-widget-that-fits-the-moment): the alarm once everyone has left, the vacuum while it cleans.

The app is in English and Czech. The [guide](docs/guide.md) goes through everything in detail.

## Install

- **GitHub Releases:** download the APK from [Releases](https://github.com/kopecmi8/hass-tiles/releases). For automatic updates, add `https://github.com/kopecmi8/hass-tiles` to [Obtainium](https://github.com/ImranR98/Obtainium).
- **Google Play (closed test):** Hass Tiles is in testing before its public release, and Google needs at least 12 testers for 14 days. To help:
  1. Join the [Hass Tiles testers](https://groups.google.com/g/hass-tiles-testers) group with the Google account you use on your phone.
  2. [Opt in to the test](https://play.google.com/apps/testing/io.github.kopecmi8.hasstiles) (**Become a tester**).
  3. Install it from [Google Play](https://play.google.com/store/apps/details?id=io.github.kopecmi8.hasstiles) and keep it for the 14 days.

  If you have the GitHub build installed and Play refuses to install, uninstall it first.
- F-Droid: on the way.

## Setup

Just curious? Open the app and tap **Try it without Home Assistant**: a made-up home inside the app lets you try the widget and everything on it.

1. **Create a separate user in Home Assistant** (recommended), so that the app can't change your Home Assistant: **Settings** → **People** → **Add person**, turn on **Allow login**, leave **Administrator** and **Local access only** off. With **Local access only** on, the widget would work only at home.
2. **Add the widget:** long-press the home screen → **Widgets** → **Hass Tiles**.
3. **Sign in**, preferably while you're at home: your Home Assistant's login page opens in the browser. Or paste a long-lived access token (profile → **Security**). Both addresses are optional:
   - **Home address:** left empty, the app uses `http://homeassistant.local:8123`. Enter yours if it differs, e.g. `http://192.168.1.10:8123`.
   - **Away address:** your Nabu Casa or own-domain URL (`https://`), so that the widget works when you're out. The app switches between the two by itself.
4. **Pick entities:** search by name, area or type, such as "kitchen lights", and drag them into order. Tap one to change its name, icon and what a tap does.

To change a widget later, open the Hass Tiles app and pick it under **Your widgets**. On Android 12 and newer you can also long-press the widget and choose **Reconfigure** or the pencil, if your launcher offers it.

## A widget that fits the moment

<p align="center">
  <a href="docs/conditions.md"><img src="docs/images/conditions-home.png" width="240" alt="A widget while somebody is home: lights, the TV and the heating"></a>
  <a href="docs/conditions.md"><img src="docs/images/conditions-away.png" width="240" alt="The same widget once everyone has left: the alarm, the front door, the open garage door and the vacuum"></a>
</p>

A tile, chip or group can show only while your conditions hold, and the others take its room. The two pictures are one widget, while somebody is home and once everyone has left. The [guide to conditions](docs/conditions.md) has examples to copy.

## Your access token

The app has no servers, no analytics and no accounts. Your token is encrypted with a key that never leaves your phone's Android Keystore, and it is sent only to your own Home Assistant. Before it sends the token to an `http://` home address, the app checks that your Home Assistant is the one answering there, and warns you when it can't tell.

[How the app handles your token](docs/access-token.md) has the details and what to check when the token is refused. See also the [privacy policy](PRIVACY.md) and [SECURITY.md](SECURITY.md), which says how to verify a download and report a problem.

## Contributing

Found a bug? Please [report it](https://github.com/kopecmi8/hass-tiles/issues/new?template=bug_report.yml). Have an idea? [Share it](https://github.com/kopecmi8/hass-tiles/issues/new?template=feature_request.yml). To build the app, open the repository in Android Studio and press **Run**; no Home Assistant is needed, there's a [fake one](tools/fake-ha/README.md) to try it against. [Development](docs/development.md) has the rest, with a map of the code.

## Credits

- Look inspired by [Mushroom](https://github.com/piitaya/lovelace-mushroom) by Paul Bottein.
- Icons: [Material Design Icons](https://pictogrammers.com/library/mdi/) by Pictogrammers (Pictogrammers Free License; the font is Apache-2.0).
- Drag and drop: [Reorderable](https://github.com/Calvin-LL/Reorderable) by Calvin Liang (Apache-2.0).
- Charts: [Vico](https://github.com/patrykandpatrick/vico) by Patryk Goworowski and Patrick Michalik (Apache-2.0).

## License

[MIT](LICENSE)

Hass Tiles is an independent community project, not affiliated with Home Assistant, Nabu Casa or the Open Home Foundation.
