import os
import sys
import unittest
from unittest import mock

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import jlauncher as J  # noqa: E402
from test_jlauncher import run  # noqa: E402
from test_queue import MS  # noqa: E402
import test_phone_actions as T  # noqa: E402

D = J.D


def suggestion(**more):
    s = {"id": "s-1", "at": MS, "expires": MS + 20 * J.L.HOUR, "habit": "screen", "title": "t", "body": "b", "in": "chat",
         "options": [{"id": "1", "label": "1 hour", "fix": {"kind": "lockdown", "minutes": 60}},
                     {"id": "2", "label": "2 hours", "fix": {"kind": "lockdown", "minutes": 120}}]}
    s.update(more)
    return s


class Answer(T.Wake):
    def setUp(self):
        super().setUp()
        state = mock.patch.object(D, "STATE", os.path.join(self.dir.name, "defensive.json"))
        state.start()
        self.addCleanup(state.stop)

    def db(self, **more):
        db = T.phone_db()
        db.data["defensive"] = {"suggestion": suggestion(**more)}
        db.data["usage"] = {"at": MS, "tz": "UTC"}
        return db

    def test_done_once_the_phone_confirms(self):
        db = self.answering(self.db(), ok=True, after={"label": "1 hour"})
        code, out, _ = run(["defensive", "answer", "s-1", "1"], db=db)
        self.assertEqual(code, 0, out)
        self.assertIn("done on the phone. 1 hour.", out)
        sent = self.posted(db)[0]
        self.assertEqual((sent["op"], sent["args"]), ("defensive.answer", {"id": "s-1", "pick": "1"}))
        self.assertEqual(sent["expiresAt"] - sent["at"], 10 * 60_000)
        self.assertEqual([c["args"] for c in self.asked()], [["--check"], []])

    def test_waiting_stays_queued(self):
        db = self.db()
        code, out, _ = run(["defensive", "answer", "s-1", "not-now"], db=db)
        self.assertEqual(code, 0, out)
        self.assertIn("waiting.", out)
        self.assertNotIn("done", out.split("waiting.")[0])
        self.assertEqual(self.posted(db)[0]["expiresAt"], MS + 20 * J.L.HOUR)
        self.assertEqual([c for c in db.calls if c[0] == "DELETE"], [])

    def test_a_fix_of_the_same_kind(self):
        db = self.db()
        code, out, _ = run(["defensive", "answer", "s-1", "--fix", '{"kind":"lockdown","minutes":90}'], db=db)
        self.assertEqual(code, 0, out)
        self.assertEqual(self.posted(db)[0]["args"]["fix"], {"kind": "lockdown", "minutes": 90})

    def test_refusals_queue_nothing(self):
        for argv, why in (
                (["s-2", "1"], "isn't the open suggestion"),
                (["s-1", "7"], "Give one option id"),
                (["s-1"], "Give one option id"),
                (["s-1", "--fix", '{"kind":"overnight","days":2}'], "same kind"),
                (["s-1", "--fix", '{"kind":"lockdown","minutes":5}'], "30 minutes"),
                (["s-1", "--fix", "nope"], "one change as JSON")):
            db = self.db()
            code, out, _ = run(["defensive", "answer"] + argv, db=db)
            self.assertEqual(code, 2, out)
            self.assertIn(why, out)
            self.assertEqual(self.posted(db), [])

    def test_only_a_turn_james_started(self):
        db = self.db()
        with mock.patch.dict(os.environ, {"JL_WAKE_FAIL": "check"}):
            code, out, _ = run(["defensive", "answer", "s-1", "1"], db=db)
        self.assertEqual(code, 2)
        self.assertIn("background turns", out)
        self.assertEqual(self.posted(db), [])

    def check_says(self, argv, says):
        db = self.db()
        db.data["assistant"]["schema"] = T.phone_db().data["assistant"]["schema"]
        with mock.patch.dict(os.environ, {"JL_WAKE_SAYS": says}):
            code, out, _ = run(argv, db=db)
        return code, out, db

    def test_refused_unless_the_turn_is_his_own(self):
        for says in ('{"allowed": true, "own": false}', '{"allowed": true}', '{"allowed": true, "own": "true"}', ""):
            with self.subTest(says=says):
                code, out, db = self.check_says(["defensive", "answer", "s-1", "1"], says)
                self.assertEqual(code, 2, out)
                self.assertIn("James's own message", out)
                self.assertEqual(self.posted(db), [])

    def test_his_own_turn_queues(self):
        code, out, db = self.check_says(["defensive", "answer", "s-1", "1"], '{"allowed": true, "own": true}')
        self.assertEqual(code, 0, out)
        self.assertEqual(len(self.posted(db)), 1)

    def test_phone_actions_need_only_allowed(self):
        for says in ('{"allowed": true, "own": false}', '{"allowed": true}'):
            with self.subTest(says=says):
                code, out, db = self.check_says(["torch", "on"], says)
                self.assertEqual([x["op"] for x in self.posted(db)], ["torch.set"], out)

    def test_already_answered(self):
        D.save_state({"suggestions": [suggestion(answer={"pick": 0, "label": "1 hour", "at": MS, "where": "card"})]})
        db = self.db()
        code, out, _ = run(["defensive", "answer", "s-1", "1"], db=db)
        self.assertIn("already answered", out)
        self.assertEqual(self.posted(db), [])

    def test_the_phone_refusing(self):
        db = self.answering(self.db(), ok=False, error="invalid", message="That wouldn't tighten anything.")
        code, out, _ = run(["defensive", "answer", "s-1", "--fix", '{"kind":"lockdown","minutes":30}'], db=db)
        self.assertEqual(code, 2)
        self.assertIn("That wouldn't tighten anything", out)


class History(unittest.TestCase):
    def test_says_where_and_what(self):
        state = {"suggestions": [
            suggestion(answer={"pick": -2, "label": "Tomorrow", "at": MS, "where": "chat"}),
            suggestion(id="s-2", answer={"pick": 0, "label": "1 hour", "at": MS}),
            suggestion(id="s-3")]}
        text = "\n".join(D.history_lines(state, MS, None))
        self.assertIn("Tomorrow in the chat", text)
        self.assertIn("picked 1 hour on the card", text)
        self.assertIn("waiting (s-3: 1 = 1 hour, 2 = 2 hours)", text)


if __name__ == "__main__":
    unittest.main()
