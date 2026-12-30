# Hass Tiles in pictures

Live Android home-screen widgets for Home Assistant: many entities in one widget. Back to the [README](../README.md).

<p align="center">
  <a href="../fastlane/metadata/android/en-US/images/phoneScreenshots/1.png"><img src="../fastlane/metadata/android/en-US/images/phoneScreenshots/1.png" width="270" alt="Your home at a glance: a widget with chips and ten tiles, updated live"></a>
  <a href="../fastlane/metadata/android/en-US/images/phoneScreenshots/2.png"><img src="../fastlane/metadata/android/en-US/images/phoneScreenshots/2.png" width="270" alt="Tiles like your apps: round icons with names among real apps"></a>
  <a href="../fastlane/metadata/android/en-US/images/phoneScreenshots/3.png"><img src="../fastlane/metadata/android/en-US/images/phoneScreenshots/3.png" width="270" alt="Your wallpaper shows through: a widget with a transparent background"></a>
</p>

**Your home at a glance.** Many entities in one widget: compact chips on top, tiles with a round colored icon below. While the screen is on, a WebSocket to Home Assistant keeps every tile up to date.

**Tiles like your apps.** Set **Show as** to **Icons with names**, and they look like the apps around them: a round icon, colored when it's on, with the name below it. A sensor has its reading on a badge, and a tap switches the light or runs the scene.

**Your wallpaper shows through.** One switch takes the widget's background away. Tiles, chips and the title keep a fill of their own, so they stay readable over any wallpaper.

<p align="center">
  <a href="../fastlane/metadata/android/en-US/images/phoneScreenshots/4.png"><img src="../fastlane/metadata/android/en-US/images/phoneScreenshots/4.png" width="270" alt="Every tile fits: three widgets of different sizes with all of their tiles in view"></a>
  <a href="images/settings-tiles-show.png"><img src="images/settings-tiles-show.png" width="270" alt="What the widget shows: automatic, tiles with the state, tiles with the name, icons with names, or just icons"></a>
</p>

**Every tile fits.** Tiles get smaller so that all of them are in view: first the state goes, then the name, down to just an icon. A widget can be a single row, or one cell wide.

**You pick what stays.** By default the widget's size decides what its tiles show. Pick the state, the name or just the icon yourself, and it isn't left out.

<p align="center">
  <a href="../fastlane/metadata/android/en-US/images/phoneScreenshots/5.png"><img src="../fastlane/metadata/android/en-US/images/phoneScreenshots/5.png" width="270" alt="Controls in one tap: the thermostat dial with modes"></a>
  <a href="../fastlane/metadata/android/en-US/images/phoneScreenshots/6.png"><img src="../fastlane/metadata/android/en-US/images/phoneScreenshots/6.png" width="270" alt="Lights in their own color: brightness and colors from the widget"></a>
  <a href="images/vacuum.png"><img src="images/vacuum.png" width="270" alt="Vacuums and more: start, pause, return home and fan speed for a robot vacuum"></a>
</p>

**Controls in one tap.** Tap a tile and its controls open over the home screen: a thermostat dial with modes, brightness and colors for lights, cover and valve position, locks, media, fans.

**Lights in their own color.** A light that's on tints its tile in its own color, and its sheet sets brightness, color temperature and colors.

**Vacuums and more.** Robot vacuums get start, pause, return home and fan speed with the battery level, and cleaning chosen areas where Home Assistant supports it, showing only the commands your device supports.

<p align="center">
  <a href="../fastlane/metadata/android/en-US/images/phoneScreenshots/7.png"><img src="../fastlane/metadata/android/en-US/images/phoneScreenshots/7.png" width="270" alt="Groups on your widget: group tiles with how many lights are on"></a>
  <a href="images/group-panel.png"><img src="images/group-panel.png" width="270" alt="A group's panel with its lights and other devices"></a>
  <a href="../fastlane/metadata/android/en-US/images/phoneScreenshots/8.png"><img src="../fastlane/metadata/android/en-US/images/phoneScreenshots/8.png" width="270" alt="Sensor history: a temperature graph of the last 7 days"></a>
</p>

**Groups on your widget.** A group tile sums up the entities you pick: how many lights are on, the temperature and the humidity. Tap it for the group's devices, where buttons have a **Press** button, or tap its icon to switch its lights. Fill a group in from a Home Assistant area, then change it as you like.

**Sensor history.** Sensors show a graph of the last 24 hours, 7 days or 30 days, from Home Assistant's history and long-term statistics.

<p align="center">
  <a href="images/garden-dark.png"><img src="images/garden-dark.png" width="270" alt="As many widgets as you like: a garden widget with valves and lights in dark mode"></a>
  <a href="images/settings.png"><img src="images/settings.png" width="270" alt="Your entities, your way: the widget settings with search, names, icons and drag to reorder"></a>
</p>

**As many widgets as you like.** Put several widgets on your home screens, each with its own entities. Material You colors follow your wallpaper, in light and dark mode.

**Your entities, your way.** Search for entities, rename them, pick any `mdi:` icon from a searchable grid, choose what a tap does and drag them into order. What a tile shows and what a tap does can differ: a garage door's sensor shows whether the door is open, and a tap presses the button that opens it. A garage door, a lock or a button can ask before it does anything, so a stray tap opens nothing.

<p align="center">
  <a href="images/conditions-home.png"><img src="images/conditions-home.png" width="270" alt="A widget while somebody is home: lights, the TV and the heating"></a>
  <a href="images/conditions-away.png"><img src="images/conditions-away.png" width="270" alt="The same widget once everyone has left: the alarm, the front door, the open garage door and the vacuum"></a>
</p>

**A widget that fits the moment.** A tile, chip or group can show only when it matters, and the others take its room: the lights and the TV while somebody is home, the alarm and the open garage door once everyone has left. See the [guide to conditions](conditions.md).

---

The screenshots show the app connected to Home Assistant's demo integration or a made-up home, not a real one.

[Install Hass Tiles](../README.md#install) · [Setup](../README.md#setup) · [Guide](guide.md) · [Conditions](conditions.md) · [Privacy policy](../PRIVACY.md)
