#!/usr/bin/env bash
# Runs the Hass Tiles debug build on an emulator against the fake Home Assistant (fake_ha.py).
# Only ever talks to an emulator (adb -s emulator-NNNN), never to a phone. See README.md.
#
#   tools/fake-ha/emu.sh up                  start (or reuse) the emulator, adb reverse, install the debug APK
#   tools/fake-ha/emu.sh connect             point the app at the fake (http://localhost:8765, token "fake-token")
#   tools/fake-ha/emu.sh group living_room   open the panel of an area from the scenario
#   tools/fake-ha/emu.sh entity vacuum.robot open one entity's sheet
#
# Settings (environment):
#   FAKE_HA_AVD       AVD to start, read-only so several runs can share it (default HT_API33)
#   FAKE_HA_EMU_PORT  emulator console port; the serial is emulator-<port> (default 5600)
#   FAKE_HA_PORT      port fake_ha.py listens on, on this computer (default 8765)
#   FAKE_HA_HEADLESS  1 to start the emulator without a window
set -euo pipefail

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT="$(cd "$HERE/../.." && pwd)"
SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Library/Android/sdk}}"
ADB="$SDK/platform-tools/adb"
EMULATOR="$SDK/emulator/emulator"

AVD="${FAKE_HA_AVD:-HT_API33}"
EMU_PORT="${FAKE_HA_EMU_PORT:-5600}"
HOST_PORT="${FAKE_HA_PORT:-8765}"
SERIAL="emulator-$EMU_PORT"
# The app always talks to http://localhost:8765 on the emulator; adb reverse takes that to HOST_PORT.
DEVICE_PORT=8765
APP_URL="http://localhost:$DEVICE_PORT"
DUMMY_TOKEN="fake-token"
PKG="io.github.kopecmi8.hasstiles.debug"
UI="io.github.kopecmi8.hasstiles.ui"
# FLAG_ACTIVITY_NEW_TASK | FLAG_ACTIVITY_CLEAR_TASK, as the widget's own taps open the sheets.
SHEET_FLAGS=0x10008000
APK="$ROOT/app/build/outputs/apk/debug/app-debug.apk"
SCRATCH="${TMPDIR:-/tmp}/fake-ha-$EMU_PORT"
mkdir -p "$SCRATCH"

die() { echo "emu.sh: $*" >&2; exit 1; }

# Refuse anything but an emulator: a phone on USB has a serial of its own, never emulator-NNNN.
case "$SERIAL" in
  emulator-[0-9]*) ;;
  *) die "refusing serial $SERIAL: only emulators" ;;
esac
[[ "$EMU_PORT" =~ ^[0-9]+$ ]] || die "FAKE_HA_EMU_PORT must be a number"

adb_() { "$ADB" -s "$SERIAL" "$@"; }

running() { [ "$(adb_ get-state 2>/dev/null)" = "device" ]; }

