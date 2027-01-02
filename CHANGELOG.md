# Changelog

## Unreleased

- **Try it without Home Assistant.** On the first screen, **Try it without Home Assistant** starts a demo: a made-up home inside the app, with lights, heating, covers, a vacuum, an alarm, sensors and their history. A widget you add shows a few of its things, and everything on it works, live updates too. Nothing is sent anywhere. Once you connect your Home Assistant, the demo's widgets start empty.
- **Pick a color.** A tile, a chip, a group or an entity in it can have a color of its own: tap it, then **Color**, and pick one of seven. It shows while the entity is on or active; what is off stays gray. It takes the place of red for a warning too, so a rain sensor can be blue, and its panel has it as well. **Automatic**, the default, is the color by the state as before.

## v0.10.0

- **Buttons in a group's panel.** The rows of a group have a button for what you would most likely do next: play or pause a player, start a vacuum or a mower or send it home, open or close a cover or a valve and stop it on the way, lock or unlock a door, activate a scene, run or stop a script. A thermostat has − and +, and shows the temperature you are setting under its name. With **Ask before triggering** on, it asks first, except to stop something or send it home. In an entity's settings in the group, **Button in the row** turns it off.
- **A backup of your widgets.** **Save a backup** in the app puts the settings of all your widgets into one file: tiles, chips, groups, names, icons, actions, conditions and looks. On another phone, or after reinstalling, add a widget and tap the icon at the top right of its settings to load one from the file. It is also a way to copy a widget. The file has no token and no server addresses.
- **Groups from version 0.6 and older.** If you had just the temperature or just the humidity hidden on a group's tile, it shows again: there is one switch for both, **Show sensor readings**. A sensor picked for the tile is now a chip in the group.
- **A long group closes smoothly.** The panel of a group about as tall as the screen jumped and stuck under the finger when you pulled it down to close it. Now it follows the finger. The group's name and its switch also stay in place while the chips and the rows scroll under them, and the last row is no longer cut off above the navigation bar. An entity's panel behaves the same.

## v0.9.3

- **A preview in the widget picker.** When you add the widget from the home screen, the list of widgets shows what it looks like: a made-up home with a few chips and tiles. On Android 12 and later it is in your phone's colors and language.
- **No stepping back to an old state.** A light switched while the app was fetching all states, which it does every 15 minutes, could go back to its old state on the widget until the next change. Now what came meanwhile stays.
- **Home and away right after a change of network.** When the phone left Wi-Fi just as the app was looking for Home Assistant, the home address could be taken as the one that works away, and conditions on being home were wrong for a while. Now the app looks again on the new network.
- **A widget's settings survive a part that can't be read.** One unreadable item used to leave the whole widget empty, and saving it then erased the rest. Now the other items stay, and what couldn't be read is kept aside.
- **Shorter waits while Home Assistant restarts.** A sensor's history and the areas in a widget's settings could wait 10 to 15 seconds for a Home Assistant that had already closed the connection. Now they go on at once.
- **A proxy that blocks live updates no longer blocks the app.** When a proxy in front of Home Assistant refused just the live connection with "401 Unauthorized", the app took the token for rejected and stopped working. Now the widgets refresh every 15 minutes and taps work, and the app goes on trying the live connection. Under **Live updates** it now says that the connection is blocked, whatever the proxy answers, instead of reconnecting forever. The line with its status is now called **Live connection**, as it says nothing about the server itself.
- **Small things in the app.** The first screen has the app's logo by its name, a home address that was verified has a green check mark, and a group's settings have just their own header, not the widget's above it.

## v0.9.2

