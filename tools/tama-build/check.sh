#!/bin/bash
# Rebuilds JLauncher's phone build when Tama's game changes on GitHub (popjam/tama main), from this PC or the
# Mac. Run every 15 minutes by run-windows.ps1 (the scheduled task install-windows.ps1 adds).
# Exit 0: a new APK was built (its path printed last); 3: nothing new; anything else: it failed.
set -uo pipefail
TAMA=~/tama
JL=~/JLauncher
STATE=~/.cache/tama-build
mkdir -p "$STATE"
cd "$TAMA" || exit 1
git fetch -q origin main || exit 1
remote=$(git rev-parse origin/main)
built=$(cat "$STATE/built" 2>/dev/null || true)
[ "$remote" = "$built" ] && exit 3
# Only the game, its resources, the encyclopedia and the phone adapter go into the APK
base=${built:-$(git rev-parse HEAD)}
if git merge-base --is-ancestor "$base" "$remote" 2>/dev/null && git diff --quiet "$base" "$remote" -- core resources encyclopedia embed; then
    echo "$remote" > "$STATE/built"
    exit 3
fi
# Agents may be working in ~/tama: their changes are set aside and put back
git pull -q --rebase --autostash origin main || { echo "tama-build: pull failed" >&2; exit 1; }
"$JL/.dev/bin/gradle-locked" "$JL" assembleFast -q || { echo "tama-build: build failed" >&2; exit 1; }
echo "$remote" > "$STATE/built"
echo "$JL/app/build/outputs/apk/fast/app-fast.apk"
exit 0
