---
name: hass-tiles-widget
description: Put together a Hass Tiles home screen widget (Android, Home Assistant) from a conversation, as a backup file the app loads.
---

# Hass Tiles widget

Hass Tiles is an Android widget for Home Assistant. It loads a widget's settings from a JSON file, its own backup format. You talk with the user about what they want on the widget, write that file and check it. The user loads it in the app. Needs Hass Tiles 0.10.0 or newer.

## Steps

1. **Find out what the widget is for**: a room, heating, leaving home, one person. If the request already says it, don't ask; make a first version and change it afterwards.
2. **Get the real entities.** Never guess an entity ID.
   - With access to Home Assistant (an MCP server or its API), list the area's entities and search by name too: scripts, scenes and helpers often have no area. Read all pages of a long list. Only read. Nothing here needs a service call.
   - Without it, ask the user to open **Developer tools → Template** in Home Assistant, paste this and send you the result:
     ```jinja
     {% for s in states if s.domain in ['light','switch','climate','cover','lock','media_player','fan','vacuum','lawn_mower','humidifier','valve','alarm_control_panel','sensor','binary_sensor','scene','script','button','input_button','input_boolean','person','weather'] %}
     {{ s.entity_id }} | {{ s.name }} | {{ area_name(s.entity_id) or '' }} | {{ s.state }}{% endfor %}
     ```
3. **Choose.** See "What makes a good widget". Look at the current states: leave out what is `unavailable`, and when two sensors measure the same thing, take the one that updated recently.
4. **Write the file** `hass-tiles-<topic>.json`.
5. **Check it** with the script below. The app skips what it doesn't understand without a word, so a typo means a missing setting, not an error.
6. **Hand it over**: the file, a short list of what is on the widget in order, anything you were unsure about, and how to load it (last section).

## What makes a good widget

- 4 to 12 tiles. Everything else goes into a group or stays out. The tiles shrink to fit, so more of them means less text on each.
- Most important first: items show in the order of `items`, chips always above the tiles.
- **Chips** for readings at a glance (temperature, humidity, power) and things that only matter sometimes, with a condition.
- **Tiles** for what the user controls.
- **A group** for things that belong together, like a room's lights: one tile, and a tap opens a panel with each of them.
- Leave out diagnostics: battery, signal, firmware, restart and identify buttons, a device's settings.
- Short names. In "Living room" the lamp is "Big lamp", not "Living room big lamp light". About 14 letters fit on a tile beside another one. A chip shows the name with the state, so "Rain · Wet", not "It's raining · Wet". Write them in the user's language.
- Leave `icon` out unless the default is poor: the app takes the one from Home Assistant, or one by the entity's type. In Home Assistant a thermostat may have its room's icon; on a widget of that room `mdi:radiator` says more.
- On a widget that shows things only when they matter, keep one or two items without a condition, so that it isn't empty when all is quiet. Tell the user when each of the others shows.
- Set `confirm` to `DIALOG` for whatever opens, unlocks, starts a machine or is awkward by mistake: garage doors, gates, robots, "all off".

## The file

```json
{
  "app": "hass-tiles",
  "format": 1,
  "widgets": [
    {
      "title": "Living room",
      "items": [
        { "entityId": "sensor.living_room_temperature", "style": "CHIP" },
        {
          "entityId": "binary_sensor.terrace_door", "style": "CHIP", "name": "Terrace",
          "visibility": [ { "condition": "state", "entity": "binary_sensor.terrace_door", "state": ["on"] } ]
        },
        {
          "entityId": "hasstiles_group.4f1c09ab", "name": "Lights", "icon": "mdi:lightbulb-group",
          "members": ["light.ceiling", "light.big_lamp", "switch.fairy_lights"],
          "memberSettings": { "switch.fairy_lights": { "name": "Fairy lights", "groupSwitch": true } }
        },
        { "entityId": "climate.living_room", "name": "Heating" },
        {
          "entityId": "binary_sensor.garage_door", "name": "Garage", "tap": "CONTROLS",
          "tapAction": { "action": "run-entity", "entity": "button.garage_door", "confirm": "DIALOG" }
        }
      ]
    }
  ]
}
```

`app` and `format` are exactly as above. Leave out any setting you don't need: everything but `entityId` has a default. Several widgets can be in one file; the user picks one when loading. Names of settings and their values are case sensitive.

### Widget

