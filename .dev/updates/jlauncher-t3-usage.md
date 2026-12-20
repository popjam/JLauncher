# T3 › Usage (goosepipe slug `jlauncher-t3-usage`)

Moderate update across two repos: T3 Mod (`popjam/t3-mod`, mod `jlauncher-quiz`) and JLauncher.
Requested 2026-12-21 by voice through the Personal Assistant; settled by quiz the same day.

## Goal
A **Usage** row in the phone's T3 list (New update, Inbox, Updates, Old mail, Stats, **Usage**) showing how much of
each AI provider's usage limits is left: Claude, ChatGPT (Codex) and Gemini (Antigravity). Not history, not cost, no
warnings/notifications, not shown anywhere else on the phone.

## Decisions (quiz)
1. Shows **how much is left** of each limit, with when it resets. Providers: Claude, ChatGPT, Gemini.
2. Layout: **a row per provider** (list page, `ListPageFragment`). Mockup: `jlauncher-t3-usage-mockups/usage-list.html`.
   - Usage list: three rows, Claude / ChatGPT / Gemini, pixel icon each; hint = that provider's **lowest** limit.
   - Tap a provider = that provider's own list page: one row per limit, plus Banked resets. Mockup:
     `jlauncher-t3-usage-mockups/provider-page.html` (hint format there is superseded by decision 3).
