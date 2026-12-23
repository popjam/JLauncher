import datetime as dt
import re

import lockdown as L

Refused = L.Refused
DIRECTIONS = (("in", "Money in"), ("sent", "Money sent"), ("own", "Between James's own accounts (not counted)"))
PAIR_MS = 10 * 60 * 1000
OLD_BUILD = "The phone doesn't share money in and sent yet (it needs a newer JLauncher build, or hasn't been used since)."
CARD = re.compile(r"(?:[•*]+|\b[xX]{2,})\s?\d{2,}|(?<=\bending )\d{2,}|(?<=\bending in )\d{2,}")


def hide_card(text):
    return CARD.sub("••", text)


def dollars(cents):
    return "A${:,.2f}".format(cents / 100)


def twin(move, moves):
    other = {"in": "sent", "sent": "in"}.get(move.get("direction"))
    return any(m.get("direction") == other and m.get("cents") == move.get("cents") and abs(int(m.get("time") or 0) - int(move.get("time") or 0)) <= PAIR_MS
               for m in moves)


def line(m, moves):
    words = [str(m.get("date")), dollars(int(m.get("cents") or 0)), m.get("who") or "", "(%s)" % m["kind"] if m.get("kind") else ""]
    notes = [n for n, on in (("by hand", m.get("manual")), ("corrected", m.get("corrected")), ("same amount the other way within 10 minutes: maybe his own accounts", twin(m, moves))) if on]
    return "  - %s%s [%s]" % (" ".join(w for w in words if w), " · " + ", ".join(notes) if notes else "", m.get("id"))


def cmd(ctx, days):
    s = ctx.get("assistant/state/money")
    if not isinstance(s, dict) or ("moves" not in s and not has_ops(ctx)):
        raise Refused(OLD_BUILD)
    first = (ctx.today - dt.timedelta(days=days - 1)).isoformat()
    recent = lambda key: [m for m in L.as_list(s.get(key)) if isinstance(m, dict) and str(m.get("date")) >= first]
    moves, unknown = recent("moves"), recent("unrecognised")
    out = ["Money in and sent, last %d days, as of %s (card purchases are under spending):" % (days, L.when(int(s["at"]), ctx.now_ms()) if s.get("at") else "unknown")]
    for key, title in DIRECTIONS:
        some = [m for m in moves if m.get("direction") == key]
        out.append("%s: %s" % (title, dollars(sum(int(m.get("cents") or 0) for m in some)) if some else "none"))
        out += [line(m, moves) for m in some]
    out.append("Unrecognised CommBank alerts (not counted): %s" % (len(unknown) or "none"))
    out += ["  - %s %s [%s]" % (m.get("date"), m.get("text") or dollars(int(m.get("cents") or 0)), m.get("id")) for m in unknown]
    print("\n".join(out))


def has_ops(ctx):
    return "money.move.add" in L.as_list(ctx.get("assistant/schema/ops"))
