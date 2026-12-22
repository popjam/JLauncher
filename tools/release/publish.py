#!/usr/bin/env python3
import argparse
import datetime as dt
import hashlib
import json
import os
import re
import shutil
import subprocess
import sys
import tempfile
import zipfile

SIGNER = "10b0043f"
SIGNER_END = "96bb"
REPO = os.path.abspath(os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", ".."))
OUT_DIR = "/mnt/c/Users/james/.config/t3-mod"
DRIVE_APK = "G:\\My Drive\\JLauncher\\JLauncher-debug.apk"


class Refused(Exception):
    pass


def sha256(path):
    digest = hashlib.sha256()
    with open(path, "rb") as f:
        for part in iter(lambda: f.read(1 << 20), b""):
            digest.update(part)
    return digest.hexdigest()


def build_info(apk):
    try:
        with zipfile.ZipFile(apk) as z:
            return json.loads(z.read("assets/build.json"))
    except KeyError:
        return {}
    except (zipfile.BadZipFile, ValueError):
        raise Refused("That file isn't a readable JLauncher build.")


def sdk_tool(name):
    for root in (os.environ.get("ANDROID_HOME", ""), os.path.expanduser("~/Android/Sdk"), os.path.expanduser("~/Library/Android/sdk")):
        tools = os.path.join(root, "build-tools")
        if root and os.path.isdir(tools):
            for version in sorted(os.listdir(tools), reverse=True):
                path = os.path.join(tools, version, name)
                if os.path.exists(path):
                    return path
    raise Refused("Android's %s tool isn't installed here." % name)


def signers(apk):
    out = subprocess.run([sdk_tool("apksigner"), "verify", "--print-certs", apk], capture_output=True, text=True, stdin=subprocess.DEVNULL)
    if out.returncode:
        raise Refused("The build's signature can't be verified.")
    return re.findall(r"certificate SHA-256 digest: ([0-9a-f]{64})", out.stdout)


def has_push(apk):
    out = subprocess.run([sdk_tool("aapt2"), "dump", "resources", apk], capture_output=True, text=True, errors="replace", stdin=subprocess.DEVNULL)
    if out.returncode:
        raise Refused("The build's resources can't be read.")
    return "string/google_app_id" in out.stdout


def git(*args):
    return subprocess.run(["git", "-C", REPO] + list(args), capture_output=True, text=True, stdin=subprocess.DEVNULL)


def contains(newer, older):
    return git("merge-base", "--is-ancestor", older, newer).returncode == 0


def fetch():
    if git("fetch", "-q", "origin", "master").returncode:
        raise Refused("Couldn't fetch origin/master to check the build's commit.")


def read_json(path):
    try:
        with open(path) as f:
            data = json.load(f)
        return data if isinstance(data, dict) else {}
    except (OSError, ValueError):
        return {}


def check(apk, tested, previous, expected=None, signers=signers, has_push=has_push, contains=contains, fetch=fetch):
    sha = sha256(apk)
    if expected and expected.lower() != sha:
        raise Refused("The file's sha256 is %s, not %s." % (sha, expected))
    certs = signers(apk)
    if not certs or not all(c.startswith(SIGNER) and c.endswith(SIGNER_END) for c in certs):
        raise Refused("The build is signed with another key, so it can't install over the phone's app.")
    if not has_push(apk):
        raise Refused("The build has no push notifications (google_app_id is missing).")
    info = build_info(apk)
    commit = info.get("commit") or ""
    if tested is not None:
        if not tested.strip():
            raise Refused("Say what was checked.")
        if not commit or not info.get("commitAt"):
            raise Refused("The build doesn't say which commit it was made from.")
        if info.get("clean") is not True:
            raise Refused("The build was made with uncommitted changes, so it can't be published as tested.")
        fetch()
        if not contains("origin/master", commit):
            raise Refused("The build's commit %s isn't on origin/master." % commit[:8])
        before = previous.get("commit")
        if before and not contains(commit, before):
            raise Refused("The build leaves out commit %s, which is in the published build." % before[:8])
    return {"sha256": sha, "tested": tested is not None, "checked": (tested or "").strip(), "commit": commit, "commitAt": info.get("commitAt") or None}


def write(apk, record, out_dir):
    target = os.path.join(out_dir, "jlauncher.apk")
    if not (os.path.exists(target) and sha256(target) == record["sha256"]):
        shutil.copyfile(apk, target + ".tmp")
        if sha256(target + ".tmp") != record["sha256"]:
            os.remove(target + ".tmp")
            raise Refused("The copy didn't match the build. Nothing was published.")
        os.replace(target + ".tmp", target)
    side = os.path.join(out_dir, "jlauncher.json")
    with open(side + ".tmp", "w") as f:
        json.dump(record, f, indent=2)
    os.replace(side + ".tmp", side)


def from_drive(folder):
    local = os.path.join(folder, "drive.apk")
    windows = subprocess.run(["wslpath", "-w", local], capture_output=True, text=True, stdin=subprocess.DEVNULL).stdout.strip()
    done = subprocess.run(["powershell.exe", "-NoProfile", "-Command", "Copy-Item -LiteralPath '%s' -Destination '%s' -ErrorAction Stop" % (DRIVE_APK, windows)],
                          capture_output=True, stdin=subprocess.DEVNULL)
    if done.returncode or not os.path.exists(local):
        raise Refused("Couldn't read the build from Google Drive.")
    return local


def main(argv=None, out_dir=None, **checks):
    p = argparse.ArgumentParser(prog="publish.py")
    p.add_argument("apk", nargs="?", help="the phone build; without it, the one on Google Drive")
    how = p.add_mutually_exclusive_group(required=True)
    how.add_argument("--tested", metavar="WHAT", help="what was checked; the phone may install it by itself")
    how.add_argument("--untested", action="store_true", help="the phone installs it only on a tap")
    p.add_argument("--sha256", help="refuse unless the file has this sha256")
    args = p.parse_args(argv)
    out_dir = out_dir or os.environ.get("JL_PUBLISH_DIR") or OUT_DIR
    try:
        with tempfile.TemporaryDirectory() as folder:
            apk = args.apk or from_drive(folder)
            record = check(apk, args.tested, read_json(os.path.join(out_dir, "jlauncher.json")), args.sha256, **checks)
            record["publishedAt"] = dt.datetime.now(dt.timezone.utc).isoformat(timespec="seconds")
            write(apk, record, out_dir)
    except (Refused, OSError) as e:
        print("Not published: %s" % e)
        return 2
    print("Published %s from commit %s as %s." % (record["sha256"], record["commit"][:8] or "unknown", "tested" if record["tested"] else "not tested (installs on a tap)"))
    return 0


if __name__ == "__main__":
    sys.exit(main())
