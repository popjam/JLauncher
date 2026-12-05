#!/usr/bin/env python3
"""
JLauncher Vibecoding: your time prompting coding agents, per day and per project, from Claude Code's
and Codex's session files (which T3 Code threads are saved as). Only times, project names and counts
are written; nothing said in the sessions is.

Your time is worked out from the prompts you sent: each one counts from PROMPT_BEFORE before it
(writing it) to PROMPT_AFTER after (reading what comes back), and the whole gap to your next prompt
counts if that's within JOIN. Prompts in threads running side by side aren't counted twice.

A project is named after the git repository the session ran in (so a session in a subfolder or a
worktree counts for the repo), else after its folder.

Per project and day it also writes tokens, cost, time by hour, and the commits and lines added and
removed in the project's git repo (at the sessions' folder) by your git identity.

Run every 15 minutes by the PC's scheduled task or the Mac's launchd job. Files already read are
remembered (by size and time changed) in a cache next to the output, so a run only reads new ones.

    vibecoding.py --device PC --out FILE [--claude DIR] [--codex DIR] [--rates FILE]
"""
import argparse
import datetime as dt
import json
import os
import re
import subprocess
import sys
import time

PROMPT_BEFORE = 3 * 60
PROMPT_AFTER = 5 * 60
JOIN = 15 * 60
DAYS = 60
CACHE_VERSION = 4
GIT_TIMEOUT = 60


def parse_time(stamp):
    try:
        return dt.datetime.fromisoformat(stamp.replace("Z", "+00:00")).timestamp()
    except (AttributeError, ValueError):
        return None


_REPO_NAMES = {}


def repo_name(cwd):
    """The name of the git repository [cwd] is in: its main checkout's folder, the same for every
    subfolder and worktree of it; None when it isn't in one (or the folder is gone). Looked up once per
    folder."""
    if cwd not in _REPO_NAMES:
        folder = local_folder(cwd)
        repo = repo_of(folder) if folder else None
        _REPO_NAMES[cwd] = repo[1] if repo else None
    return _REPO_NAMES[cwd]


def project_name(cwd):
    """The project: the name of the git repository the session's folder is in, else the folder's own
    name. T3 Code's scratch threads and the Codex app's chat folders (Documents/Codex/<date>/<chat> or
    Documents/Codex/<date>-<chat>) all count as Scratch."""
    if not cwd:
        return "Other"
    parts = [p for p in re.split(r"[\\/]+", cwd) if p]
    lower = [p.lower() for p in parts]
    if "scratch" in lower and ".t3" in lower:
        return "Scratch"
    for i in range(len(lower) - 2):
        if lower[i:i + 2] == ["documents", "codex"] and re.match(r"\d{4}-\d{2}-\d{2}", parts[i + 2]):
            return "Scratch"
    return repo_name(cwd) or (parts[-1] if parts else "Other")


def is_prompt_text(text):
    """Typed by you, not a command's output, a reminder or a resumed summary."""
    text = text.lstrip()
    return bool(text) and not text.startswith(("<local-command", "<command-", "<system-reminder", "<task-notification", "Caveat:"))


def read_claude(path):
    """Prompts as (time, project), spend as (time, model, usage, project) per message, and each
    project's folders as {project: [folder]}."""
    prompts, spend, seen, dirs = [], [], set(), {}
    with open(path, encoding="utf-8", errors="replace") as f:
        for line in f:
            try:
                entry = json.loads(line)
            except ValueError:
                continue
            kind = entry.get("type")
            message = entry.get("message")
            if not isinstance(message, dict) or entry.get("isSidechain"):
                continue
            when = parse_time(entry.get("timestamp"))
            if when is None:
                continue
            cwd = entry.get("cwd")
            project = project_name(cwd)
            if cwd:
                folders = dirs.setdefault(project, [])
                if cwd not in folders:
                    folders.append(cwd)
            if kind == "user" and not entry.get("isMeta") and not entry.get("isCompactSummary"):
                content = message.get("content")
                if isinstance(content, list):
                    if any(isinstance(b, dict) and b.get("type") == "tool_result" for b in content):
                        continue
                    content = " ".join(b.get("text", "") for b in content if isinstance(b, dict) and b.get("type") == "text")
                if isinstance(content, str) and is_prompt_text(content):
                    prompts.append((when, project))
            elif kind == "assistant":
                # One reply is split over several entries, each with the same id and usage
                key = message.get("id")
                if key in seen:
                    continue
                seen.add(key)
                usage = message.get("usage")
                if isinstance(usage, dict):
                    spend.append((when, message.get("model", ""), {
                        k: usage.get(k) or 0 for k in
                        ("input_tokens", "output_tokens", "cache_read_input_tokens", "cache_creation_input_tokens")
                    }, project))
    return prompts, spend, dirs


