import os
import sys
import unittest

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import jlauncher as J  # noqa: E402
import messages as M  # noqa: E402
import phone_actions as P  # noqa: E402
from test_jlauncher import run  # noqa: E402
from test_queue import MS, phone_db  # noqa: E402

SAM = {"people": [{"number": "0400000001", "name": "Sam Example"}]}


class Messages(unittest.TestCase):
    def setUp(self):
        self.wake, self.sleep = P.wake, P.SLEEP
        P.wake = lambda check, own=False: (True, "")
        P.SLEEP = lambda s: None

    def tearDown(self):
        P.wake, P.SLEEP = self.wake, self.sleep

    def phone(self, answer, reads=("texts",), **phone):
        db = phone_db(**phone)
        db.data["assistant"]["schema"]["reads"] = list(reads)
        get = db.get

        def answering(path):
            if path.startswith("assistant/texts/answer/") and answer is not None:
                return dict(answer, at=MS)
            return get(path)
        db.get = answering
        return db

    def cleared(self, db):
        deleted = [p for m, p, _ in db.calls if m == "DELETE"]
        self.assertTrue(any(p.startswith("assistant/texts/answer/") for p in deleted))
        self.assertTrue(any(p.startswith("assistant/texts/ask/") for p in deleted))

    def test_in_help(self):
        self.assertIn("\n  messages ", J.help_text())
        self.assertIn("RCS", J.help_text())

    def test_thread(self):
        db = self.phone({"ok": True, "mode": "thread", "names": True, "conversation": SAM, "more": False, "messages": [
            {"at": MS - 60_000, "mine": True, "text": "See you at six"},
            {"at": MS - 30_000, "mine": False, "text": "Ok", "unread": True},
            {"at": MS - 10_000, "mine": False, "hidden": True},
            {"at": MS - 5_000, "mine": False, "text": "", "picture": True}]})
        code, out, _ = run(["messages", "--with", "sam", "--limit", "10"], db=db)
        self.assertEqual(0, code)
        self.assertIn("4 messages with Sam Example (0400000001)", out)
        self.assertIn("James: See you at six", out)
        self.assertIn("them (unread): Ok", out)
        self.assertIn(M.HIDDEN, out)
        self.assertIn("[picture]", out)
        self.assertIn("RCS", out)
        self.assertIn(M.UNTRUSTED, out)
        body = [b for m, p, b in db.calls if m == "PUT"][0]
        self.assertEqual(("sam", 10), (body["with"], body["limit"]))
        self.cleared(db)

    def test_list(self):
        db = self.phone({"ok": True, "mode": "list", "names": False, "since": MS - M.DAY, "conversations": [
            dict(SAM, count=3, unread=1, last={"at": MS - 60_000, "mine": False, "text": "Running late"})]})
        _, out, _ = run(["messages", "--days", "1"], db=db)
        self.assertIn("1 conversation since", out)
        self.assertIn("3 messages · 1 unread", out)
        self.assertIn("them: Running late", out)
        self.assertIn("No contact names", out)

    def test_several_and_none(self):
        _, out, _ = run(["messages", "--with", "sam"], db=self.phone({"ok": True, "mode": "several", "conversations": [SAM, SAM]}))
        self.assertIn("more than one", out)
        _, out, _ = run(["messages", "--with", "zed"], db=self.phone({"ok": True, "mode": "none", "conversations": []}))
        self.assertIn("No text conversation matches zed", out)

    def test_refusals_are_one_line(self):
        for error, words in (("off", "is off on the phone"), ("permission", "SMS permission"), ("assistant-off", "turned off")):
            db = self.phone({"ok": False, "error": error})
            code, out, _ = run(["messages"], db=db)
            self.assertEqual(2, code)
            self.assertIn(words, out)
            self.assertEqual(1, len(out.strip().splitlines()))
            self.cleared(db)

    def test_offline_and_old_build(self):
        db = self.phone(None)
        code, out, _ = run(["messages"], db=db)
        self.assertEqual(2, code)
        self.assertIn("off or offline", out)
        self.cleared(db)
        _, out, _ = run(["messages"], db=self.phone(None, reads=()))
        self.assertIn("newer JLauncher", out)

    def test_assistant_switch_off_asks_nothing(self):
        db = self.phone({"ok": True}, assistantOn=False)
        code, _, _ = run(["messages"], db=db)
        self.assertEqual(2, code)
        self.assertEqual([], db.calls)

    def test_not_his_turn_asks_nothing(self):
        P.wake = lambda check, own=False: (False, "Only a turn James's own message started can do this.")
        db = self.phone({"ok": True})
        code, out, _ = run(["messages"], db=db)
        self.assertEqual(2, code)
        self.assertEqual([], db.calls)
        self.assertEqual([], db.store.changes)

    def test_old_leftovers_are_removed(self):
        db = self.phone({"ok": True, "mode": "list", "conversations": []})
        db.data["assistant"]["texts"] = {"answer": {"old": {"at": MS - M.DAY}, "new": {"at": MS}}}
        run(["messages"], db=db)
        deleted = [p for m, p, _ in db.calls if m == "DELETE"]
        self.assertIn("assistant/texts/answer/old", deleted)
        self.assertNotIn("assistant/texts/answer/new", deleted)


if __name__ == "__main__":
    unittest.main()
