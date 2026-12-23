#!/usr/bin/env python3
import json
import os
import sys

COUNTS = ("emulators", "gradleBuilds")
CPU = ("emulatorCores", "gradleWorkers")
REFUSED = 4
UNREADABLE = 3


def state_dirs(env=os.environ, home=os.path.expanduser("~")):
    user = env.get("USER", "james")
    dirs = [env.get("T3_STATE_DIR", ""), os.path.join(home, ".t3", "userdata"), f"/mnt/c/Users/{user}/.t3/userdata"]
    return [d for d in dirs if d]


def load(dirs):
    for d in dirs:
        try:
            env = open(os.path.join(d, "environment-id")).read().strip()
            machines = json.load(open(os.path.join(d, "mods-settings.json")))["mods"]["machines"]
        except (OSError, ValueError, KeyError, TypeError):
            continue
        if env:
            return env, machines
    return None, None


def turn_minutes(dirs):
    for d in dirs:
        try:
            v = json.load(open(os.path.join(d, "mods-settings.json")))["mods"]["inbox"]["choices"]["jobs"]["deviceDeadlineMinutes"]
        except (OSError, ValueError, KeyError, TypeError):
            continue
        if type(v) is int and v > 0:
            return v
    return None


def limits(machines, here):
    fallback = 2 if here and machines.get("heavy") == here else 1
    stored = (machines.get("limits") or {}).get(here) or {}
    out = {k: int(stored.get(k) if stored.get(k) is not None else fallback) for k in COUNTS}
    on = bool(machines.get("enabled"))
    for k in CPU:
        out[k] = int(stored.get(k) or 0) if on else 0
    out["lowPriority"] = bool(stored.get("lowPriority")) if on else False
    return out


def may(machines, here):
    heavy = machines.get("heavy") or ""
    always_on = machines.get("alwaysOn") or ""
    if heavy == here:
        return None
    if here == always_on:
        return "this is the always-on machine; Android builds and the emulator belong on the heavy work machine"
    on = bool(machines.get("enabled"))
    android = (machines.get("heavyWork") or {}).get("android", True)
    if on and heavy and android:
        return "Android builds and the emulator belong on the heavy work machine"
    return None


def main(argv, dirs=None):
    dirs = dirs if dirs is not None else state_dirs()
    here, machines = load(dirs)
    cmd = argv[1] if len(argv) > 1 else "help"
    if cmd == "turnMinutes":
        v = turn_minutes(dirs)
        if v is None:
            print("machines: can't read jobs.deviceDeadlineMinutes from T3 Mod's settings", file=sys.stderr)
            return UNREADABLE
        print(v)
        return 0
    if cmd == "limit" and len(argv) == 3 and argv[2] in COUNTS + CPU + ("lowPriority",):
        if machines is None:
            print(1 if argv[2] in COUNTS else 0)
            return 0
        v = limits(machines, here)[argv[2]]
        print(int(v) if not isinstance(v, bool) else (1 if v else 0))
        return 0
    if cmd == "may" and len(argv) == 3 and argv[2] in ("android", "emulator"):
        if machines is None:
            print("machines: can't read T3 Mod's Machines settings", file=sys.stderr)
            return UNREADABLE
        why = may(machines, here)
        if why:
            print(f"machines: not here: {why} (Machines settings). Set JL_HERE_OK=1 only when James asked for it in that thread.", file=sys.stderr)
            return REFUSED
        return 0
    if cmd == "role":
        if machines is None:
            print("unknown")
        elif machines.get("heavy") == here:
            print("heavy")
        elif machines.get("alwaysOn") == here:
            print("always-on")
        else:
            print("other")
        return 0
    print("usage: machines.py limit emulators|gradleBuilds|emulatorCores|gradleWorkers|lowPriority\n"
          "       machines.py may android|emulator   (exit 0 yes, 4 not this machine, 3 settings unreadable)\n"
          "       machines.py turnMinutes            (longest turn on the emulator; exit 3 settings unreadable)\n"
          "       machines.py role", file=sys.stderr)
    return 2


if __name__ == "__main__":
    sys.exit(main(sys.argv))
