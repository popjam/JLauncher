import datetime as dt
import json
import os

import lockdown as L

PUBLISHED = "/mnt/c/Users/james/.config/t3-mod/jlauncher.json"
LOOKS = {
    "off": "Installing by itself is off.",
    "not-allowed": "Android doesn't allow JLauncher to install apps yet (Install unknown apps).",
    "in-use": "The phone was in use, or hadn't been still long enough.",
    "battery": "The battery was too low.",
    "network": "The connection didn't fit (offline, or not on Wi-Fi).",
    "call": "A call was on.",
    "recording": "Something was recording.",
    "alarm": "An alarm was ringing or due soon.",
    "clock": "A timer or stopwatch was running.",
    "sending": "Something was still being sent.",
    "writing": "Unsent text was on the phone.",
    "unreachable": "The phone couldn't reach T3.",
    "up-to-date": "Nothing newer was published.",
    "untested": "The published build isn't marked as tested, so it waits for a tap.",
    "older": "The published build is older than the phone's, so it waits for a tap.",
    "gave-up": "The published build didn't install by itself, so it waits for a tap.",
    "refused": "Android didn't install it without asking, so it waits for a tap.",
    "damaged": "The download didn't match the published build, so it waits for a tap.",
    "failed": "The download or install failed. The phone tries a few times, then waits for a tap.",
    "installing": "It was installing.",
    "installed": "It installed by itself.",
    "installed-by-tap": "It was installed by hand.",
}


def published(path=None):
    try:
        with open(path or os.environ.get("JL_PUBLISHED") or PUBLISHED) as f:
            data = json.load(f)
        return data if isinstance(data, dict) else None
    except (OSError, ValueError):
        return None


def ms(text):
    try:
        return int(dt.datetime.fromisoformat(text.replace("Z", "+00:00")).timestamp() * 1000)
    except (AttributeError, ValueError):
        return None


def lines(ctx, build=None):
    now = ctx.now_ms()
    out = []
    if not build:
        out.append("Published build: no record of its testing, so it waits for a tap.")
    else:
        at = ms(build.get("publishedAt"))
        out.append("Published build: commit %s%s, %s." % ((build.get("commit") or "unknown")[:8], ", published " + L.when(at, now) if at else "",
                                                       "tested" if build.get("tested") else "not marked as tested, so it waits for a tap"))
    s = ctx.get("assistant/state/update")
    if not isinstance(s, dict):
        return out + ["The phone hasn't shared its build yet (it needs a newer JLauncher build, or hasn't been used since)."]
    commit = s.get("commit") or ""
    same = bool(build and commit and commit == build.get("commit"))
    out.append("Phone's build: commit %s, installed %s%s.%s" % (commit[:8] or "unknown", L.when(int(s["installedAt"]), now) if s.get("installedAt") else "at an unknown time",
                                                                " by itself" if s.get("byItself") else "", " It has the published commit." if same else ""))
    out.append("Installs by itself: %s." % ("on" if s.get("on") else "off"))
    if not s.get("allowed"):
        out.append("Android doesn't allow JLauncher to install apps yet (Install unknown apps).")
    if s.get("lastLook"):
        out.append("Last look, %s: %s" % (L.when(int(s["lastLookAt"]), now) if s.get("lastLookAt") else "unknown time", LOOKS.get(s["lastLook"], s["lastLook"])))
    if s.get("at"):
        out.append("As the phone had it %s." % L.when(int(s["at"]), now))
    return out


def cmd(ctx, args):
    print("\n".join(lines(ctx, published())))
