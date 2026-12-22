import json
import os
import re
import sys
import tempfile
import unittest
from unittest import mock

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from test_jlauncher import run  # noqa: E402
import app_update as U  # noqa: E402
from test_queue import phone_db, MS  # noqa: E402

KOTLIN = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "..", "app/src/main/java/app/olauncher/t3")


class AppUpdateTest(unittest.TestCase):
    def answer(self, build, state):
        db = phone_db()
        if state is not None:
            db.data["assistant"]["state"] = {"update": state}
        with tempfile.TemporaryDirectory() as folder:
            path = os.path.join(folder, "jlauncher.json")
            if build is not None:
                with open(path, "w") as f:
                    json.dump(build, f)
            with mock.patch.dict(os.environ, {"JL_PUBLISHED": path}):
                code, out, _ = run(["app-update"], db=db)
        self.assertEqual(0, code)
        return out

    def test_waiting(self):
        out = self.answer({"commit": "b" * 40, "tested": True, "publishedAt": "2026-12-23T00:00:00+00:00"},
                          {"at": MS, "commit": "a" * 40, "installedAt": MS, "byItself": False, "on": True, "allowed": True, "lastLook": "battery", "lastLookAt": MS})
        self.assertIn("Latest version: bbbbbbbb", out)
        self.assertIn("Phone's version: aaaaaaaa", out)
        self.assertIn("Installs by itself: on.", out)
        self.assertIn("battery was too low", out)
        self.assertNotIn("It has the latest", out)

    def test_installed(self):
        out = self.answer({"commit": "b" * 40, "tested": True}, {"commit": "b" * 40, "installedAt": MS, "byItself": True, "on": True, "allowed": True})
        self.assertIn("by itself. It has the latest version.", out)

    def test_nothing_known(self):
        out = self.answer(None, None)
        self.assertIn("no record", out)
        self.assertIn("hasn't shared", out)

    def test_every_outcome_the_phone_sends_has_words(self):
        with open(os.path.join(KOTLIN, "AutoInstallRules.kt")) as f:
            rules = f.read()
        with open(os.path.join(KOTLIN, "T3AutoInstall.kt")) as f:
            code = f.read()
        sent = set(re.findall(r'[A-Z_]+\("([a-z-]+)"\)', rules)) | set(re.findall(r'note\(\w+, "([a-z-]+)"\)', code)) | {"installing", "installed", "installed-by-tap"}
        sent.discard("install")
        self.assertGreater(len(sent), 15)
        self.assertEqual(set(), sent - set(U.LOOKS))


if __name__ == "__main__":
    unittest.main()
