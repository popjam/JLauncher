#!/usr/bin/env python3
import argparse
import datetime as dt
import hashlib
import json
import os
import re
import secrets
import sys
import time
import subprocess
import urllib.error
import urllib.request
import uuid

PAIRING = os.environ.get("JL_LOCKDOWN_PAIRING") or os.path.expanduser("~/.local/share/jlauncher-tv/lockdown.json")
STATE = os.path.join(os.environ.get("JL_PA_STATE_DIR") or os.path.expanduser("~/.local/share/jlauncher-pa"), "state.json")
MIN = 60_000
HOUR = 60 * MIN
DAY = 24 * HOUR
WAIT_OPEN_MS = 10 * MIN
PLAN_TTL_MS = 30 * MIN
DAY_NAMES = ["mon", "tue", "wed", "thu", "fri", "sat", "sun"]
DAY_LONG = ["Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday", "Sunday"]
EVERY_DAY = 0b1111111
WEEKDAYS = 0b0011111
WEEKENDS = 0b1100000
RANDOM_ALPHABET = "abcdefghjkmnpqrstuvwxyz23456789"
CHALLENGE_AMOUNTS = {
    "HOLD": [10, 30, 60, 300, 900, 1800, 3600],
    "TAPS": [20, 100, 300, 1000, 3000, 10000],
    "PHRASE": [1, 3, 5, 10, 25],
    "RANDOM": [30, 80, 200, 500, 1000, 2500],
    "WAIT": [5, 15, 30, 60, 120, 360, 720, 1440],
}
CHALLENGE_TYPES = ["NONE", "HOLD", "TAPS", "PHRASE", "RANDOM", "PASSWORD", "WAIT", "NEVER"]
DEVICES = ("phone", "mac", "tv")
DEVICE_NAMES = {"phone": "the phone", "mac": "the Mac", "tv": "the TV"}
ITEM_KEYS = {"phone": ("ph", "tph", "hph"), "mac": ("mc", "tmc", "hmc"), "tv": ("tv", "ttv", "htv")}
STATES = ["off", "on", "hard"]
T3_FAMILY = "com.t3tools.t3code"
APP_LOCK_MAX = 7 * DAY
KNOWN_APPS = {
    "reddit": "com.reddit.frontpage",
    "youtube": "com.google.android.youtube",
    "instagram": "com.instagram.android",
    "tiktok": "com.zhiliaoapp.musically",
    "x": "com.twitter.android",
    "twitter": "com.twitter.android",
    "facebook": "com.facebook.katana",
}
T3MOD_ACCESS = os.environ.get("T3MOD_ASSISTANT", "/mnt/c/Users/james/.config/t3-mod/assistant.json")
T3_SWITCHES = {"quickSheet": "Personal Assistant quick sheet", "paReplies": "Personal Assistant everywhere (phone, Raycast, T3 Mod)",
               "browser": "T3 in browser", "raycast": "T3 in Raycast"}
T3_NOTIFY = {"normal": "Normal", "silent": "Silent", "hold": "Hold until lock ends", "urgent": "Urgent only", "byType": "By type"}
T3_KINDS = {"finished": "Finished", "questions": "Questions", "approvals": "Approvals"}
T3_KIND_RULES = ("normal", "silent", "hold")
T3_DEFAULTS = {"quickSheet": True, "paReplies": True, "browser": True, "raycast": True, "notifications": "urgent",
               "byType": {"finished": "hold", "questions": "hold", "approvals": "normal"}}


class Refused(Exception):
    pass


def now_ms():
    return int(time.time() * 1000)


def local(ms):
    return dt.datetime.fromtimestamp(ms / 1000)


def epoch(t):
    return int(t.timestamp() * 1000)


