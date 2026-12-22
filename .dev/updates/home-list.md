# Home as a list, changeable by telling the assistant (large)

Home looks and acts like the launcher's other lists: pixel icons beside the app names, a large assistant face, small pixel
widgets, the time and the date. Everything about it can be changed, in Settings or by asking the assistant, without an app update.

Mock-up: `home-list-mockups/home.html` (its picture is on Drive: `2026-12-22 Home screen mock-up.png`). Now / A / B.

## What James said (2026-12-22)
- "changing the home screen to look like the rest of the lists … the pixel icons and the same behavior … also include the large
  Assistant Avatar and smaller Pixel widgets, and also the time and date"
- To the mock-up: "All of them, everything customizable. And talking to you can customize it."
- Read by the assistant as: build A, B and the counts, each a choice. Start with A, counts off. Today's Home stays a choice.
- He can't take quizzes during lockdown (until Sunday 27 December): decide, and report the choices.

## Rules that don't move
- Lockdown and app locks: the new Home uses the same calls as today's (`Lockdown.blockFor`, `AppLocks`, `Lockdown.isLocked(APP_CHANGES)`,
  `T3Gate`, `appLockRefusal`), never a copy of their logic. A blocked app is faded with the lock and time left, and refuses.
- Nothing here loosens lockdown. Where an existing setting has a guard (hiding screen time loosens), the new ways to change it use
  the same guard. Which apps are on Home keeps the `changing-apps` rule.
- Today's Home ("Classic") keeps its code path and looks exactly as it does now, dragging included.

## Layouts
`home.layout`: `faceRight` (A, the default, also after updating), `faceMiddle` (B), `classic` (today's).

A and B are the same thing with different starting values: a header made of **parts** in **zones**, then the app list.

- Parts: `clock`, `date`, `battery`, `face`, `name`, `screenTime` (the mood face and time), `weather`, `lockdown`, `money`.
- Zones: `left`, `middle`, `right` (side by side at the top), `line` (one row under them), `below` (one row under the apps).
- A zone holds its parts in the one order all parts share. In `left/middle/right` clock, date, battery, face and name stack; widgets flow two
  to a row, icon over text. In `line` and `below` they spread evenly, icon beside text. Empty zones take no room.
- Each part has: place (a zone), size (50–200 %, 100 = as in the mock-up), colour (Auto or a colour).
- A: left = clock, date with battery; right = face, name; line = the four widgets. B: left = clock, date, battery (own line);
  middle = face, name; right = the four widgets.
- Base sizes from the mock-up at 480x854 (1.5 px per dp), scaled to the width.
- The name sits across the face's bubble when they are neighbours in one zone; else it is its own label.
- Whatever is chosen, nothing leaves the screen or overlaps, and the rows keep at least 42dp each while the header can still shrink: the header's cap is
  min(45 % of the height, height - insets - dots - `below` - rows x 42dp), about 197dp for eight rows at 320x570. It shrinks as a whole, at least to half; the three top zones also share the width
  (B at text size Large is about 327dp wide before shrinking). No font padding. The money is a pixel $ and text, not `PixelMoneyView`. Pure rule in `helper/HomeLayout.kt`, tested at 320x570 dp, a normal phone and landscape.

### Whether a part shows: one switch each, the existing one where there is one
clock and date `home.clock` (gains `timeOnly`); battery `home.battery` (new: with the date / own line / off; the status bar being on hides it, as
today); face `home.drawing`; name `home.name` (new); screen time `home.screenTime`; weather `home.weather`; lockdown
`lockdown.homeWidget`; money `money.leftOnHome`. The look has no "hidden" of its own, so there are never two switches for one thing.
- `home.widgetDetails` (new, off): the break time in the lockdown widget and the days under the money.

### Taps and holds in the header
The same as today's for each thing (clock app, calendar, stat page, weather, money, the lockdown widget's add/hold/long hold, the chat).
Hold and drag a part = move it to another zone (`DragSession` slots; its order is in Settings › Parts) or onto Hide.
- Hiding screen time loosens lockdown in Settings (`gate.loosen`), but dragging it onto Hide on Home skips that today. The new header goes through the
  gate, and Classic's drag is fixed the same way, or Classic would be the way round it.
- `HomeDrawing` runs only in Classic. `drawing size` (CLI) and `home.drawingSize` stay Classic's; in A and B `drawing size` sets the face part's size.

