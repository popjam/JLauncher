import os
import sys
import unittest

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import jlauncher as J  # noqa: E402
import workout as WK  # noqa: E402
from test_jlauncher import run  # noqa: E402
from test_queue import phone_db, MS, NOW  # noqa: E402


def exercise(ident, name, text, measure="weight", muscles=""):
    return {"id": ident, "name": name, "text": text, "measure": measure, "muscles": muscles}


def change(ident, workout, name, date, value, measure="weight"):
    return {"id": ident, "workout": workout, "exercise": name, "date": date, "measure": measure, "value": value}


TODAY = NOW.date().isoformat()


def db():
    d = phone_db()
    d.data["assistant"]["state"] = {"workout": {"at": MS - 60_000, "current": 2, "workouts": [
        {"id": 1, "name": "Upper A", "done": True, "exercises": [exercise(10, "DB Curl", "3×10 · 18 kg", muscles="Biceps"), exercise(11, "Dips", "3×12 · BW", "reps"),
                                                                 exercise(12, "DB Bench Press", "5×5 · 20 kg")]},
        {"id": 2, "name": "Lower A + Core", "done": False, "exercises": [exercise(20, "Plank", "5×20 s · BW", "time"), exercise(21, "Goblet Squat", "5×5 · 22.5 kg")]},
        {"id": 3, "name": "Upper C", "done": False, "exercises": [exercise(30, "DB Curl", "3×10 · 16 kg")]},
    ], "sessions": [{"id": 40, "workout": 1, "name": "Upper A", "date": TODAY}],
        "changes": [change(50, 1, "DB Curl", "2026-01-01", 16), change(51, 1, "DB Curl", TODAY, 18), change(52, 3, "DB Curl", "2026-01-01", 16),
                    change(53, 1, "DB Bench Press", "2026-01-01", 20)]}}
    return d


class Reading(unittest.TestCase):
    def test_show_has_the_next_workout_and_plan_has_all(self):
        code, out, _ = run(["workout"], db=db())
        self.assertEqual(code, 0, out)
        self.assertIn("1 of 3 done", out)
        self.assertIn("Lower A + Core (not done, next)", out)
        self.assertIn("Plank: 5×20 s · BW", out)
        self.assertNotIn("Upper C", out)
        code, out, _ = run(["workout", "plan"], db=db())
        self.assertIn("Upper A (done)", out)
        self.assertIn("DB Curl: 3×10 · 18 kg (Biceps)", out)
        self.assertIn("Upper C", out)

    def test_sessions_and_progress(self):
        code, out, _ = run(["workout", "sessions"], db=db())
        self.assertIn("40: %s Upper A" % TODAY, out)
        code, out, _ = run(["workout", "progress"], db=db())
        self.assertEqual(code, 0, out)
        self.assertIn("1 sessions", out)
        self.assertIn("DB Curl: +2 kg", out)
        self.assertIn("DB Bench Press: no change", out)
        self.assertLess(out.index("DB Curl"), out.index("DB Bench Press"))
        code, out, _ = run(["workout", "progress", "db", "curl"], db=db())
        self.assertIn("Upper A: 3×10 · 18 kg, +2 kg", out)
        self.assertIn("51: %s 18 kg" % TODAY, out)
        self.assertIn("Upper C: 3×10 · 16 kg, no change", out)

    def test_not_shared_yet(self):
        code, out, _ = run(["workout"], db=phone_db())
        self.assertEqual(code, 2, out)
        self.assertIn("hasn't shared", out)


class Changing(unittest.TestCase):
    def sent(self, argv):
        d = db()
        code, out, _ = run(argv, db=d)
        self.assertEqual(code, 0, out)
        body = d.calls[-1][2]
        return body["op"], body["args"]

    def refused(self, argv, words):
        d = db()
        code, out, _ = run(argv, db=d)
        self.assertEqual(code, 2, out)
        self.assertIn(words, out)
        self.assertEqual(d.calls, [])

    def test_weight_and_reps(self):
        self.assertEqual(self.sent(["workout", "weight", "bench", "22.5"]), ("workout.edit", {"workout": "1", "exercise": "12", "changes": {"weight": 22.5}}))
        self.assertEqual(self.sent(["workout", "weight", "DB", "Curl", "17kg", "--in", "upper c"]), ("workout.edit", {"workout": "3", "exercise": "30", "changes": {"weight": 17.0}}))
        self.assertEqual(self.sent(["workout", "reps", "dips", "14"])[1]["changes"], {"reps": 14})
        self.assertEqual(self.sent(["workout", "reps", "plank", "30"])[1]["changes"], {"seconds": 30})

    def test_an_exercise_in_two_workouts_needs_in(self):
        self.refused(["workout", "weight", "db curl", "20"], "Upper A and Upper C")
        self.refused(["workout", "weight", "dips", "20"], "counted in reps")
        self.refused(["workout", "weight", "db", "20"], "Several exercises fit")
        self.refused(["workout", "weight", "row", "20"], "no exercise")

    def test_edit_add_remove_move(self):
        op, args = self.sent(["workout", "edit", "goblet", "squat", "sets=4", "muscles=Quads"])
        self.assertEqual((op, args["changes"]), ("workout.edit", {"sets": 4, "muscles": "Quads"}))
        op, args = self.sent(["workout", "add", "Face", "Pulls", "--in", "Upper A", "sets=3"])
        self.assertEqual((op, args), ("workout.add", {"workout": "1", "name": "Face Pulls", "changes": {"sets": 3}}))
        self.assertEqual(self.sent(["workout", "remove", "plank"]), ("workout.remove", {"workout": "2", "exercise": "20"}))
        self.assertEqual(self.sent(["workout", "move", "dips", "1"]), ("workout.move", {"workout": "1", "exercise": "11", "position": 1}))

    def test_done_sessions_and_log(self):
        self.assertEqual(self.sent(["workout", "done"]), ("workout.done", {"workout": "2"}))
        self.assertEqual(self.sent(["workout", "done", "upper", "c", "--date", "yesterday"])[1]["workout"], "3")
        self.assertEqual(self.sent(["workout", "session-delete", "40"]), ("workout.sessionDelete", {"session": "40"}))
        self.assertEqual(self.sent(["workout", "session-date", "40", "2026-01-02"]), ("workout.sessionDate", {"session": "40", "date": "2026-01-02"}))
        self.assertEqual(self.sent(["workout", "log-delete", "51"]), ("workout.logDelete", {"change": "51"}))
        self.refused(["workout", "session-delete", "99"], "No session")

    def test_workouts(self):
        self.assertEqual(self.sent(["workout", "workout-add", "Arm", "day"]), ("workout.workoutAdd", {"name": "Arm day"}))
        self.assertEqual(self.sent(["workout", "workout-rename", "Upper C", "Arms"]), ("workout.workoutRename", {"workout": "3", "name": "Arms"}))
        self.assertEqual(self.sent(["workout", "workout-remove", "upper", "c"]), ("workout.workoutRemove", {"workout": "3"}))
        self.assertEqual(self.sent(["workout", "workout-move", "upper", "c", "1"]), ("workout.workoutMove", {"workout": "3", "position": 1}))

    def test_every_workout_op_is_listed(self):
        ops = J.Q.load_ops()[0]
        self.assertEqual({o for o in ops if o.startswith("workout.")}, set(WK.OPS))


if __name__ == "__main__":
    unittest.main()
