import contextlib
import io
import json
import os
import tempfile
import unittest
import zipfile

import publish

GOOD = "10b0043f" + "0" * 52 + "96bb"
INFO = {"commit": "b" * 40, "commitAt": "2026-12-23T10:00:00+11:00", "clean": True}


class PublishTest(unittest.TestCase):
    def setUp(self):
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.dir = folder.name
        self.out = os.path.join(self.dir, "out")
        os.mkdir(self.out)
        self.history = {("origin/master", "b" * 40), ("b" * 40, "a" * 40)}

    def apk(self, info=INFO):
        path = os.path.join(self.dir, "new.apk")
        with zipfile.ZipFile(path, "w") as z:
            z.writestr("classes.dex", "x")
            if info is not None:
                z.writestr("assets/build.json", json.dumps(info))
        return path

    def run_it(self, *args, certs=(GOOD,), push=True):
        out = io.StringIO()
        with contextlib.redirect_stdout(out):
            code = publish.main(list(args), out_dir=self.out, signers=lambda a: list(certs), has_push=lambda a: push,
                                contains=lambda n, o: (n, o) in self.history, fetch=lambda: None)
        return code, out.getvalue()

    def side(self):
        return publish.read_json(os.path.join(self.out, "jlauncher.json"))

    def test_tested_build_is_published_with_its_record(self):
        apk = self.apk()
        code, _ = self.run_it(apk, "--tested", "Emulator")
        self.assertEqual(0, code)
        side = self.side()
        self.assertEqual((True, "Emulator", INFO["commit"], INFO["commitAt"]), (side["tested"], side["checked"], side["commit"], side["commitAt"]))
        self.assertEqual(side["sha256"], publish.sha256(os.path.join(self.out, "jlauncher.apk")))
        self.assertEqual(["jlauncher.apk", "jlauncher.json"], sorted(os.listdir(self.out)))

    def test_refusals_publish_nothing(self):
        cases = [
            (dict(INFO, clean=False), {}, "uncommitted"),
            (None, {}, "which commit"),
            (dict(INFO, commit="c" * 40), {}, "origin/master"),
            (INFO, {"certs": ("f" * 64,)}, "another key"),
            (INFO, {"certs": ()}, "another key"),
            (INFO, {"push": False}, "push"),
        ]
        for info, how, words in cases:
            code, out = self.run_it(self.apk(info), "--tested", "Emulator", **how)
            self.assertEqual(2, code)
            self.assertIn(words, out)
        self.assertEqual([], os.listdir(self.out))

    def test_a_build_without_the_published_commit_is_refused(self):
        with open(os.path.join(self.out, "jlauncher.json"), "w") as f:
            json.dump({"commit": "d" * 40}, f)
        self.assertEqual(2, self.run_it(self.apk(), "--tested", "Emulator")[0])
        with open(os.path.join(self.out, "jlauncher.json"), "w") as f:
            json.dump({"commit": "a" * 40}, f)
        self.assertEqual(0, self.run_it(self.apk(), "--tested", "Emulator")[0])

    def test_untested_takes_any_build_with_the_right_key(self):
        self.assertEqual(0, self.run_it(self.apk(None), "--untested")[0])
        self.assertFalse(self.side()["tested"])

    def test_expected_sha(self):
        self.assertEqual(2, self.run_it(self.apk(), "--untested", "--sha256", "0" * 64)[0])

    def test_one_choice_is_needed(self):
        with self.assertRaises(SystemExit), contextlib.redirect_stderr(io.StringIO()):
            self.run_it(self.apk())


if __name__ == "__main__":
    unittest.main()
