import argparse
import datetime as dt
import json
import os
import sys
import tempfile
import unittest
from unittest import mock

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import lockdown as L


def at(day, hour, minute=0):
    return L.epoch(dt.datetime(2026, 12, 21 + day, hour, minute))


def phone(**over):
    p = {
        "updatedAt": at(0, 9),
        "phone": {"on": False, "until": 0, "timedUntil": 0, "breakUntil": 0, "manual": False, "windows": []},
        "rules": {"schedules": "", "triggers": "", "passwordSet": False},
        "breaks": L.encode_breaks(L.parse_breaks('{"minutes":2,"every":60}')),
        "challenge": "NONE:0", "phrase": "let me out please", "passwordHash": "",
        "breakPool": 10 * L.MIN, "applied": [], "mac": {}, "tv": {},
    }
    for k, v in over.items():
        if k in p and isinstance(p[k], dict) and isinstance(v, dict):
            p[k] = dict(p[k], **v)
        else:
            p[k] = v
    return p


def live(now, items=None, commands=None, **over):
    return L.Live(phone(**over), items or {}, commands or {}, {}, now)


def args(change, **kw):
    a = argparse.Namespace(change=change, days=None, start=None, end=None, length=None, until=None, after=None, number=None,
                           value=None, settings=None, name=None, phone=False, mac=False, tv=False, hard=False)
    for k, v in kw.items():
        setattr(a, k, v)
    return a


