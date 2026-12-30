import lockdown as L
import phone_actions as P

Refused = L.Refused
OPS = {
    "alarm.set": "alarm set",
    "alarm.edit": "alarm edit",
    "alarm.turn": "alarm on, alarm off",
    "alarm.skip": "alarm skip, alarm unskip",
    "alarm.delete": "alarm delete",
    "alarm.lock": "alarm lock",
}
LISTS = ("tasks", "days")
CHECK_WORDS = {"on": "tap", "true": "tap", "yes": "tap", "false": "off", "no": "off"}
FIELDS = {"steps": "steps", "shakes": "shakes", "sums": "sums"}
CHECKS = {"off": "no check after", "tap": "check after: tap", "steps": "check after: more steps", "still": "check after: lying still"}


def add_parsers(sub):
    verbs = sub.add_parser("alarm").add_subparsers(dest="what")
    verbs.add_parser("show")
    made = verbs.add_parser("set")
    made.add_argument("time", nargs="+")
    made.add_argument("--days")
    made.add_argument("--label")
    edit = verbs.add_parser("edit")
    edit.add_argument("alarm")
    edit.add_argument("changes", nargs="+")
    for name in ("on", "off", "skip", "unskip", "delete"):
        verbs.add_parser(name).add_argument("alarm", nargs="+")
    check = verbs.add_parser("check")
    check.add_argument("alarm", nargs="+")
    lock = verbs.add_parser("lock")
    lock.add_argument("alarm", nargs="+")
    lock.add_argument("--for", dest="length")


def shared(ctx):
    s = ctx.get("assistant/state/alarms")
    if not isinstance(s, dict):
        raise Refused("The phone hasn't shared its alarms yet (it needs a newer JLauncher build, or hasn't been used since).")
    return s, [a for a in L.as_list(s.get("alarms")) if isinstance(a, dict)]


def title(a):
    return "%s (%s)" % (a.get("time"), a["name"]) if a.get("name") else "%s" % a.get("time")


def pick(alarms, words):
    w = (" ".join(words) if isinstance(words, list) else str(words)).strip().lower()
    found = [a for a in alarms if str(a.get("id")).lower() == w or (a.get("name") or "").lower() == w]
    if not found:
        try:
            at = "%02d:%02d" % divmod(L.parse_clock(w), 60)
        except Refused:
            at = None
        found = [a for a in alarms if a.get("time") == at] or [a for a in alarms if w and w in (a.get("name") or "").lower()]
    if len(found) == 1:
        return found[0]
    if not found:
        raise Refused("The phone has no alarm %r. It has: %s." % (w, ", ".join(title(a) for a in alarms) or "none"))
    raise Refused("Several alarms fit: %s. Use one's id." % ", ".join("%s = %s" % (a["id"], line(a)) for a in found))


def days(a):
    names = L.as_list(a.get("days"))
    return next((k for k, v in P.GROUPS.items() if v == names), ",".join(names)) or "once"


def line(a):
    parts = ["%s%s, %s, %s" % (a.get("time"), " (%s)" % a["name"] if a.get("name") else "", days(a), "on" if a.get("on") else "off")]
    if a.get("next"):
        parts.append("next %s%s" % (a["next"], " (skips one)" if a.get("skipsNext") else ""))
    tasks = ["%s %s" % (a.get(t), t) if t in FIELDS else t for t in L.as_list(a.get("tasks"))]
    parts.append("tasks: %s%s" % (", ".join(tasks), ", a surprise each day" if a.get("surprise") else ""))
    parts.append("%s snooze%s of %s min" % (a["snoozes"], "" if a["snoozes"] == 1 else "s", a.get("snoozeMinutes")) if a.get("snoozes") else "no snooze")
    parts.append(CHECKS.get(a.get("check"), str(a.get("check"))))
    parts.append("%s screen" % a.get("screen"))
    if a.get("lockedUntil"):
        parts.append("locked until %s" % a["lockedUntil"])
    return "; ".join(parts)


def changes(pairs):
    import areas
    out = {}
    for k, v in areas.as_object(pairs).items():
        if k in LISTS:
            out[k] = P.as_days(v) if k == "days" and str(v).lower() != "once" else [] if k == "days" else [x.strip() for x in str(v).split(",") if x.strip()]
        elif k == "check":
            out[k] = check_word(v)
        elif k == "time":
            out[k] = "%02d:%02d" % divmod(L.parse_clock(str(v)), 60)
        else:
            out[k] = "" if v is None else v
    return out


def check_word(v):
    word = str(v).strip().lower()
    word = CHECK_WORDS.get(word, word)
    if word not in CHECKS:
        raise Refused("The still-up check is on, off, tap, steps or still.")
    return word


def set_check(ctx, words):
    if len(words) < 2:
        raise Refused("Say which alarm (or all), then on, off, tap, steps or still.")
    word = check_word(words[-1])
    alarms = shared(ctx)[1]
    every = " ".join(words[:-1]).strip().lower() == "all"
    chosen = [a for a in alarms if a.get("check") != word] if every else [pick(alarms, words[:-1])]
    if not chosen:
        return print("Nothing to change: %s." % (CHECKS[word] if alarms else "the phone has no alarms"))
    for a in chosen:
        print(P.send(ctx, "alarm.edit", {"alarm": a["id"], "changes": {"check": word}}, "Alarm %s: %s" % (title(a), CHECKS[word])))


def show(ctx):
    s, alarms = shared(ctx)
    when = L.when(int(s["at"]), ctx.now_ms()) if s.get("at") else "unknown"
    lines = ["Alarms on the phone, as of %s:%s" % (when, "" if alarms else " none")]
    if s.get("ringing"):
        lines.append("One is ringing or being checked now. Only James can stop it, on the phone.")
    print("\n".join(lines + ["%s: %s" % (a.get("id"), line(a)) for a in alarms]))


def cmd(ctx, args):
    what = args.what
    if what in (None, "show"):
        return show(ctx)
    if what == "check":
        return set_check(ctx, args.alarm)
    if what == "set":
        minute = L.parse_clock(" ".join(args.time))
        values = {"time": "%02d:%02d" % divmod(minute, 60)}
        named = P.as_days(args.days)
        if named:
            values["days"] = named
        if args.label:
            values["label"] = args.label
        text = "Alarm at %s%s%s" % (values["time"], " on %s" % ", ".join(named) if named else "", " (%s)" % args.label if args.label else "")
        print(P.send(ctx, "alarm.set", values, text))
        return
    wanted = changes(args.changes) if what == "edit" else None
    a = pick(shared(ctx)[1], args.alarm)
    values = {"alarm": a["id"]}
    name = "Alarm %s" % title(a)
    if what == "edit":
        values["changes"] = wanted
        op, text = "alarm.edit", "%s: %s" % (name, ", ".join("%s %s" % (k, ",".join(v) if isinstance(v, list) else v) for k, v in wanted.items()))
    elif what in ("on", "off"):
        values["on"] = what == "on"
        op, text = "alarm.turn", "%s turned %s" % (name, what)
    elif what in ("skip", "unskip"):
        values["skip"] = what == "skip"
        op, text = "alarm.skip", "%s %s" % (name, "skips its next time" if what == "skip" else "doesn't skip")
    elif what == "delete":
        op, text = "alarm.delete", "%s deleted" % name
    else:
        if args.length:
            values["minutes"] = P.as_seconds(args.length) // 60
        op, text = "alarm.lock", "%s locked%s" % (name, " for %s" % args.length if args.length else " for an hour more")
    print(P.send(ctx, op, values, text))
