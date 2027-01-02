#!/usr/bin/env python3
import argparse
import datetime as dt
import json
import os
import re
import sys
from urllib.parse import unquote

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import lockdown as L
import assistant_queue as Q

try:
    from zoneinfo import ZoneInfo
except ImportError:
    ZoneInfo = None

STATE = os.path.join(os.environ.get("JL_PA_STATE_DIR") or os.path.expanduser("~/.local/share/jlauncher-pa"), "defensive.json")
PLACES = ("both", "chat", "home")
HABITS = ["screen", "late", "morning", "app", "spend"]
HABIT_NAMES = {"screen": "Screen time", "late": "Late nights", "morning": "Mornings", "app": "One app", "spend": "Spending"}
MAX_TITLE = 60
MAX_BODY = 140
MAX_LABEL = 12
MAX_OPTIONS = 3
STALE_MS = 36 * L.HOUR
MAX_LIFE_MS = 48 * L.HOUR
KEEP = 60


def load_state():
    try:
        with open(STATE, encoding="utf-8") as f:
            return json.load(f)
    except Exception:
        return {"suggestions": []}


def save_state(state):
    os.makedirs(os.path.dirname(STATE), exist_ok=True)
    tmp = STATE + ".tmp"
    with open(tmp, "w", encoding="utf-8") as f:
        json.dump(state, f, indent=1)
    os.replace(tmp, STATE)


def zone_of(usage):
    name = (usage or {}).get("tz") or ""
    if ZoneInfo and name:
        try:
            return ZoneInfo(name)
        except Exception:
            pass
    return None


def at_zone(ms, zone):
    t = dt.datetime.fromtimestamp(ms / 1000, tz=dt.timezone.utc)
    return t.astimezone(zone) if zone else t.astimezone()


def hm(minutes):
    minutes = int(round(minutes))
    if minutes < 60:
        return "%dm" % minutes
    h, m = divmod(minutes, 60)
    return "%dh" % h if m == 0 else "%dh %dm" % (h, m)


# --- Checking a suggestion ---

FITS = {"lock": ("app", "spend"), "lockdown": ("screen",), "overnight": ("late", "morning")}


def check_fix(fix, habit, usage):
    if not isinstance(fix, dict):
        raise L.Refused("Each option needs a fix.")
    kind = fix.get("kind")
    if kind not in FITS:
        raise L.Refused("Unknown fix kind %r: use lock, lockdown or overnight." % kind)
    if habit not in FITS[kind]:
        raise L.Refused("A %s fix is for %s." % (kind, " or ".join(HABIT_NAMES[h] for h in FITS[kind])))
    if kind == "lock":
        days = fix.get("days")
        if not isinstance(days, int) or not 1 <= days <= 7:
            raise L.Refused("An app lock is 1 to 7 days.")
        pkgs = fix.get("pkgs") or []
        if not pkgs or not all(isinstance(p, str) and p for p in pkgs):
            raise L.Refused("An app lock needs the app's packages.")
        if habit == "spend":
            allowed = {a.get("p") for a in usage.get("shopApps") or []}
            if not set(pkgs) <= allowed:
                raise L.Refused("A spending lock can only lock the shopping apps: %s." % ", ".join(sorted(allowed)))
        else:
            groups = [set(v) for v in (usage.get("lockable") or {}).values()]
            if not any(set(pkgs) <= g for g in groups):
                raise L.Refused("An app lock must use the packages of one app from 'lockable' in the usage.")
        return {"kind": "lock", "pkgs": list(dict.fromkeys(pkgs)), "days": days}
    if kind == "lockdown":
        minutes = fix.get("minutes")
        if not isinstance(minutes, int) or not 30 <= minutes <= 240:
            raise L.Refused("A lockdown is 30 minutes to 4 hours.")
        return {"kind": "lockdown", "minutes": minutes}
    days = fix.get("days")
    if not isinstance(days, int) or not 1 <= days <= 14:
        raise L.Refused("The overnight schedule (10 pm to 9 am) lasts 1 to 14 days.")
    return {"kind": "overnight", "days": days}


def default_life(options):
    if any(o["fix"]["kind"] == "lockdown" for o in options):
        return 4 * L.HOUR
    return 20 * L.HOUR