class Rules(unittest.TestCase):
    def test_schedule_covers_overnight(self):
        s = (L.EVERY_DAY, 22 * 60, 7 * 60)
        self.assertTrue(L.covers(s, 0, 23 * 60))
        self.assertTrue(L.covers(s, 1, 6 * 60))
        self.assertFalse(L.covers(s, 1, 12 * 60))

    def test_coverage_lost(self):
        night = [(L.EVERY_DAY, 1320, 420)]
        self.assertFalse(L.coverage_lost(night, night + [(L.WEEKENDS, 600, 720)]))
        self.assertTrue(L.coverage_lost(night, []))
        self.assertTrue(L.coverage_lost(night, [(L.EVERY_DAY, 1380, 420)]))
        self.assertFalse(L.coverage_lost([], night))

    def test_triggers_loosen(self):
        old = [(180, 420)]
        self.assertTrue(L.triggers_loosen(old, []))
        self.assertTrue(L.triggers_loosen(old, [(240, 420)]))
        self.assertTrue(L.triggers_loosen(old, [(180, 480)]))
        self.assertFalse(L.triggers_loosen(old, [(120, 420)]))
        self.assertFalse(L.triggers_loosen(old, old + [(60, 300)]))

    def test_challenge_loosens(self):
        self.assertTrue(L.challenge_loosens(("WAIT", 30), ("WAIT", 15)))
        self.assertFalse(L.challenge_loosens(("WAIT", 15), ("WAIT", 30)))
        self.assertTrue(L.challenge_loosens(("PASSWORD", 0), ("WAIT", 60)))
        self.assertFalse(L.challenge_loosens(("PASSWORD", 0), ("NEVER", 0)))
        self.assertTrue(L.challenge_loosens(("NEVER", 0), ("TAPS", 10000)))
        self.assertFalse(L.challenge_loosens(("NONE", 0), ("HOLD", 10)))
        self.assertEqual(L.parse_challenge("WAIT:20"), ("WAIT", 15))

    def test_breaks_loosen(self):
        old = L.parse_breaks('{"minutes":2,"every":60,"cap":10}')
        self.assertTrue(L.breaks_loosen(old, dict(old, minutes=5)))
        self.assertTrue(L.breaks_loosen(old, dict(old, cap=0)))
        self.assertFalse(L.breaks_loosen(old, dict(old, minutes=1)))
        self.assertTrue(L.breaks_loosen(old, dict(old, challenge="NONE:0")) is False)

    def test_held(self):
        now = at(0, 12)
        self.assertIsNone(live(now).held())
        for over in ({"phone": {"manual": True}}, {"phone": {"manual": True, "breakUntil": now + 60000}}, {"phone": {"timedUntil": now + 1}},
                     {"phoneLocks": [{"pkg": "a", "until": now + 1}]}, {"appLocks": {"0": {"sites": ["a.com"], "until": now + 1}}},
                     {"t3Lock": {"until": None, "byLockdown": True}}, {"t3Lock": {"until": now + 1}}):
            self.assertIsNotNone(live(now, **over).held(), over)
        for over in ({"phoneLocks": [{"pkg": "a", "until": now}]}, {"t3Lock": {"until": now - 1}}, {"t3Lock": None}):
            self.assertIsNone(live(now, **over).held(), over)
        waiting = {"a": {"id": "x", "type": "lockApp", "at": now - 1, "ms": 0, "until": now + 9}}
        self.assertIsNotNone(live(now, commands=waiting).held())
        self.assertIsNone(live(now, commands=waiting, applied=["x"]).held())

    def test_every_loosening_change_is_refused_while_held(self):
        now = at(0, 12)
        items = {"s_reddit,com": {"k": "site", "n": "reddit.com", "ph": True}, "a_assistantchat": {"k": "app", "n": "Assistant chat", "p": L.CHAT_PKG, "ph": True}}
        rules = {"schedules": "127:1320:420", "triggers": "TOTAL:180:420:7"}
        changes = [args("schedule-remove", number=1), args("trigger-remove", number=1), args("challenge", value="TAPS:20"), args("phrase", value="short"),
                   args("breaks", settings=["minutes=30"]), args("unblock", name="reddit.com"), args("unblock", name="assistant")]
        locks = ({"phone": {"manual": True}}, {"phone": {"manual": True, "breakUntil": now + 60000}}, {"phoneLocks": [{"pkg": "a", "until": now + 1}]})
        for challenge in ("NEVER:0", "NONE:0"):
            for lock in locks:
                for a in changes + ([args("end")] if "phone" in lock else []):
                    if a.change == "challenge" and challenge == "NONE:0":
                        continue
                    lv = live(now, items=items, rules=rules, challenge=challenge, **lock)
                    p = L.plan_change(lv, a)
                    self.assertTrue(p["loosens"], a.change)
                    with self.assertRaisesRegex(L.Refused, "Can't be loosened now"):
                        L.gate_for(lv, p, {"graceUntil": now + 1})
        lv = live(now, items=items, rules=rules)
        self.assertEqual(L.gate_for(lv, L.plan_change(lv, args("unblock", name="reddit.com")), {}), ("free", None))

    def test_assistant_per_device(self):
        now = at(0, 12)
        p = L.plan_change(live(now, phone={"manual": True}), args("block", name="Assistant", phone=True))
        c = p["commands"][0]
        self.assertEqual((c["key"], c["item"]["p"], c["item"]["ph"], c["item"].get("mc", False)), ("a_assistantchat", L.CHAT_PKG, True, False))
        self.assertEqual((p["text"], p["loosens"]), ("Block Assistant on the phone in lockdown.", False))
        both = L.plan_change(live(now), args("block", name="assistant"))["commands"][0]["item"]
        self.assertEqual((both["ph"], both["mc"], both.get("tv", False)), (True, True, False))
        mac = L.plan_change(live(now, items={"a_assistantchat": c["item"]}), args("block", name="assistant", mac=True))
        self.assertEqual((mac["commands"][0]["item"]["mc"], mac["loosens"]), (True, False))
        with self.assertRaisesRegex(L.Refused, "can't be blocked on"):
            L.plan_change(live(now), args("block", name="assistant", tv=True))
        with self.assertRaises(L.Refused):
            L.plan_change(live(now), args("unblock", name="assistant"))
        self.assertIn("Assistant in lockdown: phone open, computers open.", "\n".join(L.status_lines(live(now))))
        lines = "\n".join(L.status_lines(live(now, items={"a_assistantchat": both})))
        self.assertIn("phone blocked (opens on breaks), computers blocked (opens on breaks)", lines)
        self.assertNotIn("Assistant chat", lines)

    def test_assistant_is_not_unticked_while_held(self):
        now = at(0, 12)
        items = {"a_assistantchat": {"k": "app", "n": "Assistant chat", "p": L.CHAT_PKG, "ph": True, "mc": True, "hmc": True}}
        locks = ({"phone": {"manual": True}}, {"phone": {"manual": True, "breakUntil": now + 60000}}, {"phoneLocks": [{"pkg": "a", "until": now + 1}]})
        for lock in locks:
            for a in (args("unblock", name="assistant", phone=True), args("unblock", name="assistant", mac=True)):
                lv = live(now, items=items, challenge="NONE:0", **lock)
                p = L.plan_change(lv, a)
                with self.assertRaisesRegex(L.Refused, "Can't be loosened now"):
                    L.gate_for(lv, p, {})

    def test_parsing(self):
        self.assertEqual(L.parse_clock("10pm"), 1320)
        self.assertEqual(L.parse_clock("7:30"), 450)
        self.assertEqual(L.parse_clock("12am"), 0)
        self.assertEqual(L.parse_length("1h30m"), 90 * L.MIN)
        self.assertEqual(L.parse_days("weekdays"), L.WEEKDAYS)
        self.assertEqual(L.parse_days("mon,wed"), 0b101)
        with self.assertRaises(L.Refused):
            L.parse_days("someday")


