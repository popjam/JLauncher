import argparse
import contextlib
import io
import os
import sys
import tempfile
import unittest

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import jlauncher as J  # noqa: E402
from test_jlauncher import FakeDb, NOW, data, run  # noqa: E402

L = J.L
Q = J.Q
MS = int(NOW.timestamp() * 1000)
ALL_OPS = sorted(Q.load_ops()[0])


def phone_db(**phone):
    d = data()
    d["assistant"] = {"schema": {"version": 1, "ops": ALL_OPS}}
    p = {"updatedAt": MS, "phone": {"manual": False, "on": False, "timedUntil": 0, "breakUntil": 0, "windows": []},
         "rules": {"schedules": "", "triggers": ""}, "challenge": "NONE:0", "phrase": "let me out please", "breaks": "", "applied": []}
    p.update(phone)
    d["phone"] = p
    return FakeDb(d)


def ctx(db, now=NOW):
    return J.Ctx(db=db, files={}, now=now, store=db.store)


def answer(db, n, **result):
    e = db.store.find(n)
    db.data.setdefault("assistant", {}).setdefault("results", {})[e["id"]] = dict({"at": MS}, **result)
    for k, c in list((db.data["assistant"].get("commands") or {}).items()):
        if c.get("id") == e["id"]:
            del db.data["assistant"]["commands"][k]


class Gate(unittest.TestCase):
    def test_old_build_refused_before_queuing(self):
        db = phone_db()
        db.data["assistant"]["schema"]["ops"] = ["setting.set"]
        with self.assertRaises(Q.Refused) as e:
            Q.send(ctx(db), db.store, MS, "apps.hide", {"package": "x"}, "Hide x")
        self.assertEqual(str(e.exception), Q.OLD_BUILD)
        self.assertEqual(db.calls, [])

    def test_no_schema_is_an_old_build(self):
        db = phone_db()
        del db.data["assistant"]
        with self.assertRaises(Q.Refused):
            Q.send(ctx(db), db.store, MS, "setting.set", {"id": "a", "value": 1}, "x")

    def test_switch_off_refuses_every_write(self):
        db = phone_db(assistantOn=False)
        with self.assertRaises(Q.Refused) as e:
            Q.send(ctx(db), db.store, MS, "setting.set", {"id": "a", "value": 1}, "x")
        self.assertIn("Lockdown › Devices › Assistant", str(e.exception))
        code, out, _ = run(["journal", "add", "today", "--text", "Hi."], db=db)
        self.assertEqual(code, 2)
        self.assertIn("turned off on the phone", out)
        self.assertEqual(db.calls, [])

    def test_command_shape(self):
        db = phone_db()
        n = Q.send(ctx(db), db.store, MS, "apps.hide", {"package": "com.x"}, "Hide X", expect="h1")
        method, path, body = db.calls[0]
        self.assertEqual((method, path), ("POST", "assistant/commands"))
        self.assertEqual(set(body), {"id", "at", "op", "args", "from", "expect"})
        self.assertEqual((body["op"], body["from"], body["expect"], body["at"]), ("apps.hide", "assistant", "h1", MS))
        self.assertEqual(db.store.find(n)["key"], "p1")


class Tags(unittest.TestCase):
    def test_legacy_writes_are_tagged_and_recorded(self):
        db = phone_db()
        run(["journal", "add", "today", "--text", "Hi."], db=db)
        run(["stats", "set", "today", "energy", "good"], db=db)
        run(["checkin", "do", "today", "mood=good", "exercise=yes", "supplements=same"], db=db)
        self.assertEqual([b["from"] for _, b in db.posts], ["assistant"] * 3)
        kinds = [c["kind"] for c in db.store.changes]
        self.assertEqual(kinds, ["journal", "stats", "checkin"])
        _, out, _ = run(["changes"], db=db)
        self.assertEqual(out.count("waiting for the phone"), 3)
        for path in ("journal", "stats", "checks"):
            db.data["mac"][path] = {}
        _, out, _ = run(["changes"], db=db)
        self.assertEqual(out.count("picked up by the phone"), 3)


