# Using Hass Tiles

Back to the [README](../README.md) · [All screenshots](showcase.md) · [Guide to conditions](conditions.md)

## The demo

**Try it without Home Assistant**, below the server's settings in an app that isn't connected yet, starts a demo with a made-up home. It lives inside the app, so nothing is sent anywhere and it works offline too. A widget you add shows a few things from it; change it and add others as you would with your own. The garage's alarm wants the code 1234.

What you do in the demo lasts until Android ends the app; then the home is as it was at first. To end the demo, tap **Connect Home Assistant** in the app. Once you are connected, the widgets the demo filled start empty. Widgets you had set up before stay as they were.

## Tiles and chips

A **tile** has a round colored icon, a name and a state. A **chip** is smaller and sits in the rows above the tiles: it shows the name of a light or a switch, and the reading of a sensor, after its name if you give it one in its settings ("Solar · 3.2 kW"). Turn on **Chip** at an entity to make it one. To save more room, a chip can do without its icon: tap the entity, then **Icon**, and pick **No icon**.

Entities that are on (a light shining, a door open) get a tile tinted in their color, RGB lights in the light's own.

To change a widget, open the Hass Tiles app and pick it under **Your widgets**. On Android 12 and newer you can also long-press the widget and choose **Reconfigure** or the pencil, if your launcher offers it. A tap on the widget's title opens its settings too, and so does the plus beside the last tile, which a new widget has for a day when the last row isn't full. There you can:

- add entities: things you control (lights, switches, covers, scenes, ...) come first in the list. The search takes words in any order and knows areas and types too: "kitchen lights". Tap it for filters by area and type, which it keeps for the next search,
- set the order: drag an entity by its handle, or hold its row,
- tap an entity to rename it, pick another icon (any `mdi:` one, found by its name or by everyday words in English or Czech) or [color](#color), choose [what it shows](#what-it-shows) and what a tap does, or show it [only when conditions hold](conditions.md).

## How a widget looks

A widget's **Name** is its title, and what it is called under **Your widgets**. To have it just there, turn off **Show on the widget** below it, which is there once the name is filled in.

Tiles fill the widget, and get smaller until all of them fit. When there isn't room for everything, the state goes first, then the name, down to just an icon. Only when even icons wouldn't fit does the widget scroll. Chips that take up most of the widget scroll together with the tiles. A widget can be as small as one cell.

**Show as** in the widget's settings decides it for you:

| | |
| --- | --- |
| **Automatic** | as much as the widget's size allows |
| **Tiles with icon, name and state** or **Tiles with icon and name** | these are never left out; the widget scrolls when there's no room |
| **Icons with names** | round icons with no tiles around them; with a transparent background they look like the apps around them |
| **Just icons** | the most entities in the least space |

On a widget with a background, lines divide the icons. A tap on one does what is set for the icon. Sensors always show their reading.

**Transparent background** lets the wallpaper show through:

| | |
| --- | --- |
| **Just the widget** | the wallpaper shows between the tiles; tiles, chips and the title keep a fill of their own |
| **The widget and its tiles** (not with icons, which have none) | they look like tinted glass, light or dark by the phone's theme; what is on has thicker glass in its color and a round icon in full color |

Text stays readable over any wallpaper with both.

## Color

Everything has a color by its kind and state, as in Home Assistant. To tell things apart at a glance, say three plugs that are all blue, tap the entity, then **Color**, and pick another. It works for tiles, chips, groups and the entities in them.

The color shows while the entity is on or active. What is off or unavailable stays gray, so you still see what is on. The color you pick is there whatever the state, so a rain sensor can be blue instead of red, but a lock no longer turns from green to red when it is unlocked. The entity's controls and history have it too. **Automatic** gives the entity its usual color back.

A group with a main entity has the color like that entity. Any other has it while a light in it, or something else its switch controls, is on.

## What it shows

A tile, a chip or an entity in a group's panel can show its attributes instead of its state, or with it: a thermostat's target temperature ("Heating · 21 °C"), a player's volume, a vacuum's battery. Pick **Custom** under **What it shows** in the entity's settings and tick what you want, as many as you like: they show in the order you tick them, and the list has each one's value now. **Default** is what the app shows by itself, such as a light's brightness with its state; **State** is the state alone. A chip then shows the value instead of the name, or after the name you gave it.

An attribute without a value now, like the brightness of a light that is off, leaves the state there. The icon, the color and the taps go by the state as before. Known attributes get their unit; for another unit, rounding or a text of your own, make a template sensor in Home Assistant and show that.

## What a tap does

| Tap on | Does |
| --- | --- |
| a tile | opens its controls over the home screen |
| a tile's icon | toggles lights, switches and fans, opens or closes covers and valves, plays or pauses media, runs scenes and scripts, presses buttons |
| a chip | the same as an icon |

You can change this for each entity: the whole tile can toggle or run, do nothing, or it or its icon can **run another entity**. A garage door's sensor then shows whether the door is open, and a tap presses the button or runs the script that opens it.

A lock opens its controls wherever you tap it, so an accidental tap can't unlock a door. Only its button in a group's panel does it at once, unless it is set to ask first. To lock and unlock it with one tap, pick **Toggles or runs it** for its tile, icon or chip. On a group's tile that stands for the lock, pick **Runs another entity** and the lock for the icon. A lock that wants a code can't be unlocked from the app. Alarms and thermostats have no one-tap action.

Robot vacuums and mowers work the same way: a tap opens their controls until you pick **Toggles or runs it**. Then a tap starts the robot or lets it go on, and pauses it while it works, or stops it if it can't pause. On its way home, or when it is stuck, a tap opens its controls.

Anything that triggers something, like a garage door, a lock, a robot or a button, can be set to **ask before it does**. Pausing or stopping a robot or sending it home never asks. Turn that on for a garage door that is a cover: otherwise a tap on its icon opens it right away.

## Controls

- **Thermostats:** a dial with the target temperature, and modes.
- **Humidifiers and dehumidifiers:** a dial with the target humidity, and modes.
- **Lights:** brightness, color temperature and colors.
- **Covers and valves:** open, close and position.
- **Fans:** speed. **Locks:** lock and unlock. **Alarms:** the modes your alarm has and disarming, with its code if it wants one. **Media:** buttons and volume.
- **Robot vacuums:** start, pause, return home, fan speed, cleaning chosen areas, and the battery level. **Robot mowers:** start, pause, return home, and the battery level.
- **Sensors:** a history graph of the last day, week or month. For a door, motion and other on/off sensors a timeline instead, with how many times and for how long, and a list of the changes.

**Open in Home Assistant** goes straight to the entity's details in the Home Assistant app.

## Groups

**Add a group of entities** puts one tile on the widget for several entities. Pick them yourself, or fill the group in from a Home Assistant area and change it as you like.

- **The tile** sums the group up: how many lights are on, the temperature, the humidity, and any sensor you make a chip. Or pick a **main entity** it stands for, such as the lock or the garage door.
- **A tap on the tile** opens a panel with the group's chips and entities. Lights have their switch there, and players, vacuums, mowers, covers, valves, locks, scenes, scripts and buttons a button for what you would do next, and thermostats − and +, which show the temperature you are setting under the name (**Button in the row** in the entity's settings turns it off), and each entity can have its own tap action.
- **A tap on the icon** switches the group's lights, or the main entity.