class Status(unittest.TestCase):
    def test_next_start_from_windows(self):
        now = at(0, 12)
        lv = live(now, phone={"windows": [[at(0, 22), at(1, 7)], [at(1, 22), at(2, 7)]]})
        self.assertFalse(lv.is_on())
        self.assertEqual(lv.next_start(), (at(0, 22), at(1, 7)))

    def test_on_inside_window_and_next_start_skips_run(self):
        now = at(0, 23)
        lv = live(now, phone={"windows": [[at(0, 22), at(1, 7)], [at(0, 23, 30), at(1, 8)]]})
        self.assertEqual(lv.reason_now(), ("window", at(1, 8)))
        self.assertIsNone(lv.next_start())

    def test_schedules_used_without_windows(self):
        now = at(0, 12)
        p = phone(rules={"schedules": "127:1320:420"})
        del p["phone"]["windows"]
        lv = L.Live(p, {}, {}, {}, now)
        self.assertEqual(lv.next_start()[0], at(0, 22))

    def test_pending_set_is_the_base(self):
        cmds = {"-a": {"id": "X", "type": "set", "key": "schedules", "value": "127:1320:420"}}
        lv = live(at(0, 12), commands=cmds)
        self.assertEqual(lv.rules["schedules"], "127:1320:420")
        lv = live(at(0, 12), commands=cmds, applied=["X"])
        self.assertEqual(lv.rules["schedules"], "")

    def test_status_lines(self):
        lv = live(at(0, 12), phone={"manual": True, "on": True})
        self.assertIn("until it's turned off", L.status_lines(lv)[0])


