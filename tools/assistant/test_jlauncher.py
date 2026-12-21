import contextlib
import copy
import datetime as dt
import io
import os
import sys
import tempfile
import unittest

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import jlauncher as J  # noqa: E402

NOW = dt.datetime(2026, 12, 21, 20, 0, tzinfo=J.ZONE)


class FakeDb:
    def __init__(self, data):
        self.data = data
        self.posts = []
        self.calls = []
        self.store = J.Q.Store(os.path.join(tempfile.mkdtemp(), "changes.json"))

    def get(self, path):
        node = self.data
        for part in path.split("/"):
            node = (node or {}).get(part) if isinstance(node, dict) else None
        return copy.deepcopy(node)

    def call(self, method, path, body=None):
        self.calls.append((method, path, body))
        parts = path.split("/")
        if method == "POST":
            self.posts.append((path, body))
            node = self.data
            for part in parts:
                node = node.setdefault(part, {})
            key = "p%d" % len(self.calls)
            node[key] = body
            return {"name": key}
        parent = self.data
        for part in parts[:-1]:
            parent = parent.setdefault(part, {})
        if method == "DELETE":
            parent.pop(parts[-1], None)
        elif method == "PUT":
            parent[parts[-1]] = body
        elif method == "PATCH":
            parent.setdefault(parts[-1], {}).update(body)
        return None


def data():
    return {
        "stats": {
            "defs": {
                "stats": [
                    {"id": "mood", "name": "Mood", "faces": [4, 3, 2, 1, 0], "daily": True},
                    {"id": "e1", "name": "Energy", "faces": [4, 3, 2, 1, 0], "labels": ["Terrible", "Bad", "Okay", "Good", "Great"]},
                    {"id": "x1", "name": "Exercise", "faces": [4, 0], "labels": ["No", "Yes"], "daily": True},
                ],
                "check": {"on": True, "at": 19 * 60, "catchUp": True, "catchUpUntil": 12 * 60, "supNames": ["Same as usual", "Changed"]},
            },
            "days": {
                "2026-12-20": {"m": 1, "v": {"e1": 0}, "c": True},
                "2026-12-21": {"m": -1, "v": {}, "sq": True},
            },
        },
        "journal": {"notes": {"2026-12-20": {"t": "Went for a walk.", "m": 1}}},
        "mac": {},
    }


def run(argv, db=None, files=None, now=NOW):
    db = db or FakeDb(data())
    out = io.StringIO()
    with contextlib.redirect_stdout(out):
        code = J.main(argv, J.Ctx(db=db, files=files if files is not None else {}, now=now, store=db.store))
    return code, out.getvalue(), db


class Dates(unittest.TestCase):
    def test_words(self):
        today = dt.date(2026, 12, 21)
        self.assertEqual(J.parse_date("today", today), today)
        self.assertEqual(J.parse_date("yesterday", today), dt.date(2026, 12, 20))
        self.assertEqual(J.parse_date("friday", today), dt.date(2026, 12, 18))
        self.assertEqual(J.parse_date("mon", today), dt.date(2026, 12, 14))
        self.assertEqual(J.parse_date("2026-11-03", today), dt.date(2026, 11, 3))
        with self.assertRaises(J.Refused):
            J.parse_date("soon", today)


