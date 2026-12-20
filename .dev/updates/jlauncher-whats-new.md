# Update ready and what's new (goosepipe slug jlauncher-whats-new)

Request (via Personal Assistant, 2026-12-20): "Update ready should fit more in with the layout and also when
updating it shows u in very plain English what is new (very simple dot points, large text)."
Screenshot: the bold white "Update ready" (TextMedium, bottom-centre, 56dp up) sits on top of the last home app
row ("Wallet") when the home screen has 8 apps, in a different font and weight from the light app labels.

Size: moderate (a layout fix plus a new "what's new" sheet). Orchestrator: Opus 5.5, PC, worktree `~/jl-whatsnew`.

## Decisions
- t1 Update line: moves out of the bottom spot into the clock block, as a line under the date, in the date's own
  style (TextDefault, `date_size`, light font, 3dp padding like the date), so it never collides with app rows and
  matches the text around it. Same words as now: "Update ready" / "Downloading update…" / "Installing update…".
  Tap = install, as now. Shown even when the clock and date are turned off (the clock block shows with only this
  line). Hidden while "Set as default launcher" or the first-run tips show, as now.
- t2 What's new:
  - Notes live in the app: `app/src/main/assets/whats_new.md`, newest first: `# 2026-12-20` date headings, then
    `- ` dot points. One short, plain-English line per user-visible change ("Update ready now sits under the date.").
  - After the app is updated (any install path: self-update or Drive), the first time Home shows, a Sheet (mascot
    SUCCESS) titled "What's new" lists the dot points not seen before, in large text (TextLarge size, light font),
    each with a dot. Button "OK". Tap outside / Back also closes it.
  - Seen = a stored set of dot-point texts. First run after this feature with nothing stored: show the newest date's
    points only, then store all. A fresh install (first install time == last update time) stores all, shows nothing.
  - At most ~8 points shown (newest first); the rest are marked seen.
  - Pure parsing and "which are new" in `helper/WhatsNew.kt`, unit tested.
  - AGENTS.md rule: every JLauncher change the user can see adds one plain line under today's heading in
    `whats_new.md` (creating the heading at the top if missing), in the same commit.

## Tasks
- t1 Update line under the date — Opus (orchestrator)
- t2 What's new sheet + notes file + AGENTS.md rule — Opus (orchestrator)

## Progress
- Spec written; second opinion from Neon requested.
