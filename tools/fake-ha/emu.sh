#!/usr/bin/env bash
# Runs the Hass Tiles debug build on an emulator against the fake Home Assistant (the :fake-ha module).
# Only ever talks to an emulator (adb -s emulator-NNNN), never to a phone. See README.md.
#
#   tools/fake-ha/emu.sh serve [options]     run the fake here on FAKE_HA_PORT (options: serve --help)
#   tools/fake-ha/emu.sh up                  start (or reuse) the emulator, adb reverse, install the debug APK
#   tools/fake-ha/emu.sh connect             point the app at the fake (http://localhost:8765, token "fake-token")
#   tools/fake-ha/emu.sh group living_room   open the panel of an area from the scenario
#   tools/fake-ha/emu.sh entity vacuum.robot open one entity's sheet
#
# Settings (environment):
#   FAKE_HA_AVD       AVD to start, read-only so several runs can share it (default HT_API33)
#   FAKE_HA_EMU_PORT  emulator console port; the serial is emulator-<port> (default 5600)
#   FAKE_HA_PORT      port the fake listens on, on this computer (default 8765)
#   FAKE_HA_HEADLESS  1 to start the emulator without a window
#   FAKE_HA_PKG       app to connect, when it isn't the debug build (release-check.py sets it)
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
PKG="${FAKE_HA_PKG:-io.github.kopecmi8.hasstiles.debug}"
UI="io.github.kopecmi8.hasstiles.ui"
# FLAG_ACTIVITY_NEW_TASK | FLAG_ACTIVITY_CLEAR_TASK, as the widget's own taps open the sheets.
SHEET_FLAGS=0x10008000
APK="$ROOT/app/build/outputs/apk/debug/app-debug.apk"
SCRATCH="${TMPDIR:-/tmp}/fake-ha-$EMU_PORT"
mkdir -p "$SCRATCH"

die() { echo "emu.sh: $*" >&2; exit 1; }

# Gradle and the fake need a JDK; without a working one (macOS has a /usr/bin/java stub), use Android Studio's.
if [ -z "${JAVA_HOME:-}" ] && ! java -version >/dev/null 2>&1; then
  for jbr in "/Applications/Android Studio.app/Contents/jbr/Contents/Home" "$HOME/android-studio/jbr" /opt/android-studio/jbr; do
    if [ -d "$jbr" ]; then export JAVA_HOME="$jbr"; break; fi
  done
fi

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
    local pid=$!
    # Not `adb wait-for-device`: it would wait forever for an emulator that has already quit (port taken, AVD locked).
    local shown=0
    until running; do
      kill -0 "$pid" 2>/dev/null || die "the emulator quit while starting; see $SCRATCH/emulator.log"
      sleep 2; shown=$((shown + 2))
      [ "$shown" -lt 120 ] || die "$SERIAL didn't show up in adb; see $SCRATCH/emulator.log"
    done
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
    echo "Note: nothing answers on 127.0.0.1:$HOST_PORT yet. Start it: tools/fake-ha/emu.sh serve" >&2
}

