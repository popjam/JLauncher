#!/usr/bin/env python3
"""Tests for vibecoding.py: python3 -m unittest test_vibecoding (from this folder)."""
import datetime as dt
import os
import unittest

import vibecoding as v


def at(day, hour, minute=0):
    return dt.datetime(2026, 12, day, hour, minute).timestamp()


class GitLogTest(unittest.TestCase):
    LOG = ("\0aaa 1764000000 me@x.com Me\n\n10\t2\tapp/a.kt\n-\t-\timg.png\n3\t0\tb.kt\n"
           "\0bbb 1764000100 other@x.com Someone Else\n\n5\t5\tc.kt\n"
           "\0ccc 1764000200 ME@X.COM Me\n")

    def test_only_mine_with_lines(self):
        commits = v.parse_git_log(self.LOG, "me@x.com", "Me")
        self.assertEqual(set(commits), {"aaa", "ccc"})
        self.assertEqual(commits["aaa"], (1764000000, 13, 2))
        self.assertEqual(commits["ccc"], (1764000200, 0, 0))

    def test_by_name_without_email(self):
        commits = v.parse_git_log(self.LOG, "", "Someone Else")
        self.assertEqual(set(commits), {"bbb"})

    def test_empty(self):
        self.assertEqual(v.parse_git_log("", "me@x.com", "Me"), {})


class FolderTest(unittest.TestCase):
    def test_wsl_and_plain(self):
        if os.sep != "/" or not os.path.isdir("/tmp"):
            self.skipTest("needs /tmp")
        self.assertEqual(v.local_folder("\\\\wsl$\\Ubuntu\\tmp"), "/tmp")
        self.assertEqual(v.local_folder("\\\\wsl.localhost\\Ubuntu\\tmp"), "/tmp")
        self.assertEqual(v.local_folder("/tmp"), "/tmp")
        self.assertIsNone(v.local_folder("/no/such/folder/anywhere"))
        self.assertIsNone(v.local_folder(None))

    def test_owner(self):
        self.assertEqual(v.repo_owner({"olauncher", "JLauncher", "projects"}, "JLauncher"), "JLauncher")
        self.assertEqual(v.repo_owner({"ui", "src"}, "JLauncher"), "src")


class DaysTest(unittest.TestCase):
    def test_projects_get_spend_hours_and_commits(self):
        prompts = [(at(1, 20, 0), "a"), (at(1, 20, 10), "a"), (at(1, 21, 30), "b")]
        spend = [(at(1, 20, 5), 1000, 0.5, "a"), (at(1, 21, 31), 400, 0.25, "b"), (at(1, 22, 0), 100, 0.01, "c")]
        repos = [{"name": "a", "projects": {"a"}, "commits": {"aaa1": (at(1, 20, 7), 20, 4), "aaa2": (at(1, 23, 0), 10, 0)}},
                 {"name": "b", "projects": {"b"}, "commits": {"bbb1": (at(1, 9, 0) - 86400, 1, 1)}}]
        days = v.build_days(prompts, spend, repos)
        self.assertEqual(set(days), {"2026-11-30", "2026-12-01"})
        day = days["2026-12-01"]
        self.assertEqual(day["prompts"], 3)
        self.assertEqual(day["tokens"], 1500)
        self.assertEqual(day["cost"], 0.76)
        a, b = day["projects"]["a"], day["projects"]["b"]
        # 19:57 to 20:15
        self.assertEqual(a["minutes"], 18)
        self.assertEqual(a["hours"][19], 3)
        self.assertEqual(a["hours"][20], 15)
        self.assertEqual((a["tokens"], a["cost"], a["prompts"]), (1000, 0.5, 2))
        self.assertEqual((a["commits"], a["added"], a["removed"]), (2, 30, 4))
        self.assertEqual(a["commitList"], [["aaa1", 20, 4], ["aaa2", 10, 0]])
        # Commits on a day without prompts are written, with no time
        self.assertEqual(b["commits"], 0)
        before = days["2026-11-30"]
        self.assertEqual((before["minutes"], before["prompts"]), (0, 0))
        self.assertEqual(before["projects"]["b"]["commits"], 1)
        # Spend without prompts still counts for its project
        self.assertEqual(day["projects"]["c"]["tokens"], 100)
        self.assertEqual(day["projects"]["c"]["minutes"], 0)

    def test_commits_go_to_the_project_prompted_that_day(self):
        prompts = [(at(1, 10, 0), "worktree")]
        repos = [{"name": "JLauncher", "projects": {"JLauncher", "worktree"}, "commits": {"c1": (at(1, 11), 5, 1)}}]
        days = v.build_days(prompts, [], repos)
        self.assertEqual(days["2026-12-01"]["projects"]["worktree"]["commits"], 1)
        self.assertNotIn("JLauncher", days["2026-12-01"]["projects"])

    def test_old_fields_stay(self):
        days = v.build_days([(at(2, 9), "a")], [], {})
        day = days["2026-12-02"]
        for key in ("minutes", "hours", "prompts", "tokens", "cost", "projects", "first", "last"):
            self.assertIn(key, day)
        self.assertEqual(len(day["hours"]), 24)
        self.assertEqual(day["first"], "09:00")


class ProjectNameTest(unittest.TestCase):
    """Sessions are named after their git repository, from any subfolder or worktree of it."""

    def setUp(self):
        import shutil
        import subprocess
        import tempfile
        if shutil.which("git") is None:
            self.skipTest("needs git")
        self.root = tempfile.mkdtemp()
        self.addCleanup(shutil.rmtree, self.root, True)
        repo = os.path.join(self.root, "MyRepo")
        os.makedirs(os.path.join(repo, "app", "src", "ui"))
        run = lambda *a: subprocess.run(["git", "-C", repo] + list(a), check=True, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
        run("init", "-q")
        run("-c", "user.email=t@x", "-c", "user.name=T", "commit", "-q", "--allow-empty", "-m", "start")
        run("worktree", "add", "-q", os.path.join(self.root, "wt", "feature"))
        self.repo = repo
        v._REPO_NAMES.clear()

    def test_subfolder_and_worktree_are_the_repo(self):
        self.assertEqual(v.project_name(os.path.join(self.repo, "app", "src", "ui")), "MyRepo")
        self.assertEqual(v.project_name(self.repo), "MyRepo")
        self.assertEqual(v.project_name(os.path.join(self.root, "wt", "feature")), "MyRepo")

    def test_outside_a_repo_is_the_folder(self):
        plain = os.path.join(self.root, "notes")
        os.makedirs(plain)
        self.assertEqual(v.project_name(plain), "notes")
        self.assertEqual(v.project_name("/no/such/place/site"), "site")

    def test_scratch_and_none(self):
        self.assertEqual(v.project_name("C:/Users/me/.t3/scratch/2026-11-09-hi"), "Scratch")
        self.assertEqual(v.project_name(None), "Other")


if __name__ == "__main__":
    unittest.main()