3. Number format everywhere (provider rows, limit rows, the Usage row's hint): **`45% 3d`** = percent left + countdown
   to reset (`2h`, `40m`, `3d`). No word "left"; the percentage is always what's left. No reset known: just `45%`.
4. Numbers come from **the PC only** (its T3 Mod's provider snapshots). The Mac isn't asked.
5. Freshness: show the **last numbers at once** (kept on the phone), with their age, then replace them when a fresh
   check finishes (Gemini's check can take up to 30 s).
6. Unknown numbers (signed out, PC offline, provider unavailable): the provider stays, with **a dim reason row** /
   dim hint ("Signed out", "PC offline").
7. Usage row's hint in the T3 list: the **main provider's 5-hour limit**, in the `45% 3d` format. Main provider =
   **the provider of New update's default agent** (follows it when that changes).
8. Provider page rows: **only the main limits** (5-hour and weekly; for Gemini its 5-hour and weekly buckets) plus
   **Banked resets** — shown **only when there are some** (count as hint).
9. Using a reset from the phone: **tap the Banked resets row → confirm Sheet** ("Use a reset?", what it restores, Use /
   Cancel; WARNING mascot since it can't be undone) → T3 Mod redeems it on the PC → numbers refresh.
10. Not shown elsewhere (no New update agent picker percentages, no PA sheet).

## Orchestrator picks (You decide)
- Each limit's percentage is `100 - usedPercent`, rounded down; reset countdown rounded down to the largest unit
  (`3d`, `5h`, `40m`, `<1m` → `0m`).
- Data age: a dim last row "Checked" with hint "4m ago" on each provider page (no flavour text).
- Hold the Usage title = Settings › Projects › T3 (no Usage-only settings needed yet).
- Swipe left/right between providers' pages (siblings, `ViewPager2`), swipe up = Usage list, as every list page.
- Provider pixel icons: drawn in the existing pixel-icon style, in T3 amber.
- The Usage list is a data source that `loadsWhenShown` (like Stats) so it costs nothing as a neighbour; the T3 row's
  hint reads only the kept copy (no network to draw the T3 list).

- "Main provider": New update's default agent is per project and per machine (`GET /models` `default`), so the main
  provider is the provider of the PC's own default model for new threads (T3 Mod's default model setting); the
  server returns it as `main` in `/usage`.

## Build rules (from Neon's spec review, accepted by the orchestrator)
API (T3 Mod, mod `jlauncher-quiz`; reads the **PC's** local provider snapshots only, no fan-out like `/stats`; if the
phone's paired server isn't the PC, forward to the PC peer):
- `GET /usage[?refresh=1][&provider=<id>]` → `{ main, providers: [{ id: claudeAgent|codex|antigravity, status,
  checkedAt, windows: [{ id, kind, label, usedPercent, resetsAt?, modelIds? }], resetCredits: { availableCount,
  nextCreditId?, options: [{ creditId, label, description, availableCount }] } | null }] }`. Always all three
  providers. Absolute ISO timestamps; the phone computes countdowns and ages. `status` ∈ ok, signedOut,
  needsUsageAccess, zeroSpendCap, unsupported, probeFailed (may still carry the last good windows), cold (no reading
  since restart). `refresh=1` probes in parallel with per-provider timeouts; one failing never aborts the others.
  `main` = provider of the PC's default model for new threads, else `claudeAgent`.
- `POST /usage/reset { provider, creditId? }` → 200 `{ outcome: reset|nothingToReset|noCredit|alreadyRedeemed,
  warning?, provider: <that provider's refreshed entry> }`; 400 unknown/unsupported; 502/503 upstream or offline.
Phone (JLauncher):
- Selection (one pure tested helper): keep `kind` session|weekly. Claude/ChatGPT: account-wide windows only (no
  `modelIds`; if none, all). Gemini: all session and weekly buckets. Labels: a provider's single session/weekly window
  = "5-hour" / "Weekly"; several of one kind = short labels from `window.label` ("Pro · 5h"), ellipsized ~16 chars.
  Lowest limit = least left; tie → soonest reset (latest when both 0%), then session before weekly. T3 row hint = main
  provider's lowest session window, else its lowest window.
- Format: left = floor(100 − clamp(usedPercent)); countdown omitted when no `resetsAt` or it has passed. Age (clamped ≥0):
  "Just now", "Nm ago", "Nh ago", "Nd ago"; "Checking…" while a refresh runs.
- A dim last "Checked" row on the Usage list **and** each provider page; tapping it refreshes. The list, the provider pages
  and the T3 hint share one store and one in-flight request (pager neighbours never refresh twice). Render the kept copy
  at once; refresh each provider in parallel (read timeout ≥40 s); a cold/empty answer never wipes kept numbers.
- PC offline with kept numbers: keep them, add a dim "PC offline" row. No kept numbers: dim reason rows.
- Kept copy: `filesDir/t3-usage.json` (atomic, like `t3-old-mail.json`); deleted on sign-out/re-pair. T3 row hint empty
  when nothing is kept or the kept session window's reset has passed; a short dim reason when the last check was
  unavailable.
- Banked resets: a row per credit option with `availableCount > 0` (one row "Banked resets" with the count when there is a
  single kind). Tap → Sheet (WARNING mascot): title "Use a reset?", body = the option's short description, buttons Use /
  Cancel; Use disabled while sending; the reply updates the kept copy. Toasts: warning → "Reset used, couldn't refresh";
  nothingToReset → "Nothing to reset"; noCredit/alreadyRedeemed → "No resets left"; error → "Couldn't use reset".
- Usage stays open during a T3 lock (like Stats and Updates); a reset during a T3 lock is allowed.
- Rows are fixed order, no hold-drag or hold menu. Provider pages' and the list's `settingsRoute` = Settings › Projects › T3.
  The T3 Usage row's `hintTarget` = the main provider's page when known.
- Copy (never show raw server messages): Signed out, PC offline, Access off (needsUsageAccess), $0 cap (zeroSpendCap),
  Unavailable (unsupported), Couldn't check (probeFailed), Not checked (cold), Not signed in (phone not paired).

## T3 Mod facts (from the code, 2026-12-21)
- Every provider snapshot carries `usageLimits = { checkedAt, windows[{id, kind session|weekly|monthly|other, label,
  usedPercent, resetsAt?, windowDurationMins?, modelIds?}], resetCredits?, unavailable?{reason,message},
  needsUsageAccess? }` (`packages/contracts/src/providerUsageLimits.ts`). Claude `claudeUsageLimits.ts`, Codex
  `codexUsageLimits.ts`, Antigravity `antigravityUsageLimits.ts` (only read on a provider status probe, ≤30 s).
- Limits are in memory only; not restored after a restart (`providerStatusCache.ts`).
- Reset credits: `provider/resetCreditCoordinator.ts` (`redeem`, `refreshAfterRedemption`), `claudeResetCredits.ts`.
- Phone API: `apps/server/src/mods/jlauncher-quiz/http.ts`; there's no usage route yet.

## Tasks
| id | what | owner |
|---|---|---|
| t1 | T3 Mod: `GET /api/mods/jlauncher-quiz/usage` (per provider: windows left %, reset, resetCredits count, unavailable reason, checkedAt; `?refresh=1` probes and waits) + `POST /usage/reset {provider}` redeeming one credit; tests; build and install on PC and Mac | Mac delegate |
| t2 | JLauncher: Usage list page + provider pages + T3 row hint + kept copy + reset Sheet; pure formatting/selection rules in a tested helper; t3-mock routes; whats_new | Mac delegate |
| t3 | Test on the emulator (normal and 480×854) against t3-mock; then against the real PC server | Mac delegate |

## Progress
- 2026-12-21: quiz done, spec written; Neon spec review merged (Build rules). Build delegated to the Mac.
</content>
</invoke>
- 2026-12-21 (Mac delegate): t1 done: T3 Mod `GET /usage` + `POST /usage/reset` (`PhoneUsage.ts`, link routes `usage`,
  `usage/reset`; a Mac server forwards to its linked peer), 11 tests, pushed to main `2f5b329a`. Built T3 Mod 0.1.58 dmg on the Mac.
- 2026-12-21 (Mac delegate): t2 done: Usage row after Stats, Usage list, provider pages (siblings), kept copy
  `filesDir/t3-usage.json`, reset Sheet and toasts; rules in `t3/T3UsageRules.kt` (10 tests); `DataLists.Source.shown` (refresh on
  show) and `DataRow.dim`/`dimHint` added; t3-mock `/usage`, `/usage/reset`, `/_usage`. The usage lists are not `loadsWhenShown`:
  their load only reads the kept copy, the network refresh runs from `shown`, so neighbours cost nothing and redraw on changes.
- 2026-12-21 (Mac delegate): t3 done against t3-mock on the normal and the 480×854 emulator: row and hint, hint jump to the main
  provider, list, swiping providers, swipe up/back, Checked refresh ("Checking…"), PC offline with and without kept numbers, cold,
  hold title → Settings › Projects › T3, reset Sheet with reset / warning / nothing to reset / no credit / failure. Not yet tried
  against the real PC server (needs T3 Mod installed on the PC).
