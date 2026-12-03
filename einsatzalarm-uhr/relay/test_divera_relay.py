"""Tests für den Vermittlungsdienst (ohne echte DIVERA-/Firebase-Verbindung).

Ausführen:  python -m pytest test_divera_relay.py
"""

import asyncio
import json
import time
from pathlib import Path

import divera_relay as r


def test_topic_matches_watch_app():
    # Derselbe Testwert steht in der Uhr-App (ConfigTest.kt).
    assert r.topic_for("abc123") == "alarm_6ca13d52ca70c883e0f0bb101e425a89"
    assert r.topic_for("  abc123\n") == r.topic_for("abc123")


def test_extract_status_options_prefers_alarm_sorting():
    pull = {"data": {"cluster": {
        "status": {
            "1": {"id": 1, "name": "Komme", "color_hex": "#00ff00", "show_on_alarm": True},
            "2": {"id": 2, "name": "Komme nicht", "color_hex": "ff0000", "show_on_alarm": True},
            "3": {"id": 3, "name": "Urlaub", "show_on_alarm": False},
            "4": {"id": 4, "name": "Versteckt", "hidden": True},
        },
        "statussorting": [3, 1, 2, 4],
        "statussorting_alarm": [1, 2, 4],
    }}}
    opts = r.extract_status_options(pull)
    assert [o["id"] for o in opts] == [1, 2]
    assert opts[0] == {"id": 1, "n": "Komme", "c": "#00ff00"}


def test_extract_status_options_fallbacks():
    pull = {"data": {"cluster": {"status": [
        {"id": 7, "name": "Komme", "show_on_alarm": True},
        {"id": 8, "name": "Frei"},
    ]}}}
    assert [o["id"] for o in r.extract_status_options(pull)] == [7]
    assert r.extract_status_options({"data": {}}) == []


def test_is_relevant():
    now = time.time()
    base = {"id": 1, "date": int(now) - 60}
    assert r.is_relevant(base, now, 1800, True)
    assert not r.is_relevant({**base, "closed": True}, now, 1800, True)
    assert not r.is_relevant({**base, "deleted": True}, now, 1800, True)
    assert not r.is_relevant({**base, "date": int(now) - 7200}, now, 1800, True)
    assert not r.is_relevant({**base, "ucr_self_addressed": False}, now, 1800, True)
    assert r.is_relevant({**base, "ucr_self_addressed": False}, now, 1800, False)


def test_build_alarm_message_is_small_and_stringly():
    alarm = {"id": 42, "title": "F2 Wohnungsbrand", "text": "x" * 5000, "address": "Hauptstr. 1",
             "date": 1700000000, "priority": True, "answerable": True, "ucr_self_status_id": 3}
    msg = r.build_alarm_message(alarm, [{"id": 1, "n": "Komme", "c": ""}])
    assert all(isinstance(v, str) for v in msg.values())
    assert msg["id"] == "42" and msg["priority"] == "1" and msg["test"] == "0"
    assert len(json.dumps(msg).encode()) < 4000
    assert json.loads(msg["options"])[0]["n"] == "Komme"


class FakeDivera:
    def __init__(self):
        self.items = {}

    async def alarms(self):
        return dict(self.items)

    async def pull_all(self):
        return {"data": {"cluster": {"status": {"1": {"id": 1, "name": "Komme"}}, "statussorting_alarm": [1]}}}


class FakeFcm:
    project_id = "test"

    def __init__(self):
        self.sent = []

    async def send(self, topic, data, *, high, ttl_s, collapse_key=None):
        self.sent.append((topic, data, high))


def make_relay(tmp_path: Path):
    s = r.Settings(tmp_path)
    s.access_key = "abc123"
    s.state_file = tmp_path / "state.json"
    divera, fcm = FakeDivera(), FakeFcm()
    return r.Relay(s, divera=divera, fcm=fcm), divera, fcm


def test_relay_forwards_only_new_alarms(tmp_path):
    relay, divera, fcm = make_relay(tmp_path)
    now = int(time.time())
    divera.items = {"10": {"id": 10, "title": "Alt", "date": now - 100}}

    async def scenario():
        relay.load_state()
        await relay.check("Start")            # erster Start: vorhandener Alarm wird ignoriert
        assert fcm.sent == []
        divera.items["11"] = {"id": 11, "title": "B3 Brand", "date": now}
        await relay.check("Echtzeit")
        assert len(fcm.sent) == 1
        topic, data, high = fcm.sent[0]
        assert topic == r.topic_for("abc123") and high and data["title"] == "B3 Brand"
        await relay.check("Abfrage")          # kein doppelter Alarm
        assert len(fcm.sent) == 1

    asyncio.run(scenario())

    # Neustart: Zustand bleibt erhalten, neuer Alarm während des Neustarts wird nachgeliefert
    relay2, divera2, fcm2 = make_relay(tmp_path)
    divera2.items = {"10": {"id": 10, "date": now}, "11": {"id": 11, "date": now},
                     "12": {"id": 12, "title": "THL", "date": now}}

    async def scenario2():
        relay2.load_state()
        await relay2.check("Start")
        assert [d["id"] for _, d, _ in fcm2.sent] == ["12"]

    asyncio.run(scenario2())
