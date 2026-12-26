# One list size, clearer Updates

James, 26 Dec 2026: two sizes of list rows; wants one size and one option for the whole app; finds the Updates pages ugly and confusing (what is a
heading, what isn't); pages beside the one shown are empty when swiped to.

## Decisions
- Rows: one size everywhere, no shrinking, long values go under the name (max two lines). T3 lists drop T3 text size. Text size stays the one option and
  also sits at the top of Settings. His values don't change (Text size Large, T3 text size 30% bigger).
- Swiping: `DataLists.Source.kept` gives last known rows without a fetch: updates, computers, Newsletter Run/Schedule, T3 settings.
  `preloads = false` stays: it stops opening a folder from fetching these pages. History and Your use have no pages beside them.
- Updates redesign: James picked A, orange headings (27 Dec 12:40 am; picture on the PC: Pictures/JLauncher/updates-designs/A.png). Goes in the same phone build.
- The phone build waits until the speed update's freezes and missed swipes are fixed.

## Tasks
- [x] rows, option, swipe: code (PC thread)
- [ ] test1, rel1: build, unit tests, emulator, phone build (Mac)
- [ ] mock, opinion, pick
- [ ] updates, text, test2, rel2
