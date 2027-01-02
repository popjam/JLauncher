import datetime as dt
import json
import re

import alarms as AM
import almanac as AL
import app_icons as I
import assistant_queue as Q
import home_look as H
import lockdown as L
import money_moves as M
import phone_actions as P
import phone_settings as S
import workout as WK

Refused = L.Refused
TRUE = {"on", "yes", "true", "1", "y"}
FALSE = {"off", "no", "false", "0", "n"}
MAX_LINES = 250

TITLES = {
    "settings": "Settings", "home": "Home", "apps": "Apps", "lists": "Lists and cards", "places": "Places",
    "people": "People", "stats": "Stats", "checkin": "Check-in and supplements", "limits": "App limits and pauses",
    "money": "Money", "alarms": "Alarms", "workout": "Workout", "defensive": "Defensive mode", "projects": "Projects", "journal": "Journal",
    "lockdown": "Lockdown", "clock": "Clock", "voice": "Voice to text", "almanac": "Almanac", "tama": "Tama", "update": "JLauncher update",
}


class Act:
    def __init__(self, op, cmd, verb, pos=(), fixed=None, rest=None, help="", auto=None):
        self.op = op
        self.auto = auto
        self.cmd = cmd
        self.verb = verb
        self.pos = tuple(pos)
        self.fixed = fixed or {}
        self.rest = rest
        self.help = help


