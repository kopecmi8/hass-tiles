#!/usr/bin/env python3
"""A fake Home Assistant for trying Hass Tiles on an emulator. Python 3 standard library only.

Serves the parts of Home Assistant's REST and WebSocket APIs the app uses, with entities, areas and
devices from a JSON scenario file. Any non-empty token is accepted (use an obvious dummy such as
"fake-token"). Every service call is printed to stdout as one JSON line, so a check can count them.

    python3 tools/fake-ha/fake_ha.py                      # scenarios/home.json on 127.0.0.1:8765
    python3 tools/fake-ha/fake_ha.py --port 8766 --scenario my.json --calls calls.jsonl

See README.md next to this file.
"""
import argparse
import base64
import datetime as dt
import hashlib
import json
import math
import os
import struct
import sys
import threading
import time
import urllib.parse
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

HERE = os.path.dirname(os.path.abspath(__file__))
WS_GUID = "258EAFA5-E914-47DA-95CA-C5AB0DC85B11"
VACUUM_STATUS = {"cleaning": "Cleaning", "paused": "Paused", "idle": "Idle", "returning": "Returning to dock",
                 "docked": "Charging"}
ON_OFF_DOMAINS = {"light", "switch", "fan", "input_boolean", "automation", "siren", "humidifier", "remote"}


def now_iso():
    return dt.datetime.now(dt.timezone.utc).isoformat()


def iso_ts(iso):
    """ISO time -> epoch seconds, or now when it doesn't parse."""
    try:
        return dt.datetime.fromisoformat(iso.replace("Z", "+00:00")).timestamp()
    except (ValueError, AttributeError):
        return time.time()


def number(value):
    try:
        return float(value)
    except (TypeError, ValueError):
        return None