# Runs the fake in the foreground, on HOST_PORT unless the options name another --port.
cmd_serve() {
  (cd "$ROOT" && ./gradlew -q :fake-ha:installDist)
  exec "$HERE/build/install/fake-ha/bin/fake-ha" --port "$HOST_PORT" "$@"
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

# Leaves the screen's UI tree in $SCRATCH/ui.xml, or an empty file when it can't be read (uiautomator fails
# while the screen animates). The old dump goes first, so a failed one is never read as the current screen.
dump() {
  : >"$SCRATCH/ui.xml"
  adb_ shell rm -f /sdcard/fake-ha-ui.xml >/dev/null 2>&1 || true
  adb_ shell uiautomator dump /sdcard/fake-ha-ui.xml >/dev/null 2>&1 || true
  adb_ pull /sdcard/fake-ha-ui.xml "$SCRATCH/ui.xml" >/dev/null 2>&1 || : >"$SCRATCH/ui.xml"
}

# One line per node with a text or description: text, description, center x, center y, class (tab-separated).
nodes() {
  dump
  tr '<' '\n' <"$SCRATCH/ui.xml" | awk '
    function unescape(s) {
      gsub(/&lt;/, "<", s); gsub(/&gt;/, ">", s); gsub(/&quot;/, "\"", s); gsub(/&apos;/, "\047", s)
      gsub(/&#10;/, " ", s); gsub(/&amp;/, "\\&", s)
      return s
    }
    function attr(name) {
      if (!match($0, " " name "=\"[^\"]*\"")) return ""
      return unescape(substr($0, RSTART + length(name) + 3, RLENGTH - length(name) - 4))
    }
    /^node / {
      t = attr("text"); d = attr("content-desc")
      if (t == "" && d == "") next
      b = attr("bounds"); gsub(/[^0-9]+/, " ", b); split(b, n, " ")
      c = attr("class"); sub(/.*\./, "", c)
      printf "%s\t%s\t%d\t%d\t%s\n", t, d, (n[1] + n[3]) / 2, (n[2] + n[4]) / 2, c
    }'
}

# Prints "x y" of the [nth] node whose text or description is [text], or else contains it; nothing if none.
find_node() {
  nodes | awk -F '\t' -v want="$1" -v nth="${2:-1}" '
    { t[NR] = $1; d[NR] = $2; xy[NR] = $3 " " $4 }
    END {
      k = 0
      for (i = 1; i <= NR; i++) if (t[i] == want || d[i] == want) if (++k == nth) { print xy[i]; exit }
      k = 0
      for (i = 1; i <= NR; i++) if (index(t[i], want) || index(d[i], want)) if (++k == nth) { print xy[i]; exit }
    }'
}

cmd_ui() {
  nodes | awk -F '\t' '{ printf "%-40s at %s,%s (%s)\n", "\"" ($1 != "" ? $1 : $2) "\"", $3, $4, $5 }'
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

# Scrolls down until [text] is on the screen, if it isn't.
reveal() {
  local i
  for i in 1 2 3 4; do
    [ -z "$(find_node "$1")" ] || return 0
    adb_ shell input swipe 500 1200 500 700 300
    sleep 0.5
  done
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
  adb_ shell input keyevent KEYCODE_BACK  # hide the keyboard
  sleep 0.5
  # The token's field is behind this button (up to 0.8.1 it always showed).
  if [ -z "$(find_node "Long-lived access token")" ]; then
    reveal "Paste a token instead"
    cmd_tap "Paste a token instead" >/dev/null
    sleep 0.5
  fi
  reveal "Long-lived access token"
  fill "Long-lived access token" "$DUMMY_TOKEN"
  adb_ shell input keyevent KEYCODE_BACK  # hide the keyboard
  sleep 0.5
  reveal "Connect"
  cmd_tap "Connect" >/dev/null
  local waited=0
  until [ -n "$(find_node "Change server")" ]; do
    sleep 1; waited=$((waited + 1))
    [ "$waited" -lt 15 ] || die "the app didn't connect; is the fake running (emu.sh serve) and emu.sh reverse done? (see: emu.sh ui)"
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

# Quotes [1] for the device's shell.
q() { printf "'%s'" "$(printf '%s' "$1" | sed "s/'/'\\\\''/g")"; }

cmd_group() {
  [ $# -ge 1 ] || die "usage: group <area_id>  |  group <name> <entity_id>..."
  local gid name icon="" members=""
  if [ $# -eq 1 ]; then
    [[ "$1" =~ ^[a-z0-9_]+$ ]] || die "not an area id: $1"
    local area key value
    area="$(curl -sf "http://127.0.0.1:$HOST_PORT/fake/areas/$1?format=text")" ||
      die "the fake on port $HOST_PORT has no area '$1' (or isn't running). Areas: curl -s 127.0.0.1:$HOST_PORT/fake/areas"
    while IFS='=' read -r key value; do
      case "$key" in
        area_id) gid="hasstiles_group.$value" ;;
        name) name="$value" ;;
        icon) icon="${value#mdi:}" ;;
        member) members="${members:+$members,}$value" ;;
      esac
    done <<<"$area"
  else
    name="$1"
    shift
    local slug
    slug="$(printf '%s' "$name" | tr '[:upper:]' '[:lower:]' | sed -E 's/[^a-z0-9]+/_/g; s/^_+//; s/_+$//')"
    gid="hasstiles_group.${slug:-test}"
    members="$(IFS=,; echo "$*")"
  fi
  local extras="-d $(q "hasstiles://room/$gid") --es room $(q "$gid") --es name $(q "$name")"
  [ -n "$icon" ] && extras="$extras --es icon $(q "$icon")"
  extras="$extras --esa members $(q "$members")"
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
  sed -n '2,16p' "$0" | sed 's/^# \{0,1\}//'
  cat <<EOF

Commands: serve [options] | up [--build] | start | reverse | install [--build] | connect | group <area_id> |
          group <name> <entity_id>... | entity <entity_id> | ui | tap <text> [nth] | shot [file.png] | stop
Now: $SERIAL ($AVD), app address $APP_URL -> fake on 127.0.0.1:$HOST_PORT
EOF
}

command="${1:-help}"
[ $# -gt 0 ] && shift
case "$command" in
  serve) cmd_serve "$@" ;;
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
