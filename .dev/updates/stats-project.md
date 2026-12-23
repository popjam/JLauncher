# Stats as a project, Settings in JLauncher

James, 23 Dec: move the Stats list into a new project "Stats", fold the other lists into a Lists entry in it, move Settings
out of Stats into the JLauncher project, and open Settings by holding the Projects top bar. Card pages stay as they are.
Orchestrator: PC thread b580d9a2-b72b-489a-b9a5-85c904d00e85 (Jomes, 84c24064-7c4f-40f7-9cc4-0bd05ee21960). Size: moderate.

## Today
Swiping from Home opens a row of lists side by side: Stats, Days, Places, People, Projects, Shops, Categories, in his own
order (his: Projects first). Settings is Stats' last row. Holding the Projects title opens Settings > Projects.

## After
- Projects is the only list reached from Home by a swipe. Its page: Stats (new, first until dragged), Newsletter, ...
- Projects > Stats: Add stat, the "not working" bar, Overview, Day, Journal, Battery, Lists, then his stats in his order.
  The same page as before, minus Settings, plus Lists. Holding its title still opens Settings > Stats.
- Stats > Lists: a normal folder with Days, Places, People, Shops, Categories. Drag to reorder, hold to hide. His order and
  switched-off lists move over once. Lists swipe sideways to each other; swipe up = Lists; Lists up = Stats; Stats up = Projects.
  Holding its title opens Settings > Lists, which keeps the show/hide switches and the order, for these five.
- Projects > JLauncher: Settings (first), Changes, Your use. The row says "2 problems" when tracking has any (tap the hint
  = Tracking). Swiping up from the Settings list goes to JLauncher (was Home). Hold anywhere on Home still opens Settings.
- Holding the Projects title opens the Settings list. Settings > Projects (what it opened) is a row in that list.
  Holding the Settings list's title goes back to Projects.
- Home: the face opens Projects > Stats. Swipe choices: Projects, Stats, Overview, An app, Nothing. A swipe saved as "Stats"
  meant the row of lists, so it becomes Projects; Stats is a new choice.

## How
- `Folder` "stats" is a Custom root (StatListFragment), child "lists" (Children) with five Custom pages. `Routes.list(id)`
  gives folder routes, so every "swipe up to its list" link keeps working. The list row (ListCarouselFragment) goes;
  `projectListFragment` hosts Projects alone.
- Data moves once from `list_pages` to `Arrangement` "folder.stats/lists", only when that has no order yet, so restoring an old
  backup can't undo newer choices. Rows' own order and hidden rows (`statsList`, `list.places`, ...) keep their names.
- Folder pages remember their scroll when a page opened from them closes (the list row did; folders didn't).
- Assistant: `lists.pages` covers the five lists; swipe settings gain `projects`; `lists` gains "Stats > Lists".

## Must hold
- Lockdown: nothing gates the Settings list or Stats today; each locked setting refuses by itself, however Settings was opened.
  T3 locks go by folder path (`t3/...`), unchanged. App list and hidden apps keep their gates.
- A hidden list or project can still be reached by links to it, as hidden folders already can.

## Notes