- **Start a vacuum or a mower with one tap.** Its tile, icon or chip can now be set to **Toggles or runs it**: a tap starts it or lets it go on, and pauses it while it works, or stops it if it can't pause. Until you set it, a tap opens its controls as before. It can also ask before it starts, and a tap that runs another entity can run a robot.
- **Robot mower controls.** Tapping a robot mower's tile opened just its state. Now it has the commands the mower supports (start, pause, stop, return home) and its battery level. On the widget a mower has its own icon, in green while it is out mowing, paused or on its way back, and a chip shows its name, as a vacuum's does.
- **Robots that need help stand out.** A vacuum or a mower in an error is red on the widget; it was gray, as if it were in its dock. When Home Assistant refuses a command for one, the app says so. The battery level in their controls is now always their own and up to date.
- **Lock and unlock with one tap.** A lock's tile, icon or chip can now be set to **Toggles or runs it**, as a light's can, and a tap that runs another entity can run a lock. Until you set it, a tap on a lock opens its controls as before. With **Ask before triggering** on, it asks first. When Home Assistant refuses to lock or unlock, the app now says so.
- **Report a problem from the app.** **Report a problem** at the bottom of the app, under **About**, opens the form on GitHub in your browser with the versions of the app, Home Assistant and Android and your phone's model filled in. You see them there and can change them before you post it.
- **A keypad for the alarm's code.** When the alarm's code is a number, the app asks for it on a keypad with large round keys, like Home Assistant's, instead of the phone's keyboard. The eye shows what you have typed.
- **Humidifier controls.** Tapping a humidifier or a dehumidifier opened just its switch. Now it has a dial with the target humidity, with the humidity it measures and what it does inside, and the modes the device supports (auto, eco, sleep, ...). Under **What it shows**, its mode and what it is doing can be picked too. Without an icon of its own it gets a humidifier's instead of a bookmark.
- **A failed tap on the widget says so.** When Home Assistant is unavailable, or refuses to lock a door or start a mower, a tap on the widget now shows the same message as the entity's controls. Android hid it unless the app was open. The app needs no notification permission for it.

## v0.9.1

- **A name just for the list.** A widget's title in its settings is now its **Name**, and once you fill it in, **Show on the widget** below it can be turned off. The widget then has the name only under **Your widgets** in the app, instead of "Widget 71", and its tiles get the title's room. Widgets with a title keep showing it.
- **Chips without an icon.** A chip can be just its text, "Solar · 3.2 kW", so more of them fit on a line. Tap the entity, then its **Icon**, and pick **No icon**. It works for a group's chips too. A chip whose entity is missing in Home Assistant still shows the warning icon.
- **Clearer names of the looks.** **Tiles show** in a widget's settings is now **Show as**, and its choices say whether you get tiles or icons: **Icons with names** is the one that was "Just the icon with its name, like apps". What your widgets are set to stays.
- **Lines between icons.** With **Icons with names** or **Just icons**, thin lines now show where one ends and the next begins. They are a part of the widget's background, so with **Transparent background** on there are none.
- **Larger icons on large tiles.** With **Icons with names** or **Just icons**, the icons grow with their tiles, and so do those names. In one cell they are still as large as the apps around them. **Just icons** also fill more of their circles, as those with names do.
- **See-through tiles.** **Transparent background** in a widget's settings can now include the tiles: with **The widget and its tiles** the tiles, chips and the title look like tinted glass, light or dark by the phone's theme, with the icon, name and state on them. What is on has thicker glass in its color and a round icon in full color. It is offered when the widget shows tiles, as icons have none around them. Widgets with a transparent background stay as they are until you change it.
- **History of on/off sensors.** The details of a door, motion or another on/off sensor had just its state. Now they have a timeline of the last day, week or month, how many times and for how long the sensor was on, and a list of its changes.
- **Forms clear of the keyboard.** The server settings can be scrolled above the keyboard, the widget's and a group's settings no longer leave an empty strip above it, and with the phone on its side the icon picker stays clear of the camera and the navigation bar.
- **Entities load even when one of them is broken.** When an integration gives an entity data Home Assistant can't send, the list for adding entities ended with "HTTP 500". Now all the others load.

## v0.9.0

- **Sign in with Home Assistant.** Instead of creating a token by hand, tap **Sign in with Home Assistant**: your Home Assistant's own login page opens in the browser, and after the login the app is connected. The app doesn't see your password. It creates a token of its own, listed in your profile as "Hass Tiles", and deletes it when you sign in again. Pasting a token still works.
- **Alarm controls.** Tapping an alarm's tile opened just its state. Now it has the modes the alarm supports (home, away, night, vacation, custom) and disarming. When the alarm wants a code, the app asks for it and doesn't store it; with a default code set in Home Assistant it doesn't ask. While the alarm is arming, waiting for the code or going off, there is one large button to disarm it. If Home Assistant refuses, for example because of a wrong code, the app says so.
- **A plus on a new widget.** For a day after you add a widget, the empty place beside its last tile has a plus that opens the widget's settings, so you can go on adding entities. Then it goes, so that it doesn't get in the way of taps. Widgets you already have don't show it.

## v0.8.1

