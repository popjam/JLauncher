import re

import assistant_queue as Q
import lockdown as L

Refused = L.Refused

OPS = {"home.look.set": "home look", "home.look.reset": "home look reset", "home.app.look": "home look app"}

LAYOUTS = {"faceRight": ("face on the right", "right", "a", "faceright"),
           "faceMiddle": ("face in the middle", "middle", "b", "facemiddle"),
           "classic": ("classic", "old")}
LAYOUT_NAMES = {k: v[0].capitalize() for k, v in LAYOUTS.items()}

PARTS = {"clock": ("clock", "time"), "date": ("date",), "battery": ("battery",), "face": ("face", "drawing", "avatar"),
         "name": ("name",), "screenTime": ("screen time", "screentime", "screen-time", "mood"), "weather": ("weather",),
         "lockdown": ("lockdown",), "money": ("money", "money left")}
PLACES = {"left": ("left",), "middle": ("middle", "center", "centre"), "right": ("right",), "line": ("line", "under the top", "line under the top"),
          "below": ("below", "bottom", "under the apps")}
PLACE_NAMES = {"left": "left", "middle": "middle", "right": "right", "line": "line under the top", "below": "under the apps"}
SHOWS = {"face": "home.drawing", "name": "home.name", "screenTime": "home.screenTime", "weather": "home.weather", "money": "money.leftOnHome"}
APP_KEYS = {"icons": "icons", "icon-size": "iconSize", "icon-colors": "iconColors", "icon-colours": "iconColors", "icon-color": "iconColor",
            "icon-colour": "iconColor", "text-size": "textSize", "text-color": "textColor", "text-colour": "textColor", "tap": "rowTap"}
COLOR_WORDS = ("color", "colour")
PART_KEYS = ("place", "size", "show", "hide") + COLOR_WORDS
APP_WORDS = ("icon", "grid", "count", "reset") + COLOR_WORDS

HELP = """How Home looks
  home look                       the layout, every part, the app list and each app's icon, in words
  home look layout right|middle|classic
  home look <part> [place left|middle|right|line|below] [size 50-200] [colour <c>] [show|hide]
                                  parts: clock, date, battery, face, name, screen time, weather, lockdown, money
  home look order <part> ...      the order of the parts (the ones not named follow)
  home look apps [icons on|off] [icon-size n] [icon-colours own|one] [icon-colour c] [text-size n] [text-colour c]
                 [tap page|open] [counts on|off]
  home look app <app> icon <name> | grid <file> | colour <c> | count on|off | reset
                                  a grid is 11 lines of 11 characters: X for a dot, . for none
  home look reset [<part>]        this layout's start again
  Colours: auto, a name from home look, or #RRGGBB; too faint against the page is refused."""


def add_parser(home):
    home.add_parser("look").add_argument("words", nargs="*")


def state(ctx):
    s = ctx.get("assistant/state/home")
    look = s.get("look") if isinstance(s, dict) else None
    return look if isinstance(look, dict) else None


def match(table, words, noun):
    low = " ".join(words).strip().lower()
    for key, names in table.items():
        if low == key.lower() or low in names:
            return key
    raise Refused("There's no %s called %r. It takes: %s." % (noun, low, ", ".join(names[0] for names in table.values())))


def color(ctx, raw):
    t = str(raw).strip().lower()
    if re.fullmatch(r"#?[0-9a-f]{6}", t):
        return "#" + t.lstrip("#").upper()
    names = [str(x) for x in L.as_list((state(ctx) or {}).get("colorNames"))]
    t = t.replace("-", " ")
    if t != "auto" and names and t not in names:
        raise Refused("There's no colour called %s. Names: auto, %s; or #RRGGBB." % (t, ", ".join(names)))
    return t


def size(raw):
    t = str(raw).strip().rstrip("%")
    if not t.isdigit() or not 50 <= int(t) <= 200:
        raise Refused("A size goes from 50 to 200 (100 = the standard one).")
    return int(t)


def on_off(raw, what):
    t = str(raw).lower()
    if t not in ("on", "off"):
        raise Refused("%s is on or off." % what)
    return t == "on"


def split(words, keys, both=False):
    at = next((i for i, w in enumerate(words) if w.lower() in keys), len(words))
    return words[:at], words[at:]


def pairs(words, keys, bare=()):
    out = []
    i = 0
    while i < len(words):
        key = words[i].lower()
        if key not in keys:
            raise Refused("%r isn't something to set here. It takes: %s." % (words[i], ", ".join(k for k in keys if "color" not in k)))
        i += 1
        if key in bare:
            out.append((key, None))
            continue
        value = []
        while i < len(words) and (not value or words[i].lower() not in keys):
            value.append(words[i])
            i += 1
        if not value:
            raise Refused("Give a value for %s." % key)
        out.append((key, " ".join(value)))
    return out


def part_words(part):
    return PARTS[part][0]


