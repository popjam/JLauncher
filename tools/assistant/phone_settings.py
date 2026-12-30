import json
import re

import assistant_queue as Q
import lockdown as L

Refused = L.Refused
TRUE = {"on", "yes", "true", "1", "enable", "enabled", "show", "shown"}
FALSE = {"off", "no", "false", "0", "disable", "disabled", "hide", "hidden"}
SHOWN = 12


class Ambiguous(Refused):
    pass


def schema(ctx):
    s = ctx.get("assistant/schema")
    if not isinstance(s, dict) or not s.get("settings"):
        raise Refused("The phone hasn't shared its settings yet: it needs a newer JLauncher build, or hasn't been used since.")
    return [x for x in L.as_list(s.get("settings")) if isinstance(x, dict) and x.get("id")]


def choices(setting):
    out = []
    for c in L.as_list(setting.get("choices")):
        if isinstance(c, dict):
            out.append((c.get("value"), str(c.get("label") if c.get("label") is not None else c.get("value"))))
        else:
            out.append((c, str(c)))
    return out


def shown(setting, value):
    t = setting.get("type")
    if value is None:
        return "not set"
    if t == "bool":
        return "on" if value else "off"
    if t == "choice":
        return next((label for v, label in choices(setting) if v == value), str(value))
    if t == "time" and isinstance(value, (int, float)):
        return L.clock(int(value))
    if t == "color":
        return str(value).capitalize() if value == "auto" else str(value)
    if t == "list":
        labels = dict((str(v), label) for v, label in choices(setting))
        return ", ".join(labels.get(str(v), str(v)) for v in L.as_list(value)) or "none"
    return str(value)


def path(setting):
    page = setting.get("page")
    page = " › ".join(page) if isinstance(page, list) else str(page or "")
    return "%s › %s" % (page, setting.get("label")) if page else str(setting.get("label"))


def tokens(text):
    return [t for t in re.split(r"[^\w]+", str(text).lower()) if t]


def haystack(setting):
    words = tokens(path(setting)) + tokens(setting.get("id"))
    for _, label in choices(setting):
        words += tokens(label)
    return words


def fits(setting, words):
    hay = haystack(setting)
    return all(any(h.startswith(w) for h in hay) for w in words)


def score(setting, words):
    label = tokens(setting.get("label"))
    return (sum(1 for w in words if w in label), sum(1 for w in words if any(l.startswith(w) for l in label)))


def matches(settings, text):
    text = text.strip()
    exact = [s for s in settings if s["id"].lower() == text.lower()]
    if exact:
        return exact
    low = text.lower()
    named = [s for s in settings if str(s.get("label", "")).lower() == low or path(s).lower() == low]
    if len(named) == 1:
        return named
    words = tokens(text)
    if not words:
        return []
    found = [s for s in settings if fits(s, words)]
    found.sort(key=lambda s: score(s, words), reverse=True)
    return found


def pending(ctx, sid):
    waiting = [c for c in (ctx.get("assistant/commands") or {}).values()
               if isinstance(c, dict) and c.get("op") == "setting.set" and (c.get("args") or {}).get("id") == sid]
    return sorted(waiting, key=lambda c: c.get("at") or 0)[-1]["args"].get("value") if waiting else None


def line(ctx, s):
    text = "%s: %s" % (path(s), shown(s, s.get("value")))
    waiting = pending(ctx, s["id"])
    if waiting is not None:
        text += " (%s: %s)" % (Q.WAITING, shown(s, waiting))
    if s.get("phoneOnly"):
        text += " (phone only)"
    return text + "  [%s]" % s["id"]


def details(s):
    t = s.get("type")
    if t == "choice":
        return "Choices: %s." % ", ".join(label for _, label in choices(s))
    if t == "int":
        lo, hi = s.get("min"), s.get("max")
        if lo is not None and hi is not None:
            return "A whole number from %s to %s." % (lo, hi)
        return "A whole number."
    if t == "bool":
        return "On or off."
    if t == "time":
        return "A time of day, like 22:00."
    if t == "color":
        return "A colour: auto, a name like red or teal, or #RRGGBB."
    if t == "list":
        if s.get("choices"):
            return "Any of: %s. Separate several with commas." % ", ".join(label for _, label in choices(s))
        return "A list, separated by commas."
    return "Text."


def one(settings, text):
    found = matches(settings, text)
    if not found:
        raise Refused("No setting fits %r. Try settings find with fewer words." % text)
    if len(found) > 1:
        listed = "\n".join("  %s  [%s]" % (path(s), s["id"]) for s in found[:SHOWN])
        more = "\n  …and %d more" % (len(found) - SHOWN) if len(found) > SHOWN else ""
        raise Ambiguous("%r fits %d settings. Ask James which one, then use its id:\n%s%s" % (text, len(found), listed, more))
    return found[0]


def pick(opts, text):
    low = text.strip().lower()
    hit = [v for v, label in opts if label.lower() == low or str(v).lower() == low]
    if not hit:
        hit = [v for v, label in opts if label.lower().startswith(low)]
    return hit


