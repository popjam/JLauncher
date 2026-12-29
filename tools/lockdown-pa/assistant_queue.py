import datetime as dt
import json
import os
import uuid

import lockdown as L

Refused = L.Refused
DAY = L.DAY
KEEP_MS = 30 * DAY
COMMAND_TTL_MS = DAY
CHANGES = os.path.join(os.environ.get("JL_PA_STATE_DIR") or os.path.expanduser("~/.local/share/jlauncher-pa"), "changes.json")
OPS_FILE = os.path.normpath(os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "..", "app", "src", "main",
                                         "assets", "assistant", "ops.json"))

OFF = "Assistant changes are turned off on the phone (Lockdown › Devices › Assistant)."
OLD_BUILD = "The phone needs a newer JLauncher build for this action."
UNLOCK = "Needs the lockdown unlock first."
CONFLICT = "Not applied: changed on the phone since this was sent."
LOCKDOWN = "Blocked by lockdown on the phone."
DEFENSIVE = "Defensive mode can't be changed while lockdown is on."
TIMED = "Can't change during a timed lockdown (until %s)."
PERMISSION = "Needs the %s permission on the phone."
MISSING = "Not applied: the phone no longer has that."
EXPIRED = "Not done: it reached the phone too late."
INVALID = "The phone couldn't apply it%s."
WAITING = "waiting for the phone"


def load_ops(path=OPS_FILE):
    with open(path, encoding="utf-8") as f:
        o = json.load(f)
    return {x["op"]: x for x in o.get("ops", []) if isinstance(x, dict) and x.get("op")}, o.get("phoneOnly", [])


def new_id():
    return str(uuid.uuid4()).upper()


def clock_at(ms):
    return dt.datetime.fromtimestamp(ms / 1000).strftime("%H:%M")


def refusal(result):
    err = result.get("error")
    if result.get("message") and err != "invalid":
        return str(result["message"])
    if err == "off":
        return OFF
    if err == "lockdown":
        if result.get("reason") == "timed" and result.get("until"):
            return TIMED % clock_at(int(result["until"]))
        if result.get("reason") == "defensive":
            return DEFENSIVE
        return LOCKDOWN
    if err == "unlock":
        return UNLOCK
    if err == "conflict":
        return CONFLICT
    if err == "old-build":
        return OLD_BUILD
    if err == "permission":
        return PERMISSION % (result.get("permission") or "right")
    if err == "expired":
        return EXPIRED
    if err == "missing":
        return MISSING
    if err == "invalid":
        return INVALID % (": %s" % str(result["message"]).rstrip(".") if result.get("message") else "")
    return str(err or "The phone couldn't apply it.")


class Store:
    def __init__(self, path=None):
        self.path = path or CHANGES
        try:
            with open(self.path, encoding="utf-8") as f:
                self.data = json.load(f)
        except Exception:
            self.data = {}
        self.data.setdefault("next", 1)
        self.data.setdefault("changes", [])
        self.dirty = False

    @property
    def changes(self):
        return self.data["changes"]

    def prune(self, now):
        keep = [c for c in self.changes if int(c.get("at") or 0) >= now - KEEP_MS]
        if len(keep) != len(self.changes):
            self.data["changes"] = keep
            self.dirty = True

    def add(self, entry, now):
        entry["n"] = self.data["next"]
        self.data["next"] += 1
        self.changes.append(entry)
        self.prune(now)
        self.save()
        return entry["n"]

    def find(self, n):
        return next((c for c in self.changes if c.get("n") == n), None)

    def save(self):
        os.makedirs(os.path.dirname(self.path), exist_ok=True)
        tmp = self.path + ".tmp"
        with open(os.open(tmp, os.O_WRONLY | os.O_CREAT | os.O_TRUNC, 0o600), "w", encoding="utf-8") as f:
            json.dump(self.data, f)
        os.replace(tmp, self.path)
        self.dirty = False


def assistant_on(db):
    phone = db.get("phone")
    return not (isinstance(phone, dict) and phone.get("assistantOn") is False)


def phone_ops(db):
    ops = db.get("assistant/schema/ops")
    return set(L.as_list(ops)) if ops else set()


def gate(db, op=None):
    if not assistant_on(db):
        raise Refused(OFF)
    if op is not None and op not in phone_ops(db):
        raise Refused(OLD_BUILD)


def send(db, store, now, op, args, text, expect=None, unlocked=None, undo_of=None, plan=None, redo=None, expires_at=None):
    gate(db, op)
    body = {"id": new_id(), "at": now, "op": op, "args": args, "from": "assistant"}
    if expect is not None:
        body["expect"] = expect
    if unlocked:
        body["unlocked"] = unlocked
    if expires_at:
        body["expiresAt"] = expires_at
    answer = db.call("POST", "assistant/commands", body)
    entry = {"kind": "op", "id": body["id"], "at": now, "op": op, "args": args, "text": text}
    if isinstance(answer, dict) and answer.get("name"):
        entry["key"] = answer["name"]
    if expect is not None:
        entry["expect"] = expect
    if expires_at:
        entry["expiresAt"] = expires_at
    if undo_of:
        entry["undoOf"] = undo_of
    if plan:
        entry["plan"] = plan
    if redo:
        entry["redoOf"] = redo
    return store.add(entry, now)


