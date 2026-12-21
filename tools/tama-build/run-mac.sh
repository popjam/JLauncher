#!/bin/bash
set -uo pipefail
LOG=~/Library/Logs/tama-build.log
out=$("$(cd "$(dirname "$0")" && pwd)/check.sh" 2>&1)
code=$?
[ $code = 3 ] || [ $code = 4 ] && exit 0
if [ $code != 0 ]; then echo "$(date '+%FT%T') check.sh failed ($code): $out" >> "$LOG"; exit $code; fi
apk=$(printf '%s\n' "$out" | tail -1)
for drive in ~/Library/CloudStorage/GoogleDrive-*/"My Drive"; do
  [ -d "$drive" ] || continue
  mkdir -p "$drive/JLauncher"
  cp "$apk" "$drive/JLauncher/JLauncher-debug.apk.tmp" && mv "$drive/JLauncher/JLauncher-debug.apk.tmp" "$drive/JLauncher/JLauncher-debug.apk"
  echo "$(date '+%FT%T') built and copied to Drive ($(shasum -a 256 "$apk" | cut -c1-64))" >> "$LOG"
  exit 0
done
echo "$(date '+%FT%T') built but no Google Drive folder found" >> "$LOG"
exit 1