def convert(s, raw):
    t = s.get("type")
    text = str(raw).strip()
    if t == "bool":
        if text.lower() in TRUE:
            return True
        if text.lower() in FALSE:
            return False
        raise Refused("%s is on or off." % s.get("label"))
    if t == "choice":
        opts = choices(s)
        hit = pick(opts, text)
        if len(hit) != 1:
            raise Refused("%s takes one of: %s." % (s.get("label"), ", ".join(label for _, label in opts)))
        return hit[0]
    if t == "int":
        try:
            v = int(text)
        except ValueError:
            raise Refused("%s takes a whole number." % s.get("label"))
        lo, hi = s.get("min"), s.get("max")
        if (lo is not None and v < lo) or (hi is not None and v > hi):
            raise Refused("%s goes from %s to %s." % (s.get("label"), lo, hi))
        return v
    if t == "number":
        try:
            return float(text)
        except ValueError:
            raise Refused("%s takes a number." % s.get("label"))
    if t == "color":
        if re.fullmatch(r"#?[0-9A-Fa-f]{6}", text):
            return "#" + text.lstrip("#").upper()
        if re.fullmatch(r"[A-Za-z][A-Za-z -]*", text):
            return text.lower()
        raise Refused("%s takes auto, a colour name or #RRGGBB." % s.get("label"))
    if t == "time":
        return L.parse_clock(text)
    if t == "list":
        items = [x.strip() for x in text.split(",") if x.strip()]
        if [x.lower() for x in items] in ([], ["none"]):
            return []
        opts = choices(s)
        if not opts:
            return items
        out = []
        for x in items:
            hit = pick(opts, x)
            if len(hit) != 1:
                raise Refused("%s isn't a choice for %s. It takes any of: %s." % (x, s.get("label"), ", ".join(label for _, label in opts)))
            if hit[0] not in out:
                out.append(hit[0])
        return out
    return text


def loosens(s, old, new):
    rule = s.get("loosens") or "never"
    if rule == "never":
        return False
    if rule in ("on", "off"):
        return bool(new) == (rule == "on") and bool(old) != bool(new)
    try:
        a, b = float(old or 0), float(new or 0)
    except (TypeError, ValueError):
        return True
    if rule == "raise":
        return a > 0 and (b <= 0 or b > a)
    if rule == "lower":
        return b < a
    if rule == "longer":
        return b > a
    return True


def last_changes(ctx, settings):
    ids = {s["id"] for s in settings}
    out = {}
    for e in ctx.store.changes:
        sid = (e.get("args") or {}).get("id")
        if e.get("kind") == "op" and e.get("op") == "setting.set" and sid in ids:
            out[sid] = e
    found = {}
    for sid, e in out.items():
        state, said = Q.status(ctx.db, ctx.store, e, ctx.now_ms())
        found[sid] = {"change": e["n"], "at": e["at"], "value": e["args"].get("value"), "state": state, "says": said}
    if ctx.store.dirty:
        ctx.store.save()
    return found


def exported(ctx):
    settings = schema(ctx)
    raw = ctx.get("assistant/schema")
    phone = ctx.get("phone")
    phone = phone if isinstance(phone, dict) else {}
    changes = last_changes(ctx, settings)
    rows = []
    for s in settings:
        page = s.get("page")
        row = {"id": s["id"], "page": [str(p) for p in L.as_list(page)] if isinstance(page, (list, dict)) else [str(page)] if page else [],
               "label": s.get("label") or s["id"], "type": s.get("type") or "text", "loosens": s.get("loosens") or "never",
               "value": L.as_list(s.get("value")) if s.get("type") == "list" else s.get("value")}
        if s.get("choices"):
            row["choices"] = [{"value": v, "label": label} for v, label in choices(s)]
        for k in ("min", "max", "phoneOnly", "unavailable", "remote"):
            if s.get(k) is not None:
                row[k] = s[k]
        waiting = pending(ctx, s["id"])
        if waiting is not None:
            row["waiting"] = waiting
        if s["id"] in changes:
            row["change"] = changes[s["id"]]
        rows.append(row)
    return {"at": raw.get("at"), "phoneSeenAt": phone.get("updatedAt"), "version": raw.get("versionName"),
            "assistantOn": Q.assistant_on(ctx), "canSet": "setting.set" in L.as_list(raw.get("ops")), "settings": rows}


def cmd(ctx, args):
    if args.what == "json":
        print(json.dumps(exported(ctx), ensure_ascii=False))
        return
    settings = schema(ctx)
    if args.what == "find":
        text = " ".join(args.words)
        found = matches(settings, text)
        if not found:
            print("No setting fits %r." % text)
            return
        for s in found[:40]:
            print(line(ctx, s))
        if len(found) > 40:
            print("…and %d more: add words to narrow it." % (len(found) - 40))
        return
    if args.what == "get":
        s = one(settings, " ".join(args.words))
        print(line(ctx, s))
        print(details(s))
        if s.get("unavailable"):
            print("Can't be changed now: %s" % s["unavailable"])
        if s.get("phoneOnly"):
            print("Only the phone can change it: %s" % (s["phoneOnly"] if isinstance(s["phoneOnly"], str) else "it needs the phone's screen."))
        return
    if len(args.words) < 2:
        raise Refused("Give the setting and the new value: settings set <id or words> <value>.")
    s = one(settings, " ".join(args.words[:-1]))
    if s.get("unavailable"):
        raise Refused("%s can't be changed now: %s" % (path(s), s["unavailable"]))
    if s.get("phoneOnly"):
        raise Refused("%s can only be changed on the phone%s." % (path(s), ": " + s["phoneOnly"] if isinstance(s["phoneOnly"], str) else ""))
    value = convert(s, args.words[-1])
    current = s.get("value")
    waiting = pending(ctx, s["id"])
    if value == (waiting if waiting is not None else current):
        raise Refused("Nothing would change: %s is already %s." % (path(s), shown(s, value)))
    if loosens(s, waiting if waiting is not None else current, value) or loosens(s, current, value):
        why = L.read_live(ctx).held()
        if why:
            raise Refused(L.HELD % why)
    text = "Set %s to %s (was %s)" % (path(s), shown(s, value), shown(s, current))
    n = Q.send(ctx, ctx.store, ctx.now_ms(), "setting.set", {"id": s["id"], "value": value}, text, expect=current)
    print("Change %d: %s. The phone picks it up the next time it's used; changes shows when it has." % (n, text))
