import json
import os
import sys
import unittest

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from test_queue import phone_db, answer  # noqa: E402
from test_jlauncher import run  # noqa: E402

SETTINGS = [
    {"id": "home.textSize", "page": ["Home"], "label": "Text size", "type": "choice",
     "choices": [{"value": 0, "label": "Small"}, {"value": 1, "label": "Normal"}, {"value": 2, "label": "Large"}], "value": 1, "loosens": "never"},
    {"id": "home.showClock", "page": ["Home"], "label": "Show clock", "type": "bool", "value": True, "loosens": "never"},
    {"id": "home.showDate", "page": ["Home"], "label": "Show date", "type": "bool", "value": False, "loosens": "never"},
    {"id": "checkin.at", "page": ["Check-in"], "label": "Time", "type": "time", "value": 1140, "loosens": "never"},
    {"id": "lockdown.greyscale", "page": ["Lockdown"], "label": "Greyscale", "type": "bool", "value": True, "loosens": "always"},
    {"id": "limits.warn", "page": ["Apps", "Limits"], "label": "Warn before", "type": "int", "min": 1, "max": 15, "value": 5, "loosens": "never"},
    {"id": "theme", "page": ["Look"], "label": "Theme", "type": "choice", "choices": ["Dark", "Light", "System"], "value": "Dark", "loosens": "never"},
    {"id": "backup.folder", "page": ["Backup"], "label": "Backup folder", "type": "text", "value": "Drive", "phoneOnly": "Android's folder picker."},
]


def db_with_settings(**phone):
    db = phone_db(**phone)
    db.data["assistant"]["schema"]["settings"] = SETTINGS
    return db


ASKS = {"id": "checkIn.asks", "page": ["Check-in"], "label": "Asks", "type": "list", "value": ["e1"], "loosens": "never",
        "choices": [{"value": "e1", "label": "Energy"}, {"value": "x1", "label": "Exercise"}, {"value": "s1", "label": "Sleep"}]}


class ListSettings(unittest.TestCase):
    def db(self):
        db = phone_db()
        db.data["assistant"]["schema"]["settings"] = [ASKS]
        return db

    def test_get_shows_labels_and_choices(self):
        code, out, _ = run(["settings", "get", "asks"], db=self.db())
        self.assertEqual(code, 0, out)
        self.assertIn("Check-in › Asks: Energy  [checkIn.asks]", out)
        self.assertIn("Any of: Energy, Exercise, Sleep.", out)

    def test_found_by_a_choice(self):
        _, out, _ = run(["settings", "find", "sleep"], db=self.db())
        self.assertIn("[checkIn.asks]", out)

    def test_set_matches_choices_by_label(self):
        code, out, db = run(["settings", "set", "asks", "energy, sleep"], db=self.db())
        self.assertEqual(code, 0, out)
        self.assertEqual(db.calls[-1][2]["args"], {"id": "checkIn.asks", "value": ["e1", "s1"]})
        self.assertIn("to Energy, Sleep (was Energy)", out)
        code, out, db = run(["settings", "set", "asks", "none"], db=self.db())
        self.assertEqual(db.calls[-1][2]["args"]["value"], [])

    def test_set_refuses_what_isnt_a_choice(self):
        code, out, db = run(["settings", "set", "asks", "walks"], db=self.db())
        self.assertEqual(code, 2)
        self.assertIn("walks isn't a choice for Asks.", out)
        self.assertEqual(db.calls, [])
        code, out, _ = run(["settings", "set", "asks", "e"], db=self.db())
        self.assertEqual(code, 2)