class Home:
    """The scenario's entities, areas and devices, and what service calls do to them."""

    def __init__(self, scenario, settle):
        self.lock = threading.RLock()
        self.settle = settle
        self.config = {"location_name": "Fake Home", "version": "2026.12.0", "unit_system": {"temperature": "°C"},
                       "time_zone": "Europe/Prague", "state": "RUNNING"}
        self.config.update(scenario.get("config", {}))
        self.areas = scenario.get("areas", [])
        self.devices = scenario.get("devices", [])
        self.registry = {}  # entity_id -> what the entity registry knows (area, device, category, ...)
        self.states = {}  # entity_id -> state object as /api/states returns it
        self.history = {}  # entity_id -> {"amplitude": x} or None for none
        stamp = now_iso()
        for e in scenario.get("entities", []):
            eid = e["entity_id"]
            self.states[eid] = {"entity_id": eid, "state": str(e.get("state", "unknown")),
                                "attributes": dict(e.get("attributes", {})),
                                "last_changed": stamp, "last_updated": stamp,
                                "context": {"id": "fake", "parent_id": None, "user_id": None}}
            self.registry[eid] = {k: e.get(k) for k in ("area_id", "device_id", "entity_category", "hidden", "options")}
            h = e.get("history", {})
            self.history[eid] = None if h is False else (h if isinstance(h, dict) else {})
        self.calls = []
        self.listeners = []  # callables(changed: list of (old, new)) for WebSocket subscribers

    # ---- reading ----

    def all_states(self):
        with self.lock:
            return json.loads(json.dumps(list(self.states.values())))

    def state(self, eid):
        with self.lock:
            s = self.states.get(eid)
            return json.loads(json.dumps(s)) if s else None

    def area_of(self, eid):
        r = self.registry.get(eid, {})
        if r.get("area_id"):
            return r["area_id"]
        device = next((d for d in self.devices if d.get("id") == r.get("device_id")), None)
        return device.get("area_id") if device else None

    def area(self, area_id):
        a = next((a for a in self.areas if a["area_id"] == area_id), None)
        if a is None:
            return None
        members = [eid for eid in self.states if self.area_of(eid) == area_id
                   and not self.registry[eid].get("entity_category") and not self.registry[eid].get("hidden")]
        return dict(a, members=members)

    # ---- registries, as the WebSocket API gives them ----

    def entity_registry_for_display(self):
        categories = {"0": "config", "1": "diagnostic"}
        index = {v: int(k) for k, v in categories.items()}
        entities = []
        for eid, r in self.registry.items():
            e = {"ei": eid}
            if r.get("area_id"):
                e["ai"] = r["area_id"]
            if r.get("device_id"):
                e["di"] = r["device_id"]
            if r.get("entity_category") in index:
                e["ec"] = index[r["entity_category"]]
            if r.get("hidden"):
                e["hb"] = True
            entities.append(e)
        return {"entity_categories": categories, "entities": entities}

    def device_registry(self):
        return [dict({"name": d.get("id"), "area_id": None}, **d) for d in self.devices]

    def area_registry(self):
        keys = ("area_id", "name", "icon", "floor_id", "temperature_entity_id", "humidity_entity_id")
        return [dict({"aliases": [], "labels": [], "picture": None}, **{k: a.get(k) for k in keys}) for a in self.areas]

    def entity_registry_entry(self, eid):
        if eid not in self.registry:
            return None
        r = self.registry[eid]
        return {"entity_id": eid, "area_id": r.get("area_id"), "device_id": r.get("device_id"),
                "entity_category": r.get("entity_category"), "hidden_by": "user" if r.get("hidden") else None,
                "options": r.get("options") or {}, "platform": "fake", "name": None}

    # ---- history ----

    def _wave(self, eid, base, t):
        """A daily wave, [amplitude] either side of its mean, that reaches [base] now. The same entity
        always draws the same line."""
        h = self.history.get(eid) or {}
        amplitude = h.get("amplitude", max(abs(base) * 0.1, 1.0))
        phase = int(hashlib.md5(eid.encode()).hexdigest()[:6], 16) % 628 / 100
        day = lambda at: math.sin(2 * math.pi * at / 86400 + phase)  # noqa: E731
        return base + amplitude * (day(t) - day(time.time()))

    def history_between(self, eid, start, end):
        """Recorded states from [start] to [end] (epoch s), the first one being the state at [start]."""
        s = self.state(eid)
        if s is None:
            return []
        base = number(s["state"])
        if base is None or self.history.get(eid) is None:
            return [{"entity_id": eid, "state": s["state"], "last_changed": dt_iso(start)}]
        step = max((end - start) / 96, 300)
        points, t = [], start
        while t < end:
            points.append({"state": str(round(self._wave(eid, base, t), 1)), "last_changed": dt_iso(t)})
            t += step
        points.append({"state": s["state"], "last_changed": dt_iso(min(end, time.time()))})
        points[0]["entity_id"] = eid
        return points

    def statistics(self, eid, start, end):
        """Hourly mean, min and max, for sensors with a state_class (others have no statistics)."""
        s = self.state(eid)
        if s is None or "state_class" not in s["attributes"] or self.history.get(eid) is None:
            return []
        base = number(s["state"])
        if base is None:
            return []
        rows, t = [], math.floor(start / 3600) * 3600
        while t < min(end, time.time()):
            mean = self._wave(eid, base, t + 1800)
            rows.append({"start": int(t * 1000), "end": int((t + 3600) * 1000),
                         "mean": round(mean, 2), "min": round(mean - 0.4, 2), "max": round(mean + 0.4, 2)})
            t += 3600
        return rows

    # ---- changes ----

    def set_state(self, eid, state=None, attributes=None):
        """Changes an entity as if something outside the app did; returns its new state."""
        with self.lock:
            s = self.states.get(eid)
            if s is None:
                s = self.states[eid] = {"entity_id": eid, "state": "unknown", "attributes": {},
                                        "last_changed": now_iso(), "last_updated": now_iso(),
                                        "context": {"id": "fake", "parent_id": None, "user_id": None}}
                self.registry[eid] = {}
                self.history[eid] = {}
            old = json.loads(json.dumps(s))
            stamp = now_iso()
            if state is not None and str(state) != s["state"]:
                s["state"] = str(state)
                s["last_changed"] = stamp
            if attributes:
                s["attributes"].update(attributes)
            s["last_updated"] = stamp
            new = json.loads(json.dumps(s))
        self._notify([(old, new)])
        return new

    def _notify(self, changes):
        for listener in list(self.listeners):
            try:
                listener(changes)
            except OSError:
                pass

    def _later(self, eid, expected, state, attributes=None):
        """After [settle] seconds, moves [eid] on to [state] if it is still [expected] (opening -> open)."""
        def run():
            if self.state(eid) and self.state(eid)["state"] == expected:
                self.set_state(eid, state, attributes)
        timer = threading.Timer(self.settle, run)
        timer.daemon = True
        timer.start()

    def call_service(self, domain, service, data):
        """Records the call and applies it; returns the states it changed, as HA does."""
        ids = data.get("entity_id", [])
        ids = [ids] if isinstance(ids, str) else list(ids)
        record = {"time": now_iso(), "domain": domain, "service": service, "entity_ids": ids,
                  "data": {k: v for k, v in data.items() if k != "entity_id"}}
        with self.lock:
            self.calls.append(record)
        changed = []
        for eid in ids:
            if self.state(eid) is None:
                continue
            new = self._apply(eid, domain, service, data)
            if new is not None:
                changed.append(new)
        return record, changed

    def _apply(self, eid, domain, service, data):
        s = self.state(eid)
        st, a = s["state"], s["attributes"]
        d = eid.split(".", 1)[0]
        stamp = now_iso()
        set_ = lambda state=None, **attrs: self.set_state(eid, state, attrs)  # noqa: E731

        if service in ("toggle", "turn_on", "turn_off") and (d in ON_OFF_DOMAINS or d == "script"):
            on = {"turn_on": True, "turn_off": False}.get(service, st != "on")
            attrs = {}
            if d == "light" and on:
                if "brightness" in data:
                    attrs["brightness"] = data["brightness"]
                elif "brightness_pct" in data:
                    attrs["brightness"] = round(data["brightness_pct"] * 2.55)
                elif a.get("brightness") is None and "brightness" in a:
                    attrs["brightness"] = 255
                for key in ("rgb_color", "hs_color", "color_temp_kelvin", "color_temp"):
                    if key in data:
                        attrs[key] = data[key]
            if d == "script" and on:
                self._later(eid, "on", "off")
            return set_("on" if on else "off", **attrs)
        if d == "fan" and service == "set_percentage":
            pct = data.get("percentage", 0)
            return set_("on" if pct > 0 else "off", percentage=pct)
        if d == "cover":
            return self._move(eid, st, service.replace("_cover", ""), data.get("position"), "current_position")
        if d == "valve":
            return self._move(eid, st, service.replace("_valve", ""), data.get("position"), "current_position")
        if d == "lock" and service in ("lock", "unlock", "open"):
            moving, target = {"lock": ("locking", "locked"), "unlock": ("unlocking", "unlocked"),
                              "open": ("opening", "open")}[service]
            self._later(eid, moving, target)
            return set_(moving)
        if d in ("button", "input_button") and service == "press":
            return set_(stamp)
        if d == "scene" and service == "turn_on":
            return set_(stamp)
        if d == "media_player":
            return self._media(eid, st, service, data)
        if d == "vacuum":
            nxt = {"start": "cleaning", "clean_spot": "cleaning", "clean_area": "cleaning", "pause": "paused",
                   "stop": "idle", "return_to_base": "returning", "turn_on": "cleaning", "turn_off": "docked"}
            if service == "set_fan_speed":
                return set_(None, fan_speed=data.get("fan_speed"))
            if service == "return_to_base":
                self._later(eid, "returning", "docked", {"status": VACUUM_STATUS["docked"]})
            if service in nxt:
                return set_(nxt[service], status=VACUUM_STATUS[nxt[service]])
            return None
        if d == "climate":
            if service == "set_temperature":
                attrs = {k: data[k] for k in ("temperature", "target_temp_low", "target_temp_high") if k in data}
                return set_(data.get("hvac_mode"), **attrs)
            if service == "set_hvac_mode":
                return set_(data.get("hvac_mode"))
            if service in ("turn_off", "turn_on", "toggle"):
                on = {"turn_on": True, "turn_off": False}.get(service, st == "off")
                modes = [m for m in a.get("hvac_modes", ["heat"]) if m != "off"] or ["heat"]
                return set_(modes[0] if on else "off")
            return None
        if d == "alarm_control_panel":
            if service == "alarm_disarm":
                return set_("disarmed")
            if service.startswith("alarm_arm_"):
                return set_("armed_" + service[len("alarm_arm_"):])
            if service == "alarm_trigger":
                return set_("triggered")
        if d == "water_heater" and service == "set_temperature":
            return set_(None, temperature=data.get("temperature"))
        if d == "humidifier" and service == "set_humidity":
            return set_(None, humidity=data.get("humidity"))
        if d == "lawn_mower":
            nxt = {"start_mowing": "mowing", "pause": "paused", "dock": "returning"}
            if service == "dock":
                self._later(eid, "returning", "docked")
            return set_(nxt[service]) if service in nxt else None
        return None

    def _move(self, eid, st, verb, position, key):
        """Covers and valves: open/close go through opening/closing; stop halts where they are."""
        if verb == "toggle":
            verb = "close" if st in ("open", "opening") else "open"
        if verb == "open":
            self._later(eid, "opening", "open", {key: 100})
            return self.set_state(eid, "opening")
        if verb == "close":
            self._later(eid, "closing", "closed", {key: 0})
            return self.set_state(eid, "closing")
        if verb == "stop":
            s = self.state(eid)
            pos = s["attributes"].get(key)
            return self.set_state(eid, "closed" if pos == 0 else "open")
        if verb == "set_position" and position is not None:
            return self.set_state(eid, "open" if position > 0 else "closed", {key: position})
        return None

    def _media(self, eid, st, service, data):
        nxt = {"media_play": "playing", "media_pause": "paused", "media_stop": "idle", "turn_off": "off",
               "turn_on": "idle", "media_play_pause": "paused" if st == "playing" else "playing"}
        if service == "toggle":
            return self.set_state(eid, "off" if st != "off" else "idle")
        if service in nxt:
            return self.set_state(eid, nxt[service])
        if service == "volume_set":
            return self.set_state(eid, None, {"volume_level": data.get("volume_level")})
        if service == "volume_mute":
            return self.set_state(eid, None, {"is_volume_muted": data.get("is_volume_muted")})
        if service in ("media_next_track", "media_previous_track"):
            title = self.state(eid)["attributes"].get("media_title") or "Track"
            return self.set_state(eid, None, {"media_title": title + (" ›" if service == "media_next_track" else " ‹")})
        return None


