# Fake Home Assistant

This is a stand-in Home Assistant for trying the app on an emulator, so you need neither a real instance nor a token. It is a small Kotlin module, `:fake-ha`, built by the same Gradle build as the app but not part of the app. It serves the REST and WebSocket APIs the app uses, with entities from a JSON scenario. It accepts any token and logs every service call as one JSON line.

It has two parts:

- **The fake home**, a module of its own, [`:fake-home`](../../fake-home), because the app's demo runs on it too. `home/` holds the states, areas and devices and decides what service calls do to them; `api/` answers requests and WebSocket messages about them as Home Assistant does. Neither knows anything about a network. What changes there changes in the app's demo as well.
- **`server/`: the server** in this module. It carries that API over HTTP and WebSocket, using OkHttp's MockWebServer, the same OkHttp the app uses, and adds the `/fake/` paths.

Around them:

- `src/main/resources/scenarios/` holds the built-in scenarios. `home` has every domain the app supports. `minimal` has four entities and no areas.
- `emu.sh` runs the fake, starts an emulator and connects it to the fake. It also installs the debug build and opens sheets and group panels.
- `release-check.py` checks a release build as an update of the last release; see [releasing.md](../../docs/releasing.md#the-release-check).
- `./gradlew :fake-ha:test` checks the fake itself. CI runs it too.

## Quick start

From the repository root, in one terminal:

```bash
tools/fake-ha/emu.sh serve
```

In another:

```bash
tools/fake-ha/emu.sh up                     # start the emulator, adb reverse, install the debug APK
tools/fake-ha/emu.sh connect                # point the app at the fake (once per fresh emulator)
tools/fake-ha/emu.sh group living_room      # open an area's group panel
tools/fake-ha/emu.sh entity vacuum.robot    # open one entity's sheet
```

`emu.sh serve` builds the fake with Gradle and runs it in the foreground; options go after it (`emu.sh serve --scenario minimal --delay 1`). Without `emu.sh`, run `./gradlew -q :fake-ha:run --args='--port 8765'`. A relative path in `--args` is then read from the repository root.

`emu.sh group` takes an area id from the scenario; `curl -s 127.0.0.1:8765/fake/areas` lists them. For an ad hoc group, give a name and entity ids: `emu.sh group Test light.kitchen cover.garage_door`. Both print the `adb shell am start …` command they run.

To look at and drive the screen, the helper has three more commands:

- `emu.sh ui` lists the texts on screen with their positions.
- `emu.sh tap <text>` taps an element. An exact text or description wins over a substring.
- `emu.sh shot file.png` saves a screenshot.

When you're done, `emu.sh stop` shuts the emulator down.

`emu.sh` and Gradle need a JDK. When `java` isn't on the PATH and `JAVA_HOME` isn't set, `emu.sh` uses Android Studio's.

## How the app is pointed at it

On the emulator the app always uses the home address `http://localhost:8765`. `adb reverse` takes that to the fake on this computer (`FAKE_HA_PORT`, default 8765). `emu.sh connect` fills in the server form with that address and the token `fake-token`. The fake accepts any non-empty token, so never type a real one here. To do it by hand, enter the address, tap **Paste a token instead**, enter the token and tap **Connect**.

The app shows the home address as "Not verified". That's expected: the fake doesn't announce itself over mDNS, so the app can't tie the address to an instance.

## Checking service calls

Each call goes to stdout as one line:

```json
{"time":"…","domain":"cover","service":"close_cover","entity_ids":["cover.garage_door"],"data":{}}
```

With `--calls calls.jsonl` the lines are also appended to that file. "Exactly one close" then reads:

```bash
test "$(grep -c '"service":"close_cover"' calls.jsonl)" = 1
```

The same list is also served over HTTP (no token needed on these `/fake/` paths):

| Request | What it does |
| --- | --- |
| `GET /fake/calls` | The calls so far, as JSON. |
| `DELETE /fake/calls` | Forgets the calls so far. |
| `GET /fake/areas`, `GET /fake/areas/<area_id>` | Areas with their members (own area or the device's; hidden and config/diagnostic entities left out). Add `?format=text` for `key=value` lines, which `emu.sh` reads. |
| `POST /fake/fail-services` with `{"status": 502}` | Answers every service call with that status and does nothing, until it gets `{"status": null}`. |
| `POST /fake/states/<entity_id>` with `{"state": "on", "attributes": {…}}` | Changes an entity as if something outside the app did. Subscribed clients get it live. |

## What the fake does

- **REST:** `/api/`, `/api/config`, `/api/states`, `/api/states/<id>`, `/api/history/period/<start>` and `POST /api/services/<domain>/<service>`. A request without a bearer token gets 401.
- **Signing in:** `/auth/providers`, `/auth/authorize`, `/auth/token` and `/auth/revoke`. The login page is one link, **Log in**, and gives access to anybody. Any code is accepted, and which address it returns to isn't checked.
- **WebSocket** `/api/websocket` handles these commands:
  - `auth`
  - `subscribe_entities`, which pushes compressed diffs on every change
  - `config/entity_registry/list_for_display`
  - `config/device_registry/list`
  - `config/area_registry/list`
  - `config/entity_registry/get`, which gives the vacuum area mapping and an alarm's default code
  - `recorder/statistics_during_period`
  - `auth/long_lived_access_token` and `auth/delete_refresh_token`, which deletes nothing
  - `get_states`, `get_config`, `call_service` and `ping`
- **State changes:** services change states roughly as Home Assistant would:
  - Covers and valves go through `opening`/`closing` to `open`/`closed` after `--settle` seconds.
  - Vacuums start cleaning on `start`, `clean_area` and `clean_spot`. `return_to_base` takes them through `returning` to `docked`. The `status` attribute follows.
  - Locks go through `locking`/`unlocking`.
  - Alarms go through `arming`. The garage's wants the code 1234, for arming too, and refuses any other with 400.
  - Buttons and scenes take the time of the press as their state.
  - Scripts run for `--settle` seconds.
  - Lights take their brightness and color from the call. Climate, humidifiers, fans and media players follow their services.
  - An unknown service is logged and changes nothing.
- **History:** every numeric entity gets a daily wave that ends at its current value. Sensors with a `state_class` also have hourly statistics, for up to a year back, which the 7- and 30-day charts use.

Live updates in the app only run while some widget shows entities. Without one, a sheet shows a change (`opening` → `open`) only once it's opened again.

## Options

| Option | Default | |
| --- | --- | --- |
| `--port` | 8765 (`emu.sh serve`: `FAKE_HA_PORT`) | Port to listen on. |
| `--bind` | 127.0.0.1 | Address to listen on. Any other address lets whoever reaches it use the `/fake/` paths, which take no token. |
| `--scenario` | `home` | A built-in scenario (`home`, `minimal`) or a JSON file. |
| `--calls FILE` | | Also append calls to FILE. |
| `--delay S` | 0 | Each service call takes S seconds, to see the app's busy state. |
| `--settle S` | 2 | Time from `opening`/`closing`/`returning` to the end state. |
| `--reject-token` | | Answers as if the token were revoked: 401 and `auth_invalid`. |
| `--quiet` | | No request log on stderr. |

## Scenario files

```json
{
  "config": {"location_name": "Fake Home", "version": "2026.12.0"},
  "areas": [{"area_id": "garage", "name": "Garage", "icon": "mdi:garage",
             "temperature_entity_id": null, "humidity_entity_id": null}],
  "devices": [{"id": "dev_robot", "name": "Robot vacuum", "area_id": "hallway"}],
  "entities": [
    {"entity_id": "cover.garage_door", "state": "closed", "area_id": "garage",
     "attributes": {"friendly_name": "Garage door", "device_class": "garage", "supported_features": 11}},
    {"entity_id": "vacuum.robot", "state": "docked", "device_id": "dev_robot",
     "attributes": {"friendly_name": "Robot vacuum", "supported_features": 30396},
     "options": {"vacuum": {"area_mapping": {"garage": ["1"]}}}},
    {"entity_id": "sensor.power", "state": "412", "history": {"amplitude": 150},
     "attributes": {"unit_of_measurement": "W", "state_class": "measurement"}}
  ]
}
```

An alarm's `"alarm_code": "1234"` is the code it wants; give it `code_format` in its `attributes` too. `"options": {"alarm_control_panel": {"default_code": "1234"}}` is what Home Assistant uses for calls without one.

Entities may also have `"entity_category": "config"` or `"diagnostic"`, `"hidden": true`, and `"history": false` (no history at all). `attributes` are passed through as they are, so copy them from a real instance's developer tools when you need a particular device.

## emu.sh settings

These environment variables configure the helper:

| Variable | Default | |
| --- | --- | --- |
| `FAKE_HA_AVD` | `HT_API33` | The AVD to start. Use a non-Google-Play image: the sheets aren't exported, and only `adb root` can open them. |
| `FAKE_HA_EMU_PORT` | 5600 | Console port. The serial is `emulator-<port>`. |
| `FAKE_HA_PORT` | 8765 | Port of the fake on this computer. |
| `FAKE_HA_HEADLESS` | 0 | Set to `1` to start without a window. |
| `FAKE_HA_PKG` | the debug build | The app `connect` sets up. |

The emulator runs with `-read-only`: nothing done on it is kept, and several copies of one AVD can run at once. A fresh start therefore needs `connect` again. `emu.sh` only uses `adb -s emulator-<port>`, so it never touches a phone on USB.

To run alongside other people or agents, give each run its own `FAKE_HA_EMU_PORT` (for example 5600, 5610) and `FAKE_HA_PORT` (8765, 8766, …), and start the fake with the same `FAKE_HA_PORT` (`FAKE_HA_PORT=8766 emu.sh serve`). The app's address on each emulator stays `http://localhost:8765`.

## Checking a release build here

With the emulator running in English and the fake built:

```bash
./gradlew :app:assembleRelease :fake-ha:installDist
gh release download --pattern '*.apk' --dir /tmp/last
tools/fake-ha/emu.sh start
tools/fake-ha/release-check.py --resign --old /tmp/last/*.apk --new app/build/outputs/apk/release/app-release-unsigned.apk
```

It starts the fake itself, so stop `emu.sh serve` first, and it removes the release build from the emulator before it begins.