class Changes(unittest.TestCase):
    def test_refusal_messages(self):
        cases = [
            ({"error": "off"}, Q.OFF),
            ({"error": "lockdown"}, "Blocked by lockdown on the phone."),
            ({"error": "lockdown", "reason": "timed", "until": L.epoch(NOW.replace(hour=22, minute=30, tzinfo=None))},
             "Can't change during a timed lockdown (until 22:30)."),
            ({"error": "lockdown", "reason": "defensive"}, "Defensive mode can't be changed while lockdown is on."),
            ({"error": "unlock"}, "Needs the lockdown unlock first."),
            ({"error": "conflict"}, "Not applied: changed on the phone since this was sent."),
            ({"error": "permission", "permission": "Usage access"}, "Needs the Usage access permission on the phone."),
            ({"error": "old-build"}, Q.OLD_BUILD),
        ]
        for result, text in cases:
            self.assertEqual(Q.refusal(result), text)

    def test_states(self):
        db = phone_db()
        c = ctx(db)
        a = Q.send(c, db.store, MS, "apps.hide", {"package": "a"}, "Hide A")
        b = Q.send(c, db.store, MS, "apps.hide", {"package": "b"}, "Hide B")
        d = Q.send(c, db.store, MS, "apps.unhide", {"package": "c"}, "Unhide C")
        answer(db, a, ok=True, before=False, after=True)
        answer(db, b, ok=False, error="conflict")
        answer(db, d, ok=False, error="unlock")
        _, out, _ = run(["changes"], db=db)
        self.assertIn("1 · ", out)
        self.assertIn("Hide A: done on the phone", out)
        self.assertIn("Hide B: refused: Not applied: changed on the phone", out)
        self.assertIn("To go ahead: unlock 3", out)
        self.assertIn("result", db.store.find(a))

    def test_phone_message_is_relayed(self):
        self.assertEqual(Q.refusal({"error": "missing", "message": "No place 9 on the phone."}), "No place 9 on the phone.")
        self.assertEqual(Q.refusal({"error": "invalid", "message": "Range must be 50–500 m."}),
                         "The phone couldn't apply it: Range must be 50–500 m.")

    def test_old_queue_refused_by_the_switch(self):
        db = phone_db()
        run(["journal", "add", "today", "--text", "Hi."], db=db)
        e = db.store.changes[-1]
        db.data["mac"]["journal"] = {}
        db.data["assistant"]["results"] = {e["id"]: {"at": MS, "ok": False, "error": "off", "message": Q.OFF}}
        _, out, _ = run(["changes"], db=db)
        self.assertIn("refused: " + Q.OFF, out)

    def test_stale_command(self):
        db = phone_db()
        Q.send(ctx(db), db.store, MS - 2 * L.DAY, "apps.hide", {"package": "a"}, "Hide A")
        _, out, _ = run(["changes"], db=db)
        self.assertIn("not picked up within a day", out)

    def test_pruned_after_30_days(self):
        db = phone_db()
        Q.send(ctx(db), db.store, MS - 31 * L.DAY, "apps.hide", {"package": "a"}, "Old")
        Q.send(ctx(db), db.store, MS, "apps.hide", {"package": "b"}, "New")
        self.assertEqual([c["text"] for c in db.store.changes], ["New"])