- **Widgets keep up with changes.** After many changes within an hour a widget could keep old states for a while, such as how many of a group's lights are on, although live updates were running: Android had stopped the background job that drew it. On Android 16 and later, which limit such jobs also during live updates, widgets are now drawn without one.
- **Filters when adding entities.** Tap the search in the widget's and a group's settings and pick an area, a type (lights, scenes, sensors, ...) or both, and the list shows only those. Adding an entity, the cross or Back closes the search, and the next one starts with the same filters, so you can add several from one room; the crossed-out funnel takes them off. **No area** finds what isn't in any.
- **An attribute instead of the state.** A tile, chip or an entity in a group's panel can show its attributes, alone or with the state ("Heating · 21 °C"): a thermostat's target temperature, a player's volume, a vacuum's battery. Pick **Custom** in the entity's settings under **What it shows** and tick them, as many as you like, from a list with each one's value now. A chip then shows the value instead of the name.
- **Names on chips.** A sensor's chip shows the name you give it in front of its reading, "Solar · 3.2 kW", so you can tell similar sensors apart. Set it as **Name** in the entity's settings; without one the chip shows just the reading, as before.
- **More chips on a line.** Chips have less empty room inside, and the widget measures their text instead of guessing its width, so four short readings fit side by side on a widget as wide as the screen. A nearly full line of chips ends in line with the tiles below. With larger text set on the phone, chips move to another line instead of being cut off.

## v0.8.0

- **All tiles in view.** A widget's tiles get smaller so that all of them show at once instead of scrolling: three of them fit a 4x1 widget with their names and states. With more tiles, or larger text set on the phone, the state goes first, then the name, down to just an icon on its circle, where a tap does what the icon does; sensors keep their reading, there on a badge over the circle. Tiles too narrow for a state have a longer name in its place. Only tiles that wouldn't fit even so scroll. This changes widgets that scrolled before.
- **Tiles show** in a widget's settings says how much stays on them: the icon, the name and the state, the icon and the name, just the icon with its name like an app, or just the icon. What you pick isn't left out, and the widget scrolls when there is no room for it. **Automatic** is the default.
- **Transparent background.** A switch in a widget's settings takes its background away, so the wallpaper shows between the tiles. The tiles, chips and the title keep a fill of their own, so they stay readable over any wallpaper. It is off by default.
- **Tiles like app icons.** Set **Tiles show** to just the icon with its name, and the widget's tiles look like the apps around them: a round icon, colored when it is on, with the name below it, and a sensor's reading on a badge. A tap does what the icon does. It goes best with a transparent background, where one tile in one cell passes for an app.
- A widget can be made one cell wide, and its tiles then show the icon with the name below it, sensors with their reading too. Lower tiles there are just icons. Pick what **Tiles show** to have the states there, or keep the names.
- **Search by area and type.** Wherever you pick an entity, the search also knows its Home Assistant area and what it is, in English and Czech: "kitchen lights" or "obývák světla" finds the lights there whatever they are called. Entities with the words in their name come first.
- An entity of a part of a device (Home Assistant 2026.9 and later) that has no area of its own is now in the whole device's area, also when a group is filled in from an area.

## v0.7.0

- **A group's main entity.** Pick the entity a group stands for, such as the garage door, the main light or the motion sensor: the group's tile shows its state and color, with its icon unless the group has one, and a tap on the icon switches or runs it, if it can be. It needn't be in the group, so a helper made in Home Assistant, like "any window open", works too. Without one the tile sums the group up as before.
- The icon of a group's tile can run any entity, not only a scene or script, and the group's switch can include fans, humidifiers and toggle helpers (off until you turn them on for the entity). For a garage door, switch, button, scene or script that isn't in the group, the icon can be set to ask first; the question names what is about to run.
- What tapping a group's tile does is picked in a dialog in the group's settings, like what tapping its icon does.
- **Chips in groups.** An entity in a group can be a chip at the top of the group's panel instead of a row, with the same **Chip** button as on the widget: the CO₂, the power used, an open window, or a scene to run. A tap on a sensor's chip opens its details with the history. The readings of a group's chips show on its tile too.
- In a group's settings one switch says whether its tile on the widget shows sensor readings: the temperature, the humidity and what its chips read; the chips in the group's panel don't depend on it. For a sensor of your choice, add it to the group and turn on **Chip**. A sensor you picked there before is such a chip when you open the group's settings.
- **Thermostats show °C or °F.** The temperature of a thermostat, on its tile, on a group's and in its controls, had only a ° sign. Now it has the unit set in Home Assistant, like sensors do.
- **Less work for the phone with sensors that change often.** An entity that changes every second or more often, such as a power meter, made the launcher redraw the widget twice for each change, and at about four changes a second the widget stopped following them. Now the first change shows right away and further ones at most once a second, each drawn once. Changes you can't see on the widget don't redraw it.