# Context Codex adds as user messages before your prompt
CODEX_CONTEXT = ("# AGENTS.md", "<environment_context", "<user_instructions", "<recommended_plugins", "<permissions")


def read_codex(path):
    """Prompts from user_message events, or in newer Codex, which has none, each turn's first
    user message that isn't added context."""
    prompts, turn_prompts, cwd, turn_open, dirs = [], [], None, False, {}
    with open(path, encoding="utf-8", errors="replace") as f:
        for line in f:
            try:
                entry = json.loads(line)
            except ValueError:
                continue
            payload = entry.get("payload") or {}
            if entry.get("type") == "session_meta":
                cwd = payload.get("cwd")
            elif entry.get("type") == "turn_context":
                cwd = payload.get("cwd") or cwd
            if cwd and entry.get("type") in ("session_meta", "turn_context"):
                folders = dirs.setdefault(project_name(cwd), [])
                if cwd not in folders:
                    folders.append(cwd)
            elif entry.get("type") == "event_msg" and payload.get("type") == "user_message":
                when = parse_time(entry.get("timestamp"))
                if when is not None and is_prompt_text(payload.get("message", "")):
                    prompts.append((when, project_name(cwd)))
            elif entry.get("type") == "event_msg" and payload.get("type") == "task_started":
                turn_open = True
            elif (turn_open and entry.get("type") == "response_item" and payload.get("type") == "message"
                  and payload.get("role") == "user"):
                content = payload.get("content")
                text = " ".join(b.get("text", "") for b in content if isinstance(b, dict)) if isinstance(content, list) else ""
                when = parse_time(entry.get("timestamp"))
                if when is not None and is_prompt_text(text) and not text.lstrip().startswith(CODEX_CONTEXT):
                    turn_prompts.append((when, project_name(cwd)))
                    turn_open = False
    return prompts or turn_prompts, [], dirs


def session_files(root, read):
    if not root or not os.path.isdir(root):
        return
    for folder, _, names in os.walk(root):
        for name in names:
            if name.endswith(".jsonl"):
                yield os.path.join(folder, name), read


def load_rates(path):
    if not path or not os.path.isfile(path):
        return {}
    try:
        with open(path, encoding="utf-8") as f:
            data = json.load(f)
        return data.get("document", data)
    except (OSError, ValueError):
        return {}


def cost(rates, model, usage):
    rate = rates.get(model) or rates.get(model.split("[")[0]) or {}
    return (usage["input_tokens"] * (rate.get("input_cost_per_token") or 0)
            + usage["output_tokens"] * (rate.get("output_cost_per_token") or 0)
            + usage["cache_read_input_tokens"] * (rate.get("cache_read_input_token_cost") or 0)
            + usage["cache_creation_input_tokens"] * (rate.get("cache_creation_input_token_cost") or 0))


def stretches(times):
    """Your time around sorted prompt times, as (start, end) stretches that don't overlap."""
    out = []
    for i, t in enumerate(times):
        end = t + PROMPT_AFTER
        if i + 1 < len(times) and times[i + 1] - t <= JOIN:
            end = max(end, times[i + 1])
        start = t - PROMPT_BEFORE
        if out and start <= out[-1][1]:
            out[-1] = (out[-1][0], max(out[-1][1], end))
        else:
            out.append((start, end))
    return out


def split_by_day(spans):
    """Seconds per local day, and per local hour of that day."""
    days = {}
    for start, end in spans:
        t = start
        while t < end:
            local = dt.datetime.fromtimestamp(t)
            next_hour = (local.replace(minute=0, second=0, microsecond=0) + dt.timedelta(hours=1)).timestamp()
            step = min(end, next_hour) - t
            day = days.setdefault(local.date().isoformat(), {"seconds": 0, "hours": [0] * 24})
            day["seconds"] += step
            day["hours"][local.hour] += step
            t += step
    return days


def local_folder(cwd):
    """The session's folder as this machine can open it: Claude Code on Windows writes WSL folders as
    \\\\wsl$\\<distro>\\... (or \\\\wsl.localhost\\...) and drives as C:\\..., which inside WSL are
    /... and /mnt/c/...; on the Mac (or anywhere else) the folder is used as it is."""
    if not cwd:
        return None
    candidates = [cwd]
    if os.sep == "/":
        unc = re.match(r"^[\\/]{2}wsl(?:\$|\.localhost)[\\/][^\\/]+(.*)$", cwd, re.IGNORECASE)
        drive = re.match(r"^([A-Za-z]):[\\/]?(.*)$", cwd)
        if unc:
            candidates.insert(0, "/" + unc.group(1).replace("\\", "/").strip("/"))
        elif drive:
            candidates.insert(0, "/mnt/%s/%s" % (drive.group(1).lower(), drive.group(2).replace("\\", "/")))
    for folder in candidates:
        if os.path.isdir(folder):
            return folder
    return None