class Undo(unittest.TestCase):
    def test_setting_goes_back_with_expect(self):
        db = phone_db()
        n = Q.send(ctx(db), db.store, MS, "setting.set", {"id": "theme", "value": "dark"}, "Set Theme to dark", expect="light")
        answer(db, n, ok=True, before="light", after="dark")
        code, out, _ = run(["undo", "last"], db=db)
        self.assertEqual(code, 0, out)
        body = db.calls[-1][2]
        self.assertEqual((body["op"], body["args"], body["expect"]), ("setting.set", {"id": "theme", "value": "light"}, "dark"))
        self.assertEqual(db.store.changes[-1]["undoOf"], n)
        code, out, _ = run(["undo", str(n)], db=db)
        self.assertEqual(code, 2)
        self.assertIn("already undone by change 2", out)

    def test_delete_restores_the_tombstone(self):
        db = phone_db()
        n = Q.send(ctx(db), db.store, MS, "stats.delete", {"stat": "e1"}, "Delete Energy")
        answer(db, n, ok=True, tombstone="t-42", before={"id": "e1", "hash": "x"})
        run(["undo", "1"], db=db)
        body = db.calls[-1][2]
        self.assertEqual((body["op"], body["args"]), ("restore", {"tombstone": "t-42"}))

    def test_other_ops_restore_their_snapshot(self):
        db = phone_db()
        n = Q.send(ctx(db), db.store, MS, "places.edit", {"place": 9, "changes": {"name": "Gym"}}, "Rename")
        answer(db, n, ok=True, tombstone="s-9", before={"id": 9, "name": "Old", "hash": "h1"}, after={"id": 9, "name": "Gym", "hash": "h2"})
        run(["undo", "last"], db=db)
        body = db.calls[-1][2]
        self.assertEqual((body["op"], body["args"], body["expect"]), ("restore", {"tombstone": "s-9"}, "h2"))

    def test_waiting_change_is_cancelled(self):
        db = phone_db()
        Q.send(ctx(db), db.store, MS, "apps.hide", {"package": "a"}, "Hide A")
        code, out, _ = run(["undo", "last"], db=db)
        self.assertEqual(code, 0, out)
        self.assertIn("Cancelled change 1", out)
        self.assertEqual(db.calls[-1][:2], ("DELETE", "assistant/commands/p1"))
        _, out, _ = run(["changes"], db=db)
        self.assertIn("cancelled before the phone took it", out)

    def test_refused_change_has_nothing_to_undo(self):
        db = phone_db()
        n = Q.send(ctx(db), db.store, MS, "apps.hide", {"package": "a"}, "Hide A")
        answer(db, n, ok=False, error="lockdown")
        self.assertIn("didn't happen", run(["undo", "1"], db=db)[1])
        self.assertIn("left to undo", run(["undo", "last"], db=db)[1])

    def test_no_before_no_undo(self):
        db = phone_db()
        n = Q.send(ctx(db), db.store, MS, "apps.hide", {"package": "a"}, "Hide A")
        answer(db, n, ok=True)
        self.assertIn("can't be undone", run(["undo", "1"], db=db)[1])

    def test_journal_and_stats(self):
        db = phone_db()
        run(["journal", "add", "yesterday", "--text", "More."], db=db)
        db.data["mac"]["journal"] = {}
        code, out, _ = run(["undo", "last"], db=db)
        self.assertEqual(code, 0, out)
        path, body = db.posts[-1]
        self.assertEqual((path, body["t"], body["b"], body["from"]), ("mac/journal", "Went for a walk.", "Went for a walk.\n\nMore.", "assistant"))
        run(["stats", "set", "today", "energy", "good"], db=db)
        db.data["mac"]["stats"] = {}
        run(["undo", "last"], db=db)
        self.assertEqual(db.posts[-1][1]["face"], -1)

    def test_checkin_is_not_undone(self):
        db = phone_db()
        run(["checkin", "do", "today", "mood=good", "exercise=yes", "supplements=same"], db=db)
        db.data["mac"]["checks"] = {}
        self.assertIn("can't be undone", run(["undo", "1"], db=db)[1])


class UnlockFlow(unittest.TestCase):
    def setUp(self):
        self.dir = tempfile.mkdtemp()
        L.STATE = os.path.join(self.dir, "state.json")

    def refused(self, **over):
        db = phone_db(challenge="NONE:0", lockStamp=1234)
        db.data["phone"].update(over)
        Q.CHANGES = db.store.path
        n = Q.send(ctx(db), db.store, MS, "limits.remove", {"package": "a"}, "Remove the limit on A")
        answer(db, n, ok=False, error="unlock")
        return db, n

    def test_unlock_is_refused_while_held(self):
        db, n = self.refused()
        db.data["phone"]["phone"]["manual"] = True
        code, out, _ = run(["unlock", str(n)], db=db)
        self.assertNotEqual(code, 0)
        self.assertIn("Can't be loosened now", out)

    def test_unlock_resends_once_everything_is_off(self):
        db, n = self.refused()
        code, out, _ = run(["unlock", str(n)], db=db)
        self.assertEqual(code, 0, out)
        pid = out.split("Plan ")[1].split(".")[0]
        with contextlib.redirect_stdout(io.StringIO()):
            L.cmd_confirm(J.Ctx(db=db, store=db.store), argparse.Namespace(plan=pid, answer_file=None, password_file=None))
        body = db.calls[-1][2]
        self.assertEqual((body["op"], body["unlocked"]["plan"], body["unlocked"]["lockdownStamp"]), ("limits.remove", pid, 1234))
        self.assertEqual(Q.Store(db.store.path).changes[-1]["redoOf"], n)

    def test_a_waiting_stricter_change_cannot_be_cancelled_while_held(self):
        db = phone_db()
        n = Q.send(ctx(db), db.store, MS, "limits.set", {"package": "a"}, "Limit A")
        db.data["phone"]["phone"]["manual"] = True
        with self.assertRaisesRegex(L.Refused, "Can't be loosened now"):
            Q.cancel(ctx(db), db.store, db.store.find(n), MS)

    def test_only_unlock_refusals(self):
        db = phone_db()
        n = Q.send(ctx(db), db.store, MS, "apps.hide", {"package": "a"}, "Hide A")
        answer(db, n, ok=False, error="lockdown")
        self.assertIn("doesn't need the lockdown unlock", run(["unlock", str(n)], db=db)[1])


if __name__ == "__main__":
    unittest.main()