ACTS = [
    Act("home.slot.set", "home", "set", ("page", "slot", "package"), help="put an app in a Home slot (--label to name it)"),
    Act("home.slot.rename", "home", "rename", ("page", "slot", "label"), help="rename the app in a Home slot"),
    Act("home.slot.remove", "home", "remove", ("page", "slot"), help="empty a Home slot"),
    Act("home.slot.move", "home", "move", ("page", "slot", "toPage", "toSlot"), help="move a Home app to another slot"),
    Act("home.drawing.place", "drawing", "place", ("x", "y"), help="move the assistant's drawing on Home (x y from 0 to 1, or reset)"),
    Act("home.drawing.mix", "drawing", "mix", ("on",), help="turn the avatar on Home into the last picture mix it showed (on), or back into itself (off)"),
    Act("home.drawing.speak", "drawing", "speak", (), help="have the avatar say a line the next time Home is in front (not at bedtime; in lockdown it uses one earned line)"),
    Act("apps.hide", "apps", "hide", ("package",), help="hide an app from the app list"),
    Act("apps.unhide", "apps", "unhide", ("package",), help="show a hidden app again"),
    Act("apps.rename", "apps", "rename", ("package", "name"), help="give an app another name (no name = its own again)"),
    Act("apps.combine", "apps", "combine", ("shown", "names"), help="count several apps as one in screen time"),
    Act("apps.split", "apps", "split", ("shown",), help="undo a combine"),
    Act("lists.row.hide", "lists", "hide", ("list", "key"), {"hidden": True}, help="hide a row in a list page"),
    Act("lists.row.hide", "lists", "unhide", ("list", "key"), {"hidden": False}, help="show a hidden row again"),
    Act("lists.row.lock", "lists", "lock", ("list", "key", "minutes"), help="lock a row's page for some minutes (none = the usual lock); adds up, no early unlock, no undo"),
    Act("lists.row.rename", "lists", "rename", ("list", "key", "name"), help="give a row another name (no name = its own again)"),
    Act("lists.order.set", "lists", "order", ("list", "keys"), help="set a list's order (rows not named keep their place after)"),
    Act("cards.hide", "cards", "hide", ("page", "card"), {"hidden": True}, help="hide a card on a page"),
    Act("cards.hide", "cards", "unhide", ("page", "card"), {"hidden": False}, help="show a hidden card again"),
    Act("lists.row.hide", "people", "hide", ("key",), {"list": "@people", "hidden": True}, help="hide a person"),
    Act("lists.row.hide", "people", "unhide", ("key",), {"list": "@people", "hidden": False}, help="show a hidden person"),
    Act("lists.row.rename", "people", "rename", ("key", "name"), {"list": "@people"}, help="give a person another name (no name = their own again)"),
    Act("lists.row.rename", "projects", "rename", ("key", "name"), {"list": "@projects"}, help="give a project another name in JLauncher (no name = its own again)"),
    Act("lists.row.hide", "projects", "hide", ("key",), {"list": "@projects", "hidden": True}, help="hide a project from the Projects list"),
    Act("lists.row.hide", "projects", "unhide", ("key",), {"list": "@projects", "hidden": False}, help="show a project again"),
    Act("places.add", "places", "add", ("name",), help="add a place (--lat --lon --range --wifi)"),
    Act("places.edit", "places", "edit", ("place",), rest="changes", help="change a place: name=… colour=… range=… wifi=… tag=…"),
    Act("places.delete", "places", "delete", ("place",), help="delete a place"),
    Act("places.night.set", "places", "night", ("date", "place"), help="say where a night was spent (nowhere = away; no place = clear it)"),
    Act("places.suggestion.dismiss", "places", "dismiss", ("lat", "lon"), help="dismiss a suggested place"),
    Act("places.history.delete", "places", "clear-history", (), help="delete the location history"),
    Act("stats.create", "stats", "create", ("name",), help="make a stat (--question --daily --scale --labels …)"),
    Act("stats.edit", "stats", "edit", ("stat",), rest="changes", help="change a stat: name=… question=… daily=on …"),
    Act("stats.delete", "stats", "delete", ("stat",), help="delete a stat"),
    Act("supplements.add", "supplements", "add", ("name",), help="add a supplement (--amount --unit --schedule)"),
    Act("supplements.edit", "supplements", "edit", ("supplement",), rest="changes", help="change a supplement: name=… amount=…"),
    Act("supplements.delete", "supplements", "delete", ("supplement",), help="delete a supplement"),
    Act("supplements.day.set", "supplements", "taken", ("supplement", "date"), {"taken": True}, help="mark it taken that day"),
    Act("supplements.day.set", "supplements", "not-taken", ("supplement", "date"), {"taken": False}, help="mark it not taken"),
    Act("limits.set", "limits", "set", ("package",), help="set an app's limit (--minutes, --opens, --gentle on|off)"),
    Act("limits.remove", "limits", "remove", ("package",), help="take an app's limit off"),
    Act("pauses.set", "limits", "pause", ("package",), help="pause before opening (--pause on|off, --use-for on|off)"),
    Act("money.icon.set", "money", "icon", ("kind", "name", "icon"), help="set a shop's, category's or project's icon (leave off for default)"),
    Act("money.shop.merge", "money", "merge", ("into", "shops"), help="merge shops into one"),
    Act("money.shop.split", "money", "split", ("shop",), help="undo a shop merge"),
    Act("money.purchase.add", "money", "add", ("cents", "title"), help="add a purchase by hand (--category, --time)"),
    Act("money.move.add", "money", "move-add", ("direction", "cents", "who"), help="add money in, sent or own (between James's accounts) by hand (--kind, --time)"),
    Act("money.move.edit", "money", "move-edit", ("move",), rest="changes", help="correct one, unrecognised alerts included: direction=in|sent|own amount=… who=… kind=…"),
    Act("money.move.delete", "money", "move-delete", ("move",), help="delete money in or sent, or an unrecognised alert"),
    Act("money.purchase.delete", "money", "delete", ("purchase",), help="delete a purchase"),
    Act("money.purchase.essential", "money", "essential", ("purchase",), {"essential": True}, auto="essential", help="mark a purchase essential (auto = back to automatic)"),
    Act("money.purchase.essential", "money", "not-essential", ("purchase",), {"essential": False}, help="mark it not essential"),
    Act("money.group.essential", "money", "group-essential", ("group",), {"essential": True}, auto="essential", help="mark a shop or category essential (auto = back to automatic)"),
    Act("money.group.essential", "money", "group-not-essential", ("group",), {"essential": False}, help="mark it not essential"),
    Act("money.subscription.set", "money", "subscription", ("merchant", "cents", "period"), help="mark a subscription (weekly, fortnightly, monthly, yearly)"),
    Act("money.subscription.remove", "money", "not-subscription", ("merchant",), help="it isn't a subscription"),
    Act("journal.replace", "journal", "replace", ("date",), help="replace a day's whole note (--text or --file)"),
    Act("journal.delete", "journal", "delete", ("date",), help="delete a day's note"),
]

ROUTED = {
    "setting.set": "settings set",
    "restore": "undo",
    "lists.row.icon": "lists icon",
    "defensive.answer": "defensive answer",
    "lockdown.places.add": "lockdown plan place-add",
    "lockdown.places.remove": "lockdown plan place-remove",
    **P.OPS,
    **AM.OPS,
    **WK.OPS,
    **AL.OPS,
    **H.OPS,
}

AREA_CMDS = ["home", "apps", "lists", "cards", "people", "projects", "places", "supplements", "limits", "money", "clock", "voice", "drawing"]
DRAWING_SETTINGS = {"on": "home.drawing", "size": "home.drawingSize", "sign": "home.drawingBadge", "faces": "home.faces", "bubble": "home.bubbleSize", "sky": "home.drawingSky", "glass": "home.drawingGlass",
                    "hot": "home.skyHot", "frosty": "home.skyFrosty", "windy": "home.skyWindy",
                    "scene": "home.scene"}
