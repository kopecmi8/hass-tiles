#!/usr/bin/env python3
"""Checks a release build the way a user gets it: as an update of the last release, on an emulator.

    tools/fake-ha/release-check.py --old last-release.apk --new new-release.apk [--resign] [--out DIR]

Needs the emulator running (emu.sh start), the fake built (./gradlew :fake-ha:installDist) and an
English system. It starts the fake itself, on FAKE_HA_PORT. It removes Hass Tiles from the emulator
first and only ever talks to an emulator, never to a phone.

1. Installs the old release, connects it to the fake and puts a widget with two entities on the home screen.
2. Updates it to the new one, without opening the app.
3. Checks that the widget kept its entities, that changes in Home Assistant reach it live, that a tap
   on an icon sends exactly one service call, that one that fails shows a message, that the entity's controls and the widget's settings
   open, and that nothing crashed or stopped responding.

--resign signs both APKs with the same throwaway key, for a build that has no release key. Without
it the update also checks that the new APK is signed with the same key as the last release.
"""
import argparse
import json
import os
import re
import subprocess
import sys
import tempfile
import time
import urllib.request
import xml.etree.ElementTree as ET
from pathlib import Path

HERE = Path(__file__).resolve().parent
PKG = "io.github.kopecmi8.hasstiles"
UI = f"{PKG}.ui"
SDK = Path(os.environ.get("ANDROID_HOME") or os.environ.get("ANDROID_SDK_ROOT") or Path.home() / "Library/Android/sdk")
ADB = str(SDK / "platform-tools/adb")
SERIAL = f"emulator-{int(os.environ.get('FAKE_HA_EMU_PORT', '5600'))}"
PORT = int(os.environ.get("FAKE_HA_PORT", "8765"))

LIGHT, LIGHT_NAME = "light.desk", "Desk lamp"
SENSOR, SENSOR_NAME = "sensor.room_temperature", "Room temperature"


class CheckFailed(Exception):
    pass


def step(text):
    print(f"\n== {text}", flush=True)


def ok(text):
    print(f"   ok: {text}", flush=True)


def run(*args, **kwargs):
    return subprocess.run(args, check=True, capture_output=True, text=True, timeout=120, **kwargs).stdout


def adb(*args):
    return run(ADB, "-s", SERIAL, *args)


def shell(command):
    return adb("shell", command)


def emu(*args):
    result = subprocess.run(
        [str(HERE / "emu.sh"), *args], capture_output=True, text=True, timeout=180, env={**os.environ, "FAKE_HA_PKG": PKG},
    )
    if result.returncode != 0:
        raise CheckFailed(f"emu.sh {' '.join(args)}: {result.stdout}{result.stderr}")


def wait_for(what, condition, seconds=30):
    """Polls until [condition] gives something true, and returns that."""
    end = time.monotonic() + seconds
    while True:
        found = condition()
        if found:
            return found
        if time.monotonic() > end:
            raise CheckFailed(f"{what}: not within {seconds} s")
        time.sleep(0.5)


# ---- the screen ----

class Node:
    def __init__(self, element):
        self.text = element.get("text") or element.get("content-desc") or ""
        self.package = element.get("package")
        self.cls = (element.get("class") or "").rsplit(".", 1)[-1]
        self.clickable = element.get("clickable") == "true"
        self.left, self.top, self.right, self.bottom = map(int, re.findall(r"-?\d+", element.get("bounds")))

    def __contains__(self, other):
        return (self.left <= other.left and other.right <= self.right
                and self.top <= other.top and other.bottom <= self.bottom)

    @property
    def center(self):
        return (self.left + self.right) // 2, (self.top + self.bottom) // 2


def screen():
    """What is on the screen; nothing when it can't be read (uiautomator fails while it animates)."""
    try:
        out = shell("rm -f /sdcard/check.xml; uiautomator dump /sdcard/check.xml >/dev/null 2>&1; cat /sdcard/check.xml")
        return [Node(e) for e in ET.fromstring(out.strip()).iter("node")]
    except (subprocess.CalledProcessError, ET.ParseError):
        return []


def find(text, package=PKG, exact=True):
    for node in screen():
        if (node.text == text if exact else text in node.text) and package in (None, node.package):
            return node
    return None


def tap(node):
    shell("input tap %d %d" % node.center)


def tap_text(text, **kwargs):
    tap(wait_for(f"'{text}' on the screen", lambda: find(text, **kwargs)))


def scroll_to(text, **kwargs):
    for _ in range(4):
        if find(text, **kwargs):
            return
        shell("input swipe 500 1500 500 700 300")
        time.sleep(1)


def widget_shows(*texts):
    shown = {node.text for node in screen() if node.package == PKG}
    return all(text in shown for text in texts)


def go_to_widget(*texts):
    """To the page of the home screen with the widget, which may not be the first one."""
    shell("input keyevent KEYCODE_HOME")
    time.sleep(1)
    width, height = map(int, re.findall(r"(\d+)x(\d+)", shell("wm size"))[-1])
    for _ in range(4):
        for _ in range(4):
            if widget_shows(*texts):
                return
            time.sleep(0.5)
        shell(f"input swipe {width * 9 // 10} {height // 2} {width // 10} {height // 2} 200")
        time.sleep(1)
    raise CheckFailed(f"no widget with {', '.join(texts)} on the home screen")