def git(folder, *args):
    """A git command's output in [folder], or None when git or the repo isn't there."""
    try:
        done = subprocess.run(["git", "-C", folder] + list(args), stdout=subprocess.PIPE, stderr=subprocess.DEVNULL,
                              timeout=GIT_TIMEOUT)
    except (OSError, subprocess.SubprocessError):
        return None
    if done.returncode != 0:
        return None
    return done.stdout.decode("utf-8", errors="replace")


def parse_git_log(text, email, name):
    """Commits by you from `git log --numstat --format=%x00%H %at %ae %an` output, as
    {hash: (time, added, removed)}. You are [email], or [name] when there's no email."""
    commits = {}
    for chunk in text.split("\0"):
        lines = chunk.strip("\n").split("\n")
        head = lines[0].split(" ", 3) if lines and lines[0] else []
        if len(head) < 3:
            continue
        sha, when, author_email = head[0], head[1], head[2]
        author_name = head[3] if len(head) > 3 else ""
        mine = author_email.lower() == email.lower() if email else (name and author_name == name)
        if not mine:
            continue
        try:
            stamp = int(when)
        except ValueError:
            continue
        added = removed = 0
        for line in lines[1:]:
            parts = line.split("\t")
            # Binary files show "-" for both
            if len(parts) >= 3 and parts[0].isdigit() and parts[1].isdigit():
                added += int(parts[0])
                removed += int(parts[1])
        commits[sha] = (stamp, added, removed)
    return commits


def repo_of(folder):
    """The repo holding [folder], as its git folder (the same for every worktree and subfolder of one
    repo) and the name of the folder it's checked out in; or None when it isn't in a repo."""
    common = git(folder, "rev-parse", "--git-common-dir")
    if common is None:
        return None
    common = common.strip()
    key = os.path.realpath(common if os.path.isabs(common) else os.path.join(folder, common))
    name = os.path.basename(os.path.dirname(key)) if os.path.basename(key) == ".git" else os.path.basename(key)
    return key, re.sub(r"\.git$", "", name)


def repo_commits(folder, since):
    """Your commits since [since] on any branch of the repo holding [folder]."""
    email = (git(folder, "config", "user.email") or "").strip()
    name = (git(folder, "config", "user.name") or "").strip()
    if not email and not name:
        return {}
    text = git(folder, "log", "--all", "--no-merges", "--since=@%d" % int(since), "--numstat",
               "--format=%x00%H %at %ae %an")
    return parse_git_log(text or "", email, name)


def repo_owner(projects, repo_name):
    """Which of the [projects] whose sessions were in one repo its commits count for: the one named
    after the repo, else the first by name (a session in a subfolder or a worktree is named after that)."""
    return repo_name if repo_name in projects else sorted(projects)[0]


def commits_by_day(dirs, since):
    """Your commits in each repo your sessions were in: [{"name", "projects", "commits": {hash: (time,
    added, removed)}}]. Each repo is read once; [build_days] says which of its projects each day's count for."""
    repos = {}
    for project, folders in dirs.items():
        for cwd in folders:
            folder = local_folder(cwd)
            repo = repo_of(folder) if folder else None
            if repo:
                entry = repos.setdefault(repo[0], {"name": repo[1], "folder": folder, "projects": set()})
                entry["projects"].add(project)
    return [{"name": r["name"], "projects": r["projects"], "commits": repo_commits(r["folder"], since)}
            for r in repos.values()]


