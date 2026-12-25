import fcntl
import http.client
import json
import os
import socket
import subprocess
import sys
import time
import urllib.request

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, os.path.join(HERE, "..", "lockdown-pa"))
sys.path.insert(0, HERE)
import draw as D  # noqa: E402
import lockdown as L  # noqa: E402

ROOT = "assistant/icons"
LEASE_MS = 5 * 60_000
KEEP_MS = 30 * 86_400_000
A_DAY = 40
KINDS = ("app", "row")
LIFE_S = 6 * 3600
CODE_S = 300


def now_ms():
    return int(time.time() * 1000)


def number(v):
    try:
        return int(v or 0)
    except (TypeError, ValueError, OverflowError):
        return 0


def valid(rid, r):
    return isinstance(r, dict) and bool(r.get("package")) and all(c.isalnum() or c in "-_" for c in rid)


def due(requests, now):
    waiting = [(rid, r) for rid, r in (requests or {}).items() if valid(rid, r) and now - number(r.get("takenAt")) >= LEASE_MS]
    return sorted(waiting, key=lambda x: number(x[1].get("at")))


class Count:
    def __init__(self, folder=None):
        self.path = os.path.join(folder or D.STATE, "count.json")

    def used(self, day):
        try:
            with open(self.path, encoding="utf-8") as f:
                c = json.load(f)
            return c["n"] if c["day"] == day else 0
        except (OSError, ValueError, KeyError):
            return 0

    def add(self, day):
        n = self.used(day) + 1
        os.makedirs(os.path.dirname(self.path), exist_ok=True)
        with open(self.path, "w", encoding="utf-8") as f:
            json.dump({"day": day, "n": n}, f)


def answer(db, rid, body):
    db.call("PUT", "%s/results/%s" % (ROOT, rid), body)
    db.call("DELETE", "%s/requests/%s" % (ROOT, rid))


def one(db, rid, r, count, asker=D.ask):
    if db.get("%s/results/%s" % (ROOT, rid)):
        db.call("DELETE", "%s/requests/%s" % (ROOT, rid))
        return
    if not db.get("%s/requests/%s/package" % (ROOT, rid)):
        return
    kind = r.get("kind") or "app"
    if kind not in KINDS or not isinstance(r.get("label"), str) or not r["label"].strip():
        return answer(db, rid, {"at": now_ms(), "ok": False, "error": "The PC can't draw this yet"})
    db.call("PATCH", "%s/requests/%s" % (ROOT, rid), {"takenAt": now_ms()})
    day = time.strftime("%Y-%m-%d")
    if count.used(day) >= A_DAY:
        return answer(db, rid, {"at": now_ms(), "ok": False, "error": "%d icons drawn today. Try tomorrow." % A_DAY})
    count.add(day)
    try:
        if kind == "row":
            grid, color = D.draw_row(r["label"], r.get("was") or None, asker)
        else:
            state = {"home": db.get("assistant/state/home"), "apps": db.get("assistant/state/apps")}
            grid, color = D.draw(r["label"], r["package"], r.get("words") or "", r.get("was") or None, state, asker)
        body = {"at": now_ms(), "ok": True, "grid": grid}
        if color:
            body["color"] = color
    except D.Failed as e:
        body = {"at": now_ms(), "ok": False, "error": str(e)}
    answer(db, rid, body)


def sweep(db, now):
    for rid, r in (db.get(ROOT + "/results") or {}).items():
        if not isinstance(r, dict) or now - number(r.get("at")) > KEEP_MS:
            db.call("DELETE", "%s/results/%s" % (ROOT, rid))
    for rid, r in (db.get(ROOT + "/requests") or {}).items():
        if not valid(rid, r):
            db.call("DELETE", "%s/requests/%s" % (ROOT, rid))


def machine():
    return os.environ.get("JL_MACHINE_NAME") or socket.gethostname().split(".")[0].capitalize()


def clear(db, count, asker=D.ask):
    done = 0
    while True:
        waiting = due(db.get(ROOT + "/requests"), now_ms())
        if not waiting:
            return done
        one(db, waiting[0][0], waiting[0][1], count, asker)
        done += 1


def head():
    p = subprocess.run(["git", "-C", HERE, "rev-parse", "HEAD"], capture_output=True, text=True)
    return p.stdout.strip()


def refresh():
    top = os.path.abspath(os.path.join(HERE, "..", ".."))
    if os.path.basename(top) != "jl-tools":
        return
    if subprocess.run(["timeout", "20", "git", "-C", top, "fetch", "-q", "origin", "master"], capture_output=True).returncode == 0:
        subprocess.run(["git", "-C", top, "checkout", "-q", "--detach", "FETCH_HEAD"], capture_output=True)


def listen(db, count, until, started):
    req = urllib.request.Request("%s/%s/requests.json" % (db.base, ROOT), headers={"Accept": "text/event-stream"})
    looked = time.time()
    with urllib.request.urlopen(req, timeout=90) as stream:
        event = None
        for raw in stream:
            line = raw.decode("utf-8", "replace").strip()
            if line.startswith("event:"):
                event = line[6:].strip()
            elif line.startswith("data:") and event in ("put", "patch"):
                if line[5:].strip() != "null":
                    clear(db, count)
            elif line.startswith("data:") and event in ("cancel", "auth_revoked"):
                return
            if time.time() > until:
                return
            if time.time() - looked > CODE_S:
                looked = time.time()
                refresh()
                if head() != started:
                    raise SystemExit(0)
                db.call("PUT", ROOT + "/worker", {"name": machine(), "at": now_ms()})
                clear(db, count)


def main():
    os.makedirs(D.STATE, exist_ok=True)
    lock = open(os.path.join(D.STATE, "worker.lock"), "w")
    try:
        fcntl.flock(lock, fcntl.LOCK_EX | fcntl.LOCK_NB)
    except OSError:
        return
    db, count = L.Db(), Count()
    until, started, wait = time.time() + LIFE_S, head(), 5
    if "--once" in sys.argv:
        print("Drawn or answered: %d" % clear(db, count))
        return
    while time.time() < until:
        try:
            db.call("PUT", ROOT + "/worker", {"name": machine(), "at": now_ms()})
            sweep(db, now_ms())
            clear(db, count)
            wait = 5
            listen(db, count, until, started)
        except (OSError, ValueError, http.client.HTTPException) as e:
            print("%s %s" % (time.strftime("%H:%M:%S"), type(e).__name__), flush=True)
            time.sleep(wait)
            wait = min(wait * 2, 300)


if __name__ == "__main__":
    main()