| Setting | Values |
| --- | --- |
| `title` | its name, shown on the widget too |
| `titleHidden` | `true`: the name is just for the app's list |
| `items` | the tiles, chips and groups, in order; an entity only once |
| `tileContent` | `AUTO` (default, as much as fits), `STATE` (icon, name and state), `NAME` (icon and name), `APP` (round icons with names, like apps), `ICON` (just icons) |
| `transparentBackground` | `true`: the wallpaper shows between the tiles |
| `transparentTiles` | `true` with the one above: the tiles are like tinted glass |

### Item

| Setting | Values |
| --- | --- |
| `entityId` | the entity, or `hasstiles_group.` and 8 random hex digits for a group |
| `style` | `TILE` (default) or `CHIP` |
| `name` | instead of the name in Home Assistant; a group always needs one. A light's or switch's chip shows the name, a sensor's chip the reading, after the name if one is set |
| `icon` | `mdi:` and a name from Material Design Icons; `none` on a chip for no icon |
| `color` | `red`, `orange`, `amber`, `green`, `teal`, `blue` or `purple` while it is on or active; off stays gray. It replaces colors by the state too, like red for a warning. Leave it out unless the user wants one. Needs a version newer than 0.10.0; older ones skip it |
| `tap` | `CONTROLS` opens the controls, `QUICK` does the quick action. Default: a tile opens its controls, and its icon does the quick action; a chip does the quick action |
| `confirm` | `DIALOG` asks before the quick action. For `cover`, `valve`, `lock`, `switch`, `button`, `input_button`, `scene`, `script`, `vacuum`, `lawn_mower` |
| `tapAction`, `iconAction` | another action for the tile (or chip) and for its icon, see below |
| `stateContent` | what shows instead of the state: a list of attribute names, and `state` for the state itself, e.g. `["state", "current_temperature"]` |
| `visibility` | conditions for showing it, see below |

The quick action toggles lights, switches, fans, humidifiers and helpers, opens or closes covers and valves, plays or pauses media, runs scenes and scripts and presses buttons. Locks, vacuums and mowers do theirs only with `"tap": "QUICK"`. Thermostats, alarms and sensors have none.

**Another action**: `{ "action": "run-entity", "entity": "script.x", "confirm": "DIALOG" }` does the quick action of another entity; `{ "action": "none" }` does nothing; `iconAction` also takes `more-info` (opens the controls) and `quick-action`. Always put `"tap": "CONTROLS"` beside a `tapAction`. Not for groups.

**Conditions** all have to hold:

- `{ "condition": "state", "entity": "...", "state": ["on", "open"] }`: is one of these. `stateNot` instead of `state`: is none of these. `attribute` goes by that attribute instead of the state. Values are always text, `"21"` and not `21`.
- `{ "condition": "connection", "home": true }`: the phone reaches Home Assistant at its home address; `false` for away. Only for users who set both addresses in the app.

There is no "or", time or comparison of numbers. For those the user makes a helper in Home Assistant (Schedule, Threshold, Template) and the condition goes by it being `on`. Say so, don't make one without being asked.

### Group

A group is an item with these on top; `tap`, `confirm`, `tapAction`, `iconAction` and `stateContent` don't apply to it.