class Plans(unittest.TestCase):
    def test_schedule_add_tightens(self):
        lv = live(at(0, 12))
        p = L.plan_change(lv, args("schedule-add", days="daily", start="10pm", end="7am"))
        self.assertEqual(p["commands"][0]["value"], "127:1320:420")
        self.assertFalse(p["loosens"])
        self.assertEqual(p["text"], "Add a lockdown schedule: every day 22:00–07:00.")

    def test_schedule_remove_loosens_and_is_refused_while_on(self):
        now = at(0, 23)
        lv = live(now, rules={"schedules": "127:1320:420"}, challenge="WAIT:15", phone={"windows": [[at(0, 22), at(1, 7)]]})
        p = L.plan_change(lv, args("schedule-remove", number=1))
        self.assertTrue(p["loosens"])
        with self.assertRaises(L.Refused):
            L.gate_for(lv, p, {})

    def test_loosening_refused_while_timer_runs(self):
        now = at(0, 12)
        lv = live(now, rules={"schedules": "127:1320:420"}, phone={"timedUntil": at(0, 14)})
        p = L.plan_change(lv, args("schedule-remove", number=1))
        with self.assertRaises(L.Refused):
            L.gate_for(lv, p, {})

    def test_end_refused_for_schedule_only(self):
        lv = live(at(0, 23), phone={"windows": [[at(0, 22), at(1, 7)]]})
        with self.assertRaises(L.Refused):
            L.plan_change(lv, args("end"))

    def test_break_uses_breaks_challenge(self):
        lv = live(at(0, 12), phone={"manual": True}, challenge="NEVER:0",
                  breaks=L.encode_breaks(L.parse_breaks('{"minutes":2,"every":60,"challenge":"HOLD:30"}')))
        p = L.plan_change(lv, args("break"))
        self.assertEqual(L.gate_for(lv, p, {}), ("unlock", ("HOLD", 30)))

    def test_t3_lock(self):
        lv = live(at(0, 12))
        p = L.plan_change(lv, args("t3-lock", length="45m"))
        self.assertFalse(p["loosens"])
        c = p["commands"][0]
        self.assertEqual((c["type"], c["ms"], c["pkg"], c["from"]), ("lockApp", 45 * L.MIN, "com.t3tools.t3code", "assistant"))
        self.assertEqual(L.gate_for(lv, p, {})[0], "free")
        for bad in ("2m", "25h"):
            with self.assertRaises(L.Refused):
                L.plan_change(lv, args("t3-lock", length=bad))

    def test_app_lock_until(self):
        lv = live(at(0, 20, 40))
        p = L.plan_change(lv, args("app-lock", name="Reddit", until="10:00"))
        c = p["commands"][0]
        self.assertEqual((c["type"], c["pkg"], c["until"], c["ms"], c["from"]),
                         ("lockApp", "com.reddit.frontpage", at(1, 10), 0, "assistant"))
        self.assertFalse(p["loosens"])
        self.assertEqual(L.gate_for(lv, p, {})[0], "free")
        self.assertTrue(p["text"].startswith("Lock Reddit on the phone until tomorrow 10:00 (13h 20m from now)."))

    def test_app_lock_by_package_and_block_list(self):
        items = {"a1": {"k": "app", "n": "Chess", "p": "com.chess"}}
        lv = live(at(0, 12), items=items)
        self.assertEqual(L.plan_change(lv, args("app-lock", name="chess", length="2h"))["commands"][0]["pkg"], "com.chess")
        p = L.plan_change(lv, args("app-lock", name="com.chess", length="2h"))
        self.assertEqual(p["commands"][0]["until"], at(0, 14))
        self.assertTrue(p["text"].startswith("Lock Chess "))

    def test_app_lock_finds_phone_apps(self):
        lv = L.Live(phone(), {}, {}, {}, at(0, 12), [{"n": "Letterboxd", "p": "com.letterboxd.letterboxd"}])
        p = L.plan_change(lv, args("app-lock", name="letterboxd", length="1h"))
        self.assertEqual(p["commands"][0]["pkg"], "com.letterboxd.letterboxd")
        self.assertTrue(p["text"].startswith("Lock Letterboxd "))

    def test_app_lock_refusals(self):
        lv = live(at(0, 12), phoneLocks=[{"pkg": "com.reddit.frontpage", "name": "Reddit", "until": at(1, 12)}])
        for kw in ({"name": "Reddit", "until": "10:00"}, {"name": "Reddit"}, {"name": "Reddit", "length": "2m"},
                   {"name": "Reddit", "length": "8d"}, {"name": "Nothing here", "length": "1h"},
                   {"name": "com.t3tools.t3code", "length": "1h"}):
            with self.assertRaises(L.Refused):
                L.plan_change(lv, args("app-lock", **kw))
        self.assertEqual(L.plan_change(lv, args("app-lock", name="Reddit", length="2d"))["commands"][0]["until"], at(2, 12))

    def test_status_lists_app_locks(self):
        lv = live(at(0, 12), phoneLocks=[{"pkg": "com.reddit.frontpage", "name": "Reddit", "until": at(1, 10)},
                                       {"pkg": "old", "name": "Old", "until": at(0, 11)}])
        lines = L.status_lines(lv)
        self.assertIn("App lock: Reddit until tomorrow 10:00 (22h left).", lines)
        self.assertFalse(any("Old" in l for l in lines))

    def test_app_lock_check_spots_an_old_phone(self):
        s = {"plan": "x", "ids": ["A"], "at": at(0, 12), "text": "", "item": False, "sets": {},
             "locks": [["com.reddit.frontpage", at(1, 10)]]}
        old = live(at(0, 13), applied=["A"], updatedAt=at(0, 13), phoneLocks=[])
        self.assertIn("didn't lock", L.sent_result(old, s))
        new = live(at(0, 13), applied=["A"], updatedAt=at(0, 13),
                   phoneLocks=[{"pkg": "com.reddit.frontpage", "name": "Reddit", "until": at(1, 10)}])
        self.assertEqual(L.sent_result(new, s), "done on the phone")
        ended = live(at(1, 11), applied=["A"], updatedAt=at(1, 11), phoneLocks=[])
        self.assertEqual(L.sent_result(ended, s), "the lock has ended")

    def test_block_item(self):
        items = {"s_reddit,com": {"k": "site", "n": "reddit.com", "ph": True, "tph": 1, "mc": False, "tmc": 0, "hph": False}}
        lv = live(at(0, 12), items=items)
        p = L.plan_change(lv, args("block", name="reddit.com", mac=True))
        c = p["commands"][0]
        self.assertEqual((c["type"], c["key"], c["item"]["mc"], c["from"]), ("blockItem", "s_reddit,com", True, "assistant"))
        self.assertFalse(p["loosens"])
        p = L.plan_change(lv, args("unblock", name="reddit.com"))
        self.assertTrue(p["loosens"])
        self.assertEqual(p["text"], "Stop blocking reddit.com on the phone.")
        p = L.plan_change(lv, args("block", name="example.org"))
        self.assertEqual(p["commands"][0]["key"], "s_example,org")
        self.assertEqual(p["commands"][0]["item"]["n"], "example.org")


