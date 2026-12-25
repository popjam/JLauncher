# rename

## What's new
- Hold almost any row, settings included, to rename it. Leave the name empty to get the old one back.
- Hold a row and tap Icon to have a new icon drawn from a few words, or to go back to its own.
- Renaming a massage client, a T3 project or a T3 thread changes its real name everywhere.

## AGENTS.md
- `helper/RowNames.kt` (pure rules tested; prefs `row_names`, in the backup) keeps a name and icon per thing, keyed as `RowGate` keys a thing, or
  `row|<source>/<key>|<row>` / `setting|<page>|<key>` for rows that open nothing. Read from memory while drawing. An empty name restores.
- `ui/RowLooks.kt` decides which thing a row is and who owns its name (`RowOwner`). Places, stats, supplements and apps keep their own store; clients, T3
  projects and threads are renamed on their server; everything else is in `RowNames`. Never add a second store for a name.
- `HoldList.named(... thing)` and `SettingRow.thing` say what a row is when its route doesn't. A row for something passing (a date, a status, one purchase) must not
  get one: add its source or key to the `PASSING_*` lists in `RowNames`.
- Arrangement keys, assistant ids and lock keys never change with a name. The phone shares `was` beside a changed name, so the assistant finds both.
- Row icon requests carry `kind: "row"`, only the typed words and a salted id, never the row's name. An older worker draws them as an app's.
  The worker answers a `kind` it doesn't know with a refusal that doesn't count towards the day's limit.
- Assistant: `lists rename <list> <row> [<name>]`, `lists icon <list> <row> draw <words> | grid <file> | reset`, `people rename`, `projects rename`,
  `apps rename <app> [<name>]` (refused while lockdown stops changing apps). A place, stat or supplement needs a name. Clients: Massage's `rename-client`. T3: T3 Mod's `rename-project`, `rename-thread`.

## To deploy (nothing here was deployed)
- Massage, commit `059c978`: apply only `supabase/migrations/202612250001_rename_client.sql` from the PC. No function deploy.
- T3 Mod, commit `7572554bd6`: a new build installed on the PC and the Mac.
- Until then the phone says it needs an update and changes nothing.

## Left out
- Passing things: status, Offline and Failed rows, days, nights, hours, visits, purchases, calls, journal entries, commits, updates and their steps, waits, builds,
  queue and closed rows, insights, search results, newsletter issues and stories, suggested places.
- Requests: passwords, quizzes, permissions. Renaming one says nothing about the thread.
- Actions and drawings: Add and other pinned rows, section rows, charts, text boxes, red settings rows.
- Massage appointments, vouchers and times, and the rows inside a client: they are the booking system's records.
- Settings rows known only by their position (schedules, triggers, Wi-Fi names): the name would move to another row.
- The Personal Assistant's chat: its name and face are T3 Mod's.
- Rows in Hidden (unhide first). Tama's editor rows have their own Rename.
- Icon only where the row shows one of the app's pixel icons, so not on letters, a lock or a Tama drawing.
- A locked row shows both faded.

## Known
- Renaming an app from a list doesn't change the name its Home slot was given, as before.
- Existing Google Calendar events keep a client's old name. The website has no rename button.
- A T3 job already queued for a project without an icon of its own is filed under the old title and doesn't follow a rename.
- Rows inside a page and settings rows can't be renamed by the assistant: the phone doesn't share them.

## For the device agent
1. Projects: rename a folder, then check the row, its page's title, swiping to its siblings, search and its settings heading. Empty name = back.
2. Icon on a folder row: describe, wait, preview, Done; the tint matches its neighbours; Restore. Leave the sheet before Done: nothing changes.
3. Settings: rename a switch row, flip it, search it by both names.
4. Lock a row, then hold it: Rename and Icon are faded. The same for an app while lockdown stops changing apps.
5. A place and a stat renamed from their rows show the new name on their pages, Overview and Home.
6. Lists off: no new buttons, old names back, turned on again the new names return.
7. A client against made-up data, never the live site; a T3 project and thread against t3-mock, which has no rename route, so "needs an update" is expected.
All at 480x854 as well.