## The app list
- Rows look like `StatListFragment.statRow` (22dp icon, 18dp gap, title size): share its measurements, don't copy numbers. The eight
  app views keep their tags, dragging, page turning, lock ticks and checks; in A and B each is a row of icon, label (with today's lock in front) and count. A colour never overrides the faded look or the lock.
- The held row gets a seventh button, so it scrolls sideways like `HoldRow.show`; `icon` goes in `HoldButtons` and ops.json `holdButtons`.
- All `appsOnHome` rows always fit between the header and the page dots: row height = the room / rows, at most the lists' own;
  text and icon shrink with it. With fewer apps, `appsAtBottom` and `alignment` work as today (right = icon on the right).
- Tap = open, hold = the button row (gains Icon), hold-drag = reorder / other page / Remove: today's code, which the lists share.
- Tapping beside a name turns the page today and lists open on the whole row: `home.rowTap` `page` (default; the empty part of a row turns the page,
  since a full page of rows leaves nowhere else) or `open` (the whole row opens).
- `home.icons` on/off, `home.iconSize` %, `home.iconColors` own / one, `home.iconColor`; `home.appTextSize` %, `home.appTextColor`.

### App icons
- One icon = an 11x11 grid (`StatIcons` format) and a colour. In order: the one set for that app; the built-in one for its package
  (`ui/AppIcons.kt`: the mock-up's eight, and James's other Home apps: Firefox, ChatGPT, T3 Code, Messenger, Coles, DiDi, Drive, Life360,
  Spotify, CommBank, AusPost, Instapaper, ahm, AGL, Files, Goosepipe; plus Phone, Camera, Calendar, Clock, Settings, YouTube); else its first letter as a pixel
  letter in a frame, in the main colour of the app's own icon (read off the main thread once and kept).
- Set on the phone: held row › Icon = a sheet with the icon set, colours and Reset. Set by the assistant: a named icon or a grid it draws itself.
- An icon changes how an app looks, not what can be opened, so it isn't refused while Changing apps is on.

### Counts
- `home.counts`, off by default. A dim number at the row's end: the app's current notifications in `SpendingListener` that can be cleared,
  without group summaries and ongoing ones; "9+" above nine. No number at zero, on a locked or blocked app, or on shortcuts.
- Per app off through the app's look. Listened to only while counts are on and Home is showing. Nothing is stored or logged.
- Needs notification access, which the spending stat already has; turning it on without it asks, as `home.screenTime` does (locked while lockdown blocks system pages; the assistant gets the permission's name).
- `SpendingListener` needs `onNotificationRemoved`, and does no counting work while nobody listens.

## Colours
Auto or `#RRGGBB`, or a name from the app's palette. Checked when set and again when drawn: at least 3:1 against the page (white or black by theme).
Too faint = refused with the reason; if the theme changes later, that colour draws as Auto.

## Settings
- Settings › Home screen gets Layout at the top, then "Parts" and "App list" pages; Classic-only rows (move widgets, face size, reset position)
  are faded with A or B and the new ones with Classic. Parts lists the parts (hold-drag = the order); a part's page has Show, Place, Size, Colour.
- One store: prefs file `home_look`: `layout`, and per layout only what differs from its start (`HomeLook`, pure and tested: unknown parts
  or values are ignored). So each layout keeps its own changes. In the backup (`BackupManager.EXTRA_PREFS`).
- Every choice is a `SettingDef`, made from the parts and properties in a loop: `home.part.<part>.place|size|color`, `home.partOrder` (list), and the ones above.
  New `SettingType.COLOR` (`color`), also in `phone_settings.py`. Row keys end in the part (`part.place.clock`) so `AssistantCoverageTest` finds them. That alone gives reading, setting, undo and words matching through the existing tools.
- `home.part.*`, `home.partOrder` and app-list settings changed while Classic is on are refused (a check on `SettingDef`, used by the op) with "Classic doesn't have this. Choose another layout first."

## Assistant actions
- `setting.set` covers each choice. New ops: `home.look.set` {layout?, order?, parts?: {part: {place, size, color}}, apps?: {…}} = several at once with one undo,
  all or nothing; `home.look.reset` {part?} = the layout's start (one part, or all); `home.app.look` {package, user?, icon?, grid?, color?, count?},
  none given = back to its own. Undo by tombstone. All `never`, except anything that would hide screen time, which takes its guard.
- State area `home` gains `look`: the layout, every part (shows, zone, size, colour), the order, the app list's values, each app's icon, whether each differs
  from the start, and the icon and colour names. No counts and no text from notifications.
- CLI: `home look` (show, in words) | `home look layout <name>` | `home look <part> [place <zone>] [size <n>] [color <c>] [show|hide]` | `home look order <part> …` |
  `home look apps …` | `home look app <app> icon <name>|grid <file> [color <c>]|count on|off|reset` | `home look reset [part]`; `show|hide` go to the part's existing setting.
  `undo last` takes each back. `help`, the Assistant section, "Phone only" (dragging widgets now has an equal) and tests follow.

## T3 Mod: change it from there too
Settings that only make sense on the phone live on the phone, which enforces lockdown on them, so T3 Mod edits the phone's own settings
instead of keeping a second copy: a Settings page "Phone" that draws whatever the phone's shared schema lists (every page and setting,
Home first, no home-specific code), sets through the same queue as the assistant, and shows a change as "Waiting for the phone" until it is
done or its refusal. It runs the JLauncher tool on the PC (`settings json`, new, and `settings set`); the Mac asks the PC over the link.
A setting whose change could loosen lockdown is read-only there. Not shown when there is no phone schema.

## Tasks
- layout, apps-list, settings, counts, assistant-actions, device-check (Mac lane, JLauncher)
- t3-page (Mac lane, T3 Mod)
- notes: Personal Assistant repo (PC, orchestrator). release: Mac builds, PC publishes.

## Testing
- Unit tests: `HomeLook`, `HomeLayout`, icons (every grid 11x11), counts' rule, colours, coverage tests, the Python tests.
- Emulator, small first (480x854), then normal: A, B, Classic (compared with a before shot), each with 8 apps at text sizes Large and Larger; light theme; drag an app, turn a
  page, move a part, hold row, lock an app, lockdown on with Changing apps; every CLI action end to end with the test pairing, undo and reset included.
- `.dev/bin/measure` before and after: Home's start and coming back to Home.

## Overlap
- 3215716d (face on Home): on master; `HomeDrawing` keeps Classic, its view is reused in the header. 6af39c84 later adds moving faces to the same view.
- 51503d08, fca14d1f (voice), 29042624 (updates by itself): other files, except `showAppUpdate` in Home. Rebase before every build.

## Progress
- 2026-12-23: spec written; Neon's second opinion merged. Kept against it: the T3 Mod page ("changeable from either app"), the per-part settings (undo and the T3 page
  come free), icons the assistant draws, and `home.rowTap` = `page` (with eight rows the whole-row tap would leave no way to turn the page).