class Unlock(unittest.TestCase):
    def setUp(self):
        self.dir = tempfile.mkdtemp()

    def answer(self, text):
        path = os.path.join(self.dir, "a")
        with open(path, "w") as f:
            f.write(text)
        return path

    def test_phrase(self):
        lv = live(at(0, 12), challenge="PHRASE:3")
        plan = {"challenge": ("PHRASE", 3)}
        good = self.answer("let me out please\nlet me out please\nlet me out please\n")
        L.check_unlock(lv, plan, {}, argparse.Namespace(answer_file=good, password_file=None))
        bad = self.answer("let me out please\n")
        with self.assertRaises(L.Refused):
            L.check_unlock(lv, plan, {}, argparse.Namespace(answer_file=bad, password_file=None))

    def test_password(self):
        import hashlib
        lv = live(at(0, 12), passwordHash=hashlib.sha256(b"hunter2").hexdigest())
        plan = {"challenge": ("PASSWORD", 0)}
        L.check_unlock(lv, plan, {}, argparse.Namespace(answer_file=None, password_file=self.answer("hunter2\n")))
        with self.assertRaises(L.Refused):
            L.check_unlock(lv, plan, {}, argparse.Namespace(answer_file=None, password_file=self.answer("nope")))

    def test_hold_and_wait(self):
        lv = live(at(0, 12))
        with self.assertRaises(L.Refused):
            L.check_unlock(lv, {"challenge": ("HOLD", 60), "readyAt": at(0, 12, 1)}, {}, None)
        L.check_unlock(lv, {"challenge": ("HOLD", 60), "readyAt": at(0, 12)}, {}, None)
        with self.assertRaises(L.Refused):
            L.check_unlock(lv, {"challenge": ("WAIT", 15)}, {"waitAt": at(0, 11, 50)}, None)
        L.check_unlock(lv, {"challenge": ("WAIT", 15)}, {"waitAt": at(0, 11, 40)}, None)
        with self.assertRaises(L.Refused):
            L.check_unlock(lv, {"challenge": ("WAIT", 15)}, {"waitAt": at(0, 11, 30)}, None)

    def test_random(self):
        lv = live(at(0, 12))
        plan = {"challenge": ("RANDOM", 30), "random": "abcde" * 6}
        L.check_unlock(lv, plan, {}, argparse.Namespace(answer_file=self.answer("abcde abcde abcde abcde abcde abcde"), password_file=None))


class FakeDb:
    def __init__(self, data):
        self.data = data
        self.calls = []

    def get(self, path):
        return self.data.get(path)

    def call(self, method, path, body=None):
        self.calls.append((method, path, body))
        if method == "POST" and path == "mac/commands":
            self.data.setdefault("mac/commands", {})["-%d" % len(self.calls)] = body


