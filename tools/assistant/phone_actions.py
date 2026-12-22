import datetime as dt
import json
import os
import re
import shlex
import subprocess
import time

import assistant_queue as Q
import lockdown as L

Refused = L.Refused

WAKE = ["node.exe", r"C:\Users\james\t3-mod-win\scripts\mod\assistant.ts", "phone-wake"]
WAKE_TIMEOUT = 20
WAIT_SECONDS = 15
SHORT_MS = 2 * 60_000
SLEEP = time.sleep
DAYS = ["mon", "tue", "wed", "thu", "fri", "sat", "sun"]
GROUPS = {"daily": DAYS, "weekdays": DAYS[:5], "weekends": DAYS[5:]}
MODES = ("normal", "vibrate", "silent")
STREAMS = ("media", "ring", "alarm")
OPS = {
    "alarm.set": "alarm set",
    "timer.set": "timer",
    "sound.mode": "sound",
    "volume.set": "volume",
    "brightness.set": "brightness",
    "torch.set": "torch",
    "dnd.set": "dnd",
}
COMMANDS = ("alarm", "timer", "sound", "volume", "brightness", "torch", "dnd")


def add_parsers(sub):
    alarm = sub.add_parser("alarm").add_subparsers(dest="what", required=True).add_parser("set")
    alarm.add_argument("time", nargs="+")
    alarm.add_argument("--days")
    alarm.add_argument("--label")
    timer = sub.add_parser("timer")
    timer.add_argument("length", nargs="+")
    timer.add_argument("--label")
    sub.add_parser("sound").add_argument("mode", choices=MODES)
    volume = sub.add_parser("volume")
    volume.add_argument("stream", choices=STREAMS)
    volume.add_argument("percent")
    sub.add_parser("brightness").add_argument("percent")
    for name in ("torch", "dnd"):
        sub.add_parser(name).add_argument("state", choices=("on", "off"))


def as_percent(raw):
    t = str(raw).strip().rstrip("%")
    if not t.isdigit() or int(t) > 100:
        raise Refused("Give a percentage from 0 to 100.")
    return int(t)


def as_days(raw):
    words = [w for w in str(raw or "").lower().replace(" ", "").split(",") if w]
    out = []
    for w in words:
        found = GROUPS.get(w) or [d for d in DAYS if d == w[:3]]
        if not found:
            raise Refused("Can't read the days %r: use daily, weekdays, weekends or mon,tue,…" % raw)
        out += found
    return [d for d in DAYS if d in out]


def as_seconds(raw):
    t = str(raw).lower().replace(" ", "")
    m = re.fullmatch(r"(?:(\d+)h)?(?:(\d+)m(?:in)?)?(?:(\d+)s)?", t)
    seconds = sum(int(v) * k for v, k in zip(m.groups(), (3600, 60, 1)) if v) if m else 0
    if not 1 <= seconds <= 86400:
        raise Refused("Give a length up to 24h, like 90s, 10m or 1h30m.")
    return seconds


def length_text(seconds):
    h, rest = divmod(seconds, 3600)
    m, s = divmod(rest, 60)
    return "".join("%d%s" % (v, u) for v, u in ((h, "h"), (m, "m"), (s, "s")) if v)