def clock(minute):
    return "%02d:%02d" % (minute // 60, minute % 60)


def when(ms, now=None):
    now = now if now is not None else now_ms()
    t, n = local(ms), local(now)
    if t.date() == n.date():
        return "today %s" % t.strftime("%H:%M")
    if t.date() == (n + dt.timedelta(days=1)).date():
        return "tomorrow %s" % t.strftime("%H:%M")
    if t.date() == (n - dt.timedelta(days=1)).date():
        return "yesterday %s" % t.strftime("%H:%M")
    return t.strftime("%a %-d %b %H:%M")


def length(ms):
    m = max(0, int(round(ms / MIN)))
    if m < 60:
        return "%dm" % m
    h, m = divmod(m, 60)
    if h < 48:
        return "%dh %dm" % (h, m) if m else "%dh" % h
    d, h = divmod(h, 24)
    return "%dd %dh" % (d, h) if h else "%dd" % d


def parse_length(text):
    total = 0
    found = False
    for amount, unit in re.findall(r"(\d+(?:\.\d+)?)\s*([dhm])", text.lower()):
        found = True
        total += float(amount) * {"d": DAY, "h": HOUR, "m": MIN}[unit]
    if not found:
        raise Refused("Can't read the length %r: write it like 90m, 2h or 1h30m." % text)
    return int(total)


def parse_clock(text):
    m = re.fullmatch(r"\s*(\d{1,2})(?::(\d{2}))?\s*(am|pm)?\s*", text.lower())
    if not m:
        raise Refused("Can't read the time %r: write it like 22:00 or 10pm." % text)
    h, mi, ampm = int(m.group(1)), int(m.group(2) or 0), m.group(3)
    if ampm:
        if not 1 <= h <= 12:
            raise Refused("Can't read the time %r." % text)
        h = h % 12 + (12 if ampm == "pm" else 0)
    if h > 23 or mi > 59:
        raise Refused("Can't read the time %r." % text)
    return h * 60 + mi


def until_clock(text, n):
    minute = parse_clock(text)
    t = local(n).replace(hour=minute // 60, minute=minute % 60, second=0, microsecond=0)
    if epoch(t) <= n:
        t += dt.timedelta(days=1)
    return epoch(t)


def parse_days(text):
    t = text.lower().replace(" ", "")
    if t in ("daily", "everyday", "all"):
        return EVERY_DAY
    if t == "weekdays":
        return WEEKDAYS
    if t == "weekends":
        return WEEKENDS
    mask = 0
    for part in t.split(","):
        if part[:3] not in DAY_NAMES:
            raise Refused("Can't read the days %r: use daily, weekdays, weekends or mon,tue,…" % text)
        mask |= 1 << DAY_NAMES.index(part[:3])
    return mask


def days_text(mask):
    if mask == EVERY_DAY:
        return "every day"
    if mask == WEEKDAYS:
        return "weekdays"
    if mask == WEEKENDS:
        return "weekends"
    return ", ".join(DAY_LONG[i][:3] for i in range(7) if mask & (1 << i))


# --- Schedules: "days:start:end;…", Monday bit 0 ---

def parse_schedules(text):
    out = []
    for part in (text or "").split(";"):
        bits = part.strip().split(":")
        if len(bits) not in (3, 4):
            continue
        try:
            d, s, e = int(bits[0]), int(bits[1]), int(bits[2])
        except ValueError:
            continue
        if 1 <= d <= EVERY_DAY and 0 <= s < 1440 and 0 <= e < 1440 and (d, s, e) not in out:
            out.append((d, s, e))
    return out


def format_schedules(schedules):
    return ";".join("%d:%d:%d" % s for s in schedules)


def day_on(days, day):
    return days & (1 << (day % 7)) != 0


def covers(schedule, day, minute):
    d, s, e = schedule
    if s == e:
        return day_on(d, day)
    if s < e:
        return day_on(d, day) and s <= minute < e
    return (day_on(d, day) and minute >= s) or (day_on(d, day - 1) and minute < e)


def coverage_lost(old, new):
    if not old or old == new:
        return False
    for m in range(7 * 1440):
        day, minute = divmod(m, 1440)
        if any(covers(s, day, minute) for s in old) and not any(covers(s, day, minute) for s in new):
            return True
    return False


def schedule_text(s):
    d, start, end = s
    if start == end:
        return "%s, all day" % days_text(d)
    return "%s %s–%s" % (days_text(d), clock(start), clock(end))


def schedule_windows(schedules, start_ms, end_ms):
    out = []
    first = local(start_ms).date() - dt.timedelta(days=1)
    last = local(end_ms).date()
    day = first
    while day <= last:
        for d, s, e in schedules:
            if not day_on(d, day.weekday()):
                continue
            begin = dt.datetime.combine(day, dt.time()) + dt.timedelta(minutes=s)
            stop_day = day if e > s else day + dt.timedelta(days=1)
            stop = dt.datetime.combine(stop_day, dt.time()) + dt.timedelta(minutes=e)
            out.append((epoch(begin), epoch(stop)))
        day += dt.timedelta(days=1)
    return sorted(out)


# --- Lock after screen time: "TOTAL:minutes:until:devices;…" ---

def parse_triggers(text):
    out = []
    for part in (text or "").split(";"):
        bits = part.strip().split(":")
        if len(bits) != 4:
            continue
        try:
            m, u, d = int(bits[1]), int(bits[2]), int(bits[3])
        except ValueError:
            continue
        if m > 0 and 0 <= u < 1440 and 1 <= d <= 7 and (m, u) not in out:
            out.append((m, u))
    return out


def format_triggers(triggers):
    return ";".join("TOTAL:%d:%d:7" % t for t in triggers)


def trigger_text(t):
    return "after %s of screen time in a day, until %s" % (length(t[0] * MIN), clock(t[1]))


def triggers_loosen(old, new):
    return any(o not in new and not any(n[0] <= o[0] and n[1] == o[1] for n in new) for o in old)


# --- Challenges: "TYPE:amount" ---

def parse_challenge(text):
    if not text:
        return None
    bits = text.strip().upper().split(":")
    kind = {"NOTHING": "NONE"}.get(bits[0], bits[0])
    if kind not in CHALLENGE_TYPES:
        return None
    try:
        amount = int(bits[1]) if len(bits) > 1 and bits[1] else 0
    except ValueError:
        return None
    choices = CHALLENGE_AMOUNTS.get(kind, [])
    if choices and amount not in choices:
        amount = min(choices, key=lambda c: abs(c - amount))
    return (kind, amount)


def challenge_code(c):
    return "%s:%d" % c


def effort_seconds(c, phrase_length=40):
    kind, a = c
    return {
        "NONE": 0, "HOLD": a, "TAPS": a // 4, "PHRASE": max(1, phrase_length) * a // 3, "RANDOM": a * 3 // 2,
        "PASSWORD": 20, "WAIT": a * 60, "NEVER": sys.maxsize,
    }[kind]


def challenge_loosens(old, new, old_len=40, new_len=None):
    new_len = old_len if new_len is None else new_len
    if (old == new and old_len == new_len) or new[0] == "NEVER":
        return False
    if old[0] == "PASSWORD":
        return True
    return effort_seconds(new, new_len) <= effort_seconds(old, old_len)


def secs(s):
    return "%ds" % s if s < 60 else length(s * 1000)


def challenge_text(c, phrase=""):
    kind, a = c
    return {
        "NONE": "no unlock",
        "HOLD": "holding for %s (in chat: a %s wait)" % (secs(a), secs(a)),
        "TAPS": "%d taps (in chat: a %s wait)" % (a, secs(a // 4)),
        "PHRASE": "typing the phrase %s" % ("once" if a == 1 else "%d times" % a),
        "RANDOM": "typing %d random characters" % a,
        "PASSWORD": "the lockdown password",
        "WAIT": "waiting %s, then confirming within 10m" % length(a * MIN),
        "NEVER": "not allowed",
    }[kind]


# --- Breaks ---

BREAK_DEFAULTS = {"minutes": 0, "every": 60, "cap": 0, "reset": False, "makeUp": False, "off": "",
                  "challenge": "NONE:0", "autoMinutes": 0, "autoEvery": 0}


def parse_breaks(text):
    try:
        o = json.loads(text) if text else {}
    except ValueError:
        o = {}
    b = dict(BREAK_DEFAULTS)
    b.update({k: o[k] for k in BREAK_DEFAULTS if k in o})
    b["minutes"] = max(0, int(b["minutes"]))
    b["every"] = max(1, int(b["every"]))
    b["cap"] = max(0, int(b["cap"]))
    b["autoMinutes"] = max(0, int(b["autoMinutes"]))
    b["autoEvery"] = max(0, int(b["autoEvery"]))
    b["reset"] = bool(b["reset"])
    b["makeUp"] = bool(b["makeUp"])
    b["off"] = format_schedules(parse_schedules(b["off"]))
    b["challenge"] = challenge_code(parse_challenge(b["challenge"]) or ("NONE", 0))
    return b


def encode_breaks(b):
    o = {k: b[k] for k in BREAK_DEFAULTS}
    o["shared"] = True
    return json.dumps(o, separators=(",", ":"), sort_keys=True)


def auto_on(b):
    return b["autoMinutes"] > 0 and b["autoEvery"] > b["autoMinutes"]


def breaks_loosen(old, new, phrase_length=40):
    auto = auto_on(new) and (not auto_on(old) or new["autoMinutes"] > old["autoMinutes"] or new["autoEvery"] < old["autoEvery"])
    cap = old["cap"] > 0 and (new["cap"] <= 0 or new["cap"] > old["cap"])
    return (new["minutes"] > old["minutes"]
            or (new["minutes"] > 0 and new["every"] < old["every"])
            or cap
            or (not new["reset"] and old["reset"])
            or (not new["makeUp"] and old["makeUp"])
            or coverage_lost(parse_schedules(old["off"]), parse_schedules(new["off"]))
            or challenge_loosens(parse_challenge(old["challenge"]), parse_challenge(new["challenge"]), phrase_length)
            or auto)


def breaks_text(b):
    parts = []
    if b["minutes"] > 0:
        parts.append("%dm of break earned for every %s in lockdown" % (b["minutes"], length(b["every"] * MIN)))
        if b["cap"]:
            parts.append("at most %s saved" % length(b["cap"] * MIN))
        if b["reset"]:
            parts.append("saved break time resets at midnight")
        if b["makeUp"]:
            parts.append("break time is added to the end of lockdown")
        offs = parse_schedules(b["off"])
        if offs:
            parts.append("no breaks " + ", ".join(schedule_text(s) for s in offs))
        parts.append("taking one needs " + challenge_text(parse_challenge(b["challenge"])))
    else:
        parts.append("no manual breaks" if auto_on(b) else "off")
    if auto_on(b):
        parts.append("an automatic %dm break every %s of lockdown" % (b["autoMinutes"], length(b["autoEvery"] * MIN)))
    return "; ".join(parts)


# --- Loosening ---

HELD = "Can't be loosened now: %s. The assistant never loosens lockdown while a lock is on, breaks included."


def setting_loosens(key, value, rules):
    phrase = rules["phrase"]
    plen = len(phrase) if phrase else 40
    if key == "schedules":
        return coverage_lost(parse_schedules(rules["schedules"]), parse_schedules(value))
    if key == "triggers":
        return triggers_loosen(parse_triggers(rules["triggers"]), parse_triggers(value))
    if key == "breaks":
        return breaks_loosen(parse_breaks(rules["breaks"]), parse_breaks(value), plen)
    if key == "challenge":
        return challenge_loosens(parse_challenge(rules["challenge"]) or ("NONE", 0), parse_challenge(value), plen)
    if key == "phrase":
        return len(value) < len(phrase)
    return True


# --- Items ---

CHAT_PKG = "app.olauncher.assistant.chat"
CHAT_NAME = "Assistant chat"
CHAT_KEY = "a_assistantchat"
CHAT_WORDS = {"assistant", "assistant chat", "personal assistant", "the assistant", CHAT_PKG}


def is_chat(item):
    return item.get("p") == CHAT_PKG


def item_state(item, device):
    on_key, _, hard_key = ITEM_KEYS[device]
    if not item.get(on_key):
        return "off"
    return "hard" if item.get(hard_key) else "on"


def item_can(item, device):
    if is_chat(item):
        return device == "phone"
    if item.get("k") != "app":
        return device != "tv"
    return bool(item.get({"phone": "p", "mac": "m", "tv": "t"}[device]))


def item_name(item):
    return item.get("n") or item.get("t") or "?"


def site_key(domain):
    return "s_" + "".join("," if c in ".$#[]/%" else c for c in domain.lower())


def phone_locks(live):
    return [l for l in as_list(live.raw.get("phoneLocks")) if isinstance(l, dict) and l.get("pkg") and int(l.get("until") or 0) > live.now]


def find_app(live, name):
    n = name.strip().lower()
    known = {}
    for l in as_list(live.raw.get("phoneLocks")):
        if isinstance(l, dict) and l.get("pkg"):
            known.setdefault(str(l.get("name") or "").lower(), set()).add(l["pkg"])
    for v in live.items.values():
        if isinstance(v, dict) and v.get("k") == "app" and v.get("p"):
            known.setdefault(str(v.get("n") or "").lower(), set()).add(v["p"])
    for a in live.apps:
        known.setdefault(str(a.get("n") or "").lower(), set()).add(a["p"])
    for k, pkg in KNOWN_APPS.items():
        known.setdefault(k, set()).add(pkg)
    names = {pkg: label for label, pkgs in known.items() for pkg in pkgs}
    if re.fullmatch(r"[a-z][a-z0-9_]*(\.[a-z0-9_]+)+", n):
        label = next((l.get("name") for l in as_list(live.raw.get("phoneLocks")) if isinstance(l, dict) and l.get("pkg") == n and l.get("name")), None)
        label = label or next((item_name(v) for v in live.items.values() if isinstance(v, dict) and v.get("p") == n), None)
        label = label or next((a.get("n") for a in live.apps if a["p"] == n and a.get("n")), None)
        return n, label or n
    pkgs = known.get(n)
    if not pkgs:
        partial = sorted({p for label, ps in known.items() if label and n in label for p in ps})
        if len(partial) == 1:
            pkgs = set(partial)
        elif partial:
            raise Refused("%r matches several apps: %s. Use the full name or the package." % (name, ", ".join(sorted({names[p] for p in partial}))))
    if not pkgs:
        raise Refused("Don't know the app %r: give its Android package (like com.reddit.frontpage)." % name)
    if len(pkgs) > 1:
        raise Refused("%r is more than one app: %s. Give the package." % (name, ", ".join(sorted(pkgs))))
    pkg = next(iter(pkgs))
    label = next((item_name(v) for v in live.items.values() if isinstance(v, dict) and v.get("p") == pkg), None)
    label = label or next((a.get("n") for a in live.apps if a["p"] == pkg and a.get("n")), None)
    return pkg, label or name.strip()


def find_items(items, name):
    n = name.strip().lower()
    exact = [(k, v) for k, v in items.items() if isinstance(v, dict)
             and n in {str(v.get("n", "")).lower(), str(v.get("t", "")).lower(), str(v.get("p", "")).lower(), str(v.get("m", "")).lower()}]
    if exact:
        return exact
    return [(k, v) for k, v in items.items() if isinstance(v, dict) and n in str(v.get("n", "")).lower()]


# --- The database ---

class Db:
    def __init__(self, path=PAIRING):
        try:
            with open(path, encoding="utf-8") as f:
                c = json.load(f)
            self.base = "%s/lockdown/%s" % (c["url"].rstrip("/"), c["key"])
        except Exception:
            raise Refused("Lockdown isn't paired on this PC (%s is missing)." % path)

    def call(self, method, path, body=None):
        data = json.dumps(body).encode() if body is not None else None
        req = urllib.request.Request("%s/%s.json" % (self.base, path), data=data, method=method,
                                     headers={"Content-Type": "application/json"})
        with urllib.request.urlopen(req, timeout=15) as r:
            return json.loads(r.read().decode() or "null")

    def get(self, path):
        return self.call("GET", path)


class T3Mod:
    def __init__(self, path=T3MOD_ACCESS):
        try:
            with open(path, encoding="utf-8") as f:
                c = json.load(f)
            self.origin, self.token = c["origin"].rstrip("/"), c["token"]
        except Exception:
            raise Refused("T3 Mod's assistant access isn't set up on this PC (%s is missing)." % path)

    def call(self, method, path, body=None):
        url = "%s/api/mods/jlauncher-quiz%s" % (self.origin, path)
        headers = "Authorization: Bearer %s\nContent-Type: application/json\n" % self.token
        try:
            req = urllib.request.Request(url, data=json.dumps(body).encode() if body is not None else None, method=method,
                                         headers=dict(h.split(": ", 1) for h in headers.strip().split("\n")))
            with urllib.request.urlopen(req, timeout=15) as r:
                return json.loads(r.read().decode() or "null")
        except urllib.error.HTTPError as e:
            raise self.failed(e.code)
        except OSError:
            pass
        cmd = ["curl.exe", "-sS", "-X", method, "-H", "@-", "-w", "\n%{http_code}", url]
        if body is not None:
            cmd[1:1] = ["--data-binary", json.dumps(body)]
        try:
            p = subprocess.run(cmd, input=headers, capture_output=True, text=True, timeout=20)
        except (OSError, subprocess.TimeoutExpired):
            raise Refused("Couldn't reach T3 Mod on this PC.")
        out, _, code = p.stdout.rpartition("\n")
        if p.returncode != 0 or not code.isdigit() or code == "000":
            raise Refused("Couldn't reach T3 Mod on this PC.")
        if int(code) >= 400:
            raise self.failed(int(code))
        return json.loads(out or "null")

    @staticmethod
    def failed(code):
        if code == 401:
            return Refused("T3 Mod no longer accepts the assistant's pairing; pair it again with T3 Mod's assistant tool.")
        if code == 404:
            return Refused("T3 Mod's shared inbox or phone link is off.")
        return Refused("T3 Mod refused the request (HTTP %d)." % code)

    def t3_settings(self):
        return t3_full((self.call("GET", "/inbox/settings") or {}).get("settings", {}).get("t3Lock"))

    def patch_t3_settings(self, patch):
        return t3_full((self.call("PATCH", "/inbox/settings", {"t3Lock": patch}) or {}).get("settings", {}).get("t3Lock"))


def t3_full(raw):
    raw = raw if isinstance(raw, dict) else {}
    out = {k: raw.get(k, v) if isinstance(raw.get(k, v), bool) else v for k, v in T3_DEFAULTS.items() if k in T3_SWITCHES}
    out["notifications"] = raw.get("notifications") if raw.get("notifications") in T3_NOTIFY else T3_DEFAULTS["notifications"]
    by = raw.get("byType") if isinstance(raw.get("byType"), dict) else {}
    out["byType"] = {k: by.get(k) if by.get(k) in T3_KIND_RULES else T3_DEFAULTS["byType"][k] for k in T3_KINDS}
    return out


def t3_settings_lines(s):
    out = ["%s during a T3 lock: %s." % (name, "locked" if s[k] else "open") for k, name in T3_SWITCHES.items()]
    line = "Notifications during a T3 lock: %s" % T3_NOTIFY[s["notifications"]]
    if s["notifications"] == "byType":
        line += " (%s)" % ", ".join("%s %s" % (T3_KINDS[k], T3_NOTIFY[s["byType"][k]]) for k in T3_KINDS)
    return out + [line + "."]


def t3_settings_plan(current, pairs):
    if not pairs:
        raise Refused("Say what to change, e.g. notifications=normal.")
    patch, words = {}, []
    by = {}
    for pair in pairs:
        if "=" not in pair:
            raise Refused("Write T3 lock settings as key=value.")
        k, v = pair.split("=", 1)
        key, v = k.strip(), v.strip().lower()
        if key in T3_SWITCHES:
            if v not in ("on", "off", "locked", "open", "true", "false", "yes", "no"):
                raise Refused("%s takes on (locked during a T3 lock) or off (open)." % key)
            patch[key] = v in ("on", "locked", "true", "yes")
            words.append("%s %s during a T3 lock" % (T3_SWITCHES[key], "locked" if patch[key] else "open"))
        elif key == "notifications":
            value = {"bytype": "byType", "by-type": "byType", "always": "normal"}.get(v, v)
            if value not in T3_NOTIFY:
                raise Refused("notifications is one of normal, silent, hold, urgent, by-type.")
            patch[key] = value
            words.append("Notifications during a T3 lock: %s" % T3_NOTIFY[value])
        elif key in T3_KINDS:
            if v not in T3_KIND_RULES:
                raise Refused("%s is one of normal, silent, hold." % key)
            by[key] = v
            words.append("%s notifications (By type): %s" % (T3_KINDS[key], T3_NOTIFY[v]))
        else:
            raise Refused("Unknown T3 lock setting %r: one of %s." % (key, ", ".join(list(T3_SWITCHES) + ["notifications"] + list(T3_KINDS))))
    if by:
        patch["byType"] = by
    if t3_patch_done(current, patch):
        raise Refused("T3 lock settings already say that.")
    return {"text": "Change T3 lock settings: %s" % "; ".join(words),
            "commands": [], "t3patch": patch, "kind": "t3settings", "loosens": t3_loosens(current, patch)}


NOTIFY_ORDER = ("normal", "silent", "byType", "urgent", "hold")


def t3_loosens(current, patch):
    s = t3_full(current)
    return (any(s[k] and patch.get(k) is False for k in T3_SWITCHES)
            or NOTIFY_ORDER.index(patch.get("notifications", s["notifications"])) < NOTIFY_ORDER.index(s["notifications"])
            or any(NOTIFY_ORDER.index(v) < NOTIFY_ORDER.index(s["byType"][k]) for k, v in patch.get("byType", {}).items()))


def t3_patch_done(settings, patch):
    if not isinstance(settings, dict):
        return False
    s = t3_full(settings)
    return (all(s[k] == v for k, v in patch.items() if k != "byType")
            and all(s["byType"][k] == v for k, v in patch.get("byType", {}).items()))


def load_state():
    try:
        with open(STATE, encoding="utf-8") as f:
            return json.load(f)
    except Exception:
        return {"plans": {}, "waitAt": 0, "sent": []}


def save_state(state):
    os.makedirs(os.path.dirname(STATE), exist_ok=True)
    tmp = STATE + ".tmp"
    with open(os.open(tmp, os.O_WRONLY | os.O_CREAT | os.O_TRUNC, 0o600), "w", encoding="utf-8") as f:
        json.dump(state, f)
    os.replace(tmp, STATE)


def as_list(v):
    if isinstance(v, dict):
        return [v[k] for k in sorted(v, key=lambda x: int(x) if str(x).isdigit() else 0)]
    return v or []


# --- The phone's state, read ---

class Live:
    def __init__(self, phone, items, commands, history, now, apps=None):
        self.raw = phone or {}
        self.apps = [a for a in as_list(apps) if isinstance(a, dict) and a.get("p")]
        self.items = items or {}
        self.commands = commands or {}
        self.history = history or {}
        self.now = now
        p = self.raw
        mine = p.get("phone") or {}
        rules = p.get("rules") or {}
        self.rules = {
            "schedules": rules.get("schedules", p.get("schedules", "")) or "",
            "triggers": rules.get("triggers", "") or "",
            "breaks": p.get("breaks") or "",
            "challenge": p.get("challenge") or "NONE:0",
            "phrase": p.get("phrase") or "",
        }
        for c in self.pending():
            if c.get("type") == "set" and c.get("key") in self.rules:
                self.rules[c["key"]] = c.get("value", "")
        self.password_hash = p.get("passwordHash") or ""
        self.manual = bool(mine.get("manual", p.get("manualOn")))
        self.timed_until = int(mine.get("timedUntil") or 0)
        self.break_until = int(mine.get("breakUntil") or 0)
        self.sent_until = int(mine.get("until") or 0)
        self.sent_on = bool(mine.get("on"))
        self.windows = [tuple(w) for w in as_list(mine.get("windows")) if isinstance(w, list) and len(w) == 2]
        self.has_windows = "windows" in mine
        self.updated = int(p.get("updatedAt") or 0)
        self.applied = set(as_list(p.get("applied")))

    def pending(self):
        return [c for c in self.commands.values() if isinstance(c, dict) and c.get("id") not in set(as_list(self.raw.get("applied")))]

    def challenge(self):
        return parse_challenge(self.rules["challenge"]) or ("NONE", 0)

    def breaks(self):
        return parse_breaks(self.rules["breaks"])

    def all_windows(self, start, end):
        wins = list(self.windows)
        if not self.has_windows:
            wins += schedule_windows(parse_schedules(self.rules["schedules"]), start, end)
        return sorted(w for w in wins if w[1] > start and w[0] < end)

    def reason_now(self):
        n = self.now
        if self.manual:
            return "manual", None
        if self.timed_until > n:
            return "timer", self.timed_until
        runs = merge_windows(self.all_windows(n - DAY, n + 8 * DAY))
        for s, e in runs:
            if s <= n < e:
                return "window", e
        if self.sent_on and self.sent_until > n:
            return "other", self.sent_until
        return None, None

    def is_on(self):
        return self.reason_now()[0] is not None

    def held(self):
        n = self.now
        if self.is_on():
            return "lockdown is on"
        if phone_locks(self) or any(isinstance(l, dict) and int(l.get("until") or 0) > n for l in as_list(self.raw.get("appLocks"))):
            return "an app lock is running"
        t3 = self.raw.get("t3Lock")
        if isinstance(t3, dict) and t3.get("locked", True) and (not t3.get("until") or int(t3["until"]) > n):
            return "a T3 lock is running"
        if any(self.starts(c) for c in self.pending()):
            return "a lock is on its way to the phone"
        return None

    def starts(self, c):
        at, ms, until = (int(c.get(k) or 0) for k in ("at", "ms", "until"))
        if self.now - at > DAY:
            return False
        kind = c.get("type")
        if kind == "start":
            return until <= 0 or until > self.now
        return kind in ("add", "lockApp") and max(until, at + ms) > self.now

    def next_start(self):
        n = self.now
        for s, e in merge_windows(self.all_windows(n, n + 8 * DAY)):
            if s > n:
                return s, e
        return None


def merge_windows(windows):
    out = []
    for s, e in sorted(windows):
        if out and s <= out[-1][1]:
            out[-1] = (out[-1][0], max(out[-1][1], e))
        else:
            out.append((s, e))
    return out


def read_live(db):
    now = now_ms()
    phone = db.get("phone")
    if not phone:
        raise Refused("No lockdown update from the phone yet.")
    items = db.get("items") or {}
    commands = db.get("mac/commands") or {}
    history = db.get("history") or {}
    try:
        apps = db.get("phoneApps")
    except OSError:
        apps = None
    return Live(phone, items, commands, history, now, apps)


# --- Status ---

def status_lines(live):
    n = live.now
    out = []
    why, until = live.reason_now()
    if why is None:
        out.append("Lockdown is off.")
    elif why == "manual":
        out.append("Lockdown is on until it's turned off.")
    elif why == "timer":
        out.append("Lockdown is on until %s (a timer, %s left)." % (when(until, n), length(until - n)))
    elif why == "window":
        out.append("Lockdown is on until %s (%s left), from a schedule or screen time." % (when(until, n), length(until - n)))
    else:
        out.append("Lockdown is on until %s." % when(until, n))
    if live.break_until > n:
        out.append("A break is running until %s." % when(live.break_until, n))
    nxt = live.next_start()
    if nxt:
        out.append("Next lockdown: %s to %s." % (when(nxt[0], n), when(nxt[1], n)))
    elif why is None:
        out.append("No lockdown is coming up in the next week.")
    schedules = parse_schedules(live.rules["schedules"])
    out.append("Schedules: " + ("; ".join("%d. %s" % (i + 1, schedule_text(s)) for i, s in enumerate(schedules)) or "none") + ".")
    triggers = parse_triggers(live.rules["triggers"])
    out.append("Screen time locks: " + ("; ".join("%d. %s" % (i + 1, trigger_text(t)) for i, t in enumerate(triggers)) or "none") + ".")
    out.append("Lockdown can't be ended early." if live.challenge()[0] == "NEVER" else "Ending early needs %s." % challenge_text(live.challenge()))
    b = live.breaks()
    out.append("Breaks: %s." % breaks_text(b))
    if b["minutes"] > 0:
        pool = int(live.raw.get("breakPool") or 0)
        line = "Break time saved: %s" % length(pool)
        nxt_earn = int(live.raw.get("breakPoolNext") or 0)
        if nxt_earn > n:
            line += ", next earned %s" % when(nxt_earn, n)
        out.append(line + ".")
    out.extend(block_lines(live))
    mine = phone_locks(live)
    if mine:
        for l in sorted(mine, key=lambda l: int(l["until"])):
            out.append("App lock: %s until %s (%s left)." % (l.get("name") or l["pkg"], when(int(l["until"]), n), length(int(l["until"]) - n)))
    else:
        for l in [l for l in as_list(live.raw.get("appLocks")) if isinstance(l, dict) and int(l.get("until") or 0) > n]:
            what = l.get("bundle") or l.get("tv") or ", ".join(as_list(l.get("sites"))) or "an app"
            out.append("Locked separately: %s until %s." % (what, when(int(l["until"]), n)))
    t3 = live.raw.get("t3Lock")
    if isinstance(t3, dict) and t3.get("locked", t3.get("until")):
        out.append("T3 is locked%s." % (" until " + when(int(t3["until"]), n) if t3.get("until") else ""))
    out.extend(history_lines(live))
    if live.updated:
        out.append("Last update from the phone: %s." % when(live.updated, n))
    waiting = [c for c in live.pending() if c.get("from") == "assistant"]
    if waiting:
        out.append("%d change%s waiting for the phone (it checks while the phone is in use)." % (len(waiting), "" if len(waiting) == 1 else "s"))
    return out


def block_lines(live):
    out = []
    for device in DEVICES:
        names = sorted({item_name(v) + (" (even during breaks)" if item_state(v, device) == "hard" else "")
                        for v in live.items.values() if isinstance(v, dict) and item_state(v, device) != "off" and item_can(v, device)},
                       key=str.lower)
        out.append("Blocked on %s in lockdown: %s." % (DEVICE_NAMES[device], ", ".join(names) or "nothing"))
    chat = item_state(live.items.get(CHAT_KEY) or {}, "phone")
    out.append("Assistant's full chat on the phone in lockdown: %s. The side button and notifications always work." % {
        "off": "open", "on": "blocked, opens in breaks", "hard": "blocked, also in breaks"}[chat])
    return out


def history_lines(live):
    n = live.now
    days = live.history.get("days") if isinstance(live.history.get("days"), dict) else live.history
    out = []
    if isinstance(days, dict) and days:
        today = local(n).date()

        def total(back, key):
            return sum(int((days.get(str(today - dt.timedelta(days=i))) or {}).get(key) or 0) for i in range(back))

        for label, back in (("Today", 1), ("Last 7 days", 7), ("Last 30 days", 30)):
            out.append("%s in lockdown: phone %s, Mac %s, TV %s; breaks %s." % (
                label, length(total(back, "p")), length(total(back, "m")), length(total(back, "t")), length(total(back, "b"))))
    ends = [e for e in as_list(live.raw.get("earlyEnds")) if isinstance(e, dict)]
    if ends:
        recent = [e for e in ends if int(e.get("at") or 0) > n - 30 * DAY]
        by = {"phone": ", on the phone", "mac": ", from the Mac", "assistant": ", by the assistant"}
        out.append("Ended lockdown early in the last 30 days: %d time%s%s." % (
            len(recent), "" if len(recent) == 1 else "s",
            (" (last %s%s)" % (when(int(recent[-1]["at"]), n), by.get(recent[-1].get("by"), ""))) if recent else ""))
    return out


# --- Plans ---

def command(kind, **fields):
    c = {"id": str(uuid.uuid4()).upper(), "type": kind, "devices": 3, "until": 0, "ms": 0, "from": "assistant"}
    c.update(fields)
    return c


def set_plan(live, key, value, text):
    if value == live.rules[key]:
        raise Refused("Nothing would change: that's already how it is.")
    return {"text": text, "commands": [command("set", key=key, value=value)], "kind": "setting",
            "loosens": setting_loosens(key, value, live.rules)}


def plan_change(live, args):
    n = live.now
    what = args.change
    if what == "start":
        if args.until:
            until = until_clock(args.until, n)
            text = "Start lockdown until %s." % when(until, n)
        elif args.length:
            until = n + parse_length(args.length)
            text = "Start lockdown for %s (until %s)." % (length(until - n), when(until, n))
        else:
            until = 0
            text = "Start lockdown until it's turned off."
        if until and live.timed_until >= until:
            raise Refused("Nothing would change: the timer already runs until %s." % when(live.timed_until, n))
        return {"text": text, "commands": [command("start", until=until)], "kind": "start", "loosens": False}
    if what == "add":
        ms = parse_length(args.length or "")
        return {"text": "Add %s to lockdown." % length(ms), "commands": [command("add", ms=ms)], "kind": "add", "loosens": False}
    if what == "end":
        why, _ = live.reason_now()
        if why is None:
            raise Refused("Lockdown is already off.")
        if not live.manual and live.timed_until <= n:
            raise Refused("Lockdown is on from a schedule or screen time, which ending early doesn't stop. Change or remove that rule instead.")
        text = "%s now (schedules and screen time locks still apply)." % (
            "End the lockdown that's on until turned off" if live.manual and live.timed_until <= n else
            "End the lockdown timer" if not live.manual else "End the lockdown that's on until turned off, and its timer,")
        return {"text": text, "commands": [command("end")], "kind": "end", "loosens": True}
    if what == "break":
        b = live.breaks()
        if b["minutes"] <= 0:
            raise Refused("Breaks are off.")
        if not live.is_on():
            raise Refused("Lockdown is off, so there's nothing to take a break from.")
        if live.break_until > n:
            raise Refused("A break is already running until %s." % when(live.break_until, n))
        pool = int(live.raw.get("breakPool") or 0)
        if pool < MIN:
            raise Refused("No break time saved." if pool <= 0 else "Less than 1m of break time saved.")
        return {"text": "Take a break now, using up to %s of saved break time." % length(pool),
                "commands": [command("break", ms=pool)], "kind": "break", "loosens": True}
    if what == "end-break":
        if live.break_until <= n:
            raise Refused("No break is running.")
        return {"text": "End the break now; what's left goes back into saved break time.",
                "commands": [command("endBreak")], "kind": "endBreak", "loosens": False}
    if what == "schedule-add":
        if not (args.days and args.start and args.end):
            raise Refused("Give --days, --from and --to.")
        s = (parse_days(args.days), parse_clock(args.start), parse_clock(args.end))
        old = parse_schedules(live.rules["schedules"])
        if s in old:
            raise Refused("That schedule is already there.")
        return set_plan(live, "schedules", format_schedules(old + [s]), "Add a lockdown schedule: %s." % schedule_text(s))
    if what == "schedule-remove":
        old = parse_schedules(live.rules["schedules"])
        i = pick(args.number, old, "schedule")
        return set_plan(live, "schedules", format_schedules(old[:i] + old[i + 1:]), "Remove the lockdown schedule: %s." % schedule_text(old[i]))
    if what == "trigger-add":
        if not (args.after and args.until):
            raise Refused("Give --after and --until.")
        t = (parse_length(args.after) // MIN, parse_clock(args.until))
        old = parse_triggers(live.rules["triggers"])
        return set_plan(live, "triggers", format_triggers(old + [t]), "Add a screen time lock: lockdown %s." % trigger_text(t))
    if what == "trigger-remove":
        old = parse_triggers(live.rules["triggers"])
        i = pick(args.number, old, "screen time lock")
        return set_plan(live, "triggers", format_triggers(old[:i] + old[i + 1:]), "Remove the screen time lock: %s." % trigger_text(old[i]))
    if what == "challenge":
        c = parse_challenge(args.value or "")
        if not c:
            raise Refused("Unknown challenge %r: one of %s, with an amount where it has one." % (args.value, ", ".join(CHALLENGE_TYPES)))
        if c[0] == "PASSWORD" and not (live.raw.get("rules") or {}).get("passwordSet"):
            raise Refused("No lockdown password is set; only the phone can set one.")
        return set_plan(live, "challenge", challenge_code(c), ("Don't allow ending lockdown early." if c[0] == "NEVER" else "Change the unlock for ending lockdown early to %s." % challenge_text(c)))
    if what == "phrase":
        value = re.sub(r"\s+", " ", (args.value or "").strip())
        if len(value) < 4:
            raise Refused("The phrase needs at least 4 characters.")
        return set_plan(live, "phrase", value, "Change the unlock phrase to \"%s\"." % value)
    if what == "breaks":
        b = live.breaks()
        for pair in args.settings:
            if "=" not in pair:
                raise Refused("Write break settings as key=value.")
            k, v = pair.split("=", 1)
            if k not in BREAK_DEFAULTS:
                raise Refused("Unknown break setting %r: one of %s." % (k, ", ".join(BREAK_DEFAULTS)))
            if k in ("reset", "makeUp"):
                b[k] = v.lower() in ("1", "true", "yes", "on")
            elif k == "off":
                b[k] = v
            elif k == "challenge":
                b[k] = v
            else:
                b[k] = int(v)
        b = parse_breaks(json.dumps(b))
        return set_plan(live, "breaks", encode_breaks(b), "Change breaks to: %s." % breaks_text(b))
    if what in ("block", "unblock"):
        return item_plan(live, args, what == "block")
    if what == "t3-settings":
        return t3_settings_plan(args.t3_current, args.settings)
    if what == "t3-lock":
        ms = parse_length(args.length or "")
        if ms < 5 * MIN or ms > DAY:
            raise Refused("T3 lock must be between 5m and 24h.")
        return {"text": "Lock T3 for %s: T3 Code on the phone and T3 Mod on the Mac. It can't be ended early; agents keep running." % length(ms),
                "commands": [command("lockApp", ms=ms, pkg=T3_FAMILY)], "kind": "t3lock", "loosens": False}
    if what == "app-lock":
        return app_lock_plan(live, args)
    raise Refused("Unknown change %r." % what)


def app_lock_plan(live, args):
    n = live.now
    pkg, label = find_app(live, args.name or "")
    if pkg == T3_FAMILY or pkg.startswith("com.t3tools."):
        raise Refused("Use t3-lock for T3.")
    if bool(args.until) == bool(args.length):
        raise Refused("Give either --for or --until.")
    until = until_clock(args.until, n) if args.until else n + parse_length(args.length)
    if until - n < 5 * MIN or until - n > APP_LOCK_MAX:
        raise Refused("An app lock must be between 5m and 7d.")
    current = max([int(l["until"]) for l in phone_locks(live) if l["pkg"] == pkg] or [0])
    if current >= until:
        raise Refused("Nothing would change: %s is already locked until %s." % (label, when(current, n)))
    text = ("Lock %s on the phone until %s (%s from now). Its website and its Mac and TV versions are blocked "
            "too, as Settings › Lockdown › Lock one app is set. It can't be ended early and breaks don't lift it.") % (label, when(until, n), length(until - n))
    return {"text": text, "commands": [command("lockApp", ms=0, until=until, pkg=pkg)], "kind": "applock", "loosens": False}


def pick(number, items, noun):
    if not items:
        raise Refused("There's no %s to remove." % noun)
    if number is None or not 1 <= number <= len(items):
        raise Refused("Say which %s by its number (1 to %d), as status lists them." % (noun, len(items)))
    return number - 1


def item_plan(live, args, block):
    n = live.now
    devices = [d for d in DEVICES if getattr(args, d)] or list(DEVICES)
    target = "hard" if args.hard else "on" if block else "off"
    chat = args.name.strip().lower() in CHAT_WORDS
    found = [(CHAT_KEY, live.items[CHAT_KEY])] if chat and CHAT_KEY in live.items else [] if chat else find_items(live.items, args.name)
    if len(found) > 1:
        raise Refused("%r matches several: %s. Use the full name." % (args.name, ", ".join(sorted(item_name(v) for _, v in found))))
    if found:
        key, item = found[0]
    elif chat and block:
        key, item = CHAT_KEY, {"k": "app", "n": CHAT_NAME, "p": CHAT_PKG, "m": "", "t": "", "ph": False, "tph": 0, "mc": False,
                               "tmc": 0, "tv": False, "ttv": 0, "hph": False, "hmc": False, "htv": False}
    elif block and re.fullmatch(r"[a-z0-9-]+(\.[a-z0-9-]+)+", args.name.strip().lower()):
        name = args.name.strip().lower()
        key, item = site_key(name), {"k": "site", "n": name, "p": "", "m": "", "t": "", "ph": False, "tph": 0, "mc": False,
                                     "tmc": 0, "tv": False, "ttv": 0, "hph": False, "hmc": False, "htv": False}
    else:
        raise Refused("%r isn't on the block list. Apps are added on the phone; a website can be added by its address." % args.name)
    body = {}
    changes = []
    loosens = False
    for d in devices:
        if not item_can(item, d):
            if getattr(args, d):
                raise Refused("%s can only be blocked on the phone: on the Mac the chat is inside T3 Mod, which lockdown blocks as a whole." % CHAT_NAME
                              if is_chat(item) else "%s can't be blocked on %s." % (item_name(item), DEVICE_NAMES[d]))
            continue
        old = item_state(item, d)
        if old == target or (block and not args.hard and old == "hard"):
            continue
        on_key, at_key, hard_key = ITEM_KEYS[d]
        body[on_key] = target != "off"
        body[hard_key] = target == "hard"
        body[at_key] = n
        loosens = loosens or STATES.index(target) < STATES.index(old)
        changes.append(d)
    if not changes:
        raise Refused("Nothing would change: %s is already like that." % item_name(item))
    if key not in live.items:
        body.update({k: item[k] for k in ("k", "n", "p", "m", "t") })
    names = [DEVICE_NAMES[d] for d in changes]
    where = names[0] if len(names) == 1 else ", ".join(names[:-1]) + " and " + names[-1]
    verb = "Block %s on %s in lockdown%s." % (item_name(item), where, ", even during breaks" if args.hard else "") if block else \
        "Stop blocking %s on %s." % (item_name(item), where)
    return {"text": verb, "commands": [command("blockItem", key=key, item=body)], "kind": "item", "loosens": loosens}


def place_plan(db, live, args):
    import assistant_queue as Q
    on = args.change == "place-add"
    op = "lockdown.places.add" if on else "lockdown.places.remove"
    Q.gate(db, op)
    places = Q.named(db.get("assistant/state/places"))
    if not places:
        raise Refused("The phone hasn't shared its places yet.")
    p = Q.find(places, args.name or "", "place")
    if bool(p.get("lockdown")) == on:
        raise Refused("Nothing would change: %s %s lockdown." % (Q.label(p), "already starts" if on else "doesn't start"))
    text = ("Start lockdown whenever James is at %s." if on else "Stop %s starting lockdown.") % Q.label(p)
    return assistant_plan(op, {"place": p["id"]}, text, expect=p.get("hash"), loosens=not on)


def assistant_plan(op, op_args, text, expect=None, loosens=True, undo_of=None, redo=None):
    a = {"op": op, "args": op_args, "text": text}
    if expect is not None:
        a["expect"] = expect
    if undo_of:
        a["undoOf"] = undo_of
    if redo:
        a["redo"] = redo
    return {"text": text, "commands": [], "assistant": a, "kind": "assistant", "loosens": loosens}


def gate_for(live, plan, state):
    n = live.now
    if not plan["loosens"]:
        return "free", None
    if plan["kind"] == "break":
        c = parse_challenge(live.breaks()["challenge"]) or ("NONE", 0)
        return ("free", None) if c[0] == "NONE" else ("unlock", c)
    why = live.held()
    if why:
        raise Refused(HELD % why)
    return "free", None


def wait_state(state, minutes, now):
    at = int(state.get("waitAt") or 0)
    if at <= 0:
        return "none", 0
    ready = at + minutes * MIN
    if now < ready:
        return "waiting", ready - now
    if now < ready + WAIT_OPEN_MS:
        return "ready", ready + WAIT_OPEN_MS - now
    return "none", 0


def unlock_instructions(live, plan, challenge, state):
    kind, a = challenge
    n = live.now
    phrase = live.rules["phrase"]
    if kind == "NONE":
        return "Needs only James's yes."
    if kind == "NEVER":
        raise Refused("Lockdown is set not to allow this.")
    if kind == "PASSWORD":
        if not live.password_hash:
            plan["challenge"] = ("NONE", 0)
            return "Needs only James's yes (no password is set)."
        return "Needs the lockdown password: ask James for it with a secret card (request_secret, delivery file) and pass that file as --password-file."
    if kind in ("HOLD", "TAPS"):
        wait = effort_seconds(challenge)
        plan["readyAt"] = n + wait * 1000
        return "Needs a %s wait: confirm from %s (open for 10m)." % (secs(wait), when(plan["readyAt"], n))
    if kind == "PHRASE":
        how = "once, exactly" if a == 1 else "%d times, exactly, one per line" % a
        return "Needs James to type this phrase %s:\n  %s\nSave his answer to a file and pass it as --answer-file." % (how, phrase)
    if kind == "RANDOM":
        text = "".join(secrets.choice(RANDOM_ALPHABET) for _ in range(a))
        plan["random"] = text
        shown = " ".join(text[i:i + 5] for i in range(0, len(text), 5))
        return "Needs James to type these %d characters exactly (spaces don't matter):\n  %s\nSave his answer to a file and pass it as --answer-file." % (a, shown)
    if kind == "WAIT":
        st, left = wait_state(state, a, n)
        if st == "ready":
            return "The wait is done: it can be confirmed in the next %s." % length(left)
        if st == "none":
            state["waitAt"] = n
            return "Wait started: confirm from %s (open for 10m)." % when(n + a * MIN, n)
        return "Wait in progress: confirm from %s (open for 10m)." % when(n + left, n)
    raise Refused("Unknown challenge.")


def check_unlock(live, plan, state, args):
    kind, a = tuple(plan["challenge"])
    n = live.now
    if kind == "NONE":
        return
    if kind == "NEVER":
        raise Refused("This isn't allowed while lockdown is on.")
    if kind == "PASSWORD":
        if not args.password_file:
            raise Refused("Needs the lockdown password: pass --password-file.")
        with open(args.password_file, encoding="utf-8") as f:
            pw = f.read().rstrip("\r\n")
        if not live.password_hash or hashlib.sha256(pw.encode()).hexdigest() != live.password_hash:
            raise Refused("Wrong password.")
        return
    if kind in ("HOLD", "TAPS"):
        if n < int(plan.get("readyAt") or 0):
            raise Refused("Not yet: it can be confirmed from %s." % when(plan["readyAt"], n))
        return
    if kind == "WAIT":
        st, left = wait_state(state, a, n)
        if st == "waiting":
            raise Refused("Still waiting: %s left." % length(left))
        if st == "none":
            raise Refused("The wait has run out or wasn't started. Plan the change again to start a new wait.")
        return
    if not args.answer_file:
        raise Refused("Needs James's typed answer: pass --answer-file.")
    with open(args.answer_file, encoding="utf-8") as f:
        answer = f.read()
    if kind == "PHRASE":
        lines = [l.rstrip("\r") for l in answer.split("\n") if l.strip()]
        phrase = live.rules["phrase"]
        if len(lines) < a or any(l.strip() != phrase for l in lines[:a]) or not phrase:
            raise Refused("The phrase doesn't match.")
        return
    if kind == "RANDOM":
        if re.sub(r"\s+", "", answer) != plan.get("random"):
            raise Refused("The characters don't match.")
        return
    raise Refused("Unknown challenge.")


# --- Commands ---

def cmd_status(db, args):
    live = read_live(db)
    if args.json:
        print(json.dumps({"on": live.is_on(), "reason": live.reason_now()[0], "until": live.reason_now()[1],
                          "nextStart": live.next_start(), "rules": {k: v for k, v in live.rules.items() if k != "phrase"},
                          "breakPool": live.raw.get("breakPool"), "updatedAt": live.updated}, indent=1))
        return
    print("\n".join(status_lines(live)))


OFF = "Assistant changes are turned off on the phone (Lockdown › Devices › Assistant)."


def check_switch(live):
    if live.raw.get("assistantOn") is False:
        raise Refused(OFF)


def cmd_plan(db, args):
    live = read_live(db)
    if args.change in ("place-add", "place-remove"):
        plan = place_plan(db, live, args)
    else:
        if args.change == "t3-settings":
            args.t3_current = T3Mod().t3_settings()
        plan = plan_change(live, args)
    offer(live, plan)


def offer(live, plan):
    check_switch(live)
    state = load_state()
    n = live.now
    state["plans"] = {k: v for k, v in state.get("plans", {}).items() if v.get("expires", 0) > n}
    gate, challenge = gate_for(live, plan, state)
    plan["gate"] = gate
    plan["challenge"] = challenge or ("NONE", 0)
    plan["created"] = n
    plan["expires"] = n + PLAN_TTL_MS
    lines = ["Change: " + plan["text"]]
    if gate == "unlock":
        lines.append("This loosens lockdown. " + unlock_instructions(live, plan, tuple(plan["challenge"]), state))
        if plan["challenge"][0] == "WAIT":
            plan["expires"] = n + (plan["challenge"][1] + 10) * MIN + PLAN_TTL_MS
        elif plan["challenge"][0] in ("HOLD", "TAPS"):
            plan["expires"] = plan["readyAt"] + WAIT_OPEN_MS
    else:
        lines.append("Needs only James's yes.")
    pid = secrets.token_hex(3)
    state["plans"][pid] = plan
    save_state(state)
    lines.append("Plan %s. Repeat the change to James word for word; only after he says yes run: confirm %s" % (pid, pid))
    if plan["kind"] == "t3settings":
        lines.append("T3 Mod shares it with the Mac and the phone as soon as it's confirmed. It applies from the next T3 lock; one already running keeps the settings it started with.")
    else:
        lines.append("It reaches the phone the next time he uses it (it checks at most once a minute).")
    print("\n".join(lines))
    return pid


def cmd_confirm(db, args):
    state = load_state()
    plan = state.get("plans", {}).get(args.plan)
    n = now_ms()
    if not plan or plan.get("expires", 0) <= n:
        raise Refused("No such plan, or it has run out. Plan the change again.")
    live = read_live(db)
    check_switch(live)
    gate, challenge = gate_for(live, plan, state)
    if gate == "unlock" and (plan["gate"] != "unlock" or tuple(challenge) != tuple(plan["challenge"])):
        del state["plans"][args.plan]
        save_state(state)
        raise Refused("Lockdown has changed since this was planned, and this is no longer allowed." if challenge[0] == "NEVER" else
                      "Lockdown has changed since this was planned, so it now needs %s. Plan it again." % challenge_text(challenge))
    if plan["gate"] == "unlock":
        check_unlock(live, plan, state, args)
        if tuple(plan["challenge"])[0] == "WAIT":
            state["waitAt"] = 0
    change = None
    if plan.get("assistant"):
        import assistant_queue as Q
        a = plan["assistant"]
        unlocked = {"plan": args.plan, "at": n, "lockdownStamp": int(live.raw.get("lockStamp") or 0)} if plan["loosens"] else None
        change = Q.send(db, Q.Store(), n, a["op"], a["args"], a["text"], expect=a.get("expect"), unlocked=unlocked,
                        undo_of=a.get("undoOf"), plan=args.plan, redo=a.get("redo"))
    for c in plan["commands"]:
        c["at"] = n
        db.call("POST", "mac/commands", c)
    if plan.get("t3patch"):
        saved = T3Mod().patch_t3_settings(plan["t3patch"])
        if not t3_patch_done(saved, plan["t3patch"]):
            raise Refused("T3 Mod didn't keep the change.")
    del state["plans"][args.plan]
    sets = {c["key"]: c["value"] for c in plan["commands"] if c["type"] == "set"}
    state["sent"] = (state.get("sent", []) + [{"plan": args.plan, "ids": [c["id"] for c in plan["commands"]], "at": n,
                                               "text": plan["text"], "change": change, "sets": sets, "t3patch": plan.get("t3patch"),
                                               "locks": [[c["pkg"], c["until"]] for c in plan["commands"] if c["type"] == "lockApp" and c.get("until")]}])[-30:]
    save_state(state)
    print("Sent: %s%s" % (plan["text"], " (change %d)" % change if change else ""))
    if plan.get("t3patch"):
        print("Saved in T3 Mod's shared settings (Mac and phone). The phone is told at once; check with: check %s" % args.plan)
    else:
        print("It takes effect the next time James uses his phone (it checks at most once a minute). Check with: check %s" % args.plan)


def cmd_check(db, args):
    state = load_state()
    sent = [s for s in state.get("sent", []) if not args.plan or s["plan"] == args.plan]
    if not sent:
        raise Refused("Nothing sent%s." % (" under that plan" if args.plan else ""))
    live = read_live(db)
    for s in sent[-5:]:
        print("%s · %s: %s" % (when(s["at"]), s["text"], sent_result(live, s, db)))


def sent_result(live, s, db=None):
    if s.get("t3patch"):
        try:
            server = t3_patch_done(T3Mod().t3_settings(), s["t3patch"])
        except Refused:
            server = None
        phone = t3_patch_done(live.raw.get("t3Settings"), s["t3patch"])
        if server is False:
            return "changed again since in T3 Mod"
        if phone:
            return "saved in T3 Mod; the phone has it"
        return "saved in T3 Mod; the phone hasn't said it has it yet (it's told at once, or as soon as it's online)"
    if s.get("change") and db is not None:
        import assistant_queue as Q
        store = Q.Store()
        entry = store.find(s["change"])
        if entry:
            said = Q.status(db, store, entry, live.now)[1]
            if store.dirty:
                store.save()
            return said
    if s.get("item") and not s["ids"]:
        return "on the shared list"
    if db is not None:
        import assistant_queue as Q
        for i in s["ids"]:
            r = db.get("assistant/results/" + i)
            if isinstance(r, dict) and not r.get("ok"):
                return "refused: " + Q.refusal(r)
    if not all(i in live.applied for i in s["ids"]):
        return "waiting for the phone"
    if live.updated and live.updated < s["at"]:
        return "picked up by the phone"
    for pkg, until in s.get("locks") or []:
        if until <= live.now:
            return "the lock has ended"
        if "phoneLocks" in live.raw and not any(l["pkg"] == pkg and int(l["until"]) >= until - MIN for l in phone_locks(live)):
            return "the phone took it but didn't lock the app: it needs the latest JLauncher, or the app can't be locked"
    raw = live.raw.get("rules") or {}
    current = {"schedules": raw.get("schedules", ""), "triggers": raw.get("triggers", ""), "breaks": live.raw.get("breaks", ""),
               "challenge": live.raw.get("challenge", ""), "phrase": live.raw.get("phrase", "")}
    for key, value in (s.get("sets") or {}).items():
        if key == "breaks":
            same = parse_breaks(current[key]) == parse_breaks(value)
        elif key == "schedules":
            same = parse_schedules(current[key]) == parse_schedules(value)
        elif key == "triggers":
            same = parse_triggers(current[key]) == parse_triggers(value)
        else:
            same = current[key] == value
        if not same:
            return "overridden: the phone kept a newer change of its own"
    return "done on the phone"


def cmd_t3_settings(db, args):
    s = T3Mod().t3_settings()
    if args.json:
        print(json.dumps(s, indent=1))
        return
    lines = t3_settings_lines(s)
    try:
        phone = read_live(db).raw.get("t3Settings")
    except OSError:
        phone = None
    if isinstance(phone, dict) and t3_full(phone) != s:
        lines.append("The phone hasn't said it has the latest of these yet (it's told at once, or as soon as it's online).")
    lines.append("Changes apply from the next T3 lock; one already running keeps the settings it started with.")
    print("\n".join(lines))


def cmd_cancel(db, args):
    state = load_state()
    if state.get("plans", {}).pop(args.plan, None) is None:
        raise Refused("No such plan.")
    save_state(state)
    print("Cancelled.")


def parser():
    p = argparse.ArgumentParser(prog="lockdown.py")
    sub = p.add_subparsers(dest="cmd", required=True)
    s = sub.add_parser("status")
    s.add_argument("--json", action="store_true")
    pl = sub.add_parser("plan")
    psub = pl.add_subparsers(dest="change", required=True)
    st = psub.add_parser("start")
    st.add_argument("--for", dest="length")
    st.add_argument("--until")
    ad = psub.add_parser("add")
    ad.add_argument("length")
    psub.add_parser("end")
    psub.add_parser("break")
    psub.add_parser("end-break")
    sa = psub.add_parser("schedule-add")
    sa.add_argument("--days", default="daily")
    sa.add_argument("--from", dest="start")
    sa.add_argument("--to", dest="end")
    for name in ("schedule-remove", "trigger-remove"):
        r = psub.add_parser(name)
        r.add_argument("number", type=int)
    ta = psub.add_parser("trigger-add")
    ta.add_argument("--after")
    ta.add_argument("--until")
    ch = psub.add_parser("challenge")
    ch.add_argument("value")
    ph = psub.add_parser("phrase")
    ph.add_argument("value")
    br = psub.add_parser("breaks")
    br.add_argument("settings", nargs="+")
    ts = psub.add_parser("t3-settings")
    ts.add_argument("settings", nargs="+")
    t3 = psub.add_parser("t3-lock")
    t3.add_argument("length")
    al = psub.add_parser("app-lock")
    al.add_argument("name")
    al.add_argument("--for", dest="length")
    al.add_argument("--until")
    for name in ("place-add", "place-remove"):
        psub.add_parser(name).add_argument("name")
    for name in ("block", "unblock"):
        b = psub.add_parser(name)
        b.add_argument("name")
        for d in DEVICES:
            b.add_argument("--" + d, action="store_true")
        b.add_argument("--hard", action="store_true") if name == "block" else b.set_defaults(hard=False)
    for name in ("days", "start", "end", "length", "until", "after", "number", "value", "settings", "name", "phone", "mac", "tv", "hard"):
        pl.set_defaults(**{name: None})
    pl.set_defaults(t3_current=None)
    tsr = sub.add_parser("t3-settings")
    tsr.add_argument("--json", action="store_true")
    co = sub.add_parser("confirm")
    co.add_argument("plan")
    co.add_argument("--answer-file")
    co.add_argument("--password-file")
    ck = sub.add_parser("check")
    ck.add_argument("plan", nargs="?")
    ca = sub.add_parser("cancel")
    ca.add_argument("plan")
    return p


def main(argv=None):
    args = parser().parse_args(argv)
    try:
        db = Db()
        {"status": cmd_status, "plan": cmd_plan, "confirm": cmd_confirm, "check": cmd_check, "cancel": cmd_cancel,
         "t3-settings": cmd_t3_settings}[args.cmd](db, args)
    except Refused as e:
        print("Refused: %s" % e)
        return 2
    except OSError as e:
        print("Couldn't reach the lockdown database%s. Try again in a minute." % (" (HTTP %s)" % e.code if hasattr(e, "code") else ""))
        return 3
    return 0


if __name__ == "__main__":
    sys.exit(main())
