import os
import sys

import assistant_queue as Q
import home_look as H
import lockdown as L

sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "app-icons"))
import draw as D  # noqa: E402

Refused = L.Refused

OP = "home.app.look"
ROW_OP = "lists.row.icon"
KINDS = {"drawn": "drawn", "picked": "picked", "own": "its own", "letter": "no icon (a letter)"}
WORDS = ("draw", "grid", "colour", "color", "back", "reset")
UNSHARED = "The phone hasn't shared its apps' icons yet (it needs a newer JLauncher build, or hasn't been used since)."

HELP = """Each app's icon (the same one on Home and in the app list)
  apps icons                      the apps whose icon isn't the built-in one: drawn, picked or none, and what's being drawn
  apps icons missing              only the apps with no icon of their own
  apps icon <app> draw [<words>]  draw one now, the words saying what it should look like; again = another one
  apps icon <app> <name>          one of the icons to pick from (home look lists them)
  apps icon <app> grid <file>     11 lines of 11 characters: X for a dot, . for none
  apps icon <app> colour <c> | back | reset
                                  back = the drawing before, or the built-in one; reset = the built-in one
  Pixel or plain text list: settings set apps.style pixel|text. New apps drawn by themselves: settings set apps.autoDraw on|off

A list row's icon (the lists and rows are what lists shows; people is a list too)
  lists icon <list> <row> draw <words>   draw one now from the words; only the words are sent, never the row's name
  lists icon <list> <row> grid <file> | reset"""


def add_parser(apps):
    apps.add_parser("icons").add_argument("which", nargs="?", choices=["missing"])
    apps.add_parser("icon").add_argument("words", nargs="+")


def add_row_parser(lists):
    p = lists.add_parser("icon")
    p.add_argument("list")
    p.add_argument("key")
    p.add_argument("words", nargs="+")


def row_plan(ctx, args, asker=None):
    import areas as A
    people = args.list.strip().lower() in ("people", "list.people")
    if people:
        list_id, rows = A.list_rows(ctx, None, "people")
    else:
        lists = [o for o in L.as_list((A.state(ctx, "lists") or {}).get("lists")) if isinstance(o, dict)]
        list_id = Q.find(lists, args.list, "list").get("id") if lists else args.list
        rows = A.list_rows(ctx, list_id, None)[1]
    key, o = A.pick_row(rows, args.key, "person" if people else "row")
    change = {"list": list_id, "key": key}
    label = Q.label(o) if o else key
    what, value = args.words[0].lower(), " ".join(args.words[1:]).strip()
    if what == "reset" and not value:
        return change, "Icon: %s back to its own" % label
    if what == "grid" and value:
        return dict(change, grid=H.grid(value)), "Icon: %s, a drawing" % label
    if what == "draw":
        if not value:
            raise Refused("Say what the icon should show.")
        Q.gate(ctx, ROW_OP)
        try:
            change["grid"] = D.draw_row(value, asker=asker or D.ask)[0]
        except D.Failed as e:
            raise Refused("Couldn't draw it: %s." % e)
        return change, "Icon: %s drawn (%s)" % (label, value)
    raise Refused("Say what to do: draw <words>, grid <file> or reset.")


def row_cmd(ctx, args, asker=None):
    change, text = row_plan(ctx, args, asker)
    n = Q.send(ctx, ctx.store, ctx.now_ms(), ROW_OP, change, text)
    if change.get("grid"):
        print(change["grid"])
    return n, text


def shared(ctx):
    s = ctx.get("assistant/state/apps")
    icons = s.get("icons") if isinstance(s, dict) else None
    if not isinstance(icons, dict):
        return None
    return [o for o in L.as_list(icons.get("apps")) if isinstance(o, dict)]


def line(o):
    text = "- %s: %s" % (o.get("label") or o.get("package"), KINDS.get(o.get("icon"), o.get("icon")))
    if o.get("picked"):
        text += " (%s)" % o["picked"]
    if o.get("request"):
        text += ", asked for on the phone: %s" % o["request"]
        if o.get("error"):
            text += " (%s)" % o["error"]
    return text


def show(ctx, which):
    icons = shared(ctx)
    if icons is None:
        raise Refused(UNSHARED)
    if which == "missing":
        icons = [o for o in icons if o.get("icon") == "letter"]
    if not icons:
        return "Every app has an icon of its own." if which == "missing" else "Every app has its built-in icon."
    return "\n".join(line(o) for o in icons)


def plan(ctx, words, asker=None):
    import areas as A
    name, rest = split(words, ctx)
    pkg, o = A.resolve(ctx, "apps", None, " ".join(name), "app", False)
    args = {"package": pkg}
    if o and o.get("user"):
        args["user"] = o["user"]
    label = Q.label(o) if o else pkg
    key, value = rest[0].lower(), " ".join(rest[1:])
    if key in ("back", "reset") and value:
        raise Refused("%s takes nothing else." % key.capitalize())
    if key == "reset":
        return args, "Icon: %s back to its own" % label
    if key == "back":
        return dict(args, back=True), "Icon: %s back to the one before" % label
    if key in ("colour", "color"):
        if not value:
            raise Refused("Give a colour.")
        args["color"] = H.color(ctx, value)
        return args, "Icon: %s colour %s" % (label, args["color"])
    if key == "grid":
        args["grid"] = H.grid(value)
        return args, "Icon: %s, a drawing" % label
    if key == "draw":
        Q.gate(ctx, OP)
        now = next((i for i in shared(ctx) or [] if i.get("package") == pkg and i.get("user") == args.get("user")), {})
        state = {"home": ctx.get("assistant/state/home"), "apps": ctx.get("assistant/state/apps")}
        try:
            args["grid"], args["color"] = D.draw(label, pkg, value, now.get("grid") or D.built_in(pkg), state, asker or D.ask)
        except D.Failed as e:
            raise Refused("Couldn't draw it: %s." % e)
        return args, "Icon: %s drawn%s" % (label, " (%s)" % value if value else "")
    return H.app_look(ctx, name + ["icon"] + rest)[1:]


def split(words, ctx):
    at = next((i for i, w in enumerate(words) if i > 0 and w.lower() in WORDS), None)
    if at is not None:
        return words[:at], words[at:]
    names = [str(x).lower() for x in L.as_list((H.state(ctx) or {}).get("iconNames"))]
    for i in range(1, len(words)):
        if " ".join(words[i:]).lower() in names:
            return words[:i], [" ".join(words[i:])]
    raise Refused("Say what to do: draw [words], an icon's name, grid <file>, colour <c>, back or reset. Names: %s." % ", ".join(names))


def cmd(ctx, args, asker=None):
    if args.what == "icons":
        print(show(ctx, args.which))
        return
    change, text = plan(ctx, args.words, asker)
    n = Q.send(ctx, ctx.store, ctx.now_ms(), OP, change, text)
    if change.get("grid"):
        print(change["grid"])
    return n, text
