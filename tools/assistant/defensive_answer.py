import json

import assistant_queue as Q
import defensive as D
import lockdown as L
import phone_actions as P

Refused = L.Refused
OP = "defensive.answer"
WORDS = ("not-now", "tomorrow")
NOW_MS = 10 * L.MIN
NO_PICK = "Give one option id, not-now, tomorrow, or --fix '<json>'."


def add_parser(sub):
    p = sub.add_parser("defensive-answer")
    p.add_argument("id")
    p.add_argument("pick", nargs="?")
    p.add_argument("--fix")


def open_suggestion(ctx, sid, now):
    s = (ctx.db.get("defensive") or {}).get("suggestion")
    if not isinstance(s, dict) or s.get("id") != sid or now >= s.get("expires", 0):
        raise Refused("%s isn't the open suggestion." % sid)
    state = D.load_state()
    if D.take_answers(ctx.db, state):
        D.save_state(state)
    if any(x.get("id") == sid and x.get("answer") for x in state.get("suggestions", [])):
        raise Refused("That suggestion was already answered.")
    return s


def build(ctx, args, s):
    if (args.pick is None) == (args.fix is None):
        raise Refused(NO_PICK)
    if args.fix is not None:
        try:
            fix = json.loads(args.fix)
        except ValueError:
            fix = None
        if not isinstance(fix, dict):
            raise Refused('--fix is one change as JSON, like {"kind": "lockdown", "minutes": 90}.')
        if fix.get("kind") not in [o["fix"]["kind"] for o in s.get("options") or []]:
            raise Refused("It has to be the same kind of change as the suggestion's options.")
        fix = D.check_fix(fix, s.get("habit"), ctx.db.get("usage") or {})
        return {"id": s["id"], "fix": fix}, fix["kind"], "Defensive answer: %s" % json.dumps(fix, sort_keys=True)
    if args.pick in WORDS:
        return {"id": s["id"], "pick": args.pick}, None, "Defensive answer: %s" % args.pick
    for i, o in enumerate(s.get("options") or []):
        if str(o.get("id") or i + 1) == args.pick:
            return {"id": s["id"], "pick": args.pick}, o["fix"]["kind"], "Defensive answer: %s" % o["label"]
    raise Refused(NO_PICK)


def expires_at(ctx, kind, s):
    now = ctx.now_ms()
    hour = D.at_zone(now, D.zone_of(ctx.db.get("usage"))).hour
    at_once = kind in ("lock", "lockdown") or (kind == "overnight" and (hour >= 22 or hour < 9))
    return min(now + NOW_MS, s["expires"]) if at_once else s["expires"]


def cmd(ctx, args):
    Q.gate(ctx, OP)
    s = open_suggestion(ctx, args.id, ctx.now_ms())
    values, kind, text = build(ctx, args, s)
    ok, reason = P.wake(True, own=True)
    if not ok:
        raise Refused(reason)
    until = expires_at(ctx, kind, s)
    n = Q.send(ctx, ctx.store, ctx.now_ms(), OP, values, text, expires_at=until)
    entry = ctx.store.find(n)
    ok, reason = P.wake(False)
    r = P.answer(ctx, entry, P.WAIT_SECONDS + 1) if ok else None
    if not r:
        print("Change %d: waiting. %s It's done only if the phone is used before %s." % (
            n, reason if not ok else "The phone hasn't confirmed yet.", L.when(until, ctx.now_ms())))
        return
    if not r.get("ok"):
        raise Refused("Change %d: %s" % (n, Q.refusal(r)))
    print("Change %d: done on the phone. %s." % (n, (r.get("after") or {}).get("label") or text))