## Show only when

A tile, a chip, a group or an entity in a group's panel can show only while your conditions hold. See the [guide to conditions](conditions.md).

## Home and away

With both addresses set, the app tries the home address first on your home Wi-Fi and the away one elsewhere, and switches when the phone changes network. How it makes sure that your token goes only to your Home Assistant is in [Your access token](access-token.md).

## Backup

**Save a backup**, in the app below your widgets, puts the settings of all your widgets into one file, in a place you pick. Keep it somewhere that outlives the phone: uninstalling the app deletes its settings.

To load it, on another phone or after reinstalling:

1. Connect the app to Home Assistant and add a widget to the home screen.
2. In the widget's settings, tap the **Load from a backup** icon at the top right and pick the file.
3. Pick which of the widgets in it this one should be, look it over and tap **Save**.

Do the same for each widget. It works for a widget you already have too, and replaces everything in it, so it is also a way to copy a widget.

The file has no access token and no server addresses, but it does have the names and IDs of your entities. It can be loaded in later versions of the app. An older version loads what it knows.

## Let an AI agent put a widget together

Instead of picking entities one by one, you can tell an AI agent what you want: "a widget for the living room with the lights, heating and TV". The skill [hass-tiles-widget](../skills/hass-tiles-widget/SKILL.md) teaches it the format of the backup file. It writes one, and you [load it](#backup) like any other. Needs version 0.10.0 or newer.

1. Give the agent the skill. In Claude, add the `hass-tiles-widget` folder as a skill; elsewhere, attach `SKILL.md` to the conversation or paste it.
2. Say what the widget is for. An agent connected to your Home Assistant, for example through an MCP server, finds the entities itself. Otherwise it gives you a template to paste in **Developer tools** → **Template**, and you send it the result.
3. Get the file to your phone and load it in a widget's settings. Look it over before you tap **Save**.

The app itself sends nothing to the agent. But the agent you choose sees the names, IDs and states of the entities you show it. It needs no access token from you in the conversation.

## Live updates

While the screen is on, the app keeps a WebSocket open to Home Assistant. It disconnects when the screen turns off, and refreshes the states every 15 minutes.

If the app says that the live connection is blocked, Home Assistant answers but something in front of it, usually a reverse proxy, doesn't pass WebSockets on. Turn on WebSocket support in the proxy. Until then the widgets refresh every 15 minutes and when tapped.

Android only lets an app keep a connection open in a *foreground service*. Hass Tiles doesn't ask for permission to post notifications, so on Android 13 and newer the service shows no notification: Android lists it under **Active apps** at the bottom of Quick Settings, where you can also stop it. On Android 12 and older it shows a silent notification at the bottom of the shade; to hide it, long-press it → turn off **Live updates** notifications. Either way live updates keep working, and you can turn them off in the app.

## Not in Home Assistant

An entity that was deleted in Home Assistant, or got another ID, says **Not in Home Assistant** on the widget. The widget's settings mark it wherever it is used, conditions included; a condition on it is ignored.