# ---- the fake Home Assistant ----

class Fake:
    def __init__(self, out):
        self.log_file = out / "fake-ha.log"
        with open(self.log_file, "w") as log, open(out / "calls.jsonl", "w") as calls:
            self.process = subprocess.Popen(
                [str(HERE / "build/install/fake-ha/bin/fake-ha"), "--port", str(PORT), "--scenario", "minimal"],
                stdout=calls, stderr=log,
            )
        wait_for("the fake Home Assistant answering", self.answers)

    def answers(self):
        if self.process.poll() is not None:
            raise CheckFailed(f"the fake Home Assistant ended: {self.log_file.read_text()}")
        try:
            return self.calls() is not None
        except OSError:
            return False

    @staticmethod
    def request(method, path, body=None):
        data = None if body is None else json.dumps(body).encode()
        request = urllib.request.Request(f"http://127.0.0.1:{PORT}/fake/{path}", data=data, method=method)
        with urllib.request.urlopen(request, timeout=10) as response:
            return json.load(response)

    def calls(self):
        return self.request("GET", "calls")

    def set_state(self, entity_id, state):
        self.request("POST", f"states/{entity_id}", {"state": state})

    def fail_services(self, status):
        self.request("POST", "fail-services", {"status": status})

    def subscriptions(self):
        return self.log_file.read_text().count("WS subscribe_entities")

    def stop(self):
        self.process.terminate()


# ---- APKs ----

def resign(apk, out, name):
    tools = sorted((SDK / "build-tools").iterdir(), key=lambda d: [int(n) for n in re.findall(r"\d+", d.name)])[-1]
    keystore = out / "throwaway.jks"
    if not keystore.exists():
        run("keytool", "-genkeypair", "-keystore", str(keystore), "-storepass", "throwaway", "-alias", "throwaway",
            "-keyalg", "RSA", "-keysize", "2048", "-validity", "30", "-dname", "CN=release-check")
    signed = out / f"{name}-{apk.name}"
    run(str(tools / "apksigner"), "sign", "--ks", str(keystore), "--ks-pass", "pass:throwaway", "--out", str(signed), str(apk))
    return signed


def install(apk, *options):
    try:
        adb("install", *options, str(apk))
    except subprocess.CalledProcessError as e:
        raise CheckFailed(f"{apk.name} doesn't install: {e.stdout}{e.stderr}")
    version = re.search(r"versionName=(\S+)", shell(f"dumpsys package {PKG}")).group(1)
    ok(f"version {version} is installed")


# ---- the check ----

def add_widget():
    shell(f"am start -W -n {PKG}/{UI}.MainActivity")
    wait_for("the app's settings", lambda: find("Hass Tiles"))
    scroll_to("Add to home screen")
    tap_text("Add to home screen")
    # The launcher asks with a button of the same name; the app's own is still behind it.
    launcher = wait_for("the launcher's question", lambda: next(
        (n for n in screen() if n.package != PKG and n.text.lower() in ("add to home screen", "add automatically")), None,
    ))
    tap(launcher)
    time.sleep(2)
    go_to_widget("Tap to choose entities")
    tap_text("Tap to choose entities")
    tap_text(f"{LIGHT} · ", exact=False)
    time.sleep(1)
    scroll_to(f"{SENSOR} · ", exact=False)  # Below the edge of the screen since 0.8.0's settings.
    tap_text(f"{SENSOR} · ", exact=False)
    time.sleep(1)
    tap_text("Save")
    time.sleep(1)
    go_to_widget(LIGHT_NAME, "Off", SENSOR_NAME)


def light_icon():
    """The icon in the light's tile: a clickable node within the clickable tile that has its name."""
    nodes = [n for n in screen() if n.package == PKG]
    name = next((n for n in nodes if n.text == LIGHT_NAME), None)
    tile = name and next((n for n in nodes if n.clickable and name in n), None)
    return tile and next((n for n in nodes if n.clickable and n is not tile and n in tile), None)


def light_is_on():
    """With its brightness behind it: "On · 100 %"."""
    return any(n.package == PKG and re.match(r"On\b", n.text) for n in screen())


def toast_shown():
    """uiautomator doesn't see toasts; their window is there for as long as they are. Not ErrorToastActivity's."""
    return re.search(r" Toast\}", shell("dumpsys window windows | grep 'Window #'; true"))


def crashes():
    crashed = [line for line in adb("logcat", "-d", "-b", "crash").splitlines() if f"Process: {PKG}" in line]
    unresponsive = [line for line in adb("logcat", "-d", "-b", "events").splitlines() if "am_anr" in line and PKG in line]
    return crashed + unresponsive