SCENE_PARTS = {"weather": "home.sceneWeather", "light": "home.sceneLight", "creatures": "home.sceneCreatures", "visits": "home.sceneVisits",
               "money": "home.sceneMoney", "screen": "home.sceneScreen", "lock": "home.sceneLock", "appointments": "home.sceneAppointment",
               "signs": "home.sceneSigns", "walk": "home.sceneWalk", "alarm": "home.sceneAlarm", "phone": "home.scenePhone"}
SCENE_NUMBERS = {"visit-days": "home.sceneVisitDays", "suitcase": "home.sceneAppointmentMinutes", "sleep": "home.sceneSleepMinutes"}
SHOWS = {"home": "home", "apps": "apps", "lists": "lists", "cards": "lists", "people": "people", "projects": "projects",
         "places": "places", "supplements": "checkin", "limits": "limits", "money": "money", "tama": "tama", "defensive": "defensive", "clock": "clock", "voice": "voice"}

RESOLVE = {
    "package": ("apps", None, "app"),
    "place": ("places", None, "place"),
    "stat": ("stats", None, "stat"),
    "supplement": ("checkin", "supplements", "supplement"),
    "purchase": ("money", "purchases", "purchase"),
    "move": ("money", ("moves", "unrecognised"), "money in, sent or alert"),
}


NO_ICON = {"none", "default"}
NOWHERE_WORDS = {"nowhere", "away"}
NOWHERE = -1

DISPLAY = {"package": "app", "cents": "amount", "keys": "rows", "names": "apps", "shown": "name"}


def display(act, name):
    if name == "key":
        return {"@people": "person", "@projects": "project"}.get(act.fixed.get("list"), "row")
    return DISPLAY.get(name, kebab(name))


def kebab(name):
    return re.sub(r"([A-Z])", lambda m: "-" + m.group(1).lower(), name)


def bare(t):
    return str(t).rstrip("?")


def optional(t):
    return str(t).endswith("?")


def add_parsers(subs, ops, cmds):
    for act in ACTS:
        spec = ops.get(act.op)
        if not spec:
            continue
        if act.cmd not in subs:
            subs[act.cmd] = cmds.add_parser(act.cmd).add_subparsers(dest="what")
        p = subs[act.cmd].add_parser(act.verb)
        p.set_defaults(act=act)
        types = spec.get("args") or {}
        for name in act.pos:
            t = types.get(name)
            if t is None:
                continue
            if bare(t) == "list":
                p.add_argument(name, nargs="*" if optional(t) else "+", metavar=display(act, name))
            else:
                p.add_argument(name, nargs="?" if optional(t) or name == "icon" else None, metavar=display(act, name))
        if act.auto:
            p.add_argument("auto", nargs="?", choices=["auto"])
        if act.rest:
            p.add_argument(act.rest, nargs="*")
        for name, t in types.items():
            if name in act.pos or name in act.fixed or name == act.rest:
                continue
            p.add_argument("--" + kebab(name), dest=name)
            if name == "text":
                p.add_argument("--file", dest="file")
    for cmd in AREA_CMDS + ["tama", "phone"]:
        if cmd not in subs:
            subs[cmd] = cmds.add_parser(cmd).add_subparsers(dest="what")
        if cmd != "phone":
            subs[cmd].add_parser("show")
            if cmd == "home":
                H.add_parser(subs[cmd])
            if cmd == "apps":
                I.add_parser(subs[cmd])
            if cmd == "money":
                subs[cmd].add_parser("moves").add_argument("--days", type=int, default=30)
            if cmd in ("lists",):
                I.add_row_parser(subs[cmd])
                subs[cmd].choices["show"].add_argument("list", nargs="?")
    return subs


def reachable(ops):
    out = {}
    for act in ACTS:
        if act.op in ops:
            out.setdefault(act.op, []).append("%s %s" % (act.cmd, act.verb))
    for op, how in ROUTED.items():
        if op in ops:
            out.setdefault(op, []).append(how)
    return out


# --- Values ---

def as_bool(raw, name):
    t = str(raw).strip().lower()
    if t in TRUE:
        return True
    if t in FALSE:
        return False
    raise Refused("%s is on or off." % name)


def as_cents(raw):
    t = str(raw).strip().lower().replace("a$", "").replace("$", "").replace(",", "")
    if t.endswith("c"):
        try:
            return int(t[:-1])
        except ValueError:
            pass
    try:
        return int(round(float(t) * 100))
    except ValueError:
        raise Refused("Can't read the amount %r: write it like 12.50." % raw)