def dt_iso(epoch):
    return dt.datetime.fromtimestamp(epoch, dt.timezone.utc).isoformat()


def compressed(state):
    """A state the way subscribe_entities sends it: s = state, a = attributes, lc/lu = epoch seconds."""
    return {"s": state["state"], "a": state["attributes"], "c": state.get("context", {}).get("id", ""),
            "lc": iso_ts(state["last_changed"]), "lu": iso_ts(state["last_updated"])}


def diff(old, new):
    plus = {}
    if old["state"] != new["state"]:
        plus["s"] = new["state"]
        plus["lc"] = iso_ts(new["last_changed"])
    changed = {k: v for k, v in new["attributes"].items() if old["attributes"].get(k) != v}
    if changed:
        plus["a"] = changed
    plus["lu"] = iso_ts(new["last_updated"])
    out = {"+": plus}
    removed = [k for k in old["attributes"] if k not in new["attributes"]]
    if removed:
        out["-"] = {"a": removed}
    return out


class WebSocket:
    """Just enough of RFC 6455 for one Home Assistant client: text frames, ping, close."""

    def __init__(self, sock):
        self.sock = sock
        self.send_lock = threading.Lock()

    def _read_exact(self, n):
        buf = b""
        while len(buf) < n:
            chunk = self.sock.recv(n - len(buf))
            if not chunk:
                raise ConnectionError("closed")
            buf += chunk
        return buf

    def receive(self):
        """The next text message, or None when the client closes."""
        message = b""
        while True:
            b1, b2 = self._read_exact(2)
            fin, opcode, masked, length = b1 & 0x80, b1 & 0x0F, b2 & 0x80, b2 & 0x7F
            if length == 126:
                length = struct.unpack(">H", self._read_exact(2))[0]
            elif length == 127:
                length = struct.unpack(">Q", self._read_exact(8))[0]
            mask = self._read_exact(4) if masked else b"\0\0\0\0"
            payload = bytes(c ^ mask[i % 4] for i, c in enumerate(self._read_exact(length)))
            if opcode == 0x8:
                self._frame(0x8, payload[:2])
                return None
            if opcode == 0x9:
                self._frame(0xA, payload)
                continue
            if opcode == 0xA:
                continue
            message += payload
            if fin:
                return message.decode("utf-8")

    def _frame(self, opcode, payload):
        n = len(payload)
        header = bytes([0x80 | opcode])
        if n < 126:
            header += bytes([n])
        elif n < 65536:
            header += bytes([126]) + struct.pack(">H", n)
        else:
            header += bytes([127]) + struct.pack(">Q", n)
        with self.send_lock:
            self.sock.sendall(header + payload)

    def send(self, obj):
        self._frame(0x1, json.dumps(obj).encode("utf-8"))


