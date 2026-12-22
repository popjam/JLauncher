import os
import sys
import tempfile
import unittest

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from test_areas import state_db  # noqa: E402
from test_jlauncher import run  # noqa: E402

GRID = "\n".join(["X.........X"] * 11)


def look_db(layout="faceRight"):
    db = state_db()
    db.data["assistant"]["state"]["home"]["look"] = {
        "layout": layout, "changed": ["clock.size"], "battery": "date", "counts": False, "widgetDetails": False,
        "parts": [{"part": "clock", "label": "Clock", "shows": True, "place": "left", "size": 120, "color": "auto", "changed": True},
                  {"part": "date", "label": "Date", "shows": True, "place": "left", "size": 100, "color": "teal", "changed": False}],
        "apps": {"icons": True, "iconSize": 100, "iconColors": "own", "iconColor": "auto", "textSize": 100, "textColor": "auto", "rowTap": "page"},
        "appIcons": [{"package": "com.reddit.frontpage", "label": "Reddit", "icon": "reddit", "color": "auto", "count": True}],
        "iconNames": ["reddit", "music"], "colorNames": ["red", "teal", "dark red"]}
    db.data["assistant"]["schema"]["settings"] = [
        {"id": "home.clock", "label": "Clock", "page": ["Settings", "Home screen"], "type": "choice", "value": "on",
         "choices": [{"value": v, "label": v} for v in ("on", "dateOnly", "timeOnly", "off")]},
        {"id": "home.drawingSize", "label": "Size", "page": ["Settings", "Home screen"], "type": "choice", "value": "large",
         "choices": [{"value": "large", "label": "Large"}, {"value": "small", "label": "Small"}]},
        {"id": "home.appTextColor", "label": "Text colour", "page": ["Settings", "Home screen", "App list"], "type": "color", "value": "auto"},
        {"id": "home.iconSize", "label": "Icon size", "page": ["Settings", "Home screen", "App list"], "type": "int", "value": 100, "min": 50, "max": 200,
         **({"unavailable": "Classic doesn't have this. Choose another layout first."} if layout == "classic" else {})}]
    return db