| Setting | Values |
| --- | --- |
| `members` | its entities, in order |
| `memberSettings` | by entity ID, for members that need any: `name`, `icon`, `color`, `tap`, `confirm`, `tapAction`, `iconAction`, `stateContent`, `visibility` as for an item, and `style` `CHIP` (a chip at the top of the panel, its reading is on the tile too), `groupSwitch` (whether the group's switch turns it on and off; lights yes, others no by default), `rowButton` `false` (no button in its row) |
| `areaId` | the Home Assistant area it stands for; without an `icon`, give its icon in `areaIcon` and the group follows it |
| `groupTile` | what its tile shows, see below |

`groupTile`:

- `showLights`, `showReadings`: `false` hides the number of lights on, or temperature and humidity.
- `main`: an entity the tile stands for, with its state and color. With it set `"iconAction": "MAIN"`.
- `iconAction`: what a tap on the icon does. `LIGHTS` (default) switches the group, `MAIN` does the main entity's quick action, `SCENE` runs the scene or script in `scene`, `ENTITY` does the quick action of any other entity, also named in `scene`, `NONE` opens the panel.
- `confirm`: `{ "cover.garage": "DIALOG" }` asks before the icon runs an entity that isn't a member.

## Check

Save as `check.py` and run `python3 check.py widget.json [entities.txt]`. `entities.txt` is optional: the entity IDs that exist, one per line; write it from what you read in step 2. Without a way to run it, go through the same points by hand.

```python
import json, re, sys, urllib.request

ICONS = "https://raw.githubusercontent.com/kopecmi8/hass-tiles/main/app/src/main/assets/mdi/codepoints.txt"
FLAG, TEXT = (True, False), str
CONFIRM = {"confirm": ("NONE", "DIALOG")}
ACTION = {"action": ("more-info", "quick-action", "run-entity", "none"), "entity": TEXT, **CONFIRM}
SHARED = {"style": ("TILE", "CHIP"), "name": TEXT, "icon": TEXT, "tap": ("CONTROLS", "QUICK"), **CONFIRM,
          "color": ("red", "orange", "amber", "green", "teal", "blue", "purple"),
          "tapAction": ACTION, "iconAction": ACTION, "stateContent": [TEXT], "visibility": list}
MEMBER = {**SHARED, "groupSwitch": FLAG, "rowButton": FLAG}
TILE = {"showReadings": FLAG, "showLights": FLAG, "scene": TEXT, "main": TEXT, "confirm": dict,
        "iconAction": ("LIGHTS", "SCENE", "NONE", "MAIN", "ENTITY")}
ITEM = {**SHARED, "entityId": TEXT, "members": [TEXT], "memberSettings": dict, "groupTile": TILE,
        "areaId": TEXT, "areaIcon": TEXT, "iconFromArea": FLAG}
WIDGET = {"title": TEXT, "titleHidden": FLAG, "items": list, "transparentBackground": FLAG, "transparentTiles": FLAG,
          "tileContent": ("AUTO", "STATE", "NAME", "APP", "ICON"), "createdAt": int}
STATE = {"condition": ("state",), "entity": TEXT, "attribute": TEXT, "state": [TEXT], "stateNot": [TEXT]}
CONNECTION = {"condition": ("connection",), "home": FLAG}
ASKS = "cover valve lock switch button input_button scene script vacuum lawn_mower".split()
GROUP = re.compile(r"hasstiles_group\.[0-9a-f]{8}")

problems, entities, icons = [], {}, {}
def bad(where, what): problems.append(f"{where}: {what}")
def entity(where, id):
    if not isinstance(id, str) or not re.fullmatch(r"[a-z0-9_]+\.[a-z0-9_]+", id): bad(where, f"{id!r} is no entity ID")
    else: entities.setdefault(id, where)

def check(where, value, form):
    if value is None: return
    if isinstance(form, tuple):
        if not any(value is f or (isinstance(f, str) and value == f) for f in form): bad(where, f"{value!r} is none of {form}")
    elif isinstance(form, list):
        if not isinstance(value, list) or not all(isinstance(v, str) for v in value): bad(where, "has to be a list of texts")
    elif isinstance(form, dict):
        if not isinstance(value, dict): return bad(where, "has to be an object")
        for key, v in value.items():
            if key in form: check(f"{where}.{key}", v, form[key])
            else: bad(where, f"unknown setting {key!r}")
    elif not isinstance(value, form): bad(where, f"has to be {form.__name__}")

def settings(where, id, s):
    """What an item and a group's member have in common; the form is checked already."""
    for key in ("icon", "areaIcon"):
        icon = s.get(key)
        if icon == "none" and key == "icon":
            if s.get("style") != "CHIP": bad(where, "only a chip can have no icon")
        elif isinstance(icon, str):
            if icon.startswith("mdi:"): icons.setdefault(icon[4:], where)
            else: bad(where, f"icon {icon!r} has to start with mdi:")
    if s.get("confirm") == "DIALOG" and id.split(".")[0] not in ASKS: bad(where, f"{id} can't ask first")
    for key in ("tapAction", "iconAction"):
        action = s.get(key)
        if not isinstance(action, dict): continue
        if action.get("action") == "run-entity": entity(f"{where}.{key}", action.get("entity"))
        if key == "tapAction" and s.get("tap") != "CONTROLS": bad(where, 'a tapAction needs "tap": "CONTROLS"')
    for n, c in enumerate(s.get("visibility") or []):
        at, kind = f"{where}.visibility[{n}]", c.get("condition") if isinstance(c, dict) else None
        check(at, c, CONNECTION if kind == "connection" else STATE)
        if kind == "connection":
            if "home" not in c: bad(at, "home is missing")
        elif kind == "state":
            entity(at, c.get("entity"))
            if not c.get("state") and not c.get("stateNot"): bad(at, "no state to compare with")
        else: bad(at, "condition has to be state or connection")

data = json.load(open(sys.argv[1], encoding="utf-8"))
if data.get("app") != "hass-tiles" or data.get("format") != 1: bad("file", 'needs "app": "hass-tiles" and "format": 1')
if not data.get("widgets"): bad("file", "no widgets")
groups = set()
for w, widget in enumerate(data.get("widgets") or []):
    at = f"widgets[{w}]"
    check(at, widget, WIDGET)
    if widget.get("transparentTiles") and not widget.get("transparentBackground"): bad(at, "transparentTiles needs transparentBackground")
    if not widget.get("items"): bad(at, "no items")
    seen = set()
    for i, item in enumerate(widget.get("items") or []):
        where, id = f"{at}.items[{i}]", item.get("entityId")
        check(where, item, ITEM)
        if id in seen: bad(where, f"{id} is there twice")
        seen.add(id)
        if not str(id).startswith("hasstiles_group."):
            entity(where, id)
            settings(where, str(id), item)
            for key in ("members", "memberSettings", "groupTile", "areaId", "areaIcon"):
                if item.get(key): bad(where, f"{key} is only for a group")
            continue
        if not GROUP.fullmatch(id): bad(where, "a group's ID is hasstiles_group. and 8 hex digits")
        if id in groups: bad(where, "another group has this ID")
        groups.add(id)
        for key in ("tap", "tapAction", "iconAction", "stateContent"):
            if item.get(key): bad(where, f"{key} isn't for a group")
        settings(where, id, item)
        members, tile = item.get("members") or [], item.get("groupTile") or {}
        if not item.get("name"): bad(where, "a group needs a name")
        if not members: bad(where, "a group needs members")
        if len(set(members)) < len(members): bad(where, "a member is there twice")
        for member in members: entity(where, member)
        for member, own in (item.get("memberSettings") or {}).items():
            if member not in members: bad(where, f"settings of {member}, which isn't a member")
            check(f"{where}.{member}", own, MEMBER)
            settings(f"{where}.{member}", member, own)
        for key in ("main", "scene"):
            if tile.get(key): entity(f"{where}.groupTile", tile[key])
        needs = {"MAIN": "main", "SCENE": "scene", "ENTITY": "scene"}.get(tile.get("iconAction"))
        if needs and not tile.get(needs): bad(where, f"iconAction {tile['iconAction']} needs {needs}")
        for id2, mode in (tile.get("confirm") or {}).items(): check(f"{where}.groupTile.confirm.{id2}", mode, CONFIRM["confirm"])

if len(sys.argv) > 2:
    known = set(open(sys.argv[2], encoding="utf-8").read().split())
    for id, where in entities.items():
        if id not in known: bad(where, f"{id} isn't in Home Assistant")
if icons:
    try:
        names = {line.split()[0] for line in urllib.request.urlopen(ICONS, timeout=15).read().decode().splitlines() if line}
        for icon, where in icons.items():
            if icon not in names: bad(where, f"there is no icon mdi:{icon}")
    except OSError as e: print(f"Icons not checked ({e}): {', '.join(icons)}")
print("\n".join(problems) or f"OK, {len(entities)} entities")
sys.exit(bool(problems))
```

## Loading it

Tell the user, in their language:

1. Get the file to the phone (open this conversation there and download it, or send it by mail or a cloud drive).
2. Add a Hass Tiles widget to the home screen, or open one you have in the app. Loading replaces everything in it, so for a widget worth keeping, first tap **Save a backup** in the app.
3. In the widget's settings, tap the **Load from a backup** icon at the top right, pick the file and the widget in it.
4. Look it over and tap **Save**.

## Changing a widget

To change a widget the user has, ask for a backup file from the app (**Save a backup** on the first screen). Change only what they asked for and keep everything else as it is, including settings you don't know. Return the whole widget, not just the changed part.

## Privacy

The file has entity IDs and names, never a token or an address. Don't put any there, and don't ask for the user's Home Assistant token in the conversation.