class EndToEnd(unittest.TestCase):
    def setUp(self):
        import assistant_queue as Q
        self.dir = tempfile.mkdtemp()
        L.STATE = os.path.join(self.dir, "state.json")
        Q.CHANGES = os.path.join(self.dir, "changes.json")
        self.now = L.now_ms()

    def run_cmd(self, db, argv, capsys=None):
        import io
        from contextlib import redirect_stdout
        out = io.StringIO()
        with redirect_stdout(out):
            a = L.parser().parse_args(argv)
            {"plan": L.cmd_plan, "confirm": L.cmd_confirm, "check": L.cmd_check, "status": L.cmd_status}[a.cmd](db, a)
        return out.getvalue()

    def test_plan_confirm_check(self):
        db = FakeDb({"phone": phone(updatedAt=self.now - 1000), "items": {}})
        out = self.run_cmd(db, ["plan", "schedule-add", "--days", "daily", "--from", "22:00", "--to", "07:00"])
        self.assertIn("Change: Add a lockdown schedule: every day 22:00–07:00.", out)
        pid = out.split("Plan ")[1].split(".")[0]
        self.assertEqual(db.calls, [])
        self.run_cmd(db, ["confirm", pid])
        method, path, body = db.calls[0]
        self.assertEqual((method, path, body["type"], body["key"], body["value"], body["from"]),
                         ("POST", "mac/commands", "set", "schedules", "127:1320:420", "assistant"))
        self.assertIn("waiting for the phone", self.run_cmd(db, ["check", pid]))
        db.data["phone"] = phone(updatedAt=L.now_ms() + 10, applied=[body["id"]], rules={"schedules": "127:1320:420"})
        self.assertIn("done on the phone", self.run_cmd(db, ["check", pid]))
        db.data["phone"] = phone(updatedAt=L.now_ms() + 10, applied=[body["id"]])
        self.assertIn("kept a newer change", self.run_cmd(db, ["check", pid]))
        with self.assertRaises(L.Refused):
            self.run_cmd(db, ["confirm", pid])

    def test_confirm_refuses_when_lockdown_started_since(self):
        db = FakeDb({"phone": phone(rules={"schedules": "127:1320:420"}, challenge="WAIT:15"), "items": {}})
        out = self.run_cmd(db, ["plan", "schedule-remove", "1"])
        self.assertIn("Needs only James's yes", out)
        pid = out.split("Plan ")[1].split(".")[0]
        db.data["phone"] = phone(rules={"schedules": "127:1320:420"}, challenge="WAIT:15",
                                  phone={"manual": True, "on": True})
        with self.assertRaises(L.Refused):
            self.run_cmd(db, ["confirm", pid])
        self.assertEqual(db.calls, [])

    def plan_break_at(self, challenge):
        clock = mock.patch.object(L, "now_ms", side_effect=lambda: self.now)
        clock.start()
        self.addCleanup(clock.stop)
        db = FakeDb({"phone": phone(updatedAt=self.now, phone={"manual": True, "on": True}, challenge="NEVER:0",
                                     breaks=L.encode_breaks(L.parse_breaks(json.dumps({"minutes": 2, "every": 60, "challenge": challenge})))), "items": {}})
        out = self.run_cmd(db, ["plan", "break"])
        self.assertIn("(open for 10m)", out)
        return db, out.split("Plan ")[1].split(".")[0]

    def test_hold_and_taps_plans_open_for_ten_minutes_after_the_wait(self):
        start = self.now
        for challenge, wait in (("HOLD:10", 10), ("TAPS:20", 5), ("HOLD:1800", 1800), ("TAPS:10000", 2500), ("HOLD:3600", 3600)):
            ready = start + wait * 1000
            for offset, allowed in ((-1, False), (0, True), (10 * L.MIN - 1, True), (10 * L.MIN, False)):
                with self.subTest(challenge=challenge, offset=offset):
                    self.now = start
                    db, pid = self.plan_break_at(challenge)
                    self.now = ready + offset
                    if allowed:
                        self.run_cmd(db, ["confirm", pid])
                        self.assertEqual([c[2]["type"] for c in db.calls], ["break"])
                    else:
                        with self.assertRaisesRegex(L.Refused, "Not yet" if offset < 0 else "run out"):
                            self.run_cmd(db, ["confirm", pid])
                        self.assertEqual(db.calls, [])

    def test_early_confirm_and_other_plans_keep_a_long_wait_going(self):
        start = self.now
        db, pid = self.plan_break_at("TAPS:10000")
        self.now = start + 35 * L.MIN
        with self.assertRaisesRegex(L.Refused, "Not yet"):
            self.run_cmd(db, ["confirm", pid])
        self.run_cmd(db, ["plan", "schedule-add", "--days", "daily", "--from", "22:00", "--to", "07:00"])
        self.assertEqual(db.calls, [])
        self.now = start + 2500 * 1000
        self.run_cmd(db, ["confirm", pid])
        self.assertEqual([c[2]["type"] for c in db.calls], ["break"])

    def test_phrase_unlock_end_to_end(self):
        db = FakeDb({"phone": phone(phone={"manual": True, "on": True}, challenge="NEVER:0",
                                  breaks=L.encode_breaks(L.parse_breaks('{"minutes":2,"every":60,"challenge":"PHRASE:1"}'))), "items": {}})
        out = self.run_cmd(db, ["plan", "break"])
        self.assertIn("let me out please", out)
        pid = out.split("Plan ")[1].split(".")[0]
        with self.assertRaises(L.Refused):
            self.run_cmd(db, ["confirm", pid])
        f = os.path.join(self.dir, "answer")
        with open(f, "w") as h:
            h.write("let me out please\n")
        self.run_cmd(db, ["confirm", pid, "--answer-file", f])
        self.assertEqual(db.calls[0][2]["type"], "break")

    def pid(self, out):
        return out.split("Plan ")[1].split(".")[0]

    def test_block_list_goes_as_a_command(self):
        db = FakeDb({"phone": phone(), "items": {}})
        pid = self.pid(self.run_cmd(db, ["plan", "block", "example.org"]))
        self.run_cmd(db, ["confirm", pid])
        self.assertEqual([(m, p) for m, p, _ in db.calls], [("POST", "mac/commands")])
        body = db.calls[0][2]
        self.assertEqual((body["type"], body["key"], body["from"]), ("blockItem", "s_example,org", "assistant"))
        self.assertIn("waiting for the phone", self.run_cmd(db, ["check", pid]))
        db.data["phone"] = phone(updatedAt=L.now_ms() + 10, applied=[body["id"]])
        self.assertIn("done on the phone", self.run_cmd(db, ["check", pid]))

    def test_assistant_switch_off_refuses(self):
        db = FakeDb({"phone": phone(assistantOn=False), "items": {}})
        with self.assertRaises(L.Refused) as e:
            self.run_cmd(db, ["plan", "start"])
        self.assertIn("Lockdown › Devices › Assistant", str(e.exception))
        db = FakeDb({"phone": phone(), "items": {}})
        pid = self.pid(self.run_cmd(db, ["plan", "start"]))
        db.data["phone"] = phone(assistantOn=False)
        with self.assertRaises(L.Refused):
            self.run_cmd(db, ["confirm", pid])
        self.assertEqual(db.calls, [])