## v0.6.1

- **Live updates are back sooner after Home Assistant restarts.** The app could take up to a minute to notice that Home Assistant had ended the connection, and until then said it was connected while the widgets kept old states. Now it notices at once, and reconnects within about ten seconds of Home Assistant being back.
- **The eye says whether an item shows now.** In the widget's and a group's settings, the eye of a tile, chip, group or entity with conditions is crossed out while they don't hold and the item is hidden, and follows the states live. It is still red when a condition uses an entity missing from Home Assistant.

## v0.6.0

- **Show only when.** A tile, chip, group or an entity in a group's panel can show only while conditions hold, and the rest of the widget takes its room. A condition looks at an entity's state or attribute (someone is home, the alarm is not disarmed, the sun is down), or at whether the app reaches Home Assistant at its home or away address. For a time of day or "any of", show by a helper made in Home Assistant. An eye marks such items in the widget's settings. See the [guide with examples](https://github.com/kopecmi8/hass-tiles/blob/main/docs/conditions.md).
- **All entities can be picked.** The list for adding entities to a widget or a group ended after the first 150, so in a larger Home Assistant most sensors could only be found by searching. Now it goes on to the last one, and a button takes you back to the top.
- **Entities missing from Home Assistant are marked.** A tile, chip or an entity in a group's panel whose entity was deleted in Home Assistant, or got another ID, says **Not in Home Assistant** instead of "Loading…" forever. The widget's settings mark it too, along with conditions and tap actions that use such an entity; a condition on one is ignored, so its tile shows, and the eye of an item with such a condition is red.

## v0.5.2

- **Save saves at once.** On a widget that is already on the home screen, **Save** in the settings of an entity, a group or an entity in a group now saves right away; no second Save in the widget's settings is needed. For something you have just added the button says **Done**: saving the widget, or the group, is what adds it.
- Leaving the widget's or a group's settings with unsaved changes asks before discarding them instead of losing them silently. The widget's settings have a back arrow.
- **All chips are in the widget.** Chips that didn't fit in three lines used to be left out silently. Now they all show: a tall widget keeps them above the tiles, and where they would leave no room for a row of tiles, the chips scroll together with the tiles.
- **A wrong home address is no longer shown as verified.** An `http://` home address that doesn't answer when you save it isn't used until you save the settings again where it works, so the token can't go to another device with that address on a stranger's Wi-Fi. A mistyped IP address is reported instead of being replaced silently by the Home Assistant found on the network, and an address with another port than the one Home Assistant announces is used with that port.
- **No pasting the token again at home.** When the app was set up away from home, saving the settings at home now asks whether you are at home and uses the saved token, instead of wanting it pasted again. A new token isn't sent to a home address that never worked without asking either.
- After you save the server settings, the widgets load the current states right away, also with live updates turned off.
- When a new home or away address doesn't answer but the other one does, the app asks whether it is right before saving it. For the home one it offers the address of a Home Assistant found on the network.
- An empty home address in the server form shows the default one, `http://homeassistant.local:8123`, without tapping the field.
- **No pointless connecting away from home.** With only a home address set, the app kept trying to connect on mobile data too. It now waits until the phone changes network, and its settings say so. A home address inside your network, such as `192.168.1.10`, or a Tailscale one (`100.64.0.0/10`), is no longer tried over mobile data without a VPN.
- **The widget shows when it's offline.** When Home Assistant can't be reached, the tiles keep their last known states but lose their color, and the title row, or a small icon in the corner of a widget without a title, says so. A tap that can't reach Home Assistant now tells you instead of the tile just flipping back.

## v0.5.1

- **"Token rejected" only away from home, explained.** When a widget works at home but not elsewhere, the usual cause is the token's user having **Local access only** turned on in Home Assistant. The app now says so, and the server form and the README warn about it where they recommend a separate user.
- **An address that redirects is named as the problem.** If your Home Assistant address leads to another one (another host or port, or from `http` to `https`), the app used to say the token was rejected or show an error number. It now says where the address leads, and never sends the token there.
- Switching between Wi-Fi and mobile data starts with fresh connections, so nothing keeps going over the previous network.

## v0.5.0