class Journal(unittest.TestCase):
    def test_add_appends_to_phone_copy(self):
        code, out, db = run(["journal", "add", "yesterday", "--text", "Felt good after."])
        self.assertEqual(code, 0, out)
        path, body = db.posts[0]
        self.assertEqual(path, "mac/journal")
        self.assertEqual(body["date"], "2026-12-20")
        self.assertEqual(body["b"], "Went for a walk.")
        self.assertEqual(body["t"], "Went for a walk.\n\nFelt good after.")

    def test_two_adds_keep_both(self):
        _, _, db = run(["journal", "add", "yesterday", "--text", "One."])
        _, _, db = run(["journal", "add", "yesterday", "--text", "Two."], db=db)
        second = db.posts[1][1]
        self.assertEqual(second["b"], "Went for a walk.\n\nOne.")
        self.assertEqual(second["t"], "Went for a walk.\n\nOne.\n\nTwo.")

    def test_add_to_empty_day(self):
        _, _, db = run(["journal", "add", "today", "--text", "First."])
        self.assertEqual(db.posts[0][1]["b"], "")
        self.assertEqual(db.posts[0][1]["t"], "First.")

    def test_pending_shows_on_read(self):
        _, _, db = run(["journal", "add", "today", "--text", "First."])
        _, out, _ = run(["journal", "read", "today"], db=db)
        self.assertIn("First.", out)
        self.assertIn("waiting for the phone", out)

    def test_search(self):
        _, out, _ = run(["journal", "search", "WALK"])
        self.assertIn("2026-12-20", out)
        _, out, _ = run(["journal", "search", "swim"])
        self.assertIn("No note", out)

    def test_refuses_future_and_empty(self):
        self.assertEqual(run(["journal", "add", "2027-01-05", "--text", "x"])[0], 2)
        self.assertEqual(run(["journal", "add", "today"])[0], 2)


class Stats(unittest.TestCase):
    def test_set_new_answer(self):
        code, out, db = run(["stats", "set", "today", "energy", "good"])
        self.assertEqual(code, 0, out)
        self.assertEqual(db.posts[0][0], "mac/stats")
        self.assertEqual(db.posts[0][1]["stat"], "e1")
        self.assertEqual(db.posts[0][1]["face"], 1)

    def test_mood_words(self):
        _, _, db = run(["stats", "set", "today", "mood", "terrible"])
        self.assertEqual(db.posts[0][1]["face"], 4)

    def test_change_needs_yes(self):
        code, out, db = run(["stats", "set", "yesterday", "energy", "bad"])
        self.assertEqual(code, 2)
        self.assertIn("already Great", out)
        self.assertFalse(db.posts)
        code, _, db = run(["stats", "set", "yesterday", "energy", "bad", "--yes"])
        self.assertEqual(db.posts[0][1]["face"], 3)

    def test_same_answer_refused(self):
        self.assertEqual(run(["stats", "set", "yesterday", "mood", "good"])[0], 2)

    def test_clear_needs_yes(self):
        code, _, db = run(["stats", "clear", "yesterday", "energy"])
        self.assertEqual(code, 2)
        self.assertFalse(db.posts)
        _, _, db = run(["stats", "clear", "yesterday", "energy", "--yes"])
        self.assertEqual(db.posts[0][1]["face"], -1)

    def test_unknown_answer_and_stat(self):
        self.assertEqual(run(["stats", "set", "today", "energy", "5"])[0], 2)
        self.assertEqual(run(["stats", "set", "today", "sleepiness", "good"])[0], 2)

    def test_show_includes_pending(self):
        _, _, db = run(["stats", "set", "today", "energy", "okay"])
        _, out, _ = run(["stats", "show", "today"], db=db)
        self.assertIn("Energy Okay", out)
        self.assertIn("waiting for the phone", out)