def build(spec, usage, now, state, force=False, where="both"):
    habit = spec.get("habit")
    if habit not in HABITS:
        raise L.Refused("habit must be one of %s." % ", ".join(HABITS))
    if habit not in (usage.get("habits") or []):
        raise L.Refused("James has switched %s off." % HABIT_NAMES[habit])
    title = str(spec.get("title") or "").strip()
    body = str(spec.get("body") or "").strip()
    if not title or len(title) > MAX_TITLE:
        raise L.Refused("The title must be 1 to %d characters." % MAX_TITLE)
    if len(body) > MAX_BODY:
        raise L.Refused("The body must be at most %d characters." % MAX_BODY)
    raw = spec.get("options") or []
    if not 1 <= len(raw) <= MAX_OPTIONS:
        raise L.Refused("Give 1 to %d options." % MAX_OPTIONS)
    options = []
    for o in raw:
        label = str((o or {}).get("label") or "").strip()
        if not label or len(label) > MAX_LABEL:
            raise L.Refused("Button labels are 1 to %d characters." % MAX_LABEL)
        options.append({"id": str(len(options) + 1), "label": label, "fix": check_fix(o.get("fix"), habit, usage)})
    if len({json.dumps(o["fix"], sort_keys=True) for o in options}) != len(options):
        raise L.Refused("Two options do the same thing.")
    if not force:
        zone = zone_of(usage)
        today = at_zone(now, zone).date()
        for s in state.get("suggestions", []):
            if at_zone(s["at"], zone).date() == today:
                raise L.Refused("There was already a suggestion today (%s)." % s["title"])
    life = int(spec.get("hours", 0) * L.HOUR) if spec.get("hours") else default_life(options)
    life = max(L.HOUR, min(life, MAX_LIFE_MS))
    zone = zone_of(usage)
    stamp = at_zone(now, zone).strftime("%Y%m%d-%H%M")
    return {"id": "s-" + stamp, "at": now, "expires": now + life, "habit": habit,
            "title": title, "body": body, "options": options, "in": where}


# --- Reading the usage ---

def read_usage(db):
    usage = db.get("usage")
    if not isinstance(usage, dict):
        return usage
    plain = lambda names: {unquote(n): v for n, v in names.items()}
    usage = dict(usage)
    usage["days"] = {d: dict(day, apps=plain(day["apps"])) if day.get("apps") else day for d, day in (usage.get("days") or {}).items()}
    usage["lockable"] = plain(usage.get("lockable") or {})
    return usage


def usage_lines(usage, now, state, live=None):
    out = []
    zone = zone_of(usage)
    at = int(usage.get("at") or 0)
    if now - at > STALE_MS:
        out.append("STALE: the phone last sent its usage %s. Don't suggest anything." % at_zone(at, zone).strftime("%a %d %b %H:%M"))
    habits = usage.get("habits") or []
    out.append("James can be told about: %s." % (", ".join(HABIT_NAMES[h] for h in habits if h in HABIT_NAMES) or "nothing"))
    today = at_zone(at or now, zone).date()
    out.append("Sent %s (%s). Today, %s, is only partly over." % (at_zone(at, zone).strftime("%a %d %b %H:%M"), usage.get("tz") or "local", today.isoformat()))
    days = usage.get("days") or {}
    dates = sorted(days)
    week = [d for d in dates if dt.date.fromisoformat(d) > today - dt.timedelta(days=7)]
    full = [d for d in week if d != today.isoformat()]

    def label(d):
        x = dt.date.fromisoformat(d)
        return x.strftime("%a %d") + (" (so far)" if d == today.isoformat() else "")

    if "screen" in habits:
        out.append("")
        out.append("Screen time, phone + Mac + TV (last 7 days):")
        for d in week:
            if "screen" in days[d]:
                out.append("  %s  %s" % (label(d), hm(days[d]["screen"])))
        vals = [days[d]["screen"] for d in full if "screen" in days[d]]
        if vals:
            out.append("  Average of full days: %s" % hm(sum(vals) / len(vals)))
    if "app" in habits:
        totals, seen = {}, {}
        for d in week:
            for name, m in (days[d].get("apps") or {}).items():
                totals[name] = totals.get(name, 0) + m
                if m >= 60:
                    seen[name] = seen.get(name, 0) + 1
        lockable = usage.get("lockable") or {}
        out.append("")
        out.append("Apps, last 7 days (total, a day on average, days over 1h):")
        for name, total in sorted(totals.items(), key=lambda x: -x[1])[:10]:
            mark = "  lockable: %s" % ", ".join(lockable[name]) if name in lockable else "  can't be locked"
            out.append("  %-22s %7s  %6s/day  %d days%s" % (name, hm(total), hm(total / max(1, len(week))), seen.get(name, 0), mark))
    if "late" in habits:
        out.append("")
        out.append("Late nights (the night before each morning: phone time after 11 pm, bedtime):")
        for d in week:
            if "late" in days[d]:
                out.append("  %s  %s  bed %s" % (label(d), hm(days[d]["late"]), days[d].get("bed", "?")))
    if "morning" in habits:
        out.append("")
        out.append("Mornings (phone time in the first hour after waking, wake time):")
        for d in week:
            if "morning" in days[d]:
                out.append("  %s  %s  woke %s" % (label(d), hm(days[d]["morning"]), days[d].get("wake", "?")))
    if "spend" in habits:
        limit = int(usage.get("weekLimitCents") or 0)
        spent = sum(int(days[d].get("spend") or 0) for d in week)
        out.append("")
        out.append("Spending, last 7 days: $%d%s" % (round(spent / 100), " of a $%d weekly limit" % round(limit / 100) if limit else " (no weekly limit set)"))
        for d in week:
            if days[d].get("spend"):
                out.append("  %s  $%d" % (label(d), round(days[d]["spend"] / 100)))
        shop = usage.get("shopApps") or []
        out.append("  Shopping apps: %s" % (", ".join("%s (%s)" % (a.get("n"), a.get("p")) for a in shop) or "none chosen"))
    if live is not None:
        out.append("")
        out.append("Lockdown now:")
        out += ["  " + line for line in L.status_lines(live)]
    out.append("")
    out += history_lines(state, now, zone)
    return out


