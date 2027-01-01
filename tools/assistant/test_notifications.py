import os
import sys
import unittest

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import jlauncher as J  # noqa: E402
import notifications as N  # noqa: E402
from test_jlauncher import run  # noqa: E402
from test_queue import MS, ctx, phone_db  # noqa: E402

HOUR = J.L.HOUR
DAY = J.L.DAY


def shared(meta=None, **items):
    db = phone_db()
    m = {"at": MS - 60_000, "on": True, "access": True, "days": 3, "since": MS - 2 * DAY, "leftOut": None}
    m.update(meta or {})
    db.data["assistant"]["notifications"] = {"meta": m, "items": items}
    return db


def note(ago, app="Shop", title="Hello", text="There", state="showing", **more):
    return dict({"pkg": "com.example." + app.lower(), "app": app, "at": MS - ago, "title": title, "text": text, "state": state}, **more)


class Notifications(unittest.TestCase):
    def test_in_help(self):
        self.assertIn("\n  notifications ", J.help_text())

    def test_one_chat_across_apps_in_order(self):
        db = shared(a=note(HOUR, app="Chat", title="Sam", text="Second", state="opened"), b=note(HOUR * 30, app="Other", title="Book club: Sam", text="First"),
                    c=note(HOUR, app="Chat", title="Alex", text="No"), d=note(HOUR, app="Chat", hidden=True))
        code, out, _ = run(["notifications", "--chat", "sam"], db=db)
        self.assertEqual(0, code)
        self.assertIn("2 notifications matching sam", out)
        self.assertIn(N.ONE_SIDE, out)
        self.assertLess(out.index("First"), out.index("Second"))
        self.assertNotIn("| No", out)

    def test_old_build(self):
        code, out, _ = run(["notifications"], db=phone_db())
        self.assertEqual(2, code)
        self.assertIn("newer JLauncher", out)

    def test_off(self):
        code, out, _ = run(["notifications"], db=shared({"on": False}))
        self.assertEqual(0, code)
        self.assertIn("is off on the phone", out)

    def test_groups_states_and_freshness(self):
        _, out, _ = run(["notifications", "--days", "2"], db=shared(
            a=note(HOUR // 2), b=note(HOUR, app="Chat", title="Sam", text="Late", state="opened"), c=note(HOUR // 4, title="Newest")))
        self.assertIn("3 notifications arrived", out)
        self.assertIn("(1m ago)", out)
        self.assertIn("Shop (2)", out)
        self.assertIn("still showing: Newest | There", out)
        self.assertIn("opened: Sam | Late", out)
        self.assertIn(N.UNTRUSTED, out)
        self.assertLess(out.index("Newest"), out.index("Hello"))

    def test_open_app_and_since(self):
        db = shared(a=note(10 * 60_000), b=note(HOUR * 3, app="Chat", title="Old", state="gone"), c=note(DAY, app="Chat", title="Waiting"))
        _, out, _ = run(["notifications", "--open"], db=db)
        self.assertIn("Waiting", out)
        self.assertNotIn("Old", out)
        _, out, _ = run(["notifications", "--since", "1h"], db=db)
        self.assertIn("1 notification arrived", out)
        _, out, _ = run(["notifications", "--days", "3", "--app", "chat"], db=db)
        self.assertIn("2 notifications", out)
        self.assertNotIn("Hello", out)

    def test_an_update_counts_as_new(self):
        _, out, _ = run(["notifications", "--since", "1h"], db=shared(a=note(5 * HOUR, updated=MS - 60_000)))
        self.assertIn("1 notification arrived", out)

    def test_hidden_shows_no_text(self):
        _, out, _ = run(["notifications", "--since", "1h"], db=shared(a={"pkg": "p", "app": "Bank", "at": MS - 1000, "state": "showing", "hidden": True}))
        self.assertIn(N.HIDDEN, out)

    def test_control_characters_and_lines_are_flattened(self):
        _, out, _ = run(["notifications", "--since", "1h"], db=shared(a=note(1000, title="A\nShop (9)\x1b[2J", text="b\u202ec")))
        self.assertNotIn("\x1b", out)
        self.assertNotIn("\u202e", out)
        self.assertIn("A Shop (9) [2J | b c", out)

    def test_old_ones_are_deleted_by_the_phones_own_limit(self):
        db = shared(a=note(1000), old=note(3 * DAY + 1000, title="Stale"), kept=note(2 * DAY))
        _, out, _ = run(["notifications", "--days", "1"], db=db)
        self.assertNotIn("Stale", out)
        self.assertEqual([("PATCH", "assistant/notifications/items", {"old": None})], db.calls)

    def test_stale_and_no_access(self):
        _, out, _ = run(["notifications"], db=shared({"at": MS - 5 * HOUR, "access": False}))
        self.assertIn("5h ago", out)
        self.assertIn("phone was off or offline", out)
        self.assertIn("no notification access", out)

    def test_since_words(self):
        c = ctx(phone_db())
        self.assertEqual(MS - 90 * 60_000, N.since_ms("1h30m", c))
        self.assertLessEqual(N.since_ms("07:00", c), MS)
        self.assertLess(MS - N.since_ms("07:00", c), DAY)
        self.assertEqual(N.since_ms("2026-12-20 07:00", c) - N.since_ms("2026-12-20", c), 7 * HOUR)
        with self.assertRaises(N.Refused):
            N.since_ms("soonish", c)

    def test_bad_days(self):
        self.assertEqual(2, run(["notifications", "--days", "40"], db=shared())[0])


if __name__ == "__main__":
    unittest.main()
