import datetime as dt

import assistant_queue as Q
import lockdown as L

Refused = L.Refused
OPS = {
    "workout.edit": "workout edit, workout weight, workout reps",
    "workout.add": "workout add",
    "workout.remove": "workout remove",
    "workout.move": "workout move",
    "workout.done": "workout done",
    "workout.sessionDelete": "workout session-delete",
    "workout.sessionDate": "workout session-date",
    "workout.logDelete": "workout log-delete",
    "workout.workoutAdd": "workout workout-add",
    "workout.workoutRename": "workout workout-rename",
    "workout.workoutRemove": "workout workout-remove",
    "workout.workoutMove": "workout workout-move",
}
UNITS = {"weight": " kg", "reps": "", "time": " s"}
PROGRESS_DAYS = 56
SESSION_DAYS = 60


def add_parsers(sub):
    verbs = sub.add_parser("workout").add_subparsers(dest="what")
    verbs.add_parser("show")
    verbs.add_parser("plan")
    for name in ("weight", "reps", "edit", "add", "remove", "move"):
        p = verbs.add_parser(name)
        p.add_argument("words", nargs="+")
        p.add_argument("--in", dest="workout")
    done = verbs.add_parser("done")
    done.add_argument("words", nargs="*")
    done.add_argument("--date")
    verbs.add_parser("sessions").add_argument("--days", type=int, default=SESSION_DAYS)
    verbs.add_parser("session-delete").add_argument("id")
    moved = verbs.add_parser("session-date")
    moved.add_argument("id")
    moved.add_argument("date")
    progress = verbs.add_parser("progress")
    progress.add_argument("words", nargs="*")
    progress.add_argument("--days", type=int, default=PROGRESS_DAYS)
    verbs.add_parser("log-delete").add_argument("id")
    verbs.add_parser("workout-add").add_argument("words", nargs="+")
    renamed = verbs.add_parser("workout-rename")
    renamed.add_argument("workout")
    renamed.add_argument("words", nargs="+")
    verbs.add_parser("workout-remove").add_argument("words", nargs="+")
    verbs.add_parser("workout-move").add_argument("words", nargs="+")


def ordered(argv):
    words, options = [], []
    left = iter(argv)
    for word in left:
        if word in ("--in", "--date", "--days"):
            options += [word] + [w for w in [next(left, None)] if w is not None]
        else:
            words.append(word)
    return words + options


def rows(node):
    return [x for x in L.as_list(node) if isinstance(x, dict)]


def shared(ctx):
    s = ctx.get("assistant/state/workout")
    if not isinstance(s, dict):
        raise Refused("The phone hasn't shared its workouts yet (it needs a newer JLauncher build, or hasn't been used since).")
    workouts = [dict(w, exercises=rows(w.get("exercises"))) for w in rows(s.get("workouts"))]
    return s, workouts


def today(ctx):
    return dt.datetime.fromtimestamp(ctx.now_ms() / 1000).date()


def day(ctx, text):
    import jlauncher as J
    return J.parse_date(text, today(ctx))


def number(v):
    return ("%.2f" % float(v)).rstrip("0").rstrip(".")


def value_text(measure, v):
    return "none" if v is None else number(v) + UNITS.get(measure, "")


def key(name):
    return str(name or "").strip().lower()


def workout_named(workouts, words):
    return Q.find(workouts, " ".join(words) if isinstance(words, list) else words, "workout")


def exercise_named(workouts, words, within=None):
    wanted = key(" ".join(words))
    if not wanted:
        raise Refused("Say which exercise.")
    pool = [workout_named(workouts, within)] if within else workouts
    every = [(w, e) for w in pool for e in w["exercises"]]
    found = [(w, e) for w, e in every if key(e.get("name")) == wanted or str(e.get("id")) == wanted]
    if not found:
        found = [(w, e) for w, e in every if wanted in key(e.get("name"))]
    names = sorted({e.get("name") for _, e in found})
    if not found:
        raise Refused("%s has no exercise %r. It has: %s." % (pool[0]["name"] if within else "The plan", " ".join(words),
                                                            ", ".join(sorted({e.get("name") for _, e in every})) or "none"))
    if len(names) > 1:
        raise Refused("Several exercises fit: %s. Say which." % ", ".join(names))
    if len(found) > 1:
        raise Refused("%s is in %s. Say which with --in." % (names[0], " and ".join(w["name"] for w, _ in found)))
    return found[0]


def send(ctx, op, args, text):
    n = Q.send(ctx, ctx.store, ctx.now_ms(), op, args, text)
    print("Change %d: %s. The phone picks it up the next time it's used; changes shows when it has." % (n, text))


def exercise_line(e):
    muscles = " (%s)" % e["muscles"] if e.get("muscles") else ""
    return "  %s: %s%s" % (e.get("name"), e.get("text"), muscles)


def age(ctx, s):
    return L.when(int(s["at"]), ctx.now_ms()) if s.get("at") else "unknown"