- **A tap can run another entity.** What a tile shows and what tapping it does can now differ: a garage door's sensor shows whether the door is open, and tapping the tile, or its icon, presses the button or runs the script that opens it. Pick any script, button, scene, switch or other entity with a one-tap action in the entity's settings; asking before triggering works for it too. Tapping a tile can also do nothing. The same works for the entities in a group's panel: their row and icon.
- **Clearer entity settings.** An entity's settings are split into **Look** (name, icon) and **Actions** (what tapping the tile and its icon does, and asking first), with drop-downs instead of long lists of options. The entity a tap runs is picked right under the choice it belongs to.

## v0.4.0

- **Pick icons from a grid.** The icon of an entity or a group is picked from every Material Design Icon instead of typing its name: search by name, by alias or by everyday Czech or English words, with suggestions for the entity's kind or the group's name. A group filled in from a Home Assistant area shows the area's icon by default.
- **Ask before triggering.** An entity that triggers something (a garage door, lock, switch, button, scene or script) can be set to ask for confirmation first, on the widget and in the panels. It's off by default, and stopping a cover or valve never asks.
- **A Press button for buttons.** `input_button` and `button` entities in a group's panel have a **Press** button where lights have their switch. A button that was never pressed now presses when tapped instead of opening the Home Assistant app.
- **Rooms are now groups.** What the app called a room is now a group, since it can hold any entities you pick. Saved widgets stay as they are.

## v0.3.2

- **Vacuum: clean by area.** A vacuum that supports Home Assistant's clean by area (HA 2026.3 or later, e.g. Roborock, Ecovacs, Matter, Valetudo) shows its areas in its controls: pick one or more and tap **Clean selected**. The vacuum's segments have to be matched to areas once in its Home Assistant settings.
- **Room settings are no longer lost.** Editing a room from its panel (the pencil) while the widget's settings were open in the app could be overwritten when those settings were saved. Saving now keeps changes made elsewhere, and open settings show them straight away.
- Saving a room saves it at once, and unsaved changes in the widget's settings survive rotating the phone.

## v0.3.1

- **Room tile settings**: choose the temperature and humidity sensor the tile shows (automatic, any sensor from Home Assistant, or none) and whether it counts the lights that are on. The room's icon can switch its lights, run a scene or script, or do nothing, and tapping the tile can open the room or do the same as the icon. Filling a room in from an area takes the area's temperature and humidity sensors.
- **The room's switch**: choose which lights and switches it turns on and off, e.g. only the ceiling light, or also a plug that powers a lamp. Lights are on it by default, switches aren't.
- **Each entity in a room** gets its own name, icon and tap action, like the widget's tiles. Without a name of its own, the room's name is left out ("Kitchen Lights" in the Kitchen shows as "Lights").
- A pencil in the room's panel opens its settings straight away.

## v0.3.0

- **Rooms**: one tile sums up several entities, like a room in Home Assistant. It shows how many lights are on, the temperature and the humidity, and is lit, in a light's color, while one of its lights is on. Tapping it opens just the room's devices, each with its switch and its usual controls; tapping its icon turns the room's lights off, or all of them on.
- **Add a room** in the widget settings: pick a name, an icon and the entities, or fill the room in from a Home Assistant area with one tap. Drag the entities into the order the room shows them in.

## v0.2.6

- A revoked or deleted token is now plain to see: the widget says so and opens the server settings, and the app explains how to make a new one. The app stops sending a rejected token, so Home Assistant doesn't ban the phone's address for failed logins; **Try again** makes one attempt.
- Home addresses by name, like `http://homeassistant:8123` or ones ending in `.home.arpa`, `.lan` or `.fritz.box`, are now checked over the network before the token goes there, like IP addresses already were. If you saved such an address before, save the server settings once more while at home.
- A tap on the widget never sends the command twice when Home Assistant answers slowly, and a slow answer no longer makes Android report that Hass Tiles isn't responding.
- On older and narrower launchers (Android 8 to 11, Huawei and others) a new widget is 4×2 and a wider one shows its tiles in two columns.

## v0.2.5

- Safer token entry:
  - changing the home or away address asks for the token again, so a saved token can't be sent to a new server;
  - a pasted token is removed from the clipboard, and the settings screen can't be captured in screenshots;
  - a warning when an `http://` home address couldn't be checked to be your Home Assistant;
  - the setup recommends a token of a separate user without admin rights.
