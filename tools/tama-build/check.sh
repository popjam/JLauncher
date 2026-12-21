#!/bin/bash
# Exit 0: a new APK was built (its path printed last); 3: nothing new; 4: not this machine's job; anything else: failed.
set -uo pipefail
first_dir() { for d in "$@"; do [ -d "$d" ] && { echo "$d"; return; }; done; echo "$1"; }
JL=${JL_DIR:-$(first_dir ~/JLauncher ~/projects/JLauncher)}
TAMA=${TAMA_DIR:-$(first_dir ~/tama ~/projects/tama)}
STATE=~/.cache/tama-build
mkdir -p "$STATE"

role=$(python3 -I - "${T3_STATE_DIR:-}" ~/.t3/userdata /mnt/c/Users/$USER/.t3/userdata <<'PY' 2>/dev/null
import json, os, sys
for d in sys.argv[1:]:
    try:
        env = open(os.path.join(d, "environment-id")).read().strip()
        m = json.load(open(os.path.join(d, "mods-settings.json")))["mods"]["machines"]
    except Exception:
        continue
    print("heavy" if not m.get("enabled") or not m.get("heavy") or m["heavy"] == env else "other")
    break
PY
)
[ "$role" = other ] && [ -z "${TAMA_BUILD_FORCE:-}" ] && exit 4

exec 8>"$STATE/run.lock"
flock -n 8 || exit 3

cd "$TAMA" || exit 1
git fetch -q origin main || exit 1
remote=$(git rev-parse origin/main)
built=$(cat "$STATE/built" 2>/dev/null || true)
[ "$remote" = "$built" ] && exit 3
base=${built:-$(git rev-parse HEAD)}
if git merge-base --is-ancestor "$base" "$remote" 2>/dev/null && git diff --quiet "$base" "$remote" -- core resources encyclopedia embed; then
    echo "$remote" > "$STATE/built"
    exit 3
fi
git pull -q --rebase --autostash origin main || { echo "tama-build: pull failed" >&2; exit 1; }
"$JL/.dev/bin/gradle-locked" "$JL" assembleFast -q
code=$?
(cd "$JL" && ./gradlew --stop -q >/dev/null 2>&1)
[ $code = 0 ] || { echo "tama-build: build failed" >&2; exit 1; }
echo "$remote" > "$STATE/built"
echo "$JL/app/build/outputs/apk/fast/app-fast.apk"
exit 0
