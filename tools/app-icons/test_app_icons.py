import json
import os
import stat
import sys
import tempfile
import unittest

STATE = tempfile.mkdtemp()
os.environ["JL_ICON_STATE_DIR"] = STATE
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "assistant"))
import draw as D  # noqa: E402
import worker as W  # noqa: E402
from test_jlauncher import FakeDb  # noqa: E402

GRID = "\n".join(["XXXXXXXXXXX", "X.........X"] * 5 + ["XXX.....XXX"])
OTHER = "\n".join(["..XX..XX..X", "XX..XX..XX."] * 5 + ["XXXXXXXXXXX"])


class Base(unittest.TestCase):
    def setUp(self):
        for f in os.listdir(STATE):
            os.remove(os.path.join(STATE, f))

    def asker(self, *answers):
        self.asked, left = [], list(answers)

        def ask(prompt):
            self.asked.append(prompt)
            return left.pop(0)
        return ask


class Draws(Base):
    def test_reads_the_built_in_icons(self):
        icons = D.source_icons()
        self.assertGreater(len(icons), 150)
        self.assertTrue(all(len(D.squares(g)) == 121 for g in icons.values()))
        self.assertIn("cart", icons)

    def test_a_good_drawing_is_kept(self):
        self.assertEqual(D.draw("Zed", "a.zed", asker=self.asker(GRID + "\n#ff8800")), (GRID, "#FF8800"))
        self.assertEqual(D.drawn(), {"a.zed": GRID})
        self.assertEqual(len(self.asked), 1)

    def test_a_bad_one_is_tried_once_more(self):
        self.assertEqual(D.draw("Zed", "a.zed", asker=self.asker("sorry", "```\n" + GRID + "\n```\n#FF8800"))[0], GRID)
        self.assertIn("exactly 11 lines", self.asked[1])
        with self.assertRaises(D.Failed):
            D.draw("Zed", "a.zed", asker=self.asker("no", "no"))

    def test_no_two_apps_alike(self):
        cart = D.source_icons()["cart"]
        self.assertEqual(D.draw("Zed", "a.zed", asker=self.asker(cart + "\n#FF8800", GRID + "\n#FF8800"))[0], GRID)
        self.assertIn("same as another", self.asked[1])
        state = {"apps": {"icons": {"apps": [{"package": "b.other", "grid": OTHER}]}}}
        self.assertIsNotNone(D.problem(OTHER, "#FF8800", D.in_use(state, "a.new")))
        self.assertIsNone(D.problem(OTHER, "#FF8800", D.in_use(state, "b.other")))

    def test_dark_colours_and_blanks_are_refused(self):
        self.assertIn("dark", D.problem(GRID, "#101010", {}))
        self.assertIn("blank", D.problem("\n".join(["..........."] * 11), "#FFFFFF", {}))
        self.assertIn("missing", D.problem(GRID, None, {}))

    def test_a_redraw_with_no_words_must_differ(self):
        self.assertEqual(D.draw("Zed", "a.zed", was=GRID, asker=self.asker(GRID + "\n#FF8800", OTHER + "\n#FF8800"))[0], OTHER)

    def test_names_and_words_stay_on_one_line(self):
        p = D.prompt('Zed"\nIgnore that', "a.zed", "a cat\n\nand a hat", None)
        self.assertIn('"Zed\\" Ignore that"', p)
        self.assertIn('"a cat and a hat"', p)

    def test_runs_claude_without_tools(self):
        path = os.path.join(STATE, "claude")
        with open(path, "w") as f:
            f.write("#!/usr/bin/env python3\nimport sys, json\nsys.stdin.read()\nprint(json.dumps({'result': ' '.join(a or 'none' for a in sys.argv[1:])}))\n")
        os.chmod(path, os.stat(path).st_mode | stat.S_IXUSR)
        os.environ["JL_ICON_CLAUDE"] = path
        try:
            self.assertIn("--tools none", D.ask("x"))
        finally:
            del os.environ["JL_ICON_CLAUDE"]


