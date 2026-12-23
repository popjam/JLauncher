import io
import json
import os
import tempfile
import unittest
from contextlib import redirect_stderr, redirect_stdout

import machines

PC, MAC = "pc-env", "mac-env"


def settings(**m):
    base = {"enabled": True, "heavy": MAC, "alwaysOn": PC, "heavyWork": {"android": True}, "limits": {}}
    base.update(m)
    return base


class Tmp:
    def __init__(self, here, m):
        self.d = tempfile.TemporaryDirectory()
        open(os.path.join(self.d.name, "environment-id"), "w").write(here + "\n")
        json.dump({"mods": {"machines": m}}, open(os.path.join(self.d.name, "mods-settings.json"), "w"))

    def run(self, *args):
        out, err = io.StringIO(), io.StringIO()
        with redirect_stdout(out), redirect_stderr(err):
            code = machines.main(["machines.py", *args], dirs=[self.d.name])
        return code, out.getvalue().strip()


class LimitsTest(unittest.TestCase):
    def test_stored_counts_win(self):
        t = Tmp(MAC, settings(limits={MAC: {"emulators": 1, "gradleBuilds": 1}}))
        self.assertEqual(t.run("limit", "gradleBuilds"), (0, "1"))
        self.assertEqual(t.run("limit", "emulators"), (0, "1"))

    def test_fallback_matches_t3_mod(self):
        self.assertEqual(Tmp(MAC, settings()).run("limit", "gradleBuilds"), (0, "2"))
        self.assertEqual(Tmp(PC, settings()).run("limit", "emulators"), (0, "1"))

    def test_cpu_limits_only_when_enabled(self):
        m = settings(limits={MAC: {"emulatorCores": 2, "lowPriority": True}})
        self.assertEqual(Tmp(MAC, m).run("limit", "emulatorCores"), (0, "2"))
        self.assertEqual(Tmp(MAC, m).run("limit", "lowPriority"), (0, "1"))
        m["enabled"] = False
        self.assertEqual(Tmp(MAC, m).run("limit", "emulatorCores"), (0, "0"))

    def test_unreadable(self):
        out = io.StringIO()
        with redirect_stdout(out), redirect_stderr(io.StringIO()):
            self.assertEqual(machines.main(["m", "limit", "gradleBuilds"], dirs=["/nonexistent"]), 0)
            self.assertEqual(machines.main(["m", "may", "android"], dirs=["/nonexistent"]), 3)
        self.assertEqual(out.getvalue().strip(), "1")


class TurnTest(unittest.TestCase):
    def turn(self, inbox):
        t = Tmp(MAC, settings())
        json.dump({"mods": {"machines": settings(), "inbox": inbox}}, open(os.path.join(t.d.name, "mods-settings.json"), "w"))
        return t.run("turnMinutes")

    def test_reads_the_setting(self):
        self.assertEqual(self.turn({"choices": {"jobs": {"deviceDeadlineMinutes": 15}}}), (0, "15"))

    def test_no_guess_without_it(self):
        self.assertEqual(self.turn({"choices": {}}), (3, ""))
        self.assertEqual(self.turn({"choices": {"jobs": {"deviceDeadlineMinutes": "15"}}}), (3, ""))
        self.assertEqual(self.turn({"choices": {"jobs": {"deviceDeadlineMinutes": 0}}}), (3, ""))


class MayTest(unittest.TestCase):
    def test_heavy_may(self):
        self.assertEqual(Tmp(MAC, settings()).run("may", "android")[0], 0)

    def test_always_on_never_even_when_off(self):
        self.assertEqual(Tmp(PC, settings()).run("may", "android")[0], 4)
        self.assertEqual(Tmp(PC, settings(enabled=False)).run("may", "emulator")[0], 4)

    def test_third_machine(self):
        self.assertEqual(Tmp("other", settings()).run("may", "android")[0], 4)
        self.assertEqual(Tmp("other", settings(enabled=False)).run("may", "android")[0], 0)
        self.assertEqual(Tmp("other", settings(heavyWork={"android": False})).run("may", "android")[0], 0)

    def test_role(self):
        self.assertEqual(Tmp(PC, settings()).run("role"), (0, "always-on"))
        self.assertEqual(Tmp(MAC, settings()).run("role"), (0, "heavy"))


if __name__ == "__main__":
    unittest.main()
