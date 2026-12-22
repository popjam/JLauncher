import datetime as dt
import json
import os
import sys
import tempfile
import unittest
from unittest import mock

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import jlauncher as J  # noqa: E402
from test_jlauncher import run  # noqa: E402
from test_queue import phone_db, MS  # noqa: E402

P = J.P
Q = J.Q

FAKE = """import json, os, sys
with open(os.environ["JL_WAKE_LOG"], "a") as f:
    f.write(json.dumps({"args": sys.argv[1:], "wslenv": os.environ.get("WSLENV", "")}) + "\\n")
fail = os.environ.get("JL_WAKE_FAIL", "")
if (fail == "check" and "--check" in sys.argv) or (fail == "send" and "--check" not in sys.argv):
    sys.exit("Phone actions are refused in background turns.")
if "--check" in sys.argv:
    print(os.environ.get("JL_WAKE_SAYS", '{"allowed": true, "own": true}'))
"""


class Wake(unittest.TestCase):
    def setUp(self):
        self.dir = tempfile.TemporaryDirectory()
        self.addCleanup(self.dir.cleanup)
        script = os.path.join(self.dir.name, "wake.py")
        with open(script, "w") as f:
            f.write(FAKE)
        self.log = os.path.join(self.dir.name, "log")
        env = mock.patch.dict(os.environ, {"JL_PHONE_WAKE": "%s %s" % (sys.executable, script), "JL_WAKE_LOG": self.log,
                                           "T3CODE_THREAD_ID": "t-1", "JL_WAKE_FAIL": ""})
        env.start()
        self.addCleanup(env.stop)
        sleep = mock.patch.object(P, "SLEEP", lambda s: None)
        sleep.start()
        self.addCleanup(sleep.stop)

    def asked(self):
        if not os.path.exists(self.log):
            return []
        with open(self.log) as f:
            return [json.loads(x) for x in f]

    def answering(self, db, **result):
        real = db.get

        def get(path):
            if path.startswith("assistant/results/"):
                return dict({"at": MS}, **result)
            return real(path)
        db.get = get
        return db

    def posted(self, db):
        return [c[2] for c in db.calls if c[0] == "POST"]

    def test_every_action_queues_its_op_with_an_expiry(self):
        for argv, op, args in [
            (["timer", "1h30m"], "timer.set", {"seconds": 5400}),
            (["sound", "vibrate"], "sound.mode", {"mode": "vibrate"}),
            (["volume", "media", "40%"], "volume.set", {"stream": "media", "percent": 40}),
            (["brightness", "auto"], "brightness.set", {"percent": "auto"}),
            (["brightness", "30"], "brightness.set", {"percent": "30"}),
            (["torch", "on"], "torch.set", {"on": True}),
            (["dnd", "off"], "dnd.set", {"on": False}),
        ]:
            with self.subTest(argv=argv):
                db = self.answering(phone_db(), ok=True, after=40)
                code, out, _ = run(argv, db=db)
                self.assertEqual(code, 0, out)
                body = self.posted(db)[0]
                self.assertEqual((body["op"], body["args"]), (op, args))
                self.assertEqual(body["expiresAt"], MS + 120_000)
        self.assertEqual(self.asked()[0]["args"], ["--check"])
        self.assertEqual(self.asked()[1]["args"], [])
        self.assertIn("T3CODE_THREAD_ID", self.asked()[0]["wslenv"])

    def test_alarm_lasts_until_it_would_ring(self):
        db = self.answering(phone_db(), ok=True, after={"alarm": "x", "confirmed": True})
        code, out, _ = run(["alarm", "set", "7:00", "--days", "mon,tue", "--label", "Gym"], db=db)
        self.assertEqual(code, 0, out)
        body = self.posted(db)[0]
        self.assertEqual(body["args"], {"time": "07:00", "days": ["mon", "tue"], "label": "Gym"})
        ring = P.next_alarm(dt.datetime.fromtimestamp(MS / 1000, J.ZONE), 420, ["mon", "tue"])
        self.assertEqual(body["expiresAt"], ring)
        self.assertGreater(ring, MS)
        self.assertIn("The alarm is set", out)

    def test_unchecked_alarm_is_not_called_set(self):
        db = self.answering(phone_db(), ok=True, after={"alarm": "2026-12-23 07:00", "confirmed": False})
        code, out, _ = run(["alarm", "set", "7am"], db=db)
        self.assertEqual(code, 0, out)
        self.assertIn("couldn't be checked", out)

    def test_refused_check_queues_nothing(self):
        os.environ["JL_WAKE_FAIL"] = "check"
        db = phone_db()
        code, out, _ = run(["torch", "on"], db=db)
        self.assertEqual(code, 2)
        self.assertIn("refused in background turns", out)
        self.assertEqual(db.calls, [])

    def test_missing_wake_command_queues_nothing_in_a_thread(self):
        os.environ["JL_PHONE_WAKE"] = os.path.join(self.dir.name, "nothing")
        db = phone_db()
        code, out, _ = run(["torch", "on"], db=db)
        self.assertEqual(code, 2)
        self.assertEqual(db.calls, [])

    def test_it_asks_even_without_a_thread_id(self):
        del os.environ["T3CODE_THREAD_ID"]
        os.environ["JL_WAKE_FAIL"] = "check"
        db = phone_db()
        code, _, _ = run(["torch", "on"], db=db)
        self.assertEqual(code, 2)
        self.assertEqual(len(self.asked()), 1)
        self.assertEqual(db.calls, [])

    def test_no_answer_is_cancelled(self):
        db = phone_db()
        code, out, _ = run(["sound", "silent"], db=db)
        self.assertEqual(code, 2, out)
        self.assertIn("didn't answer", out)
        self.assertIn("withdrawn", out)
        self.assertEqual(db.calls[-1][0], "DELETE")
        self.assertTrue(db.store.changes[-1]["cancelled"])

    def test_a_late_answer_shows_in_changes(self):
        db = phone_db()
        run(["torch", "on"], db=db)
        self.assertIn("cancelled before the phone took it", run(["changes"], db=db)[1])
        self.answering(db, ok=True, after=True)
        self.assertIn("done on the phone", run(["changes"], db=db)[1])

    def test_failed_push_is_cancelled(self):
        os.environ["JL_WAKE_FAIL"] = "send"
        db = phone_db()
        code, out, _ = run(["torch", "on"], db=db)
        self.assertEqual(code, 2, out)
        self.assertEqual(db.calls[-1][0], "DELETE")

    def test_unanswered_alarm_stays_queued(self):
        db = phone_db()
        code, out, _ = run(["alarm", "set", "7:00"], db=db)
        self.assertEqual(code, 0, out)
        self.assertIn("still waiting", out)
        self.assertEqual(db.calls[-1][0], "POST")

    def test_phone_refusal_is_passed_on(self):
        db = self.answering(phone_db(), ok=False, error="permission", permission="Do Not Disturb access")
        code, out, _ = run(["dnd", "on"], db=db)
        self.assertEqual(code, 2)
        self.assertIn("Needs the Do Not Disturb access permission", out)

    def test_undo_wakes_the_phone_and_expires(self):
        db = self.answering(phone_db(), ok=True, before="normal", after="vibrate", tombstone="t1")
        run(["sound", "vibrate"], db=db)
        code, out, _ = run(["undo", "last"], db=db)
        self.assertEqual(code, 0, out)
        body = self.posted(db)[-1]
        self.assertEqual((body["op"], body["args"], body["expiresAt"]), ("restore", {"tombstone": "t1"}, MS + 120_000))
        self.assertEqual(len(self.asked()), 4)

    def test_alarm_cannot_be_undone(self):
        db = self.answering(phone_db(), ok=True, after={"alarm": "x", "confirmed": True})
        run(["alarm", "set", "7:00"], db=db)
        code, out, _ = run(["undo", "last"], db=db)
        self.assertEqual(code, 2)
        self.assertIn("can't be undone", out)

    def test_bad_values_are_refused_before_anything(self):
        for argv in (["timer", "5"], ["timer", "25h"], ["volume", "media", "150"], ["alarm", "set", "25:00"],
                     ["alarm", "set", "7:00", "--days", "someday"], ["brightness", "bright"]):
            with self.subTest(argv=argv):
                db = phone_db()
                code, out, _ = run(argv, db=db)
                self.assertEqual(code, 2, out)
                self.assertEqual(db.calls, [])
        self.assertEqual(self.asked(), [])


if __name__ == "__main__":
    unittest.main()