- 2026-12-23: the T3 Mod Phone page is on T3 Mod's main (46840c90b8), checked in a preview with made-up settings; goes out with the next T3 Mod build. `settings json` is on master (0108bbf6) and reads all 79 settings.
- Open, needs James's yes: the page and the Personal Assistant run the tool from the PC's shared checkout `/home/james/JLauncher`, which is 8 commits
  ahead and 92 behind; all 8 are published in rebased form. Until it is moved to origin/master, the page stays hidden, and `drawing`, `settings json` and `home look` are missing there.
- After the install: try the page against the real tool (read, one harmless change and back) and from the Mac over the link.
- 2026-12-23, layout, apps-list, settings, counts, assistant-actions built. Where the spec left room:
  - Kept per layout: place, size, colour, order, battery and the app list. Shared by both: name, counts, widget details, each app's icon.
  - Rows and header use the lists' 24dp side margin (mock-up: 18.7dp), so Home's icons line up with the list pages.
  - Screen time is one part: its icon acts as the mood face did, its text as the time did. A widget's colour is its icon's.
  - Auto icon colours are blended towards the text colour until they reach 3:1, so they read on the light theme.
  - The name rides along when the face is dragged from one top zone to another while they sit together; in Settings and for the assistant each has its own place.
  - The Hide zone sits mid-screen while a part is dragged, since the top is where the zones are. Empty app slots line up with the names.
  - Hiding screen time by dragging now goes through lockdown's gate in Classic too.
  - Shortcuts have no Icon button. The assistant's "drawing place" and "drawing size" settings are Classic's; elsewhere `drawing size` sizes the face part.
- 2026-12-23, tested on the emulator at 480x854 (screenshots in `home-list-mockups/device/`): both layouts, settings pages, colour and icon sheets, counts with two
  real SMS, an app lock, lockdown with Changing apps, drags (app, part, face with name, Hide), alignment, assistant changes with undo and reset. Classic matches the build before it.
  - On every cold start Classic shows the lockdown widget in the top left corner until its first proper layout, with the face on or off and in the build before
    this too. With the face on, 1 start in 5 also showed the face over the first app for a moment. The new layouts are in place from their first frame.
  - Seen once: closing the check-in saved the mood file on the main thread and froze the debug build for over 5 s on the busy emulator. Older code.
  - Normal size: both layouts, the settings pages and counts. The app is locked to portrait, so there is no landscape Home.
  - Speed, same morning and emulator, median of 7: cold start 3.1 s before, 2.7 s after; warm 2.2 s both; Home idle 130 and 210 ms of processor time a minute.
    Raw results on the Mac: `.dev/audit/speed-home-list-{before,before2,after,after2}.json`. The first "before" (02:30) was too noisy to compare with.