def build_days(prompts, spend, repos):
    """The days written out, from prompts as (time, project), spend as (time, tokens, cost, project)
    and [commits_by_day]'s repos. Each day has your time, time by hour, prompts, tokens, cost and the
    first and last prompt; each of its projects the same (but first and last) plus commits and lines
    added and removed, with each commit's short hash and lines ("commitList"), so the phone counts a
    commit both machines see once. A day's commits in a repo count for the repo's project you prompted
    that day (the one named after the repo first), else for [repo_owner]'s; a day with commits but no
    prompts is written with no time."""
    def project_entry(day, project):
        return day["projects"].setdefault(project, {"minutes": 0, "prompts": 0, "tokens": 0, "cost": 0.0,
                                                     "hours": [0] * 24, "commits": 0, "added": 0, "removed": 0})

    def new_day():
        return {"minutes": 0, "hours": [0] * 24, "prompts": 0, "tokens": 0, "cost": 0.0, "projects": {}}

    days = {}
    for date, day in split_by_day(stretches([t for t, _ in prompts])).items():
        days[date] = {"minutes": round(day["seconds"] / 60), "hours": [round(s / 60) for s in day["hours"]],
                      "prompts": 0, "tokens": 0, "cost": 0.0, "projects": {}}
    for project in sorted({p for _, p in prompts}):
        for date, day in split_by_day(stretches([t for t, p in prompts if p == project])).items():
            if date in days:
                entry = project_entry(days[date], project)
                entry["minutes"] = round(day["seconds"] / 60)
                entry["hours"] = [round(s / 60) for s in day["hours"]]
    for when, project in prompts:
        date = dt.datetime.fromtimestamp(when).date().isoformat()
        if date in days:
            days[date]["prompts"] += 1
            project_entry(days[date], project)["prompts"] += 1
            stamp = dt.datetime.fromtimestamp(when).strftime("%H:%M")
            days[date]["first"] = min(days[date].get("first", stamp), stamp)
            days[date]["last"] = max(days[date].get("last", stamp), stamp)
    for when, tokens, dollars, project in spend:
        date = dt.datetime.fromtimestamp(when).date().isoformat()
        if date in days:
            days[date]["tokens"] += tokens
            days[date]["cost"] += dollars
            # Spend in a project you sent no prompt to that day (a run going on) still counts for it
            entry = project_entry(days[date], project)
            entry["tokens"] += tokens
            entry["cost"] += dollars
    for repo in repos:
        for sha, (when, added, removed) in sorted(repo["commits"].items(), key=lambda c: (c[1][0], c[0])):
            date = dt.datetime.fromtimestamp(when).date().isoformat()
            prompted = {p for p in repo["projects"]
                        if date in days and days[date]["projects"].get(p, {}).get("prompts", 0) > 0}
            project = repo_owner(prompted or repo["projects"], repo["name"])
            entry = project_entry(days.setdefault(date, new_day()), project)
            entry["commits"] += 1
            entry["added"] += added
            entry["removed"] += removed
            entry.setdefault("commitList", []).append([sha[:12], added, removed])
    for day in days.values():
        day["cost"] = round(day["cost"], 2)
        for entry in day["projects"].values():
            entry["cost"] = round(entry["cost"], 2)
    return days


def main():
    args = argparse.ArgumentParser()
    args.add_argument("--device", required=True)
    args.add_argument("--out", required=True)
    args.add_argument("--claude", default=os.path.expanduser("~/.claude/projects"))
    args.add_argument("--codex", default=os.path.expanduser("~/.codex/sessions"))
    args.add_argument("--rates", default=os.path.expanduser("~/.t3/userdata/usage-model-rates.json"))
    args.add_argument("--cache", default=None)
    opts = args.parse_args()

    cache_path = opts.cache or os.path.join(os.path.dirname(os.path.abspath(opts.out)), ".vibecoding-cache-%s.json" % opts.device)
    try:
        with open(cache_path, encoding="utf-8") as f:
            cache = json.load(f)
        if cache.get("version") != CACHE_VERSION:
            cache = {}
    except (OSError, ValueError):
        cache = {}
    files = cache.get("files", {})

    rates = load_rates(opts.rates)
    cutoff = time.time() - DAYS * 86400
    kept = {}
    for path, read in list(session_files(opts.claude, read_claude)) + list(session_files(opts.codex, read_codex)):
        try:
            stat = os.stat(path)
        except OSError:
            continue
        if stat.st_mtime < cutoff:
            continue
        key = "%d:%d" % (stat.st_size, int(stat.st_mtime))
        old = files.get(path)
        if old and old.get("key") == key:
            kept[path] = old
            continue
        try:
            prompts, spend, dirs = read(path)
        except OSError:
            continue
        kept[path] = {
            "key": key,
            "prompts": prompts,
            "spend": [(when, sum(usage.values()), cost(rates, model, usage), project) for when, model, usage, project in spend],
            "dirs": dirs,
        }

    # Tuples from files read this run, lists from the cache: sorted by time only so the two can mix
    prompts = sorted((tuple(p) for f in kept.values() for p in f["prompts"] if p[0] >= cutoff), key=lambda p: p[0])
    spend = [s for f in kept.values() for s in f["spend"] if s[0] >= cutoff]

    dirs = {}
    for f in kept.values():
        for project, folders in f.get("dirs", {}).items():
            mine = dirs.setdefault(project, [])
            mine.extend(d for d in folders if d not in mine)
    days = build_days(prompts, spend, commits_by_day(dirs, cutoff))

    out = {"device": opts.device, "updated": int(time.time() * 1000), "days": days}
    tmp = opts.out + ".tmp"
    with open(tmp, "w", encoding="utf-8") as f:
        json.dump(out, f, separators=(",", ":"))
    os.replace(tmp, opts.out)
    with open(cache_path + ".tmp", "w", encoding="utf-8") as f:
        json.dump({"version": CACHE_VERSION, "files": kept}, f, separators=(",", ":"))
    os.replace(cache_path + ".tmp", cache_path)


if __name__ == "__main__":
    sys.exit(main())
