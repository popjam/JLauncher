#!/bin/bash
set -euo pipefail
here=$(cd "$(dirname "$0")" && pwd)
plist=~/Library/LaunchAgents/com.popjam.tama-build.plist
cat > "$plist" <<PLIST
<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
<plist version="1.0"><dict>
  <key>Label</key><string>com.popjam.tama-build</string>
  <key>ProgramArguments</key><array><string>/bin/bash</string><string>-lc</string><string>$here/run-mac.sh</string></array>
  <key>StartInterval</key><integer>900</integer>
  <key>RunAtLoad</key><true/>
  <key>LowPriorityIO</key><true/>
  <key>Nice</key><integer>10</integer>
</dict></plist>
PLIST
launchctl bootout gui/$(id -u) "$plist" 2>/dev/null || true
launchctl bootstrap gui/$(id -u) "$plist"
echo "Installed: runs $here/run-mac.sh every 15 minutes; log in ~/Library/Logs/tama-build.log"
