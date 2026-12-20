#!/usr/bin/env python3
"""Checks the fake Home Assistant itself: python3 tools/fake-ha/test_fake_ha.py"""
import base64
import json
import os
import socket
import struct
import subprocess
import sys
import time
import unittest
import urllib.error
import urllib.request

HERE = os.path.dirname(os.path.abspath(__file__))
TOKEN = "fake-token"


def free_port():
    with socket.socket() as s:
        s.bind(("127.0.0.1", 0))
        return s.getsockname()[1]


class Client:
    """A minimal WebSocket client, as the app talks to /api/websocket."""

    def __init__(self, port):
        self.sock = socket.create_connection(("127.0.0.1", port), timeout=5)
        key = base64.b64encode(os.urandom(16)).decode()
        self.sock.sendall((
            "GET /api/websocket HTTP/1.1\r\nHost: localhost\r\nUpgrade: websocket\r\nConnection: Upgrade\r\n"
            "Sec-WebSocket-Key: %s\r\nSec-WebSocket-Version: 13\r\n\r\n" % key).encode())
        head = b""
        while b"\r\n\r\n" not in head:
            head += self.sock.recv(1)
        assert b" 101 " in head.split(b"\r\n")[0], head

    def _exact(self, n):
        buf = b""
        while len(buf) < n:
            chunk = self.sock.recv(n - len(buf))
            if not chunk:
                raise ConnectionError
            buf += chunk
        return buf

    def receive(self):
        b1, b2 = self._exact(2)
        n = b2 & 0x7F
        if n == 126:
            n = struct.unpack(">H", self._exact(2))[0]
        elif n == 127:
            n = struct.unpack(">Q", self._exact(8))[0]
        return json.loads(self._exact(n))

    def send(self, obj):
        payload = json.dumps(obj).encode()
        mask = os.urandom(4)
        n = len(payload)
        header = bytes([0x81]) + (bytes([0x80 | n]) if n < 126 else bytes([0x80 | 126]) + struct.pack(">H", n))
        self.sock.sendall(header + mask + bytes(c ^ mask[i % 4] for i, c in enumerate(payload)))

    def login(self):
        assert self.receive()["type"] == "auth_required"
        self.send({"type": "auth", "access_token": TOKEN})
        return self.receive()

    def ask(self, mid, kind, **extra):
        self.send(dict({"id": mid, "type": kind}, **extra))
        return self.receive()


class FakeHaTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.port = free_port()
        cls.server = subprocess.Popen(
            [sys.executable, os.path.join(HERE, "fake_ha.py"), "--port", str(cls.port), "--settle", "0.3", "--quiet"],
            stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
        for _ in range(50):
            try:
                socket.create_connection(("127.0.0.1", cls.port), timeout=0.2).close()
                break
            except OSError:
                time.sleep(0.1)

    @classmethod
    def tearDownClass(cls):
        cls.server.terminate()
        cls.server.wait()

    def request(self, path, body=None, token=TOKEN, method=None):
        req = urllib.request.Request("http://127.0.0.1:%d%s" % (self.port, path),
                                     data=json.dumps(body).encode() if body is not None else None, method=method)
        if token:
            req.add_header("Authorization", "Bearer " + token)
        with urllib.request.urlopen(req, timeout=5) as r:
            return json.load(r)

    def test_any_token_but_none(self):
        self.assertEqual(self.request("/api/")["message"], "API running.")
        with self.assertRaises(urllib.error.HTTPError) as e:
            self.request("/api/", token=None)
        self.assertEqual(e.exception.code, 401)

    def test_states_and_config(self):
        self.assertEqual(self.request("/api/config")["location_name"], "Fake Home")
        ids = {s["entity_id"] for s in self.request("/api/states")}
        self.assertIn("vacuum.robot", ids)
        self.assertEqual(self.request("/api/states/cover.garage_door")["state"], "closed")
        with self.assertRaises(urllib.error.HTTPError) as e:
            self.request("/api/states/light.nope")
        self.assertEqual(e.exception.code, 404)

    def test_service_call_is_logged_and_changes_state(self):
        self.request("/fake/calls", method="DELETE")
        changed = self.request("/api/services/switch/toggle", {"entity_id": "switch.coffee_maker"})
        self.assertEqual(changed[0]["state"], "on")
        calls = self.request("/fake/calls")
        self.assertEqual([(c["domain"], c["service"], c["entity_ids"]) for c in calls],
                         [("switch", "toggle", ["switch.coffee_maker"])])

    def test_cover_goes_through_closing(self):
        self.request("/api/services/cover/open_cover", {"entity_id": "cover.bedroom_curtain"})
        self.assertEqual(self.request("/api/states/cover.bedroom_curtain")["state"], "opening")
        time.sleep(0.6)
        s = self.request("/api/states/cover.bedroom_curtain")
        self.assertEqual((s["state"], s["attributes"]["current_position"]), ("open", 100))

    def test_history_ends_at_current_state(self):
        now = time.time()
        start = time.strftime("%Y-%m-%dT%H:%M:%S+00:00", time.gmtime(now - 86400))
        h = self.request("/api/history/period/%s?filter_entity_id=sensor.outdoor_temperature&minimal_response" % start)
        self.assertGreater(len(h[0]), 20)
        self.assertEqual(h[0][0]["entity_id"], "sensor.outdoor_temperature")
        self.assertEqual(h[0][-1]["state"], "3.4")

    def test_group_members_of_an_area(self):
        area = self.request("/fake/areas/hallway")
        self.assertIn("vacuum.robot", area["members"])  # through its device
        self.assertNotIn("sensor.robot_battery", area["members"])  # hidden

    def test_websocket(self):
        ws = Client(self.port)
        self.addCleanup(ws.sock.close)
        self.assertEqual(ws.login()["type"], "auth_ok")
        registry = ws.ask(1, "config/entity_registry/list_for_display")["result"]
        by_id = {e["ei"]: e for e in registry["entities"]}
        self.assertEqual(by_id["sensor.thermostat_signal"]["ec"], 1)
        self.assertTrue(by_id["sensor.robot_battery"]["hb"])
        self.assertEqual(ws.ask(2, "config/area_registry/list")["result"][0]["area_id"], "living_room")
        self.assertTrue(ws.ask(3, "config/device_registry/list")["success"])
        entry = ws.ask(4, "config/entity_registry/get", entity_id="vacuum.robot")["result"]
        self.assertEqual(entry["options"]["vacuum"]["area_mapping"]["kitchen"], ["2"])
        self.assertEqual(ws.ask(5, "config/entity_registry/get", entity_id="light.nope")["error"]["code"], "not_found")
        stats = ws.ask(6, "recorder/statistics_during_period", start_time="2000-01-01T00:00:00Z",
                       statistic_ids=["sensor.living_room_temperature"], period="hour")["result"]
        self.assertIn("mean", stats["sensor.living_room_temperature"][0])

        self.assertTrue(ws.ask(7, "subscribe_entities", entity_ids=["light.kitchen_strip"])["success"])
        added = ws.receive()["event"]["a"]
        self.assertEqual(list(added), ["light.kitchen_strip"])
        self.request("/api/services/light/turn_on", {"entity_id": "light.kitchen_strip"})
        change = ws.receive()
        self.assertEqual(change["id"], 7)
        self.assertEqual(change["event"]["c"]["light.kitchen_strip"]["+"]["s"], "on")

    def test_websocket_rejects_an_empty_token(self):
        ws = Client(self.port)
        self.addCleanup(ws.sock.close)
        self.assertEqual(ws.receive()["type"], "auth_required")
        ws.send({"type": "auth", "access_token": ""})
        self.assertEqual(ws.receive()["type"], "auth_invalid")


if __name__ == "__main__":
    unittest.main()