def check(old, new, fake):
    step("The last release, with a widget")
    subprocess.run([ADB, "-s", SERIAL, "uninstall", PKG], capture_output=True, timeout=120)
    install(old)
    emu("reverse")
    emu("connect")
    ok("connected to the fake Home Assistant")
    add_widget()
    ok("the widget is on the home screen")

    step("The update")
    before = fake.subscriptions()
    adb("logcat", "-b", "all", "-c")  # A crash of the last release says nothing about the new one.
    install(new, "-r")
    # The app isn't opened: the widgets have to come back by themselves, as after an update from a store.
    wait_for("live updates starting after the update", lambda: fake.subscriptions() > before, 60)
    ok("live updates started by themselves")
    go_to_widget(LIGHT_NAME, SENSOR_NAME)
    ok("the widget kept its entities")

    step("Live updates")
    for light, temperature in (("on", "21.7"), ("off", "18.4")):
        fake.set_state(LIGHT, light)
        fake.set_state(SENSOR, temperature)
        texts = (light.capitalize(), f"{temperature} °C")
        wait_for(f"the widget showing {' and '.join(texts)}", lambda: widget_shows(*texts), 15)
        ok(f"the widget shows {' and '.join(texts)}")

    step("A tap on the light's icon")
    count = len(fake.calls())
    tap(wait_for("the light's icon", light_icon))
    wait_for("a service call", lambda: len(fake.calls()) > count, 15)
    wait_for("the widget showing On", light_is_on, 15)
    time.sleep(5)  # A second call would come late: after a timeout, or from another tap handler.
    calls = fake.calls()[count:]
    if len(calls) != 1 or calls[0]["domain"] != "light" or calls[0]["entity_ids"] != [LIGHT]:
        raise CheckFailed(f"expected one call for {LIGHT}, got {calls}")
    ok(f"one call, {calls[0]['domain']}.{calls[0]['service']}")

    step("A tap that fails")
    # The app has no notification permission, and Android drops toasts of such an app in the background.
    fake.fail_services(502)
    tap(wait_for("the light's icon", light_icon))
    try:
        wait_for("a toast on the screen", toast_shown, 10)
    finally:
        fake.fail_services(None)
    wait_for("the unseen screen that shows the toast gone",
             lambda: "ErrorToastActivity" not in shell("dumpsys activity activities | grep -i resumed; true"), 5)
    wait_for("the widget showing On again", light_is_on, 15)
    ok("a toast says so, and the light is shown as it was")

    step("The app's screens")
    tap_text(LIGHT_NAME)
    wait_for("the light's brightness in its controls", lambda: find("Brightness"), 15)
    ok("the light's controls open")
    shell("input keyevent KEYCODE_HOME")
    shell(f"am start -W -n {PKG}/{UI}.MainActivity")
    wait_for("the connected status", lambda: find("connected", exact=False), 20)
    widget = f"{LIGHT_NAME}, {SENSOR_NAME}"
    scroll_to(widget, exact=False)
    tap_text(widget, exact=False)
    wait_for("the widget's settings", lambda: find("Save"), 20)
    scroll_to(f"{LIGHT} · ", exact=False)
    wait_for("the entities in the widget's settings", lambda: find(f"{LIGHT} · ", exact=False), 20)
    ok("the widget's settings open and list the entities")
    shell("input keyevent KEYCODE_HOME")

    step("Crashes")
    if crashes():
        raise CheckFailed("\n".join(crashes()))
    ok("none")


def save_evidence(out):
    """The screen and the logs, to see what went wrong."""
    print("On the screen:", file=sys.stderr)
    for n in screen():
        if n.text or n.clickable:
            print(f"  {n.package} {n.cls}{' clickable' if n.clickable else ''} "
                  f"[{n.left},{n.top}][{n.right},{n.bottom}] {n.text!r}", file=sys.stderr)
    with open(out / "screen.png", "wb") as f:
        subprocess.run([ADB, "-s", SERIAL, "exec-out", "screencap", "-p"], stdout=f, timeout=60)
    for name, args in (("screen.xml", ("shell", "cat /sdcard/check.xml")), ("logcat.txt", ("logcat", "-d", "-b", "all"))):
        with open(out / name, "wb") as f:
            subprocess.run([ADB, "-s", SERIAL, *args], stdout=f, timeout=60)


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--old", type=Path, required=True)
    parser.add_argument("--new", type=Path, required=True)
    parser.add_argument("--resign", action="store_true")
    parser.add_argument("--out", type=Path, help="folder for logs and the last screen (default: a temporary one)")
    args = parser.parse_args()
    out = args.out or Path(tempfile.mkdtemp(prefix="release-check-"))
    out.mkdir(parents=True, exist_ok=True)

    old, new = args.old, args.new
    if args.resign:
        # Its own folder, so [out] can be shared without the key.
        keys = Path(tempfile.mkdtemp(prefix="release-check-key-"))
        old, new = resign(old, keys, "old"), resign(new, keys, "new")
    fake = Fake(out)
    try:
        check(old, new, fake)
    except (CheckFailed, subprocess.SubprocessError, OSError, AttributeError) as e:
        print(f"\nFAILED: {e}\nLogs and the last screen: {out}", file=sys.stderr)
        save_evidence(out)
        return 1
    finally:
        fake.stop()
    print("\nThe release build works as an update of the last release.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