cmd_start() {
  if running; then
    local name
    name="$(adb_ emu avd name 2>/dev/null | head -1 | tr -d '\r')"
    [ "$name" = "$AVD" ] || die "$SERIAL is already running AVD '$name', not '$AVD'. Use another FAKE_HA_EMU_PORT."
    echo "Reusing $SERIAL ($AVD)."
  else
    "$EMULATOR" -list-avds | grep -qx "$AVD" || die "no AVD '$AVD'. Set FAKE_HA_AVD to one of: $("$EMULATOR" -list-avds | tr '\n' ' ')"
    local window=()
    [ "${FAKE_HA_HEADLESS:-0}" = "1" ] && window=(-no-window)
    echo "Starting $AVD as $SERIAL (read-only: nothing it does is kept)..."
    nohup "$EMULATOR" -avd "$AVD" -port "$EMU_PORT" -read-only -no-snapshot-save -no-boot-anim -no-audio \
      ${window[@]+"${window[@]}"} >"$SCRATCH/emulator.log" 2>&1 &
    adb_ wait-for-device
  fi
  local waited=0
  until [ "$(adb_ shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = "1" ]; do
    sleep 2; waited=$((waited + 2))
    [ "$waited" -lt 240 ] || die "$SERIAL didn't finish booting; see $SCRATCH/emulator.log"
  done
  # Root lets `am start` open the sheets, which aren't exported. Not on Google Play images.
  if [ "$(adb_ shell id -u | tr -d '\r')" != "0" ]; then
    adb_ root >/dev/null 2>&1 || true
    sleep 1
    adb_ wait-for-device
    [ "$(adb_ shell id -u | tr -d '\r')" = "0" ] ||
      echo "Warning: adb root failed (a Google Play image?): group/entity can't open the sheets." >&2
  fi
  adb_ shell settings put global window_animation_scale 0 >/dev/null
  adb_ shell settings put global transition_animation_scale 0 >/dev/null
  echo "$SERIAL is up."
}

cmd_reverse() {
  adb_ reverse "tcp:$DEVICE_PORT" "tcp:$HOST_PORT" >/dev/null
  echo "On $SERIAL, $APP_URL now reaches 127.0.0.1:$HOST_PORT here."
  curl -sf -o /dev/null "http://127.0.0.1:$HOST_PORT/fake/calls" ||
    echo "Note: nothing answers on 127.0.0.1:$HOST_PORT yet. Start it: python3 tools/fake-ha/fake_ha.py --port $HOST_PORT" >&2
}

cmd_install() {
  if [ "${1:-}" = "--build" ] || [ ! -f "$APK" ]; then
    (cd "$ROOT" && ./gradlew -q :app:assembleDebug)
  fi
  adb_ install -r "$APK" >/dev/null
  echo "Installed $(basename "$APK") on $SERIAL."
}

cmd_up() {
  cmd_start
  cmd_reverse
  cmd_install "$@"
  echo "Next: tools/fake-ha/emu.sh connect (once per fresh emulator), then group <area_id> or entity <entity_id>."
}

# ---- UI helpers (uiautomator) ----

dump() {
  adb_ shell uiautomator dump /sdcard/fake-ha-ui.xml >/dev/null 2>&1 || true
  adb_ pull /sdcard/fake-ha-ui.xml "$SCRATCH/ui.xml" >/dev/null 2>&1
}

# Prints "x y" of the [nth] node whose text or description is [text], or else contains it; nothing if none.
find_node() {
  dump
  python3 -I - "$SCRATCH/ui.xml" "$1" "${2:-1}" <<'EOF'
import re, sys, xml.etree.ElementTree as E
path, want, nth = sys.argv[1], sys.argv[2], int(sys.argv[3])
nodes = list(E.parse(path).iter("node"))
labels = lambda n: (n.get("text") or "", n.get("content-desc") or "")
exact = [n for n in nodes if want in labels(n)]
found = exact if len(exact) >= nth else [n for n in nodes if any(want in t for t in labels(n))]
if len(found) >= nth:
    a = list(map(int, re.findall(r"\d+", found[nth - 1].get("bounds"))))
    print((a[0] + a[2]) // 2, (a[1] + a[3]) // 2)
EOF
}

cmd_ui() {
  dump
  python3 -I - "$SCRATCH/ui.xml" <<'EOF'
import sys, xml.etree.ElementTree as E
for n in E.parse(sys.argv[1]).iter("node"):
    t = n.get("text") or n.get("content-desc")
    if t:
        print(repr(t), n.get("bounds"), "(%s)" % n.get("class").split(".")[-1])
EOF
}

cmd_tap() {
  [ $# -ge 1 ] || die "usage: tap <text> [nth]"
  local xy
  xy="$(find_node "$1" "${2:-1}")"
  [ -n "$xy" ] || die "nothing on screen contains '$1' (see: emu.sh ui)"
  # shellcheck disable=SC2086
  adb_ shell input tap $xy
  echo "Tapped '$1' at $xy."
}

cmd_shot() {
  local out="${1:-$SCRATCH/screen.png}"
  adb_ exec-out screencap -p >"$out"
  echo "$out"
}

# Types [text] into the text field labelled [label], replacing what it held.
fill() {
  cmd_tap "$1" >/dev/null || return 1
  sleep 0.5
  adb_ shell input keyevent KEYCODE_MOVE_END
  # shellcheck disable=SC2046
  adb_ shell input keyevent $(printf 'KEYCODE_DEL %.0s' $(seq 1 80))
  adb_ shell input text "$2"
}

cmd_connect() {
  adb_ shell am start -W -n "$PKG/$UI.MainActivity" >/dev/null
  sleep 2
  if [ -n "$(find_node "Change server")" ]; then
    if [ -n "$(find_node "Home: $APP_URL")" ] && [ -z "$(find_node "rejected")" ]; then
      echo "The app already uses $APP_URL."
      return
    fi
    cmd_tap "Change server" >/dev/null
    sleep 1
  fi
  [ -n "$(find_node "Home address")" ] || die "the server form isn't showing; see: emu.sh ui"
  fill "Home address" "$APP_URL"
  # Only the obvious dummy: the fake accepts any token. Never put a real one here.
  fill "Long-lived access token" "$DUMMY_TOKEN"
  adb_ shell input keyevent KEYCODE_BACK  # hide the keyboard
  sleep 0.5
  cmd_tap "Connect" >/dev/null
  local waited=0
  until [ -n "$(find_node "Change server")" ]; do
    sleep 1; waited=$((waited + 1))
    [ "$waited" -lt 15 ] || die "the app didn't connect; is fake_ha.py running and emu.sh reverse done? (see: emu.sh ui)"
  done
  echo "The app now uses $APP_URL with the dummy token."
}

# ---- opening the sheets ----

# Opens a sheet the way a widget tap does: from the home screen, which also closes an earlier sheet
# (they're see-through, so one left open would stay under the next).
remote_am() {
  adb_ shell input keyevent KEYCODE_HOME
  echo "adb -s $SERIAL shell $1"
  adb_ shell "$1"
}

cmd_group() {
  [ $# -ge 1 ] || die "usage: group <area_id>  |  group <name> <entity_id>..."
  local extras
  if [ $# -eq 1 ]; then
    local area
    area="$(curl -sf "http://127.0.0.1:$HOST_PORT/fake/areas/$1")" ||
      die "the fake on port $HOST_PORT has no area '$1' (or isn't running). Areas: curl -s 127.0.0.1:$HOST_PORT/fake/areas"
    extras="$(printf '%s' "$area" | python3 -I -c '
import json, shlex, sys
a = json.load(sys.stdin)
gid = "hasstiles_room." + a["area_id"]
icon = a.get("icon") or ""
icon = icon[4:] if icon.startswith("mdi:") else icon
args = ["-d", "hasstiles://room/" + gid, "--es", "room", gid, "--es", "name", a["name"]]
if icon: args += ["--es", "icon", icon]
args += ["--esa", "members", ",".join(a["members"])]
print(" ".join(shlex.quote(x) for x in args))')"
  else
    extras="$(python3 -I -c '
import re, shlex, sys
name, members = sys.argv[1], sys.argv[2:]
gid = "hasstiles_room." + (re.sub(r"[^a-z0-9]+", "_", name.lower()).strip("_") or "test")
args = ["-d", "hasstiles://room/" + gid, "--es", "room", gid, "--es", "name", name, "--esa", "members", ",".join(members)]
print(" ".join(shlex.quote(x) for x in args))' "$@")"
  fi
  remote_am "am start -f $SHEET_FLAGS -n $PKG/$UI.GroupControlActivity $extras"
}

cmd_entity() {
  [ $# -eq 1 ] || die "usage: entity <entity_id>"
  [[ "$1" =~ ^[a-z_]+\.[a-z0-9_]+$ ]] || die "not an entity id: $1"
  remote_am "am start -f $SHEET_FLAGS -n $PKG/$UI.EntityControlActivity -d hasstiles://entity/$1 --es entity $1"
}

cmd_stop() {
  running || { echo "$SERIAL isn't running."; return; }
  adb_ emu kill >/dev/null
  echo "Stopped $SERIAL."
}

usage() {
  sed -n '2,14p' "$0" | sed 's/^# \{0,1\}//'
  cat <<EOF

Commands: up [--build] | start | reverse | install [--build] | connect | group <area_id> |
          group <name> <entity_id>... | entity <entity_id> | ui | tap <text> [nth] | shot [file.png] | stop
Now: $SERIAL ($AVD), app address $APP_URL -> fake on 127.0.0.1:$HOST_PORT
EOF
}

command="${1:-help}"
[ $# -gt 0 ] && shift
case "$command" in
  up) cmd_up "$@" ;;
  start) cmd_start ;;
  reverse) cmd_reverse ;;
  install) cmd_install "$@" ;;
  connect) cmd_connect ;;
  group) cmd_group "$@" ;;
  entity) cmd_entity "$@" ;;
  ui) cmd_ui ;;
  tap) cmd_tap "$@" ;;
  shot) cmd_shot "$@" ;;
  stop) cmd_stop ;;
  help | -h | --help) usage ;;
  *) usage; exit 1 ;;
esac