def record(store, now, kind, path, body, text, before=None, after=None, answer=None):
    entry = {"kind": kind, "id": body["id"], "at": now, "path": path, "text": text, "body": body}
    if before is not None:
        entry["before"] = before
    if after is not None:
        entry["after"] = after
    if isinstance(answer, dict) and answer.get("name"):
        entry["key"] = answer["name"]
    return store.add(entry, now)


def post_legacy(db, store, now, kind, path, body, text, before=None, after=None):
    gate(db)
    body = dict(body, **{"from": "assistant"})
    answer = db.call("POST", path, body)
    return record(store, now, kind, path, body, text, before, after, answer)


def queued(db, path, cid):
    return any(isinstance(c, dict) and c.get("id") == cid for c in (db.get(path) or {}).values())


def status(db, store, entry, now):
    if entry.get("cancelled"):
        late = db.get("assistant/results/" + entry["id"]) if entry["kind"] == "op" and entry.get("expiresAt") else None
        if not (isinstance(late, dict) and late.get("ok")):
            return "cancelled", "cancelled before the phone took it"
        entry.pop("cancelled")
        entry["result"] = late
        store.dirty = True
    r = entry.get("result")
    if r is None:
        r = db.get("assistant/results/" + entry["id"])
        if isinstance(r, dict):
            entry["result"] = r
            store.dirty = True
    if entry["kind"] != "op":
        if isinstance(r, dict) and not r.get("ok"):
            return "refused", "refused: " + refusal(r)
        if queued(db, entry["path"], entry["id"]):
            return "waiting", WAITING
        return "done", "picked up by the phone"
    if isinstance(r, dict):
        if r.get("ok"):
            after = r.get("after")
            if isinstance(after, dict) and after.get("confirmed") is False:
                return "done", "given to the phone's clock app (not checked: an earlier alarm is next)"
            return "done", "done on the phone"
        return "refused", "refused: " + refusal(r)
    if queued(db, "assistant/commands", entry["id"]):
        if entry.get("expiresAt"):
            if now > int(entry["expiresAt"]):
                return "stale", "not picked up in time, so the phone won't do it; send it again if it's still wanted"
            return "waiting", WAITING
        if now - int(entry["at"]) > COMMAND_TTL_MS:
            return "stale", "not picked up within a day, so the phone won't do it; send it again if it's still wanted"
        return "waiting", WAITING
    return "gone", "taken by the phone without an answer"


def undone_by(db, store, entry, now):
    for e in store.changes:
        if e.get("undoOf") == entry["n"] and status(db, store, e, now)[0] in ("done", "waiting"):
            return e
    return None


STRICT_OPS = ("lockdown.", "limits.", "pauses.")


def guards(db, entry):
    op = entry.get("op") or ""
    if op.startswith(STRICT_OPS):
        return True
    if op not in ("setting.set", "restore"):
        return False
    if op == "restore":
        return True
    sid = (entry.get("args") or {}).get("id")
    settings = L.as_list(db.get("assistant/schema/settings"))
    return any(isinstance(s, dict) and s.get("id") == sid and (s.get("loosens") or "never") != "never" for s in settings)


def cancel(db, store, entry, now):
    if guards(db, entry):
        why = L.read_live(db).held()
        if why:
            raise Refused(L.HELD % why)
    path = "assistant/commands" if entry["kind"] == "op" else entry["path"]
    key = entry.get("key") or next((k for k, c in (db.get(path) or {}).items() if isinstance(c, dict) and c.get("id") == entry["id"]), None)
    if not key:
        raise Refused("Change %d has already reached the phone." % entry["n"])
    db.call("DELETE", "%s/%s" % (path, key))
    entry["cancelled"] = now
    store.save()


def reverse(entry, ops):
    r = entry.get("result") or {}
    op = entry["op"]
    spec = ops.get(op) or {}
    if spec.get("undo") is False:
        raise Refused("Change %d can't be undone." % entry["n"])
    after = r.get("after")
    expect = after.get("hash") if isinstance(after, dict) and after.get("hash") else after
    if op == "setting.set" and "before" in r:
        return "setting.set", {"id": entry["args"]["id"], "value": r["before"]}, expect
    if r.get("tombstone"):
        return "restore", {"tombstone": r["tombstone"]}, expect
    raise Refused("The phone didn't keep what it was before, so change %d can't be undone." % entry["n"])


