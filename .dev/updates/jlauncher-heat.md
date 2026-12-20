# Heat in machine stats (goosepipe `jlauncher-heat`)

Size: moderate (two repos, one thread). Orchestrator: Claude Opus on the PC.
Tasks: `heat-pc` `heat-mac` `battery` `phone-rows`.

## Request
T3 › Stats on the phone shows each machine's Processor, Memory, WSL, disks and biggest programs. Add heat, and
battery next to it (the Mac ran hot all day on battery during builds).

## Sources (no admin / no sudo)
- PC (Windows 11 laptop, i7-1160G7): `Win32_PerfFormattedData_Counters_ThermalZoneInformation` works unprivileged
  (MSAcpi_ThermalZoneTemperature is "Access denied"). `HighPrecisionTemperature` is tenths of a kelvin
  (3412 → 68.0 °C). `PercentPassiveLimit` < 100 means Windows is slowing the CPU for heat. Several zones: take
  the hottest. Battery: `Win32_Battery` `EstimatedChargeRemaining` and `BatteryStatus` (1 = discharging,
  2 = on AC, 6–9 = charging); no battery instance = desktop, no row.
- Mac (M1 Pro), probed: one `osascript -l JavaScript` call (~0.1 s, stock macOS) reads SMC key `TCMz` (CPU max,
  74 °C under load; fallback: max of `Tp0*`/`Tp1*`/`Te0*`) and `NSProcessInfo.thermalState`. The IOKit HID
  `PMU tdie*` sensors are the power chip (~45 °C), not the CPU, so they are not used. Battery: `pmset -g batt`.
- PC gotcha: the PowerShell script is fed on stdin, and `wsl.exe` inside it swallows the lines after it, and an
  `if {}` line stops the rest from running: new lines go above the WSL part, without `if`.

## Wire (T3 Mod `MachineStats`, `GET /api/mods/jlauncher-quiz/stats`, peers' `/stats`)
- `heat?: { celsius: number | null; level: "normal" | "warm" | "hot" | "critical" } | null`
  - PC level: throttling (`PercentPassiveLimit` < 100) → hot; else by temperature (≥ 95 hot, ≥ 80 warm).
  - Mac level: the higher of thermalState (nominal → normal, fair → warm, serious → hot, critical → critical) and
    the temperature (≥ 90 warm, ≥ 100 hot; Neon: macOS can stay nominal at those temperatures).
- `battery?: { percent: number; charging: boolean; onBattery: boolean } | null` (`onBattery` = running down,
  also on a charger too weak to keep up)
- Older servers send neither: the phone shows no row.

## Phone (T3 › Stats)
Two more fixed rows per machine, in the hand-ordered meter group (keys `heat:<env>`, `bat:<env>`), new keys after
the existing ones:
- **Heat**: pixel thermometer icon. Hint: the temperature ("68°C"); when the level isn't normal it is the
  temperature and the level word ("91°C · Hot"); no temperature → the level word alone ("Normal", "Warm", "Hot",
  "Critical").
- **Battery**: pixel battery icon. Hint: "77%" on power, "77% charging", "77% draining" (Neon: "on battery" repeated the row name).
- Parsing in `t3/T3Stats.kt` (tested), rows in `ui/T3Folders.kt`, strings in `strings_t3.xml`, t3-mock sends both.
- What's new: one dot point.

## Testing
- T3 Mod: unit tests for the Windows and Mac parsers; run the collector for real on both machines.
- JLauncher: unit tests for parsing and the hint text; emulator (Mac, normal + Jelly Star size) against t3-mock.
- Ship: T3 Mod built and installed on PC and Mac; phone build to Drive and the PC self-update.

## Progress
- 2026-12-20: Neon's second opinion taken (Mac temperature floor, draining on a weak charger, empty-zone and
  0% fixes, wording); kept: Windows heat throttling = Hot, amber rows. T3 Mod pushed (222c91b054), PC live
  88–94 °C "Warm", Mac live 64–66 °C on battery. Gotcha: wsl.exe read the stdin script; now fed \$null.
- 2026-12-20: T3 Mod collector written in worktree ~/t3-heat (PC live: 53–57 °C, 77 % on power); Mac script
  untested on the Mac yet. Phone side written in ~/jl-heat.
- 2026-12-20: PC sources confirmed (68 °C, not throttled, 77 % on AC). Mac probe running.