class Checkin(unittest.TestCase):
    def test_status_due_and_steps(self):
        _, out, _ = run(["checkin", "status"])
        self.assertIn("due", out)
        self.assertIn("Mood: great / good", out)
        self.assertIn("Exercise: No / Yes", out)
        self.assertIn("Supplements: Same as usual / Changed", out)

    def test_status_catch_up(self):
        d = data()
        d["stats"]["days"]["2026-12-20"]["c"] = False
        _, out, _ = run(["checkin", "status"], db=FakeDb(d), now=NOW.replace(hour=9))
        self.assertIn("Yesterday's check-in", out)

    def test_missing_steps(self):
        code, out, db = run(["checkin", "do", "today", "mood=good"])
        self.assertEqual(code, 2)
        self.assertIn("Exercise", out)
        self.assertIn("Supplements", out)
        self.assertFalse(db.posts)

    def test_do(self):
        code, out, db = run(["checkin", "do", "today", "mood=good", "exercise=yes", "supplements=same", "energy=Great", "--note", "Long day."])
        self.assertEqual(code, 0, out)
        path, body = db.posts[0]
        self.assertEqual(path, "mac/checks")
        self.assertEqual(body["mood"], 1)
        self.assertEqual(body["values"], {"x1": 0, "e1": 0})
        self.assertIs(body["sc"], False)
        self.assertEqual(body["note"], "Long day.")
        _, out, _ = run(["checkin", "status"], db=db)
        self.assertIn("done", out)
        _, out, _ = run(["journal", "read", "today"], db=db)
        self.assertIn("Long day.", out)

    def test_done_day_needs_yes(self):
        code, _, db = run(["checkin", "do", "yesterday", "mood=good", "exercise=no"])
        self.assertEqual(code, 2)
        self.assertFalse(db.posts)
        code, _, db = run(["checkin", "do", "yesterday", "mood=good", "exercise=no", "--yes"])
        self.assertEqual(code, 0)

    def test_switched_off(self):
        d = data()
        d["stats"]["defs"]["check"]["on"] = False
        _, out, _ = run(["checkin", "status"], db=FakeDb(d))
        self.assertIn("switched off", out)


class ReadOnly(unittest.TestCase):
    def files(self):
        ms = lambda h, m=0: int(dt.datetime(2026, 12, 21, h, m, tzinfo=J.ZONE).timestamp() * 1000)
        backup = {"savedAt": ms(19), "extras": {
            "phone_apps": {"days": {"type": "string", "value": '{"2026-12-21": {"Reddit": 3600000, "Maps": 600000}}'}},
            "steps": {"days": {"type": "string", "value": '{"2026-12-21": 5321}'}},
            "sleep": {"nights": {"type": "string", "value": '{"2026-12-21": {"start": %d, "end": %d, "asleep": 25200000}}' % (ms(0), ms(7, 30))}},
            "music": {"days": {"type": "string", "value": '{"2026-12-21": {"ms": 1800000, "artists": {"A": 5, "B": 9}}}'}},
            "spending": {"purchases": {"type": "string", "value": '[{"time": %d, "cents": 934, "text": "Chemist"}]' % ms(11)},
                         "week_limit": {"type": "long", "value": 10000}},
        }}
        return {"backup": backup,
                "JLauncher Mac screen time.json": {"days": {"2026-12-21": {"minutes": 90}}},
                "JLauncher TV time.json": {"days": {"2026-12-21": {"minutes": 60, "apps": {"SmartTube": 55, "Home screen": 5}}}},
                "JLauncher Vibecoding PC.json": {"days": {"2026-12-21": {"minutes": 120, "projects": {"JLauncher": {"minutes": 100}}}}}}

    def test_screen_time(self):
        _, out, _ = run(["screen-time", "--days", "1"], files=self.files())
        self.assertIn("phone 1h 10m (Reddit 1h, Maps 10m)", out.replace("1h 00m", "1h"))
        self.assertIn("Mac 1h 30m", out)
        self.assertIn("TV 1h 00m (SmartTube)", out)

    def test_others(self):
        f = self.files()
        self.assertIn("5,321 steps", run(["steps", "--days", "1"], files=f)[1])
        self.assertIn("asleep 7h 00m (00:00–07:30)", run(["sleep", "--days", "1"], files=f)[1])
        self.assertIn("30m (B, A)", run(["music", "--days", "1"], files=f)[1])
        out = run(["spending", "--days", "1"], files=f)[1]
        self.assertIn("A$9.34 Chemist", out)
        self.assertIn("A$9.34 of A$100.00 weekly limit", out)
        out = run(["coding-time", "--days", "1"], files=f)[1]
        self.assertIn("PC 2h 00m (JLauncher 1h 40m)", out)

    def test_missing_backup(self):
        code, out, _ = run(["steps"], files={})
        self.assertEqual(code, 2)


class Dispatch(unittest.TestCase):
    def test_help_and_unknown(self):
        code, out, _ = run(["help"])
        self.assertIn("checkin do", out)
        self.assertEqual(run(["fly"])[0], 2)


if __name__ == "__main__":
    unittest.main()
