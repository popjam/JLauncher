import contextlib
import io
import os
import sys
import unittest

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import defensive as D
import lockdown as L

NOW = 1_766_300_000_000


def usage(**over):
    u = {
        "at": NOW - L.HOUR, "tz": "Australia/Sydney", "habits": ["screen", "late", "morning", "app", "spend"],
        "days": {"2025-12-21": {"screen": 420, "apps": {"Reddit": 190}, "late": 40, "bed": "23:50", "morning": 30, "wake": "06:40", "spend": 6000}},
        "lockable": {"Reddit": ["com.reddit.frontpage"], "YouTube": ["com.google.android.youtube"]},
        "weekLimitCents": 20000, "shopApps": [{"p": "com.ubercab.eats", "n": "Uber Eats"}],
    }
    u.update(over)
    return u


def lock(days, *pkgs):
    return {"kind": "lock", "pkgs": list(pkgs), "days": days}


def spec(*options, habit="app"):
    return {"habit": habit, "title": "You've been on Reddit a lot this week",
            "body": "About 3 hours a day. Block it for a few days?", "options": list(options)}


def opt(label, fix):
    return {"label": label, "fix": fix}


class DefensiveTest(unittest.TestCase):

    def test_builds_a_plain_suggestion(self):
        s = D.build(spec(opt("1 day", lock(1, "com.reddit.frontpage")), opt("2 days", lock(2, "com.reddit.frontpage"))), usage(), NOW, {})
        self.assertTrue(s["id"].startswith("s-"))
        self.assertEqual(s["expires"], NOW + 20 * L.HOUR)
        self.assertEqual([o["label"] for o in s["options"]], ["1 day", "2 days"])

    def test_lockdown_expires_sooner(self):
        s = D.build(spec(opt("1 hour", {"kind": "lockdown", "minutes": 60}), habit="screen"), usage(), NOW, {})
        self.assertEqual(s["expires"], NOW + 4 * L.HOUR)

    def refused(self, sp, u=None, state=None):
        with self.assertRaises(L.Refused):
            D.build(sp, u or usage(), NOW, state or {})

    def test_app_lock_must_be_one_lockable_app(self):
        self.refused(spec(opt("1 day", lock(1, "com.other"))))
        self.refused(spec(opt("1 day", lock(1, "com.reddit.frontpage", "com.google.android.youtube"))))
        self.refused(spec(opt("1 day", lock(1, "com.reddit.frontpage")), habit="screen"))

    def test_spending_locks_shopping_apps(self):
        D.build(spec(opt("2 days", lock(2, "com.ubercab.eats")), habit="spend"), usage(), NOW, {})
        self.refused(spec(opt("2 days", lock(2, "com.reddit.frontpage")), habit="spend"))

    def test_limits(self):
        self.refused(spec(opt("8 days", lock(8, "com.reddit.frontpage"))))
        self.refused(spec(opt("5 hours", {"kind": "lockdown", "minutes": 300}), habit="screen"))
        self.refused(spec(opt("a very long label", lock(1, "com.reddit.frontpage"))))
        self.refused(spec(*[opt("%d days" % i, lock(i, "com.reddit.frontpage")) for i in range(1, 5)]))
        self.refused(spec(opt("1 day", lock(1, "com.reddit.frontpage")), opt("One", lock(1, "com.reddit.frontpage"))))
        self.refused(dict(spec(opt("1 day", lock(1, "com.reddit.frontpage"))), title="x" * 61))

    def test_overnight(self):
        s = D.build(spec(opt("3 days", {"kind": "overnight", "days": 3}), opt("1 week", {"kind": "overnight", "days": 7}), habit="late"), usage(), NOW, {})
        self.assertEqual(s["options"][1]["fix"], {"kind": "overnight", "days": 7})
        D.build(spec(opt("2 weeks", {"kind": "overnight", "days": 14}), habit="morning"), usage(), NOW, {})
        self.refused(spec(opt("3 weeks", {"kind": "overnight", "days": 21}), habit="late"))
        self.refused(spec(opt("1 week", {"kind": "overnight", "days": 7})))

    def test_habit_switched_off(self):
        self.refused(spec(opt("1 day", lock(1, "com.reddit.frontpage"))), usage(habits=["screen"]))

    def test_one_a_day(self):
        first = D.build(spec(opt("1 day", lock(1, "com.reddit.frontpage"))), usage(), NOW, {})
        self.refused(spec(opt("2 days", lock(2, "com.reddit.frontpage"))), state={"suggestions": [first]})
        D.build(spec(opt("2 days", lock(2, "com.reddit.frontpage"))), usage(), NOW, {"suggestions": [first]}, force=True)

    def test_usage_lines(self):
        lines = "\n".join(D.usage_lines(usage(), NOW, {}))
        self.assertIn("Reddit", lines)
        self.assertIn("lockable: com.reddit.frontpage", lines)
        self.assertIn("(so far)", lines)
        self.assertNotIn("STALE", lines)
        stale = "\n".join(D.usage_lines(usage(at=NOW - 3 * L.DAY), NOW, {}))
        self.assertIn("STALE", stale)

    def test_encoded_names_read_back(self):
        sent = usage(days={"2025-12-21": {"apps": {"com%2Estremio%2Eone": 90, "Reddit": 10}}, "2025-12-20": {"screen": 5}},
                     lockable={"com%2Estremio%2Eone": ["com.stremio.one"]})
        read = D.read_usage(type("Db", (), {"get": lambda self, path: sent})())
        self.assertEqual({"com.stremio.one": 90, "Reddit": 10}, read["days"]["2025-12-21"]["apps"])
        self.assertEqual({"screen": 5}, read["days"]["2025-12-20"])
        self.assertEqual({"com.stremio.one": ["com.stremio.one"]}, read["lockable"])
        self.assertIsNone(D.read_usage(type("Db", (), {"get": lambda self, path: None})()))

    def test_usage_lines_skip_habits_off(self):
        lines = "\n".join(D.usage_lines(usage(habits=["app"]), NOW, {}))
        self.assertNotIn("Spending", lines)
        self.assertNotIn("Mornings", lines)

    def test_history(self):
        s = D.build(spec(opt("1 day", lock(1, "com.reddit.frontpage"))), usage(), NOW, {})
        s["answer"] = {"pick": -1, "label": "Not now", "at": NOW}
        self.assertIn("Not now", "\n".join(D.history_lines({"suggestions": [s]}, NOW, None)))


class SwitchDb:
    def __init__(self, phone):
        self.data = {"phone": phone}
        self.calls = []

    def get(self, path):
        return self.data.get(path)

    def call(self, method, path, body=None):
        self.calls.append((method, path, body))


class Switch(unittest.TestCase):
    def test_suggest_and_clear_refuse_with_the_switch_off(self):
        import argparse
        db = SwitchDb({"assistantOn": False})
        for cmd in (D.cmd_suggest, D.cmd_clear):
            with self.assertRaises(L.Refused) as e:
                cmd(db, argparse.Namespace(file="unused.json", force=False))
            self.assertEqual(str(e.exception), "Assistant changes are turned off on the phone (Lockdown › Devices › Assistant).")
        self.assertEqual(db.calls, [])

    def test_clear_works_with_the_switch_on_or_unknown(self):
        import argparse
        for phone in ({"assistantOn": True}, {}):
            db = SwitchDb(phone)
            with contextlib.redirect_stdout(io.StringIO()):
                D.cmd_clear(db, argparse.Namespace())
            self.assertEqual(db.calls, [("DELETE", "defensive", None)])


if __name__ == "__main__":
    unittest.main()