def own_words(key, value):
    return {"place": "place %s" % PLACE_NAMES.get(value, value), "size": "size %s%%" % value}.get(key, "colour %s" % value)


def app_words(key, value):
    if key == "rowTap":
        return "a tap beside a name %s" % ("opens the app" if value == "open" else "turns the page")
    name = {"icons": "icons", "iconSize": "icon size", "iconColors": "icon colours", "iconColor": "icon colour", "textSize": "text size", "textColor": "text colour"}[key]
    if isinstance(value, bool):
        return "%s %s" % (name, "on" if value else "off")
    return "%s %s%s" % (name, value, "%" if key.endswith("Size") else "")


def look_now(ctx):
    look = state(ctx)
    if look and look.get("layout") == "classic":
        raise Refused("Classic doesn't have this. Choose another layout first.")


def show_part(ctx, part, on):
    if part in ("clock", "date"):
        s = {p.get("part"): p.get("shows") for p in L.as_list((state(ctx) or {}).get("parts")) if isinstance(p, dict)}
        if not s:
            raise Refused("The phone hasn't shared how Home looks yet (it needs a newer JLauncher build, or hasn't been used since).")
        clock = on if part == "clock" else bool(s.get("clock"))
        date = on if part == "date" else bool(s.get("date"))
        return "home.clock", "on" if clock and date else "timeOnly" if clock else "dateOnly" if date else "off"
    if part == "battery":
        middle = (state(ctx) or {}).get("layout") == "faceMiddle"
        return "home.battery", ("own" if middle else "date") if on else "off"
    if part == "lockdown":
        return "lockdown.homeWidget", "30" if on else "off"
    return SHOWS[part], on


def current(ctx, sid):
    schema = ctx.get("assistant/schema")
    for s in L.as_list((schema or {}).get("settings")):
        if isinstance(s, dict) and s.get("id") == sid:
            return s.get("value")
    return None


def plan(ctx, words):
    head, rest = words[0].lower(), words[1:]
    if head == "layout":
        layout = match(LAYOUTS, rest, "layout")
        return [("home.look.set", {"layout": layout}, "Home look: %s" % LAYOUT_NAMES[layout])]
    if head == "order":
        look_now(ctx)
        order, i = [], 0
        while i < len(rest):
            two = " ".join(rest[i:i + 2])
            wide = i + 1 < len(rest) and any(two.lower() in names for names in PARTS.values())
            part = match(PARTS, [two] if wide else [rest[i].strip(",")], "part")
            order += [part] if part not in order else []
            i += 2 if wide else 1
        if not order:
            raise Refused("Give the parts in order.")
        return [("home.look.set", {"order": order}, "Home look: order %s" % ", ".join(part_words(p) for p in order))]
    if head == "reset":
        look_now(ctx)
        if not rest:
            return [("home.look.reset", {}, "Home look: everything back to how the layout starts")]
        part = match(PARTS, rest, "part")
        return [("home.look.reset", {"part": part}, "Home look: %s back to its start" % part_words(part))]
    if head == "apps":
        look_now(ctx)
        apps, out = {}, []
        for key, value in pairs(rest, tuple(APP_KEYS) + ("counts",)):
            if key == "counts":
                out.append(("setting.set", {"id": "home.counts", "value": on_off(value, "Counts")}, "Home look: notification counts %s" % value.lower()))
            elif key == "icons":
                apps["icons"] = on_off(value, "Icons")
            elif key.endswith("-size"):
                apps[APP_KEYS[key]] = size(value)
            elif key in ("icon-colors", "icon-colours"):
                apps["iconColors"] = match({"own": ("own",), "one": ("one",)}, [value], "choice")
            elif key == "tap":
                apps["rowTap"] = match({"page": ("page",), "open": ("open",)}, [value], "choice")
            else:
                apps[APP_KEYS[key]] = color(ctx, value)
        if apps:
            text = ", ".join(app_words(k, v) for k, v in apps.items())
            out.insert(0, ("home.look.set", {"apps": apps}, "Home look: app list %s" % text))
        if not out:
            raise Refused("Say what to change: home look apps icons on, text-size 120, …")
        return out
    if head == "app":
        return [app_look(ctx, rest)]
    name, rest = split(words, PART_KEYS)
    part = match(PARTS, name, "part")
    look_now(ctx)
    own, out = {}, []
    for key, value in pairs(rest, PART_KEYS, bare=("show", "hide")):
        if key in ("show", "hide"):
            sid, v = show_part(ctx, part, key == "show")
            out.append(("setting.set", {"id": sid, "value": v}, "Home look: %s %s" % (key, part_words(part))))
        elif key == "place":
            own["place"] = match(PLACES, [value], "place")
        elif key == "size":
            own["size"] = size(value)
        else:
            own["color"] = color(ctx, value)
    if own:
        out.insert(0, ("home.look.set", {"parts": {part: own}}, "Home look: %s %s" % (part_words(part), ", ".join(own_words(k, v) for k, v in own.items()))))
    if not out:
        raise Refused("Say what to change: place, size, colour, show or hide.")
    return out