- Android 8 to 11: the widget, tiles and chips have rounded corners, text stays readable after switching to dark mode, and Android 8 no longer shows an extra "running in the background" notification.
- Searching for an entity by its id (`light.kitchen`) finds it, first in the list.
- Releases carry a build provenance attestation: `gh attestation verify hass-tiles-v0.2.5.apk -R kopecmi8/hass-tiles` checks that the APK was built from this repository. See [SECURITY.md](https://github.com/kopecmi8/hass-tiles/blob/main/SECURITY.md).

## v0.2.4

- **About** in the app: the version, the privacy policy and a link to the source code.
- Builds need no network any more: the Material Design Icons font is part of the source code, ready for F-Droid.
- Releases also build an Android App Bundle for Google Play.

## v0.2.3

- Valves (water, gas, heating zones) on the widget: their own icon and color, the state with the position if the valve reports one, and a tap on the icon opens or closes them.
- Valves in the control sheet, like Home Assistant's valve dialog: the state in a big circle, a position slider and open / stop / close as far as the valve supports them. Opening an open valve or closing a closed one is off.
- The three buttons for covers and valves fit their labels.

## v0.2.2

- History graph for sensors with a number (temperature, humidity, power, ...) in the control sheet: the last 24 hours, 7 days or 30 days, like the graph in Home Assistant. Touch the graph to see the value and time; below it are the minimum, average and maximum for the period.
- Longer periods use Home Assistant's long-term statistics (hourly averages), so they load quickly; sensors without statistics fall back to their recorded history.

## v0.2.1

- Robot vacuums in the control sheet, modeled on Home Assistant's vacuum dialog: the status with the battery level, the commands the vacuum supports (start / pause / resume, stop, return home, locate, spot clean) and its fan speeds. Commands that make no sense right now are off, such as return home while docked or stop while paused.
- A paused vacuum shows in color, on the widget too: it's out of its dock, partway through cleaning.

## v0.2.0

**Tapping a tile now opens its controls.** The quick action (toggle, run, press) moved to the tile's icon. If you'd rather keep the whole tile as a toggle, open the widget's settings, tap the entity and choose **Toggles or runs it** under **When tapped**. Chips work as before.

- Control sheet over the home screen, for the things a widget can't do with a tap:
  - thermostats: a dial to drag, − / + buttons, current temperature and what it's doing (heating, idle, ...), and the HVAC modes;
  - lights: brightness, color temperature and eight colors, as far as the light supports them;
  - fans: speed; covers: position and open / stop / close; locks: lock and unlock;
  - scenes, scripts and buttons: run or press; media players: previous, play / pause, next and volume.
- The sheet follows live changes while it's open, and a switch in its header turns the entity on and off.
- **Open in Home Assistant** opens the entity's details in the Home Assistant app, not just its dashboard.
- Per entity: tapping the tile opens the controls (default) or does the quick action.
- Thermostats, locks and other entities without a quick action open the controls instead of the Home Assistant app.

## v0.1.1

**After updating:** open the app and save the server settings once while you're at home, so it can find your Home Assistant on the network. Until then, the default `homeassistant.local` isn't tried and the widget connects through the away address; a home address you typed in yourself works as before.

- Security: the token is sent to a plain-http home address only when the Home Assistant instance found at setup (by its mDNS uuid) is on the current network, at the address it announces. On foreign Wi-Fi and mobile data the home address is no longer tried, and `homeassistant.local` is never tried blind.
- Security: the away address defaults to `https://`, the form warns about `http://`, and https addresses are never followed to http.
- Tiles fill the widget's whole height, with no empty strip below a few tiles.
- Low tiles (a title above, two rows in a small widget) get a smaller icon and tighter padding, so the state under the name is no longer cut off.
- Chips show the name for things you switch (the tint says whether they're on) and the reading for sensors, and wrap onto up to three lines instead of squeezing into one.
- Reorder a widget's entities by dragging: grab the handle, or hold a row. The arrow buttons are gone, which leaves names more room; TalkBack offers move up / down as actions.
- Entity search: things you control (lights, switches, covers, scenes, ...) come first, config and diagnostic entities last; words match in any order; entities already on the widget are shown with a check mark (tap to remove); results stay above the keyboard; a message when nothing matches.

## v0.1.0

First release.

- Widgets with any number of Home Assistant entities, as tiles or compact chips, styled after Mushroom cards.
- Live updates over the WebSocket API while the screen is on; refresh every 15 minutes otherwise.
- Tap to toggle lights, switches and fans, run scenes and scripts, press buttons.
- Tiles size themselves to the widget; tall ones switch to a big-icon layout.
- Entities that are on get a tile tinted in their color.
- Home and away address with automatic switching; the home address defaults to `homeassistant.local`.
- Own names and `mdi:` icons per entity; Material You colors, light and dark mode; English and Czech.