def show(ctx, every):
    s, workouts = shared(ctx)
    done = sum(1 for w in workouts if w.get("done"))
    lines = ["Workouts on the phone, as of %s: %d of %d done this round." % (age(ctx, s), done, len(workouts))]
    if not every:
        workouts = [w for w in workouts if str(w.get("id")) == str(s.get("current"))]
    for w in workouts:
        current = ", next" if str(w.get("id")) == str(s.get("current")) else ""
        lines.append("%s (%s%s)" % (w["name"], "done" if w.get("done") else "not done", current))
        lines += [exercise_line(e) for e in w["exercises"]] or ["  no exercises"]
    print("\n".join(lines))


def sessions(ctx, days):
    s, _ = shared(ctx)
    since = (today(ctx) - dt.timedelta(days=max(days, 1) - 1)).isoformat()
    found = [x for x in rows(s.get("sessions")) if str(x.get("date")) >= since]
    lines = ["Sessions in the last %d days, as of %s:%s" % (days, age(ctx, s), "" if found else " none")]
    print("\n".join(lines + ["%s: %s %s" % (x.get("id"), x.get("date"), x.get("name")) for x in found]))


def history(s, workout, exercise, until):
    found = [c for c in rows(s.get("changes")) if str(c.get("workout")) == str(workout.get("id")) and key(c.get("exercise")) == key(exercise.get("name"))
             and c.get("measure") == exercise.get("measure") and str(c.get("date")) <= until]
    return sorted(found, key=lambda c: (str(c.get("date")), int(c.get("id"))))


def gain(line, since):
    if not line:
        return None
    before = [c for c in line if str(c.get("date")) < since]
    base = before[-1] if before else line[0]
    amount = round(float(line[-1]["value"]) - float(base["value"]), 2)
    start = float(base["value"])
    return amount, amount / start if start > 0 else 1.0 if amount > 0 else 0.0


def gain_text(measure, amount):
    return "" if not amount else ("+" if amount > 0 else "-") + value_text(measure, abs(amount))


def progress(ctx, words, days):
    s, workouts = shared(ctx)
    until = today(ctx).isoformat()
    since = (today(ctx) - dt.timedelta(days=max(days, 1) - 1)).isoformat()
    if words:
        wanted = key(" ".join(words))
        every = [(w, e) for w in workouts for e in w["exercises"]]
        found = [(w, e) for w, e in every if key(e.get("name")) == wanted] or [(w, e) for w, e in every if wanted in key(e.get("name"))]
        names = sorted({e.get("name") for _, e in found})
        if len(names) != 1:
            raise Refused("Several exercises fit: %s. Say which." % ", ".join(names) if names else "No exercise called %r." % " ".join(words))
        lines = ["%s, last %d days, as of %s:" % (names[0], days, age(ctx, s))]
        for w, e in found:
            line = history(s, w, e, until)
            change = gain(line, since)
            lines.append("%s: %s%s" % (w["name"], e.get("text"), ", %s" % (gain_text(e.get("measure"), change[0]) or "no change") if change else ""))
            lines += ["  %s: %s %s" % (c.get("id"), c.get("date"), value_text(c.get("measure"), c.get("value"))) for c in reversed(line)]
        print("\n".join(lines))
        return
    best = {}
    for w in workouts:
        for e in w["exercises"]:
            change = gain(history(s, w, e, until), since)
            entry = best.setdefault(key(e.get("name")), [e, None])
            if change and (entry[1] is None or change[0] > entry[1][0]):
                entry[1] = change
    count = sum(1 for x in rows(s.get("sessions")) if since <= str(x.get("date")) <= until)
    ordered = sorted(best.values(), key=lambda x: -(x[1][1] if x[1] and x[1][0] else 0))
    lines = ["Last %d days, as of %s: %d sessions." % (days, age(ctx, s), count)]
    lines += ["%s: %s" % (e.get("name"), gain_text(e.get("measure"), c[0] if c else 0) or "no change") for e, c in ordered]
    print("\n".join(lines))


def trailing(words, what, noun="exercise"):
    if len(words) < 2:
        raise Refused("Say the %s, then %s." % (noun, what))
    return words[:-1], words[-1]


def whole(text, what):
    try:
        return int(text)
    except ValueError:
        raise Refused("%s is a whole number." % what)


def pairs(words):
    at = next((i for i, w in enumerate(words) if "=" in w), len(words))
    return words[:at], words[at:]


def changes(given):
    import areas
    return {k: "" if v is None else v for k, v in areas.as_object(given).items()}


def said(values):
    return ", ".join("%s %s" % (k, v if v != "" else "none") for k, v in values.items())


