# Show only when: a widget that fits the moment

A widget has little room, and most of what's in it matters only some of the time. With conditions, a tile shows up when you need it and leaves its room to the others when you don't: the alarm once everyone has left, the robot vacuum while it cleans, the garage door only when it's open.

<p align="center">
  <img src="images/conditions-home.png" width="270" alt="A widget while somebody is home: lights, the TV and the heating">
  <img src="images/conditions-away.png" width="270" alt="The same widget once everyone has left: the alarm, the front door, the open garage door and the vacuum">
</p>
<p align="center"><i>One widget, while somebody is home and once everyone has left.</i></p>

You can set conditions on a **tile**, a **chip**, a **group**, and each **entity in a group's panel**. The widget follows them live, like the states it shows.

Back to the [README](../README.md) · [All screenshots](showcase.md)

## Add a condition

<p align="center">
  <img src="images/conditions-item.png" width="270" alt="The Visibility section in a tile's settings, with a condition">
  <img src="images/conditions-dialog.png" width="270" alt="Setting up a condition: an entity, is or is not, and the values">
</p>

1. Open the Hass Tiles app, pick the widget and tap the entity or group. For an entity in a group, open the group first and tap the entity there.
2. Under **Visibility**, tap **Add condition**.
3. Pick what to go by: an entity (those of the same device come first), or the **Connection to Home Assistant**.
4. Choose **is** or **is not** and one or more values. The app offers the usual ones; type any other under **Other value**. To go by an attribute instead of the state, switch **State** to that attribute.
5. Save.

In the widget's settings, an eye marks everything that shows only sometimes. It goes by the current states: the eye is open while the item shows on the widget, and crossed out while it is hidden.

## How conditions work

- **All conditions have to hold.** The first reads **Show when**, the others **and also**.
- **Several values in one condition mean "or".** "Vacuum is Cleaning or Returning" holds for either. With **is not**, none of them may match.
- **When in doubt, it shows.** Until the entity's state is known, or if the entity is no longer in Home Assistant, the condition is ignored. A missing entity turns the eye red.
- **`unavailable` is a state like any other.** "Is on" doesn't hold for an unavailable entity, "is not off" does. Add `unavailable` to the values of an **is not** condition to hide the item then too.
- **A hidden entity still counts in its group.** The group's tile keeps it in the number of lights that are on; only its row in the panel is hidden, and the group's switch still switches it. A hidden chip's reading leaves the tile too.
- **If nothing is left to show,** the widget says "Nothing to show right now".

## Home or away

There are two ways to tell, and they answer different questions:

| | Goes by | Good for |
| --- | --- | --- |
| **A person's state** (`person.anna` is `home`) | where Home Assistant says that person is | who is home; the same on every phone |
| **Connection to Home Assistant** | whether this phone reaches Home Assistant at its home or its away address | what you need on this phone at home, or out |

The connection is offered once the app has both a home and an away address, and they differ. On mobile data the app tries the away address first, so you usually count as away there, even with a VPN to your home. After the phone changes network, the widget stays as it was until one of the addresses answers.

## Examples

| Show | When |
| --- | --- |
| The alarm | `person.anna` **is not** `home` |
| The robot vacuum | `vacuum.robot` **is** `cleaning`, `returning` or `error` |
| The garage door, only when it needs attention | `cover.garage_door` **is not** `closed` |
| Garden lights after dark | `sun.sun` **is** `below_horizon` |
| The thermostat while it's really heating | `climate.living_room`, attribute `hvac_action`, **is** `heating` |
| The TV remote script, only at home | **Connection to Home Assistant**: at home |
| A guest's lights | `input_boolean.guest_mode` **is** `on` |

An item can go by its own state, as the vacuum and the garage door do here.

## Anything more: a helper in Home Assistant

The app keeps to these simple conditions. For the rest, let Home Assistant decide and show the item by the result. Make a helper under **Settings** → **Devices & services** → **Helpers**, and set the condition to its state being `on`:

| You want | Helper |
| --- | --- |
| Certain hours or days | **Schedule**, or **Times of the Day** (which knows sunrise and sunset too) |
| A number above or below a limit | **Threshold** |
| Any of several entities | **Group** of binary sensors, on while at least one of them is on |
| Any other logic | **Template** → binary sensor |

For example, "the washing machine is running or the dryer is running" as a template binary sensor:

```jinja
{{ is_state('binary_sensor.washing_machine', 'on') or is_state('binary_sensor.dryer', 'on') }}
```

A helper works for every widget and phone, and you can use it in your automations and dashboards too.
