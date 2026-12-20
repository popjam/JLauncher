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
- 2026-12-21: quiz done, spec written.
</content>
</invoke>