class Places(unittest.TestCase):
    def setUp(self):
        import assistant_queue as Q
        self.Q = Q
        self.dir = tempfile.mkdtemp()
        L.STATE = os.path.join(self.dir, "state.json")
        Q.CHANGES = os.path.join(self.dir, "changes.json")

    def db(self, **over):
        return FakeDb({"phone": phone(**over), "items": {},
                       "assistant/schema/ops": ["lockdown.places.add", "lockdown.places.remove"],
                       "assistant/state/places": {"at": 1, "places": [
                           {"id": 7, "name": "Home", "hash": "h7", "lockdown": True},
                           {"id": 9, "name": "Gym", "hash": "h9"},
                           {"id": 11, "name": "Gym car park", "hash": "h11"}]}})

    def run_cmd(self, db, argv):
        return EndToEnd.run_cmd(self, db, argv)

    def test_add_needs_only_yes(self):
        db = self.db()
        out = self.run_cmd(db, ["plan", "place-add", "gym"])
        self.assertIn("Start lockdown whenever James is at Gym.", out)
        self.assertIn("Needs only James's yes", out)
        self.run_cmd(db, ["confirm", out.split("Plan ")[1].split(".")[0]])
        method, path, body = db.calls[0]
        self.assertEqual((method, path, body["op"], body["args"], body["expect"], body["from"]),
                         ("POST", "assistant/commands", "lockdown.places.add", {"place": 9}, "h9", "assistant"))
        self.assertNotIn("unlocked", body)
        self.assertEqual(self.Q.Store().changes[0]["op"], "lockdown.places.add")

    def test_remove_is_refused_in_lockdown_and_free_outside(self):
        for lock in ({"manual": True, "on": True}, {"windows": [[L.now_ms() - L.HOUR, L.now_ms() + L.HOUR]]}):
            db = self.db(phone=lock, challenge="NONE:0")
            with self.assertRaisesRegex(L.Refused, "Can't be loosened now"):
                self.run_cmd(db, ["plan", "place-remove", "home"])
        db = self.db()
        pid = self.run_cmd(db, ["plan", "place-remove", "home"]).split("Plan ")[1].split(".")[0]
        db.data["phone"] = phone(phone={"manual": True, "on": True})
        with self.assertRaises(L.Refused):
            self.run_cmd(db, ["confirm", pid])
        self.assertEqual(db.calls, [])

    def test_refusals(self):
        with self.assertRaises(L.Refused) as e:
            self.run_cmd(self.db(), ["plan", "place-add", "home"])
        self.assertIn("Nothing would change", str(e.exception))
        db = self.db()
        db.data["assistant/schema/ops"] = []
        with self.assertRaises(L.Refused) as e:
            self.run_cmd(db, ["plan", "place-add", "gym"])
        self.assertIn("newer JLauncher build", str(e.exception))
        self.assertIn("at Gym car park.", self.run_cmd(self.db(), ["plan", "place-add", "park"]))
        with self.assertRaises(L.Refused) as e:
            self.run_cmd(self.db(), ["plan", "place-add", "Gy"])
        self.assertIn("more than one place", str(e.exception))