class Handler(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"  # OkHttp over adb reverse breaks on HTTP/1.0 POSTs
    server_version = "FakeHomeAssistant/1"
    home: Home = None
    options = None

    # ---- plumbing ----

    def log_message(self, fmt, *args):
        if not self.options.quiet:
            sys.stderr.write("%s %s\n" % (time.strftime("%H:%M:%S"), fmt % args))

    def _send(self, code, obj):
        body = json.dumps(obj).encode("utf-8")
        self.send_response(code)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def _authorized(self):
        auth = self.headers.get("Authorization", "")
        if self.options.reject_token or not auth.startswith("Bearer ") or not auth[7:].strip():
            self._send(401, {"message": "Invalid authentication"})
            return False
        return True

    def _body(self):
        n = int(self.headers.get("Content-Length") or 0)
        raw = self.rfile.read(n) if n else b""
        try:
            return json.loads(raw or b"{}")
        except ValueError:
            return None

    # ---- REST ----

    def do_GET(self):
        url = urllib.parse.urlsplit(self.path)
        path, query = url.path, urllib.parse.parse_qs(url.query, keep_blank_values=True)
        if path == "/api/websocket" and self.headers.get("Upgrade", "").lower() == "websocket":
            return self._websocket()
        if path.startswith("/fake/"):
            return self._fake_get(path)
        if not self._authorized():
            return
        if path == "/api/":
            return self._send(200, {"message": "API running."})
        if path == "/api/config":
            return self._send(200, self.home.config)
        if path == "/api/states":
            return self._send(200, self.home.all_states())
        if path.startswith("/api/states/"):
            s = self.home.state(urllib.parse.unquote(path[len("/api/states/"):]))
            return self._send(200, s) if s else self._send(404, {"message": "Entity not found."})
        if path.startswith("/api/history/period"):
            start_text = urllib.parse.unquote(path[len("/api/history/period/"):]) or None
            end = iso_ts(query["end_time"][0]) if "end_time" in query else time.time()
            start = iso_ts(start_text) if start_text else end - 86400
            ids = ",".join(query.get("filter_entity_id", [""])).split(",")
            return self._send(200, [h for h in (self.home.history_between(e, start, end) for e in ids if e) if h])
        self._send(404, {"message": "Not found"})

    def do_POST(self):
        path = urllib.parse.urlsplit(self.path).path
        if path.startswith("/fake/"):
            return self._fake_post(path)
        if not self._authorized():
            return
        parts = path.strip("/").split("/")
        if len(parts) == 4 and parts[:2] == ["api", "services"]:
            data = self._body()
            if not isinstance(data, dict):
                return self._send(400, {"message": "Invalid JSON specified."})
            if self.options.delay:
                time.sleep(self.options.delay)
            record, changed = self.home.call_service(parts[2], parts[3], data)
            line = json.dumps(record, ensure_ascii=False)
            print(line, flush=True)
            if self.options.calls:
                with open(self.options.calls, "a", encoding="utf-8") as f:
                    f.write(line + "\n")
            return self._send(200, changed)
        self._send(404, {"message": "Not found"})

    def do_DELETE(self):
        if urllib.parse.urlsplit(self.path).path == "/fake/calls":
            with self.home.lock:
                self.home.calls.clear()
            return self._send(200, [])
        self._send(404, {"message": "Not found"})

    # ---- test hooks (no token: the fake only listens on localhost) ----

    def _fake_get(self, path):
        if path == "/fake/calls":
            with self.home.lock:
                return self._send(200, list(self.home.calls))
        if path.startswith("/fake/areas/"):
            area = self.home.area(urllib.parse.unquote(path[len("/fake/areas/"):]))
            return self._send(200, area) if area else self._send(404, {"message": "No such area"})
        if path == "/fake/areas":
            return self._send(200, [self.home.area(a["area_id"]) for a in self.home.areas])
        self._send(404, {"message": "Not found"})

    def _fake_post(self, path):
        """POST /fake/states/<entity_id> {"state": ..., "attributes": {...}}: a change made outside the app."""
        if path.startswith("/fake/states/"):
            body = self._body() or {}
            new = self.home.set_state(urllib.parse.unquote(path[len("/fake/states/"):]),
                                      body.get("state"), body.get("attributes"))
            return self._send(200, new)
        self._send(404, {"message": "Not found"})

    # ---- WebSocket API ----

    def _websocket(self):
        key = self.headers.get("Sec-WebSocket-Key", "")
        accept = base64.b64encode(hashlib.sha1((key + WS_GUID).encode()).digest()).decode()
        self.send_response(101, "Switching Protocols")
        self.send_header("Upgrade", "websocket")
        self.send_header("Connection", "Upgrade")
        self.send_header("Sec-WebSocket-Accept", accept)
        self.end_headers()
        self.wfile.flush()
        self.close_connection = True
        ws = WebSocket(self.connection)
        subscriptions = {}  # subscription id -> set of entity ids, or None for all
        listener = None
        try:
            ws.send({"type": "auth_required", "ha_version": self.home.config["version"]})
            auth = json.loads(ws.receive() or "{}")
            if self.options.reject_token or auth.get("type") != "auth" or not auth.get("access_token"):
                ws.send({"type": "auth_invalid", "message": "Invalid access token or password"})
                return
            ws.send({"type": "auth_ok", "ha_version": self.home.config["version"]})

            def on_change(changes):
                for sub_id, wanted in list(subscriptions.items()):
                    c = {new["entity_id"]: diff(old, new) for old, new in changes
                         if wanted is None or new["entity_id"] in wanted}
                    if c:
                        ws.send({"id": sub_id, "type": "event", "event": {"c": c}})

            listener = on_change
            self.home.listeners.append(listener)
            while True:
                text = ws.receive()
                if text is None:
                    return
                msg = json.loads(text)
                self.log_message("WS %s", msg.get("type"))
                self._ws_command(ws, msg, subscriptions)
        except (ConnectionError, OSError, ValueError):
            pass
        finally:
            if listener in self.home.listeners:
                self.home.listeners.remove(listener)

    def _ws_command(self, ws, msg, subscriptions):
        mid, kind = msg.get("id"), msg.get("type")

        def ok(result=None):
            ws.send({"id": mid, "type": "result", "success": True, "result": result})

        def error(code, message):
            ws.send({"id": mid, "type": "result", "success": False, "error": {"code": code, "message": message}})

        home = self.home
        if kind == "ping":
            ws.send({"id": mid, "type": "pong"})
        elif kind == "subscribe_entities":
            wanted = set(msg["entity_ids"]) if msg.get("entity_ids") else None
            subscriptions[mid] = wanted
            ok()
            states = [s for s in home.all_states() if wanted is None or s["entity_id"] in wanted]
            ws.send({"id": mid, "type": "event", "event": {"a": {s["entity_id"]: compressed(s) for s in states}}})
        elif kind == "unsubscribe_events":
            subscriptions.pop(msg.get("subscription"), None)
            ok()
        elif kind == "get_states":
            ok(home.all_states())
        elif kind == "get_config":
            ok(home.config)
        elif kind in ("config/entity_registry/list_for_display",):
            ok(home.entity_registry_for_display())
        elif kind == "config/device_registry/list":
            ok(home.device_registry())
        elif kind == "config/area_registry/list":
            ok(home.area_registry())
        elif kind == "config/entity_registry/get":
            entry = home.entity_registry_entry(msg.get("entity_id"))
            ok(entry) if entry else error("not_found", "Entity not found")
        elif kind == "recorder/statistics_during_period":
            start = iso_ts(msg.get("start_time"))
            end = iso_ts(msg["end_time"]) if msg.get("end_time") else time.time()
            ok({e: rows for e in msg.get("statistic_ids", []) if (rows := home.statistics(e, start, end))})
        elif kind == "call_service":
            data = dict(msg.get("service_data") or {})
            target = msg.get("target") or {}
            if "entity_id" in target:
                data["entity_id"] = target["entity_id"]
            record, _ = home.call_service(msg.get("domain"), msg.get("service"), data)
            print(json.dumps(record, ensure_ascii=False), flush=True)
            ok({"context": {"id": "fake"}})
        else:
            error("unknown_command", "Unknown command: %s" % kind)


def main():
    parser = argparse.ArgumentParser(description="A fake Home Assistant for trying Hass Tiles.")
    parser.add_argument("--port", type=int, default=8765, help="port to listen on (default 8765)")
    parser.add_argument("--bind", default="127.0.0.1", help="address to listen on (default 127.0.0.1)")
    parser.add_argument("--scenario", default=os.path.join(HERE, "scenarios", "home.json"),
                        help="JSON file with the entities, areas and devices (default scenarios/home.json)")
    parser.add_argument("--calls", help="also append each service call, as one JSON line, to this file")
    parser.add_argument("--delay", type=float, default=0.0,
                        help="seconds each service call takes, to see the app's busy state (default 0)")
    parser.add_argument("--settle", type=float, default=2.0,
                        help="seconds until opening/closing/returning ends in open/closed/docked (default 2)")
    parser.add_argument("--reject-token", action="store_true",
                        help="answer every request as if the token were revoked (401, auth_invalid)")
    parser.add_argument("--quiet", action="store_true", help="don't log requests to stderr")
    options = parser.parse_args()

    with open(options.scenario, encoding="utf-8") as f:
        scenario = json.load(f)
    Handler.home = Home(scenario, options.settle)
    Handler.options = options
    server = ThreadingHTTPServer((options.bind, options.port), Handler)
    server.daemon_threads = True
    sys.stderr.write("Fake Home Assistant on http://%s:%d (%s, %d entities, %d areas); any token works.\n" % (
        options.bind, options.port, os.path.basename(options.scenario), len(Handler.home.states),
        len(Handler.home.areas)))
    try:
        server.serve_forever()
    except KeyboardInterrupt:
        pass


if __name__ == "__main__":
    main()