def next_alarm(now, minute, days):
    for ahead in range(8):
        day = now.date() + dt.timedelta(days=ahead)
        at = dt.datetime.combine(day, dt.time(minute // 60, minute % 60), tzinfo=now.tzinfo)
        if at > now and (not days or DAYS[day.weekday()] in days):
            return int(at.timestamp() * 1000)
    raise Refused("Couldn't work out when that alarm would ring.")


def build(args):
    if args.cmd == "alarm":
        minute = L.parse_clock(" ".join(args.time))
        values = {"time": "%02d:%02d" % divmod(minute, 60)}
        days = as_days(args.days)
        if days:
            values["days"] = days
        if args.label:
            values["label"] = args.label
        text = "Alarm at %s%s%s" % (values["time"], " on %s" % ", ".join(days) if days else "",
                                     " (%s)" % args.label if args.label else "")
        return "alarm.set", values, text
    if args.cmd == "timer":
        values = {"seconds": as_seconds(" ".join(args.length))}
        if args.label:
            values["label"] = args.label
        return "timer.set", values, "Timer for %s%s" % (length_text(values["seconds"]), " (%s)" % args.label if args.label else "")
    if args.cmd == "sound":
        return "sound.mode", {"mode": args.mode}, "Sound: %s" % args.mode
    if args.cmd == "volume":
        percent = as_percent(args.percent)
        return "volume.set", {"stream": args.stream, "percent": percent}, "%s volume: %d%%" % (args.stream.capitalize(), percent)
    if args.cmd == "brightness":
        if args.percent.strip().lower() == "auto":
            return "brightness.set", {"percent": "auto"}, "Brightness: auto"
        percent = as_percent(args.percent)
        return "brightness.set", {"percent": str(percent)}, "Brightness: %d%%" % percent
    on = args.state == "on"
    if args.cmd == "torch":
        return "torch.set", {"on": on}, "Torch %s" % args.state
    return "dnd.set", {"on": on}, "Do Not Disturb %s" % args.state


def expires_at(ctx, op, args):
    if op == "alarm.set":
        return next_alarm(ctx.now, L.parse_clock(args["time"]), args.get("days"))
    return ctx.now_ms() + SHORT_MS


def own_turn(text):
    try:
        said = json.loads(text.strip())
    except ValueError:
        return False
    return isinstance(said, dict) and said.get("allowed") is True and said.get("own") is True


def wake(check, own=False):
    command = shlex.split(os.environ["JL_PHONE_WAKE"]) if os.environ.get("JL_PHONE_WAKE") else list(WAKE)
    env = dict(os.environ)
    shared = [x for x in env.get("WSLENV", "").split(":") if x]
    if not any(x.split("/")[0] == "T3CODE_THREAD_ID" for x in shared):
        env["WSLENV"] = ":".join(shared + ["T3CODE_THREAD_ID"])
    try:
        done = subprocess.run(command + (["--check"] if check else []), capture_output=True, text=True,
                              timeout=WAKE_TIMEOUT, env=env)
    except (OSError, subprocess.TimeoutExpired):
        return False, "Couldn't ask T3 Mod to wake the phone."
    if done.returncode == 0:
        if own and not own_turn(done.stdout or ""):
            return False, "Only a turn James's own message started can answer this."
        return True, ""
    lines = [x.strip() for x in (done.stderr or "").splitlines() if x.strip()]
    return False, lines[-1] if lines else "T3 Mod refused to wake the phone."


def answer(ctx, entry, polls):
    for i in range(polls):
        if i:
            SLEEP(1)
        r = ctx.db.get("assistant/results/" + entry["id"])
        if isinstance(r, dict):
            entry["result"] = r
            ctx.store.save()
            return r
    return None


def report(n, entry, r):
    if not r.get("ok"):
        raise Refused("Change %d: %s" % (n, Q.refusal(r)))
    after = r.get("after")
    after = after if isinstance(after, dict) else {"value": after}
    op = entry["op"]
    if op == "alarm.set":
        if after.get("confirmed") is False:
            return "Change %d: the phone's clock app was given the alarm for %s. An earlier alarm is next, so it couldn't be checked." % (n, after.get("alarm"))
        return "Change %d: done. The alarm is set for %s." % (n, after.get("alarm"))
    if op == "timer.set":
        return "Change %d: done. The phone's clock app took the timer (%s)." % (n, length_text(entry["args"]["seconds"]))
    if op == "volume.set":
        return "Change %d: done. %s volume is %s%%." % (n, entry["args"]["stream"].capitalize(), after.get("value"))
    return "Change %d: done. %s." % (n, entry["text"])


def send(ctx, op, args, text, expect=None, undo_of=None):
    Q.gate(ctx, op)
    ok, reason = wake(True)
    if not ok:
        raise Refused(reason)
    until = expires_at(ctx, op, args)
    n = Q.send(ctx, ctx.store, ctx.now_ms(), op, args, text, expect=expect, undo_of=undo_of, expires_at=until)
    entry = ctx.store.find(n)
    ok, reason = wake(False)
    r = answer(ctx, entry, WAIT_SECONDS + 1) if ok else None
    if r:
        return report(n, entry, r)
    why = reason if not ok else "The phone didn't answer."
    if op == "alarm.set":
        return "Change %d: %s. %s It's still waiting: the alarm is set if the phone is used before %s." % (n, text, why, L.when(until, ctx.now_ms()))
    try:
        Q.cancel(ctx, ctx.store, entry, ctx.now_ms())
    except Refused:
        r = answer(ctx, entry, 1)
        if r:
            return report(n, entry, r)
        raise Refused("Change %d: %s The phone had already taken it, so check changes before saying it happened." % (n, why))
    r = answer(ctx, entry, 1)
    if r:
        entry.pop("cancelled", None)
        ctx.store.save()
        return report(n, entry, r)
    raise Refused("Change %d: %s It was withdrawn; if the phone had already taken it, changes will say so." % (n, why))


def cmd(ctx, args):
    op, values, text = build(args)
    print(send(ctx, op, values, text))