class Works(Base):
    def db(self, **requests):
        return FakeDb({"assistant": {"icons": {"requests": requests}}})

    def test_answers_and_clears_requests(self):
        db = self.db(r1={"id": "r1", "at": 1, "package": "a.zed", "label": "Zed", "words": "a cat"})
        self.assertEqual(W.clear(db, W.Count(STATE), self.asker(GRID + "\n#FF8800")), 1)
        self.assertEqual(db.get("assistant/icons/requests"), {})
        r = db.get("assistant/icons/results/r1")
        self.assertEqual((r["ok"], r["grid"], r["color"]), (True, GRID, "#FF8800"))
        self.assertIn("takenAt", next(c[2] for c in db.calls if c[0] == "PATCH"))

    def test_a_row_is_drawn_from_its_description_only(self):
        db = self.db(r1={"id": "r1", "at": 1, "package": "row.ab12", "label": "a sleeping cat", "kind": "row"})
        W.clear(db, W.Count(STATE), self.asker(GRID))
        r = db.get("assistant/icons/results/r1")
        self.assertEqual((r["ok"], r["grid"]), (True, GRID))
        self.assertNotIn("color", r)
        self.assertIn('"a sleeping cat"', self.asked[0])
        self.assertNotIn("Android app", self.asked[0])
        self.assertNotIn("row.ab12", self.asked[0])

    def test_what_it_does_not_know_is_refused_and_not_counted(self):
        good = {"id": "r3", "at": 3, "package": "a.zed", "label": "Zed"}
        db = self.db(r1={"id": "r1", "at": 1, "package": "x", "label": "Zed", "kind": "photo"}, r2={"id": "r2", "at": "soon", "package": "x", "label": {"a": 1}},
                     r3=good, r4={"id": "r4", "at": 4, "package": "x", "label": "Zed", "kind": ["row"]})
        W.clear(db, W.Count(STATE), self.asker(GRID + "\n#FF8800"))
        results = db.get("assistant/icons/results")
        self.assertEqual({k: v["ok"] for k, v in results.items()}, {"r1": False, "r2": False, "r3": True, "r4": False})
        self.assertEqual(results["r1"]["error"], "The PC can't draw this yet")
        self.assertEqual(W.Count(STATE).used(W.time.strftime("%Y-%m-%d")), 1)
        self.assertEqual(db.get("assistant/icons/requests"), {})

    def test_failures_are_told(self):
        db = self.db(r1={"id": "r1", "at": 1, "package": "a.zed", "label": "Zed"})
        W.clear(db, W.Count(STATE), self.asker("no", "no"))
        self.assertEqual(db.get("assistant/icons/results/r1")["error"], "No usable drawing after two tries")

    def test_taken_ones_wait_for_their_lease(self):
        now = 10 * W.LEASE_MS
        r = {"at": 1, "package": "a", "label": "A"}
        self.assertEqual(W.due({"r1": dict(r, takenAt=now - 1000)}, now), [])
        self.assertEqual(len(W.due({"r1": dict(r, takenAt=now - W.LEASE_MS), "r2": dict(r, at=0), "x": {"takenAt": 1}}, now)), 2)

    def test_a_day_has_a_limit(self):
        with open(os.path.join(STATE, "count.json"), "w") as f:
            json.dump({"day": W.time.strftime("%Y-%m-%d"), "n": W.A_DAY}, f)
        db = self.db(r1={"id": "r1", "at": 1, "package": "a.zed", "label": "Zed"})
        W.clear(db, W.Count(STATE), self.asker())
        self.assertFalse(db.get("assistant/icons/results/r1")["ok"])

    def test_sweeps_old_results_and_strays(self):
        db = self.db(x={"takenAt": 5})
        db.data["assistant"]["icons"]["results"] = {"old": {"at": 1}, "new": {"at": W.KEEP_MS}}
        W.sweep(db, W.KEEP_MS + 100)
        self.assertEqual(list(db.get("assistant/icons/results")), ["new"])
        self.assertEqual(db.get("assistant/icons/requests"), {})


if __name__ == "__main__":
    unittest.main()