class Settings(unittest.TestCase):
    def test_find_by_any_words(self):
        code, out, _ = run(["settings", "find", "clock"], db=db_with_settings())
        self.assertEqual(code, 0)
        self.assertIn("Home › Show clock: on  [home.showClock]", out)
        self.assertNotIn("Show date", out)
        _, out, _ = run(["settings", "find", "large"], db=db_with_settings())
        self.assertIn("Home › Text size: Normal", out)
        _, out, _ = run(["settings", "find", "limits", "warn"], db=db_with_settings())
        self.assertIn("Apps › Limits › Warn before: 5", out)

    def test_get_shows_value_and_choices(self):
        code, out, _ = run(["settings", "get", "text", "size"], db=db_with_settings())
        self.assertEqual(code, 0, out)
        self.assertIn("Text size: Normal", out)
        self.assertIn("Choices: Small, Normal, Large.", out)

    def test_ambiguous_lists_candidates_and_fails(self):
        code, out, db = run(["settings", "set", "show", "on"], db=db_with_settings())
        self.assertNotEqual(code, 0)
        self.assertIn("fits 2 settings", out)
        self.assertIn("[home.showClock]", out)
        self.assertIn("[home.showDate]", out)
        self.assertEqual(db.calls, [])

    def test_set_by_words(self):
        code, out, db = run(["settings", "set", "text size", "large"], db=db_with_settings())
        self.assertEqual(code, 0, out)
        body = db.calls[-1][2]
        self.assertEqual((body["op"], body["args"], body["expect"]), ("setting.set", {"id": "home.textSize", "value": 2}, 1))
        self.assertIn("Set Home › Text size to Large (was Normal)", out)
        _, out, _ = run(["settings", "get", "home.textSize"], db=db)
        self.assertIn("waiting for the phone: Large", out)
        code, out, _ = run(["settings", "set", "home.textSize", "large"], db=db)
        self.assertEqual(code, 2)
        self.assertIn("Nothing would change", out)

    def test_types(self):
        db = db_with_settings()
        run(["settings", "set", "show date", "on"], db=db)
        self.assertIs(db.calls[-1][2]["args"]["value"], True)
        run(["settings", "set", "checkin.at", "7:30pm"], db=db)
        self.assertEqual(db.calls[-1][2]["args"]["value"], 19 * 60 + 30)
        run(["settings", "set", "theme", "light"], db=db)
        self.assertEqual(db.calls[-1][2]["args"]["value"], "Light")
        self.assertEqual(run(["settings", "set", "warn before", "40"], db=db)[0], 2)
        self.assertEqual(run(["settings", "set", "show date", "maybe"], db=db)[0], 2)
        self.assertEqual(run(["settings", "set", "theme", "blue"], db=db)[0], 2)

    def test_phone_only_and_unknown(self):
        code, out, db = run(["settings", "set", "backup folder", "x"], db=db_with_settings())
        self.assertEqual(code, 2)
        self.assertIn("only be changed on the phone", out)
        self.assertEqual(run(["settings", "get", "wallpaper"], db=db_with_settings())[0], 2)
        self.assertEqual(db.calls, [])

    def test_json_lists_every_setting(self):
        db = db_with_settings()
        db.data["assistant"]["schema"].update({"at": 1000, "versionName": "9.9"})
        code, out, _ = run(["settings", "json"], db=db)
        self.assertEqual(code, 0, out)
        d = json.loads(out)
        self.assertEqual((d["at"], d["version"], d["assistantOn"], d["canSet"]), (1000, "9.9", True, True))
        self.assertEqual(d["phoneSeenAt"], db.data["phone"]["updatedAt"])
        self.assertEqual([s["id"] for s in d["settings"]], [s["id"] for s in SETTINGS])
        by = {s["id"]: s for s in d["settings"]}
        self.assertEqual(by["home.textSize"], {"id": "home.textSize", "page": ["Home"], "label": "Text size", "type": "choice", "loosens": "never", "value": 1,
                                               "choices": [{"value": 0, "label": "Small"}, {"value": 1, "label": "Normal"}, {"value": 2, "label": "Large"}]})
        self.assertEqual(by["theme"]["choices"][0], {"value": "Dark", "label": "Dark"})
        self.assertEqual((by["limits.warn"]["min"], by["limits.warn"]["max"]), (1, 15))
        self.assertEqual(by["lockdown.greyscale"]["loosens"], "always")
        self.assertEqual(by["backup.folder"]["phoneOnly"], "Android's folder picker.")
        self.assertFalse(any("waiting" in s or "change" in s for s in d["settings"]))

    def test_json_shows_a_waiting_change_and_its_answer(self):
        db = db_with_settings()
        run(["settings", "set", "home.showClock", "off"], db=db)
        row = next(s for s in json.loads(run(["settings", "json"], db=db)[1])["settings"] if s["id"] == "home.showClock")
        self.assertIs(row["value"], True)
        self.assertIs(row["waiting"], False)
        self.assertEqual((row["change"]["change"], row["change"]["state"], row["change"]["value"]), (1, "waiting", False))
        answer(db, 1, ok=False, error="lockdown")
        row = next(s for s in json.loads(run(["settings", "json"], db=db)[1])["settings"] if s["id"] == "home.showClock")
        self.assertNotIn("waiting", row)
        self.assertEqual(row["change"]["state"], "refused")
        self.assertIn("refused: ", row["change"]["says"])

    def test_json_without_a_schema(self):
        self.assertEqual(run(["settings", "json"], db=phone_db())[0], 2)

    def test_undo_sets_it_back(self):
        db = db_with_settings()
        run(["settings", "set", "greyscale", "off"], db=db)
        answer(db, 1, ok=True, before=True, after=False)
        run(["undo", "last"], db=db)
        body = db.calls[-1][2]
        self.assertEqual((body["args"], body["expect"]), ({"id": "lockdown.greyscale", "value": True}, False))

    def test_old_build_and_switch(self):
        db = db_with_settings()
        db.data["assistant"]["schema"]["ops"] = []
        self.assertIn("newer JLauncher build", run(["settings", "set", "greyscale", "off"], db=db)[1])
        db = db_with_settings(assistantOn=False)
        self.assertIn("turned off on the phone", run(["settings", "set", "greyscale", "off"], db=db)[1])
        db = phone_db()
        self.assertIn("hasn't shared its settings", run(["settings", "find", "x"], db=db)[1])


if __name__ == "__main__":
    unittest.main()