class Look(unittest.TestCase):
    def sent(self, words, db=None):
        code, out, db = run(["home", "look"] + words, db=db or look_db())
        self.assertEqual(code, 0, out)
        return [(c[2]["op"], c[2]["args"]) for c in db.calls if isinstance(c[2], dict) and "op" in c[2]]

    def refused(self, words, says, db=None):
        code, out, db = run(["home", "look"] + words, db=db or look_db())
        self.assertEqual(code, 2, out)
        self.assertIn(says, out)
        self.assertEqual(db.calls, [])

    def test_shows_it_in_words(self):
        code, out, _ = run(["home", "look"], db=look_db())
        self.assertEqual(code, 0, out)
        for s in ("Layout: Face on the right (changed)", "Clock: shown, place left, size 120%", "Reddit: reddit", "dark red", "turns the page"):
            self.assertIn(s, out)

    def test_changes_are_said_in_plain_words(self):
        for words, said in ((["apps", "icon-size", "120", "icon-colours", "one", "tap", "open"], "app list icon size 120%, icon colours one, a tap beside a name opens the app"),
                            (["money", "place", "line", "under", "the", "top", "size", "80", "colour", "red"], "money place line under the top, size 80%, colour red")):
            code, out, _ = run(["home", "look"] + words, db=look_db())
            self.assertEqual(code, 0, out)
            self.assertIn(said, out)

    def test_layout(self):
        for words, layout in ((["layout", "middle"], "faceMiddle"), (["layout", "classic"], "classic"), (["layout", "face", "on", "the", "right"], "faceRight")):
            self.assertEqual(self.sent(words), [("home.look.set", {"layout": layout})])
        self.refused(["layout", "round"], "no layout called")

    def test_part_takes_several_at_once(self):
        self.assertEqual(self.sent(["clock", "place", "under", "the", "apps", "size", "150%", "color", "dark", "red"]),
                         [("home.look.set", {"parts": {"clock": {"place": "below", "size": 150, "color": "dark red"}}})])
        self.assertEqual(self.sent(["screen", "time", "color", "a1b2c3"]), [("home.look.set", {"parts": {"screenTime": {"color": "#A1B2C3"}}})])
        self.refused(["clock", "size", "900"], "50 to 200")
        self.refused(["clock", "color", "sparkly"], "no colour called sparkly")
        self.refused(["moon", "size", "100"], "no part called")
        self.refused(["clock"], "Say what to change")

    def test_show_and_hide_use_the_existing_settings(self):
        for words, sent in ((["clock", "hide"], ("home.clock", "dateOnly")), (["date", "hide"], ("home.clock", "timeOnly")), (["battery", "show"], ("home.battery", "date")),
                            (["screen", "time", "hide"], ("home.screenTime", False)), (["money", "show"], ("money.leftOnHome", True)), (["lockdown", "hide"], ("lockdown.homeWidget", "off"))):
            self.assertEqual(self.sent(words), [("setting.set", {"id": sent[0], "value": sent[1]})])

    def test_order_apps_and_reset(self):
        self.assertEqual(self.sent(["order", "money", "screen", "time", "clock"]), [("home.look.set", {"order": ["money", "screenTime", "clock"]})])
        self.assertEqual(self.sent(["apps", "icons", "off", "text-size", "120", "tap", "open"]),
                         [("home.look.set", {"apps": {"icons": False, "textSize": 120, "rowTap": "open"}})])
        self.assertEqual(self.sent(["apps", "counts", "on"]), [("setting.set", {"id": "home.counts", "value": True})])
        self.assertEqual(self.sent(["reset"]), [("home.look.reset", {})])
        self.assertEqual(self.sent(["reset", "clock"]), [("home.look.reset", {"part": "clock"})])

    def test_app_icons(self):
        with tempfile.NamedTemporaryFile("w", suffix=".txt", delete=False) as f:
            f.write(GRID + "\n")
        self.addCleanup(os.unlink, f.name)
        self.assertEqual(self.sent(["app", "reddit", "icon", "music", "color", "red"]),
                         [("home.app.look", {"package": "com.reddit.frontpage", "icon": "music", "color": "red"})])
        self.assertEqual(self.sent(["app", "whatsapp", "grid", f.name]), [("home.app.look", {"package": "com.whatsapp", "user": "10", "grid": GRID})])
        self.assertEqual(self.sent(["app", "reddit", "count", "off"]), [("home.app.look", {"package": "com.reddit.frontpage", "count": False})])
        self.assertEqual(self.sent(["app", "reddit", "reset"]), [("home.app.look", {"package": "com.reddit.frontpage"})])
        self.refused(["app", "reddit", "icon", "teapot"], "no icon called teapot")
        with open(f.name, "w") as blank:
            blank.write("\n".join(["." * 11] * 11))
        self.refused(["app", "reddit", "grid", f.name], "A drawing is 11 lines")

    def test_classic_refuses_all_but_the_layout(self):
        for words in (["clock", "size", "120"], ["order", "clock"], ["apps", "icons", "off"], ["reset"]):
            self.refused(words, "Classic doesn't have this", look_db("classic"))
        self.assertEqual(self.sent(["layout", "right"], look_db("classic")), [("home.look.set", {"layout": "faceRight"})])
        code, out, db = run(["settings", "set", "home.iconSize", "120"], db=look_db("classic"))
        self.assertEqual((code, db.calls), (2, []), out)

    def test_color_settings_and_drawing_size(self):
        code, out, db = run(["settings", "set", "home.appTextColor", "Dark Red"], db=look_db())
        self.assertEqual(code, 0, out)
        self.assertEqual(db.calls[-1][2]["args"], {"id": "home.appTextColor", "value": "dark red"})
        code, out, db = run(["drawing", "size", "extra", "large"], db=look_db())
        self.assertEqual(code, 0, out)
        self.assertEqual(db.calls[-1][2]["args"], {"parts": {"face": {"size": 125}}})
        code, out, db = run(["settings", "set", "home.drawingSize"], db=look_db())
        self.assertEqual((code, db.calls), (2, []), out)
        code, out, db = run(["drawing", "size", "small"], db=look_db("classic"))
        self.assertEqual(db.calls[-1][2]["args"], {"id": "home.drawingSize", "value": "small"}, out)


if __name__ == "__main__":
    unittest.main()