def as_time(raw, now):
    t = str(raw).strip().lower()
    if re.fullmatch(r"\d{12,}", t):
        return int(t)
    parts = t.split()
    from jlauncher import parse_date
    day = now.date()
    minute = now.hour * 60 + now.minute
    for part in parts:
        if re.match(r"^\d{1,2}(:\d{2})?(am|pm)?$", part):
            minute = L.parse_clock(part)
        else:
            day = parse_date(part, now.date())
    at = dt.datetime.combine(day, dt.time(minute // 60, minute % 60), tzinfo=now.tzinfo)
    return int(at.timestamp() * 1000)


def loose(raw):
    t = str(raw).strip()
    if t.lower() in TRUE - {"1", "y"}:
        return True
    if t.lower() in FALSE - {"0", "n"}:
        return False
    if t.lower() in ("none", "null"):
        return None
    try:
        return json.loads(t)
    except ValueError:
        return t


def as_object(raw):
    pairs = raw if isinstance(raw, list) else [raw]
    if len(pairs) == 1 and str(pairs[0]).strip().startswith("{"):
        try:
            return json.loads(pairs[0])
        except ValueError:
            raise Refused("Couldn't read those changes.")
    out = {}
    for pair in pairs:
        if "=" not in str(pair):
            raise Refused("Write changes as name=value, e.g. name=Gym.")
        k, v = str(pair).split("=", 1)
        out[k.strip()] = loose(v)
    if not out:
        raise Refused("Say what to change, as name=value.")
    return out


def plain(t, raw, name):
    b = bare(t)
    if b == "int":
        try:
            return int(raw)
        except (TypeError, ValueError):
            raise Refused("%s is a whole number." % name)
    if b == "number":
        try:
            return float(raw)
        except (TypeError, ValueError):
            raise Refused("%s is a number." % name)
    if b == "bool":
        return as_bool(raw, name)
    if b == "list":
        items = raw if isinstance(raw, list) else [raw]
        out = []
        for x in items:
            out += [loose(y) for y in str(x).split(",") if y.strip()]
        return out
    if b == "object":
        return as_object(raw)
    if b == "any":
        return loose(raw)
    return str(raw)


# --- Names to ids ---

def state(ctx, area):
    s = ctx.get("assistant/state/" + area)
    return s if isinstance(s, dict) else None


def resolve(ctx, area, sub, words, noun, numeric):
    s = state(ctx, area)
    node = {k: s.get(k) for k in sub} if (s and isinstance(sub, tuple)) else s.get(sub, s) if (s and sub) else s
    items = Q.named(node) if node else []
    if not items:
        if numeric:
            if re.fullmatch(r"-?\d+", str(words).strip()):
                return int(words), None
            raise Refused("The phone hasn't shared its %s yet, so give the %s's number." % (TITLES.get(area, area).lower(), noun))
        return str(words).strip(), None
    o = Q.find(items, words, noun)
    value = o.get("package") if area == "apps" and o.get("package") else o.get("id", o.get("key"))
    return value, o


def home_slot(ctx, page, slot):
    s = state(ctx, "home") or {}
    for p in L.as_list(s.get("pages")):
        if not isinstance(p, dict) or str(p.get("page")) != str(page):
            continue
        for o in L.as_list(p.get("apps")):
            if isinstance(o, dict) and str(o.get("slot")) == str(slot):
                return o
    return None


def list_rows(ctx, list_id, fixed_area):
    if fixed_area:
        s = state(ctx, fixed_area) or {}
        return (s.get("list") or fixed_area), Q.named(s)
    s = state(ctx, "lists") or {}
    lists = [o for o in L.as_list(s.get("lists")) if isinstance(o, dict)]
    o = next((x for x in lists if str(x.get("id")) == str(list_id)), None)
    return list_id, Q.named((o or {}).get("rows"))


def pick_row(rows, words, noun):
    if not rows:
        return str(words).strip(), None
    o = Q.find(rows, words, noun)
    return o.get("key", o.get("id")), o


def drawing_place(ctx, args):
    x, y = getattr(args, "x", None), getattr(args, "y", None)
    if y is None and str(x).strip().lower() == "reset":
        return {}, None, "Drawing place: the usual place", "put it back"
    if x is None or y is None:
        raise Refused("Give x and y (0 to 1), or reset.")
    values = {}
    for name, raw in (("x", x), ("y", y)):
        v = plain("number", raw, name)
        if not 0 <= v <= 1:
            raise Refused("x and y go from 0 to 1.")
        values[name] = v
    return values, None, "Drawing place: x %s, y %s" % (values["x"], values["y"]), "move it"


FACE_SIZES = {"small": "70", "medium": "85", "large": "100", "extra large": "125", "xlarge": "125"}


def drawing_size_argv(ctx, argv):
    look = H.state(ctx)
    if len(argv) < 4 or argv[:3] != ["settings", "set", DRAWING_SETTINGS["size"]] or not look or look.get("layout") == "classic":
        return argv
    size = argv[3].strip().lower()
    return ["home", "look", "face", "size", FACE_SIZES.get(size, size)]


def drawing_settings_argv(rest):
    what, value = rest[0], rest[1:]
    if what in ("on", "off"):
        return ["settings", "set", DRAWING_SETTINGS["on"], what]
    if what == "scene" and value:
        words = value[0].split()
        setting = SCENE_PARTS.get(words[0].lower()) or SCENE_NUMBERS.get(words[0].lower())
        if setting:
            return ["settings", "set" if words[1:] else "get", setting] + ([" ".join(words[1:])] if words[1:] else [])
    if what == "sign":
        value = [{"none": "off", "count": "number"}.get(v.lower(), v) for v in value]
    return ["settings", "set" if value else "get", DRAWING_SETTINGS[what]] + value


def move_changes(changes):
    out = {}
    for k, v in changes.items():
        k = k.lower()
        if k in ("amount", "cents"):
            out["cents"] = positive_cents(v)
        elif k == "direction":
            out["direction"] = direction(v)
        elif k in ("who", "kind"):
            out[k] = "" if v is None else str(v)
        else:
            raise Refused("There's no %s to change (direction, amount, who, kind)." % k)
    return out


def direction(raw):
    t = str(raw).strip().lower()
    t = {"received": "in", "out": "sent"}.get(t, t)
    if t not in ("in", "sent", "own"):
        raise Refused("The direction is in, sent or own.")
    return t


def positive_cents(raw):
    cents = as_cents(raw)
    if cents <= 0:
        raise Refused("The amount must be more than zero.")
    return cents


def build(ctx, act, args):
    if act.op == "home.drawing.place":
        return drawing_place(ctx, args)
    spec = ctx.ops[0][act.op]
    types = spec.get("args") or {}
    values = {}
    shown = []
    target = None
    fixed_area = None
    for name, t in types.items():
        if name in act.fixed:
            v = act.fixed[name]
            if name == "list" and str(v).startswith("@"):
                fixed_area = v[1:]
                v, _ = list_rows(ctx, None, fixed_area)
            values[name] = v
            continue
        raw = getattr(args, name, None)
        if name == "text" and raw is None and getattr(args, "file", None):
            with open(args.file, encoding="utf-8") as f:
                raw = f.read()
        if raw is None or raw == []:
            if optional(t) or name == "icon":
                continue
            raise Refused("Give the %s." % display(act, name).replace("-", " "))
        if name == "icon" and str(raw).strip().lower() in NO_ICON:
            shown.append("default icon")
            continue
        if name == "place" and act.op == "places.night.set" and str(raw).strip().lower() in NOWHERE_WORDS:
            values[name] = NOWHERE
            shown.append("nowhere")
            continue
        if name in RESOLVE and not isinstance(raw, list):
            area, sub, noun = RESOLVE[name]
            v, o = resolve(ctx, area, sub, raw, noun, bare(t) == "int")
            if o is not None:
                target = target or o
                if name == "package" and o.get("user") and "user" in types and getattr(args, "user", None) is None:
                    values["user"] = o["user"]
                shown.append("%s %s" % (noun, Q.label(o)))
            else:
                shown.append("%s %s" % (noun, v))
            values[name] = v
        elif name == "list":
            s = state(ctx, "lists") or {}
            lists = [o for o in L.as_list(s.get("lists")) if isinstance(o, dict)]
            if lists:
                o = Q.find(lists, raw, "list")
                values[name] = o.get("id")
                shown.append("list %s" % Q.label(o))
            else:
                values[name] = str(raw)
                shown.append("list %s" % raw)
        elif name in ("key", "keys"):
            _, rows = list_rows(ctx, values.get("list"), fixed_area)
            noun = {"people": "person", "projects": "project"}.get(fixed_area, "row")
            if name == "key":
                v, o = pick_row(rows, raw, noun)
                values[name] = v
                target = target or o
                shown.append("%s %s" % (noun, Q.label(o) if o else v))
            else:
                values[name] = [pick_row(rows, w, noun)[0] for w in raw]
                shown.append("order %s" % ", ".join(raw))
        elif name == "date":
            from jlauncher import parse_date
            values[name] = parse_date(raw, ctx.today).isoformat()
            shown.append(values[name])
        elif name == "direction":
            values[name] = direction(raw)
            shown.append(values[name])
        elif name == "changes" and act.op == "money.move.edit":
            values[name] = move_changes(as_object(raw))
            shown.append(", ".join("amount A$%.2f" % (v / 100) if k == "cents" else "%s %s" % (k, v or "none") for k, v in values[name].items()))
        elif name == "cents":
            values[name] = positive_cents(raw) if act.op == "money.move.add" else as_cents(raw)
            shown.append("A$%.2f" % (values[name] / 100))
        elif name == "time" and bare(t) == "int":
            values[name] = as_time(raw, ctx.now)
            shown.append("at %s" % L.when(values[name], ctx.now_ms()))
        else:
            values[name] = plain(t, raw, kebab(name).replace("-", " "))
            if name != "text":
                shown.append("%s %s" % (kebab(name).replace("-", " "), json.dumps(values[name], ensure_ascii=False) if not isinstance(values[name], str) else values[name]))
    if act.auto and getattr(args, "auto", None) == "auto":
        values[act.auto] = None
        shown.append("auto")
    if act.op.startswith("home.slot."):
        target = home_slot(ctx, values.get("page"), values.get("slot"))
    words = act.help.split(" (")[0] if act.help else act.verb
    text = "%s %s: %s" % (act.cmd.capitalize(), act.verb, ", ".join(shown)) if shown else "%s %s" % (act.cmd.capitalize(), act.verb)
    return values, (target or {}).get("hash"), text, words


def run(ctx, args):
    act = args.act
    values, expect, text, _ = build(ctx, act, args)
    n = Q.send(ctx, ctx.store, ctx.now_ms(), act.op, values, text, expect=expect)
    print("Change %d: %s. The phone picks it up the next time it's used; changes shows when it has." % (n, text))


# --- Reading ---

def scalar(v):
    if isinstance(v, bool):
        return "on" if v else "off"
    if isinstance(v, float):
        return ("%.4f" % v).rstrip("0").rstrip(".")
    return str(v)


def item_line(o):
    name = Q.label(o) if any(o.get(k) for k in ("name", "label", "package")) else None
    parts = []
    for k, v in o.items():
        if k in ("hash", "name", "label") or (k == "id" and name):
            continue
        if isinstance(v, (dict, list)):
            n = len(v)
            if n:
                parts.append("%s: %d" % (k, n))
        elif v not in (None, "", False):
            parts.append("%s %s" % (k, scalar(v)))
    return (name or "") + (" (%s)" % ", ".join(parts) if parts and name else ", ".join(parts))


def walk(node, indent, out):
    pad = "  " * indent
    if isinstance(node, dict):
        for k, v in node.items():
            if k in ("at", "hash", "version") and indent == 0:
                continue
            if isinstance(v, list):
                out.append("%s%s (%d):" % (pad, k, len(v)))
                for x in v:
                    if isinstance(x, dict):
                        out.append("%s  - %s" % (pad, item_line(x)))
                    else:
                        out.append("%s  - %s" % (pad, scalar(x)))
            elif isinstance(v, dict):
                if any(isinstance(x, dict) for x in v.values()) and all(isinstance(x, dict) for x in v.values()):
                    out.append("%s%s:" % (pad, k))
                    for kk, x in v.items():
                        out.append("%s  - %s: %s" % (pad, kk, item_line(x)))
                else:
                    out.append("%s%s:" % (pad, k))
                    walk(v, indent + 1, out)
            else:
                out.append("%s%s: %s" % (pad, k, scalar(v)))
    return out


def home_lines(s):
    out = ["Apps on Home: %s, pages: %s" % (s.get("appsOnHome", "?"), s.get("pageCount", "?"))]
    for p in L.as_list(s.get("pages")):
        if not isinstance(p, dict):
            continue
        for o in L.as_list(p.get("apps")):
            if isinstance(o, dict):
                out.append("Page %s, slot %s: %s" % (p.get("page"), o.get("slot"), "empty" if o.get("empty") else o.get("name") or o.get("package") or "?"))
    look = s.get("look")
    if isinstance(look, dict):
        out += H.words_of(look)[:1]
    d = s.get("drawing")
    if isinstance(d, dict) and (not isinstance(look, dict) or look.get("layout") == "classic"):
        out.append("Drawing place: %s" % place_words(d))
    return out


def place_words(d):
    return "x %s, y %s" % (scalar(d["x"]), scalar(d["y"])) if "x" in d and "y" in d else "the usual place"


def length_words(minutes):
    return "1 hour" if minutes == 60 else "%d hours" % (minutes // 60) if minutes % 60 == 0 else "%d minutes" % minutes


def lockdown_lines(bubble):
    out = []
    lock = bubble.get("lockdown")
    if isinstance(lock, dict):
        if not lock.get("earns"):
            out.append("Lines in lockdown: not limited (assistant.bubbleEarn is off)")
        else:
            rule = "one for each %s off the phone, not at night, and one free each morning" % length_words(lock.get("minutes", 60))
            if lock.get("on") and "left" in lock:
                at = lock.get("nextAt")
                soon = ", the next at %s if the phone is put down now" % dt.datetime.fromtimestamp(at / 1000).strftime("%a %H:%M") if at else ""
                out.append("Lines left in this lockdown: %d%s (%s)" % (lock["left"], soon, rule))
            else:
                out.append("Lines in lockdown: %s; lockdown is off now, so they aren't limited" % rule)
    rest = bubble.get("rest")
    if isinstance(rest, dict):
        out.append("Happier off the phone: %s" % ("one stage for each %s" % length_words(rest.get("minutes", 60)) if rest.get("on") else "off"))
    return out


def show_drawing(ctx):
    lines = []
    try:
        settings = {s["id"]: s for s in S.schema(ctx)}
        lines += [S.line(ctx, settings[i]) for i in [*DRAWING_SETTINGS.values(), *SCENE_PARTS.values(), *SCENE_NUMBERS.values()] if i in settings]
    except Refused as e:
        lines.append(str(e))
    home = state(ctx, "home") or {}
    d = home.get("drawing")
    lines.append("Drawing place: %s" % place_words(d) if isinstance(d, dict) else "The phone hasn't shared the drawing's place yet (it needs a newer JLauncher build).")
    b = home.get("bubble")
    if isinstance(b, dict):
        spoke = b.get("spokeAt")
        lines.append("Speech bubble: %s, %s" % ("a new line is ready" if b.get("ready") else "no new line is ready",
                                               "last spoke %s" % dt.datetime.fromtimestamp(spoke / 1000).strftime("%a %d %b %H:%M") if spoke else "hasn't spoken yet"))
        lines += lockdown_lines(b)
        lines.append("What it says, how often and what holding it does are its settings in T3 Mod (settings, group avatar).")
    m = home.get("mix")
    if isinstance(m, dict):
        if m.get("on") and m.get("until", 0) > ctx.now_ms():
            lines.append("Picture mix: %s until %s (unless replaced)" % (m["on"], dt.datetime.fromtimestamp(m["until"] / 1000).strftime("%H:%M")))
        elif m.get("last"):
            lines.append("Picture mix: off, last was %s" % m["last"])
        else:
            lines.append("Picture mix: none shown yet")
    lines.append("Its pictures are the assistant's faces: add or change them with T3 Mod's assistant tool.")
    print("\n".join(lines))


def show(ctx, area, only=None):
    s = state(ctx, area)
    if s:
        if area == "apps":
            s = {k: v for k, v in s.items() if k != "icons"}
        node = s
        if only:
            lists = [o for o in L.as_list(s.get("lists")) if isinstance(o, dict)]
            node = Q.find(lists, only, "list") if lists else s
        lines = ["%s on the phone, as of %s:" % (TITLES.get(area, area), L.when(int(s["at"]), ctx.now_ms()) if s.get("at") else "unknown")]
        lines += home_lines(node) if area == "home" and not only else walk(node, 0, [])
        if len(lines) > MAX_LINES:
            lines = lines[:MAX_LINES] + ["…%d more lines." % (len(lines) - MAX_LINES)]
        print("\n".join(lines))
        return
    print(fallback(ctx, area))


def fallback(ctx, area):
    import jlauncher as J
    missing = "The phone hasn't shared its %s yet (it needs a newer JLauncher build, or hasn't been used since)." % TITLES.get(area, area).lower()
    try:
        b = J.backup(ctx)
    except Refused:
        return missing
    age = J.as_of(b, ctx).replace("Phone data as of", "From the phone's backup of")
    s = b.get("settings") or {}
    lines = []
    if area == "home":
        for key in sorted(k for k in s if k.startswith("APP_NAME_")):
            m = re.fullmatch(r"APP_NAME_(\d+)(?:_P(\d+))?", key)
            if m and s[key]:
                lines.append("Page %d, slot %s: %s" % (int(m.group(2) or 0) + 1, m.group(1), s[key]))
    elif area == "apps":
        hidden = s.get("HIDDEN_APPS") or []
        lines.append("Hidden apps: %s" % (", ".join(sorted(str(x).split("|")[0] for x in hidden)) or "none"))
    elif area == "limits":
        for key in ("APP_LIMITS", "PAUSED_APPS", "USE_FOR_APPS"):
            if s.get(key):
                lines.append("%s: %s" % ({"APP_LIMITS": "Limits", "PAUSED_APPS": "Pause before opening", "USE_FOR_APPS": "Use for a set time"}[key],
                                         s[key] if isinstance(s[key], str) else ", ".join(map(str, s[key]))))
    elif area == "stats":
        stats = J.defs(ctx)[0] if ctx.get("stats/defs") else []
        lines += ["%s: %s" % (x.name, " / ".join(x.words())) for x in stats]
    elif area == "checkin":
        mood = b.get("mood") or {}
        lines.append("Check-in: %s, at %s" % ("on" if mood.get("promptEnabled") else "off", L.clock(int(mood.get("promptMinutes") or 0))))
    elif area == "places":
        allp = J.extra(b, "places", "all")
        for p in L.as_list(allp) if isinstance(allp, (list, dict)) else []:
            if isinstance(p, dict):
                lines.append("- %s" % item_line(p))
    elif area == "money":
        limit = J.extra(b, "spending", "week_limit")
        if limit:
            lines.append("Weekly limit: A$%.2f" % (int(limit) / 100))
    elif area == "tama":
        t = b.get("tama") or {}
        if t.get("timestamp"):
            lines.append("Tama's last save in the backup: %s" % L.when(int(t["timestamp"]), ctx.now_ms()))
    if not lines:
        return missing
    return "\n".join([missing, age] + lines)


def cmd_area(ctx, args):
    if getattr(args, "act", None):
        return run(ctx, args)
    if args.cmd == "home" and args.what == "look":
        return H.cmd(ctx, args.words)
    if args.cmd == "apps" and args.what in ("icons", "icon"):
        change = I.cmd(ctx, args)
        if change:
            print("Change %d: %s. The phone picks it up the next time it's used; changes shows when it has." % change)
        return
    if args.cmd == "lists" and args.what == "icon":
        print("Change %d: %s. The phone picks it up the next time it's used; changes shows when it has." % I.row_cmd(ctx, args))
        return
    if args.cmd == "phone":
        return cmd_phone(ctx)
    if args.cmd == "money" and args.what == "moves":
        return M.cmd(ctx, args.days)
    if args.cmd == "drawing":
        return show_drawing(ctx)
    show(ctx, SHOWS.get(args.cmd, args.cmd), getattr(args, "list", None))


def cmd_phone(ctx):
    now = ctx.now_ms()
    p = ctx.get("phone") or {}
    lines = []
    if p.get("assistantOn") is False:
        lines.append("Assistant changes are turned off on the phone (Lockdown › Devices › Assistant); reading still works.")
    elif "assistantOn" in p:
        lines.append("Assistant changes are on.")
    if p.get("updatedAt"):
        lines.append("Last lockdown update from the phone: %s." % L.when(int(p["updatedAt"]), now))
    digest = ctx.get("usage/at")
    if isinstance(digest, (int, float)):
        lines.append("Phone use for the evening check: last sent %s." % L.when(int(digest), now))
    schema = ctx.get("assistant/schema") or {}
    ops, _ = ctx.ops
    if schema:
        have = set(L.as_list(schema.get("ops")))
        missing = sorted(set(ops) - have)
        lines.append("Its JLauncher build%s takes %d of the %d assistant actions%s; %d settings." % (
            " (%s)" % schema["versionName"] if schema.get("versionName") else "", len(have & set(ops)), len(ops), (" (not yet: %s)" % ", ".join(missing)) if missing else "", len(L.as_list(schema.get("settings")))))
    else:
        lines.append("Its JLauncher build doesn't share settings or take assistant actions yet (it needs a newer build).")
    states = ctx.get("assistant/state") or {}
    with open(ctx.ops_path, encoding="utf-8") as f:
        listed = json.load(f).get("areas") or list(TITLES)
    areas = [a for a in listed if a not in ("settings", "journal")]
    for area in areas:
        s = states.get(area)
        if isinstance(s, dict) and s:
            counts = ", ".join("%s %d" % (k, len(v)) for k, v in s.items() if isinstance(v, (list, dict)) and k not in ("hash",))
            lines.append("%s: last changed %s%s." % (TITLES.get(area, area), L.when(int(s["at"]), now) if s.get("at") else "(no time)", " (%s)" % counts if counts else ""))
        else:
            lines.append("%s: not shared yet." % TITLES.get(area, area))
    print("\n".join(lines))