def app_look(ctx, words):
    import areas as A
    name, rest = split(words, APP_WORDS)
    if not name or not rest:
        raise Refused("Give the app and what to change: icon, grid, colour, count or reset.")
    pkg, o = A.resolve(ctx, "apps", None, " ".join(name), "app", False)
    args = {"package": pkg}
    if o and o.get("user"):
        args["user"] = o["user"]
    label = Q.label(o) if o else pkg
    if [w.lower() for w in rest] == ["reset"]:
        return "home.app.look", args, "Home look: %s back to its own icon" % label
    said = []
    for key, value in pairs(rest, tuple(w for w in APP_WORDS if w != "reset")):
        if key == "icon":
            names = [str(x) for x in L.as_list((state(ctx) or {}).get("iconNames"))]
            if names and value.lower() not in names:
                raise Refused("There's no icon called %s. Names: %s. Or draw one with grid <file>." % (value, ", ".join(names)))
            args["icon"] = value.lower()
            said.append("icon %s" % args["icon"])
        elif key == "grid":
            args["grid"] = grid(value)
            said.append("a drawn icon")
        elif key == "count":
            args["count"] = on_off(value, "Count")
            said.append("count %s" % value.lower())
        else:
            args["color"] = color(ctx, value)
            said.append("colour %s" % args["color"])
    if "icon" in args and "grid" in args:
        raise Refused("Give an icon name or a drawing, not both.")
    return "home.app.look", args, "Home look: %s %s" % (label, ", ".join(said))


def grid(path):
    try:
        with open(path, encoding="utf-8") as f:
            rows = [r.strip() for r in f.read().strip("\n").splitlines()]
    except OSError:
        raise Refused("Can't read the drawing %s." % path)
    if len(rows) != 11 or any(len(r) != 11 or set(r) - set("X.x#") for r in rows) or not set("".join(rows)) - {"."}:
        raise Refused("A drawing is 11 lines of 11 characters: X for a dot, . for none.")
    return "\n".join(re.sub("[x#]", "X", r) for r in rows)


def words_of(look):
    out = ["Layout: %s%s" % (LAYOUT_NAMES.get(look.get("layout"), look.get("layout")), " (changed)" if look.get("changed") else "")]
    if look.get("layout") == "classic":
        return out + ["The parts and app list below belong to the other layouts."]
    return out


def lines(look):
    out = words_of(look)
    for p in L.as_list(look.get("parts")):
        if not isinstance(p, dict):
            continue
        out.append("%s: %s, place %s, size %s%%, colour %s%s" % (p.get("label") or p.get("part"), "shown" if p.get("shows") else "hidden",
                                                              PLACE_NAMES.get(p.get("place"), p.get("place")), p.get("size"), p.get("color"), " (changed)" if p.get("changed") else ""))
    out.append("Battery: %s" % {"date": "with the date", "own": "on its own", "off": "off"}.get(look.get("battery"), look.get("battery")))
    a = look.get("apps") or {}
    out.append("App list: icons %s, icon size %s%%, icon colours %s%s, text size %s%%, text colour %s, a tap beside a name %s" % (
        "on" if a.get("icons") else "off", a.get("iconSize"), a.get("iconColors"), " (%s)" % a.get("iconColor") if a.get("iconColors") == "one" else "",
        a.get("textSize"), a.get("textColor"), "opens the app" if a.get("rowTap") == "open" else "turns the page"))
    out.append("Notification counts: %s. Widget details: %s." % ("on" if look.get("counts") else "off", "on" if look.get("widgetDetails") else "off"))
    icons = [i for i in L.as_list(look.get("appIcons")) if isinstance(i, dict)]
    if icons:
        out.append("App icons:")
        out += ["  - %s: %s, colour %s%s%s" % (i.get("label"), i.get("icon"), i.get("color"), "" if i.get("count", True) else ", no count", " (changed)" if i.get("changed") else "")
                for i in icons]
    out.append("Icon names: %s" % ", ".join(str(x) for x in L.as_list(look.get("iconNames"))))
    out.append("Colour names: auto, %s" % ", ".join(str(x) for x in L.as_list(look.get("colorNames"))))
    return out


def cmd(ctx, words):
    if not words:
        look = state(ctx)
        if not look:
            raise Refused("The phone hasn't shared how Home looks yet (it needs a newer JLauncher build, or hasn't been used since).")
        print("\n".join(lines(look)))
        return
    for op, args, text in plan(ctx, words):
        expect = current(ctx, args["id"]) if op == "setting.set" else None
        n = Q.send(ctx, ctx.store, ctx.now_ms(), op, args, text, expect=expect)
        print("Change %d: %s. The phone picks it up the next time it's used; changes shows when it has." % (n, text))