def one(ctx, args):
    _, workouts = shared(ctx)
    what = args.what
    if what in ("weight", "reps"):
        words, raw = trailing(args.words, "the number")
        w, e = exercise_named(workouts, words, args.workout)
        if what == "weight":
            if e.get("measure") != "weight":
                raise Refused("%s is counted in %s, not weight. Use workout reps." % (e.get("name"), "seconds" if e.get("measure") == "time" else "reps"))
            text = raw.lower().replace("kg", "")
            try:
                value = "" if text == "none" else float(text)
                if value != "" and value == int(value):
                    value = int(value)
            except (ValueError, OverflowError):
                raise Refused("The weight is a number of kg, or none.")
            wanted = {"weight": value}
        else:
            wanted = {"seconds" if e.get("measure") == "time" else "reps": whole(raw, "The number")}
    elif what == "edit":
        words, given = pairs(args.words)
        wanted = changes(given)
        w, e = exercise_named(workouts, words, args.workout)
    elif what == "add":
        if not args.workout:
            raise Refused("Say which workout with --in.")
        words, given = pairs(args.words)
        name = " ".join(words).strip()
        if not name:
            raise Refused("Say which exercise.")
        w = workout_named(workouts, args.workout)
        values = {"workout": str(w["id"]), "name": name}
        if given:
            values["changes"] = changes(given)
        return send(ctx, "workout.add", values, "%s added to %s%s" % (name, w["name"], " (%s)" % said(values["changes"]) if given else ""))
    elif what == "remove":
        w, e = exercise_named(workouts, args.words, args.workout)
        return send(ctx, "workout.remove", {"workout": str(w["id"]), "exercise": str(e["id"])}, "%s removed from %s" % (e["name"], w["name"]))
    else:
        words, raw = trailing(args.words, "its place")
        w, e = exercise_named(workouts, words, args.workout)
        place = whole(raw, "The place")
        return send(ctx, "workout.move", {"workout": str(w["id"]), "exercise": str(e["id"]), "position": place}, "%s moved to place %d in %s" % (e["name"], place, w["name"]))
    send(ctx, "workout.edit", {"workout": str(w["id"]), "exercise": str(e["id"]), "changes": wanted}, "%s (%s): %s" % (e["name"], w["name"], said(wanted)))


def session(ctx, ident):
    s, _ = shared(ctx)
    found = next((x for x in rows(s.get("sessions")) if str(x.get("id")) == str(ident)), None)
    if not found:
        raise Refused("No session %s. See workout sessions." % ident)
    return found


def cmd(ctx, args):
    what = args.what
    if what in (None, "show", "plan"):
        return show(ctx, what == "plan")
    if what == "sessions":
        return sessions(ctx, args.days)
    if what == "progress":
        return progress(ctx, args.words, args.days)
    if what in ("weight", "reps", "edit", "add", "remove", "move"):
        return one(ctx, args)
    if what == "done":
        s, workouts = shared(ctx)
        values = {}
        name = "The next workout"
        if args.words:
            w = workout_named(workouts, args.words)
            values["workout"], name = str(w["id"]), w["name"]
        else:
            w = next((w for w in workouts if str(w.get("id")) == str(s.get("current"))), None)
            if not w:
                raise Refused("There are no workouts on the phone.")
            values["workout"], name = str(w["id"]), w["name"]
        if args.date:
            values["date"] = day(ctx, args.date).isoformat()
        return send(ctx, "workout.done", values, "%s done%s" % (name, " on %s" % values["date"] if args.date else ""))
    if what in ("session-delete", "session-date"):
        x = session(ctx, args.id)
        name = "%s of %s" % (x.get("name"), x.get("date"))
        if what == "session-delete":
            return send(ctx, "workout.sessionDelete", {"session": str(x["id"])}, "Session %s deleted" % name)
        date = day(ctx, args.date).isoformat()
        return send(ctx, "workout.sessionDate", {"session": str(x["id"]), "date": date}, "Session %s moved to %s" % (name, date))
    if what == "log-delete":
        s, _ = shared(ctx)
        c = next((c for c in rows(s.get("changes")) if str(c.get("id")) == str(args.id)), None)
        if not c:
            raise Refused("No change %s. See workout progress <exercise>." % args.id)
        return send(ctx, "workout.logDelete", {"change": str(c["id"])},
                    "%s change (%s, %s) deleted" % (c.get("exercise"), value_text(c.get("measure"), c.get("value")), c.get("date")))
    if what == "workout-add":
        name = " ".join(args.words).strip()
        return send(ctx, "workout.workoutAdd", {"name": name}, "Workout %s added" % name)
    _, workouts = shared(ctx)
    if what == "workout-rename":
        w = workout_named(workouts, args.workout)
        name = " ".join(args.words).strip()
        return send(ctx, "workout.workoutRename", {"workout": str(w["id"]), "name": name}, "Workout %s renamed to %s" % (w["name"], name))
    if what == "workout-remove":
        w = workout_named(workouts, args.words)
        return send(ctx, "workout.workoutRemove", {"workout": str(w["id"])}, "Workout %s removed" % w["name"])
    words, raw = trailing(args.words, "its place", "workout")
    w = workout_named(workouts, words)
    place = whole(raw, "The place")
    send(ctx, "workout.workoutMove", {"workout": str(w["id"]), "position": place}, "Workout %s moved to place %d" % (w["name"], place))