class FakeT3Mod:
    store = None

    def __init__(self):
        pass

    def t3_settings(self):
        return L.t3_full(FakeT3Mod.store)

    def patch_t3_settings(self, patch):
        s = dict(FakeT3Mod.store or {})
        by = dict(s.get("byType") or {}, **patch.get("byType", {}))
        s.update({k: v for k, v in patch.items() if k != "byType"})
        s["byType"] = by
        FakeT3Mod.store = s
        return L.t3_full(s)


class T3Settings(unittest.TestCase):
    run_cmd = EndToEnd.run_cmd

    def setUp(self):
        EndToEnd.setUp(self)
        self.real = L.T3Mod
        L.T3Mod = FakeT3Mod
        FakeT3Mod.store = None

    def tearDown(self):
        L.T3Mod = self.real

    def test_defaults_and_lines(self):
        s = L.t3_full(None)
        self.assertEqual(s, L.T3_DEFAULTS)
        lines = L.t3_settings_lines(dict(s, notifications="byType", quickSheet=False))
        self.assertIn("Personal Assistant quick sheet during a T3 lock: open.", lines)
        self.assertIn("Notifications during a T3 lock: By type (Finished Hold until lock ends, Questions Hold until lock ends, Approvals Normal).", lines)

    def test_plan_parsing(self):
        cur = L.t3_full(None)
        p = L.t3_settings_plan(cur, ["notifications=normal"])
        self.assertEqual(p["t3patch"], {"notifications": "normal"})
        self.assertTrue(p["loosens"])
        with self.assertRaisesRegex(L.Refused, "Unknown T3 lock setting"):
            L.t3_settings_plan(cur, ["paReplies=off"])
        self.assertFalse(L.t3_settings_plan(cur, ["notifications=hold"])["loosens"])
        self.assertIn("Notifications during a T3 lock: Normal", p["text"])
        p = L.t3_settings_plan(cur, ["notifications=by-type", "finished=silent", "raycast=off"])
        self.assertEqual(p["t3patch"], {"notifications": "byType", "byType": {"finished": "silent"}, "raycast": False})
        for bad in (["notifications=loud"], ["finished=urgent"], ["raycast=maybe"], ["colour=red"], ["notifications"], []):
            with self.assertRaises(L.Refused):
                L.t3_settings_plan(cur, bad)
        with self.assertRaises(L.Refused):
            L.t3_settings_plan(cur, ["notifications=urgent"])

    def test_plan_confirm_check(self):
        db = FakeDb({"phone": phone(updatedAt=self.now - 1000), "items": {}})
        out = self.run_cmd(db, ["plan", "t3-settings", "notifications=normal"])
        self.assertIn("Needs only James's yes", out)
        pid = out.split("Plan ")[1].split(".")[0]
        self.assertIsNone(FakeT3Mod.store)
        out = self.run_cmd(db, ["confirm", pid])
        self.assertIn("Saved in T3 Mod", out)
        self.assertEqual(db.calls, [])
        self.assertEqual(L.t3_full(FakeT3Mod.store)["notifications"], "normal")
        self.assertIn("the phone hasn't said it has it yet", self.run_cmd(db, ["check", pid]))
        db.data["phone"] = phone(t3Settings=L.t3_full(FakeT3Mod.store))
        self.assertIn("the phone has it", self.run_cmd(db, ["check", pid]))
        FakeT3Mod.store["notifications"] = "silent"
        self.assertIn("changed again", self.run_cmd(db, ["check", pid]))


if __name__ == "__main__":
    unittest.main()
