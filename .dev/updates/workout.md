# Workout tracking

## James's request
Replace his workout note with a simple section in JLauncher: today's workout, quick weight changes, how he's doing (graphs, stats). Simple.

## Decisions (his quiz, round 1)
- Place: a `Workout` folder inside the JLauncher project (hint = today's workout name).
- First page: today's exercises, then rows Week and Progress underneath.
- Exercise row: sets, reps and weight together on the right ("5×5 · 20 kg"); long names wrap.
- Tap the right part: a Sheet with the weight, buttons −2.5 −0.5 +0.5 +2.5, Save. Logged with the date.
- One Done row per workout.
- Progress: workouts per week as bars on top, then how much each exercise went up in that time. An exercise's own page has its weight graph.
- Done sets the Exercise check-in answer to Yes for that day.
- The same exercise on two days keeps its own weight per day; its graph shows a line for each.

## Decisions (round 2, these win over round 1)
- "The order doesn't matter. It shows current one that's not done. No rest days." So weekdays play no part: the six workouts are a round. Workout opens on the
  first one not done in this round; after Done the next one shows. Another is picked from the list of workouts, and Done there counts today.
- Bodyweight exercises: the card changes repetitions, or seconds for timed ones, and the graph shows that number. No added weight.
- Plan changes: hold an exercise (Edit, Remove), hold-drag to move it, Add exercise at the end. No plan-as-text page.
- Muscles: small text under every exercise's name in the list. Filled in for him, editable.
- Goblet Squat and Dumbbell Goblet Squat are the same exercise, called Goblet Squat.
- Everything else is ours to decide.

## Mock-ups (`workout-mockups/`)
`first.png` first page, `weight-card.png`, `reps-card.png`, `hold.png`, `workouts.png` (no weekday names: the rows are the workout names), `progress.png`, `exercise.png`,
`place.png`. They set content and order; the app's own rows, buttons and `Sheet` set the look.

## Behaviour
### First page (JLauncher › Workout)
1. Done (check icon). A tap saves a session (now, this workout, a snapshot of its exercises), shows an undo bar and moves on to the next workout.
2. A heading with the workout's name, then its exercises: dumbbell icon, name, muscles underneath, "5×5 · 20 kg" on the right.
   Forms: "5×5 · 20 kg", "3×12 · BW", "5×20 s · BW", "×6 · BW" (no sets), "3×12" (a weight could be set but isn't).
3. Add exercise.
4. Workouts (hint "2 of 6", done in this round) and Progress (hint: workouts this week, nothing at 0).
- Tapping the right part opens the card. Tapping the rest opens the exercise's page.
- The JLauncher folder's Workout row hints the current workout's name.
- Order within a workout is hand-set by dragging. Remove has Undo and keeps the history.

### Workouts
The six in order, a check for those done in this round. Tap = that workout's page (Done, exercises, Add exercise). Hold: Rename, Remove; drag to reorder; Add workout at the
end. A round ends when every workout in the plan has been done since it began; the next starts empty. Doing one twice in a round counts as two sessions and changes nothing else.

### Card
- With weight: big "20 kg", −2.5 −0.5 +0.5 +2.5, Save. An exercise without a weight starts at "–"; plus starts from 0. Never below 0. Steps from the settings.
- Bodyweight: "3 × 12" with −1 and +1; timed: "5 × 20 s" with −5 s −1 s +1 s +5 s. At least 1.
- Save writes the log only when the value changed. Several changes on one day keep the last one. Nothing else is asked.

### Exercise page
- Graph over time with the standard periods, one line per workout that has it (kg; repetitions or seconds for bodyweight). A step line: a weight holds until it changes.
- Rows: one per workout with its current value (tap = card), then the dated changes, newest first (hold = Delete, with Undo).
- The same exercise = the same name, ignoring case. Renaming keeps its history.

### Edit
Name, muscles, sets, repetitions or seconds, timed (switch), bodyweight (switch), weight. Settings-style rows; numbers typed in the row. Name and muscles change in every workout with that exercise.

### Progress
- Bars: workouts per week, opening on the last 8 weeks or so, with the longer periods at the bottom. Holding or tapping a bar lists that week's workouts.
- Under it Workouts (count in the period; tap = the list of past sessions, newest first, hold = Change date, Delete with Undo), then every exercise with how much it went up in the
  period ("+2.5 kg", "+1", "+5 s"), biggest share first; no value when it didn't change. Tap = its page.

### Exercise stat
Done sets that day's answer of the check-in stat of kind EXERCISE to Yes (its lowest answer that isn't a rest day) only when the day has no answer or a rest answer. Undo or
deleting the session puts back what was there, unless the answer was changed since or another session that day still counts. The check-in still asks the day's other questions.
No such stat = nothing happens. History stays in the stat's own page: no second calendar here. The stat's Workouts row is the way in from there.

### Settings (Settings › Projects › JLauncher › Workout, each with its `SettingDef`)
Small step (0.5 kg), Large step (2.5 kg), Fill in Exercise (on).

### Data
Own prefs or file through one store (`workout/WorkoutStore.kt`), pure rules in `workout/WorkoutRules.kt` with unit tests. In the backup and restore. Stable ids for workouts,
exercises, log entries and sessions. Seeded once from the plan below, with a first log entry on the day it is installed; never seeded again, also when he removes everything.

### Assistant (same update)
Ops + `ops.json` + `areas.py`/`jlauncher.py help` + PROTOCOL.md + AGENTS.md section, state area `workout`:
`workout` (current workout, exercises, which are done), `workout plan` (all), `workout weight <exercise> <kg> [--in <workout>]`, `workout reps <exercise> <n> [--in …]`,
`workout done [<workout>] [--date]`, `workout sessions`, `workout session-delete <id>`, `workout session-date <id> <date>`, `workout progress [<exercise>] [--days N]`,
`workout add|edit|remove|move <exercise> …`, `workout workout-add|workout-rename|workout-remove|workout-move`, `workout log-delete`. An exercise in two workouts without `--in` is refused with the
two names. Everything undoable, nothing loosens lockdown, no yes needed. Workout works during lockdown.

## Seed (sets×reps · weight · muscles)
Upper A: DB Bench Press 5×5 20 (Chest, triceps); Both Arm DB Row 4×10 20 (Back, biceps); Seated DB Shoulder Press 3×10 10 (Shoulders, triceps); DB Curl 3×10 16 (Biceps);
Dips 3×12 BW (Chest, triceps); Face Pulls 3×12 – (Rear shoulders, upper back)
Lower A + Core: Goblet Squat 5×5 22.5 (Quads, glutes); DB Reverse Lunge 4×10 13.5 (Quads, glutes); Standing Calf Raises 3×12 11 (Calves); Plank 5×20 s BW (Core); Superman 5×10 BW (Lower back, glutes)
Upper B: Dumbbell Floor Press 5×5 20 (Chest, triceps); Dumbbell Reverse Fly 3×12 10 (Rear shoulders, upper back); Bent Over DB Row 3×8 18 (Back, biceps); Lateral Raise Sit 4×10 10 (Side shoulders);
DB Hammer Curl 3×10 16 (Biceps, forearms); Triceps Rope Extension 3×12 – (Triceps)
Lower B + Core: Goblet Squat 3×10 20; Lying RB Hamstring Curl 4×10 8 (Hamstrings); Hanging Leg Raise 3×10 BW (Abs, hip flexors); Hip Abductions 3×12 10 (Outer glutes); Pull up ×6 BW (Back, biceps)
Upper C: Incline DB Press 4×10 20 (Upper chest, shoulders, triceps); DB Lateral Raise 4×10 11.5 (Side shoulders); Resistance Band Lat Pulldowns 4×10 3.5 (Back, biceps); DB Curl 3×10 16;
DB Skull Crushers 3×12 11 (Triceps); DB Shrugs 3×12 22.5 (Traps)
Lower C + Core: DB Romanian Deadlifts 5×5 18 (Hamstrings, glutes); DB Step Ups 3×10 13.5 (Quads, glutes); Hip Abductions 3×12 –; Superman 3×10 BW; Plank 5×20 s BW
(His "?" on 3.5 and 13.5 kg are kept as those weights; "no bench" is dropped from Upper B's name.)

## After the second opinion (wins over the text above)
- Undo of Done restores the round as it was, also after the sixth workout started a new one. Removing the last undone workout of a round starts the next round.
  Done on a workout opened from Workouts returns to the first page, now on the next undone one.
- `seeded` is kept with the workout data: a backup from before Workout seeds once, a backup with an emptied plan stays empty.
- The seeded value is a start entry of its own. A change on the same day adds an entry instead of replacing it, so day one's gain counts. Later: one entry per workout, exercise and day.
- Minus at "–" stays "–". Values never wrap. An exercise in several workouts shows its largest gain on Progress.
- A session stores id, workout id, workout name and date, no snapshot of its exercises.
- Edit has one Measure choice (Weight, Reps, Time) instead of the timed and bodyweight switches. Weight without a number shows only "3×12"; Reps and Time show BW.
  Rows save by themselves, so there is no Save. Add exercise asks for the name, then opens Edit. The graph uses only entries of the current measure.
- Renaming onto an existing exercise joins their histories.
- Hold buttons: the standard ones plus Edit and Remove. No Swap (the mock-up is wrong there).
- Progress periods: 8 weeks, Year, All. Past workouts are called Sessions.

## Words
Workout, Done, Add exercise, Workouts, Progress, Add workout, Rename, Remove, Sessions, Change date, Delete, Edit, Name, Muscles, Measure (Weight, Reps, Time), Sets, Reps, Seconds, Weight, Changes.
Undo bars: "Upper A done", "Removed DB Curl", "Session deleted", "Change deleted". Empty: "No workouts", "No exercises", "No sessions", "No changes".
Small step: "The smaller weight step on the card." Large step: "The larger weight step on the card." Fill in Exercise: "Done sets that day's Exercise answer to Yes."

## Tasks
- [x] Second opinion on this spec (Neon)
- [x] `app`, `assistant`: Mac agent
- [ ] `words`: Neon
- [x] `device`: Mac agent, both sizes
- [ ] `release`: Mac builds, PC publishes

## Progress (Mac, 31 Dec)
Built and pushed in ecdd13af. Phone build from ecdd13af copied to Drive (JLauncher-debug.apk), sha256
662d31c27cc8811e72b4dbf9dad943bbf39deb85f29ade6a486f08449d1aedf6. `words` pushed as 7a06d40a.

Second round (Mac, 31 Dec): the grey page came from typing with key events (the list pager took focus and drew Android's
focus highlight); fixed in the app theme (50b1f28d), older than Workout. A locked workout still allowed changes from the
first page; fixed in 49fefa00. Emulator checks of the fixes and of undo, locks, Year and backup restore passed. Left: the
phone build (the orchestrator picks the commit), then publishing from the PC.
