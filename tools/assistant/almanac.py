import assistant_queue as Q
import lockdown as L
import phone_actions as P

Refused = L.Refused
OPS = {"almanac.open": "almanac open"}


def add_parsers(sub):
    verbs = sub.add_parser("almanac").add_subparsers(dest="what")
    verbs.add_parser("show").add_argument("who", nargs="+")
    opened = verbs.add_parser("open")
    opened.add_argument("who", nargs="*")
    opened.add_argument("--moods", action="store_true")


def shared(ctx):
    s = ctx.get("assistant/state/almanac")
    if not isinstance(s, dict):
        raise Refused("The phone hasn't shared its Almanac yet (it needs a newer JLauncher build, or hasn't been used since).")
    return s, [c for c in L.as_list(s.get("characters")) if isinstance(c, dict)]


def pick(characters, words):
    who = " ".join(words).strip()
    items = [dict(c, id=c.get("number")) for c in characters]
    return Q.find(items, who.lstrip("#"), "character")


def size(n):
    return "%.1f MB" % (n / 1048576) if n >= 1048576 else "%d KB" % round(n / 1024)


def line(c):
    what = " (%s)" % c["what"] if c.get("what") else ""
    return "%s. %s%s, %s: %s moods, %s sounds%s" % (c.get("number"), c.get("name"), what, c.get("date"), c.get("moods", 0),
                                                   c.get("sounds", 0) or "no", "" if c.get("onPhone") else ", still downloading")


def cmd(ctx, args):
    s, characters = (None, None) if args.what == "open" and not args.who else shared(ctx)
    if args.what == "show":
        print(line(pick(characters, args.who)))
        return
    if args.what == "open":
        if not args.who:
            if args.moods:
                raise Refused("Say whose moods to open.")
            print(P.send(ctx, "almanac.open", {}, "Almanac opened"))
            return
        c = pick(characters, args.who)
        values = {"number": c["number"]}
        if args.moods:
            values["moods"] = True
        print(P.send(ctx, "almanac.open", values, "%s opened in Almanac" % (c["name"] + ("'s moods" if args.moods else ""))))
        return
    when = L.when(int(s["at"]), ctx.now_ms()) if s.get("at") else "unknown"
    print("\n".join(["Almanac on the phone, as of %s: %d characters, %s." % (when, len(characters), size(s.get("bytes", 0)))] + [line(c) for c in characters]))
