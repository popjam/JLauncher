# Tama auto-build on Windows: check.sh (in WSL) rebuilds JLauncher's phone build when popjam/tama's main
# changes the game; this copies the new APK to Google Drive (which WSL can't see), where the phone
# installs it from. Run every 15 minutes by the scheduled task install-windows.ps1 adds.
param(
    [string]$Drive = "G:\My Drive\JLauncher"
)
$local = Join-Path $env:LOCALAPPDATA "JLauncher"
New-Item -ItemType Directory -Force $local | Out-Null
$log = Join-Path $local "tama-build.log"

$output = wsl.exe -e bash -lc "~/JLauncher/tools/tama-build/check.sh" 2>&1
$code = $LASTEXITCODE
if ($code -eq 3) { exit 0 }
if ($code -ne 0) {
    # The scheduled task runs this through conhost, which hides the exit code, so leave a note
    "$(Get-Date -Format s) check.sh failed ($code): $($output -join ' ')" | Out-File -Append -Encoding utf8 $log
    exit $code
}
$apk = "\\wsl$\Ubuntu" + (($output | Select-Object -Last 1).ToString().Trim() -replace '^~', '/home/james').Replace("/", "\")
Copy-Item $apk (Join-Path $Drive "JLauncher-debug.apk") -Force
"$(Get-Date -Format s) built and copied to Drive" | Out-File -Append -Encoding utf8 $log