def history_lines(state, now, zone):
    past = state.get("suggestions", [])[-12:]
    if not past:
        return ["No suggestions yet."]
    out = ["Past suggestions (newest last):"]
    for s in past:
        a = s.get("answer")
        if a:
            pick = a.get("pick", -1)
            ans = {-1: "Not now", -2: "Tomorrow"}.get(pick, "picked %s" % a.get("label"))
            ans += " %s on %s" % ("in the chat" if a.get("where") == "chat" else "on the card",
                                  at_zone(a.get("at", 0), zone).strftime("%a %d %b %H:%M"))
        elif now >= s.get("expires", 0):
            ans = "expired unanswered"
        else:
            ans = "waiting (%s: %s)" % (s.get("id"), ", ".join(
                "%s = %s" % (o.get("id") or i + 1, o.get("label")) for i, o in enumerate(s.get("options") or [])))
        out.append("  %s  [%s] %s: %s" % (at_zone(s["at"], zone).strftime("%a %d %b"), s["habit"], s["title"], ans))
    return out


def take_answers(db, state):
    answers = db.get("defensiveAnswers") or {}
    changed = False
    for s in state.get("suggestions", []):
        a = answers.get(s["id"])
        if isinstance(a, dict) and s.get("answer") != a:
            s["answer"] = a
            changed = True
    for sid in list(answers):
        if any(s["id"] == sid and s.get("answer") for s in state.get("suggestions", [])) or sid not in {s["id"] for s in state.get("suggestions", [])}:
            try:
                db.call("DELETE", "defensiveAnswers/%s" % sid)
            except Exception:
                pass
    return changed


# --- Commands ---

def cmd_usage(db, args):
    state = load_state()
    if take_answers(db, state):
        save_state(state)
    usage = read_usage(db)
    if not usage:
        print("No usage from the phone. Defensive mode is off, or the phone hasn't sent it yet.")
        return 2
    if args.json:
        print(json.dumps(usage, indent=1))
        return 0
    try:
        live = L.read_live(db)
    except L.Refused:
        live = None
    print("\n".join(usage_lines(usage, L.now_ms(), state, live)))
    return 0


def check_switch(db):
    if not Q.assistant_on(db):
        raise L.Refused(Q.OFF)


def cmd_suggest(db, args):
    check_switch(db)
    usage = read_usage(db)
    if not usage:
        raise L.Refused("No usage from the phone, so nothing to check against.")
    now = L.now_ms()
    if now - int(usage.get("at") or 0) > STALE_MS:
        raise L.Refused("The phone's usage is stale.")
    with open(args.file, encoding="utf-8") as f:
        spec = json.load(f)
    state = load_state()
    take_answers(db, state)
    s = build(spec, usage, now, state, args.force, args.where)
    db.call("PUT", "defensive", {"suggestion": s})
    state.setdefault("suggestions", []).append(s)
    state["suggestions"] = state["suggestions"][-KEEP:]
    save_state(state)
    print("Sent %s: %s / %s / %s" % (s["id"], s["title"], s["body"], " · ".join("%s = %s" % (o["id"], o["label"]) for o in s["options"])))
    if args.where == "chat":
        print("No card on the phone: ask James in the chat, then use defensive answer.")
    else:
        print("James sees it the next time he goes Home on his phone.")
    return 0


def cmd_answers(db, args):
    state = load_state()
    if take_answers(db, state):
        save_state(state)
    print("\n".join(history_lines(state, L.now_ms(), zone_of(read_usage(db)))))
    return 0


def cmd_clear(db, args):
    check_switch(db)
    db.call("DELETE", "defensive")
    print("Cleared the current suggestion.")
    return 0


def parser():
    p = argparse.ArgumentParser(prog="defensive.py")
    sub = p.add_subparsers(dest="cmd", required=True)
    u = sub.add_parser("usage")
    u.add_argument("--json", action="store_true")
    s = sub.add_parser("suggest")
    s.add_argument("file")
    s.add_argument("--force", action="store_true")
    s.add_argument("--in", dest="where", choices=PLACES, default="both")
    sub.add_parser("answers")
    sub.add_parser("clear")
    return p


def main(argv=None):
    args = parser().parse_args(argv)
    try:
        db = L.Db()
        return {"usage": cmd_usage, "suggest": cmd_suggest, "answers": cmd_answers, "clear": cmd_clear}[args.cmd](db, args)
    except L.Refused as e:
        print("Refused: %s" % e)
        return 1


if __name__ == "__main__":
    sys.exit(main())
