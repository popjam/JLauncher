import os
import sys
import tempfile
import unittest

os.environ.setdefault("JL_ICON_STATE_DIR", tempfile.mkdtemp())
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from test_home_look import GRID, look_db  # noqa: E402
from test_jlauncher import run  # noqa: E402
import app_icons as I  # noqa: E402

DRAWN = "\n".join(["XXXXXXXXXXX", "X.........X"] * 5 + ["XXX.....XXX"])


def icons_db():
    db = look_db()
    db.data["assistant"]["state"]["apps"]["icons"] = {"machine": "Jomes", "apps": [
        {"package": "com.reddit.frontpage", "label": "Reddit", "icon": "drawn", "grid": GRID, "drawings": 2},
        {"package": "com.whatsapp", "label": "WhatsApp", "user": "10", "icon": "letter", "request": "failed", "error": "No usable drawing after two tries"}]}
    return db


class Icons(unittest.TestCase):
    def setUp(self):
        self.asked, self.ask = [], I.D.ask

        def ask(prompt):
            self.asked.append(prompt)
            return DRAWN + "\n#ff8800"
        I.D.ask = ask

    def tearDown(self):
        I.D.ask = self.ask

    def sent(self, words, db=None):
        code, out, db = run(["apps", "icon"] + words, db=db or icons_db())
        self.assertEqual(code, 0, out)
        return [(c[2]["op"], c[2]["args"]) for c in db.calls if isinstance(c[2], dict) and "op" in c[2]]

    def refused(self, words, says, db=None):
        code, out, db = run(["apps", "icon"] + words, db=db or icons_db())
        self.assertEqual(code, 2, out)
        self.assertIn(says, out)
        self.assertEqual(db.calls, [])

    def test_lists_them(self):
        code, out, _ = run(["apps", "icons"], db=icons_db())
        self.assertEqual(code, 0, out)
        self.assertIn("Reddit: drawn", out)
        code, out, _ = run(["apps", "icons", "missing"], db=icons_db())
        self.assertNotIn("Reddit", out)
        self.assertIn("WhatsApp: no icon (a letter), asked for on the phone: failed (No usable", out)
        self.assertEqual(run(["apps", "icons"], db=look_db())[0], 2)

    def test_draws_and_queues(self):
        self.assertEqual(self.sent(["whatsapp", "draw", "a", "green", "phone"]),
                         [("home.app.look", {"package": "com.whatsapp", "user": "10", "grid": DRAWN, "color": "#FF8800"})])
        self.assertIn("a green phone", self.asked[0])
        os.remove(I.D.drawn_path())
        self.sent(["reddit", "draw"])
        self.assertIn(GRID, self.asked[1])

    def test_nothing_is_drawn_while_changes_are_off(self):
        db = icons_db()
        db.data["phone"]["assistantOn"] = False
        self.refused(["reddit", "draw"], "", db=db)
        self.assertEqual(self.asked, [])

    def test_the_rest(self):
        self.assertEqual(self.sent(["reddit", "music"]), [("home.app.look", {"package": "com.reddit.frontpage", "icon": "music"})])
        self.assertEqual(self.sent(["reddit", "back"]), [("home.app.look", {"package": "com.reddit.frontpage", "back": True})])
        self.assertEqual(self.sent(["reddit", "reset"]), [("home.app.look", {"package": "com.reddit.frontpage"})])
        self.assertEqual(self.sent(["reddit", "colour", "teal"]), [("home.app.look", {"package": "com.reddit.frontpage", "color": "teal"})])
        self.refused(["reddit"], "Say what to do")
        self.refused(["nothing", "reset"], "No app called")

    def test_apps_leaves_the_icons_out(self):
        code, out, _ = run(["apps"], db=icons_db())
        self.assertEqual(code, 0, out)
        self.assertNotIn("drawings", out)


if __name__ == "__main__":
    unittest.main()