def pick(store, which, db, now):
    if which == "last":
        for e in reversed(store.changes):
            if e["kind"] == "checkin" or e.get("cancelled"):
                continue
            st = status(db, store, e, now)[0]
            if st in ("done", "waiting") and not undone_by(db, store, e, now):
                return e
        raise Refused("No change of the assistant's in the last 30 days is left to undo.")
    try:
        n = int(str(which).lstrip("#"))
    except ValueError:
        raise Refused("Say which change by its number from changes, or last.")
    e = store.find(n)
    if not e:
        raise Refused("No change %d in the last 30 days." % n)
    return e


def undo(db, store, which, now, ops, sender=None):
    entry = pick(store, which, db, now)
    st, said = status(db, store, entry, now)
    if st == "waiting":
        cancel(db, store, entry, now)
        return "Cancelled change %d before the phone took it: %s" % (entry["n"], entry["text"])
    if st != "done":
        raise Refused("Change %d didn't happen (%s), so there's nothing to undo." % (entry["n"], said))
    later = undone_by(db, store, entry, now)
    if later:
        raise Refused("Change %d is already undone by change %d." % (entry["n"], later["n"]))
    text = "Undo change %d: %s" % (entry["n"], entry["text"])
    if entry["kind"] == "checkin":
        raise Refused("A check-in can't be undone; change single answers with stats set or stats clear.")
    if entry["kind"] == "journal":
        b = entry["body"]
        body = {"id": new_id(), "date": b["date"], "t": entry.get("before") or "", "b": b["t"], "at": now}
        n = post_legacy(db, store, now, "journal", "mac/journal", body, text)
    elif entry["kind"] == "stats":
        b = entry["body"]
        before = entry.get("before")
        body = {"id": new_id(), "date": b["date"], "stat": b["stat"], "face": -1 if before is None else before, "at": now}
        n = post_legacy(db, store, now, "stats", "mac/stats", body, text, before=b["face"], after=body["face"])
    else:
        op, args, expect = reverse(entry, ops)
        if sender and sender.handles(entry["op"]):
            return sender.send(op, args, text, expect, entry["n"])
        n = send(db, store, now, op, args, text, expect=expect, undo_of=entry["n"])
        return "Sent change %d: %s. The phone picks it up the next time it's used." % (n, text)
    store.find(n)["undoOf"] = entry["n"]
    store.save()
    return "Sent change %d: %s. The phone picks it up the next time it's used." % (n, text)


def lines(db, store, now, days=7):
    out = []
    since = now - days * DAY
    for e in reversed(store.changes):
        if int(e["at"]) < since:
            continue
        st, said = status(db, store, e, now)
        undo = ""
        if e.get("undoOf"):
            undo = " (undoes change %d)" % e["undoOf"]
        if e.get("redoOf"):
            undo += " (change %d again, after the unlock)" % e["redoOf"]
        if st == "refused" and (e.get("result") or {}).get("error") == "unlock":
            said += " To go ahead: unlock %d" % e["n"]
        out.append("%d · %s · %s%s: %s" % (e["n"], L.when(int(e["at"]), now), e["text"], undo, said))
    if store.dirty:
        store.save()
    return out


def named(node, out=None):
    out = [] if out is None else out
    if isinstance(node, dict):
        if (node.get("id") is not None or node.get("package") or node.get("key")) and any(isinstance(node.get(k), str) for k in ("name", "label", "package")):
            out.append(node)
        for v in node.values():
            if isinstance(v, (dict, list)):
                named(v, out)
    elif isinstance(node, list):
        for v in node:
            named(v, out)
    return out


def label(o):
    return o.get("name") or o.get("label") or o.get("package") or str(o.get("id"))


def find(items, words, noun):
    w = str(words).strip().lower()
    if not w:
        raise Refused("Say which %s." % noun)
    keys = ("id", "key", "package", "name", "label")
    exact = [o for o in items if any(str(o.get(k) or "").lower() == w for k in keys if o.get(k) is not None)]
    if not exact:
        exact = [o for o in items if str(o.get("was") or "").lower() == w]
    if not exact:
        exact = [o for o in items if any(w in str(o.get(k) or "").lower() for k in ("name", "label", "package", "was"))]
    unique = []
    for o in exact:
        ident = o.get("id", o.get("key", o.get("package")))
        if not any(o is u or (ident is not None and ident == u.get("id", u.get("key", u.get("package")))) for u in unique):
            unique.append(o)
    if not unique:
        raise Refused("No %s called %r." % (noun, words))
    if len(unique) > 1:
        raise Refused("%r fits more than one %s: %s. Ask James which one." % (
            words, noun, "; ".join("%s (%s)" % (label(o), o.get("id", o.get("key", o.get("package")))) for o in unique[:12])))
    return unique[0]
