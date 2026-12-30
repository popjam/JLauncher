# Wake-up alarms (moderate, 2026-12-30)

Own alarms in JLauncher that only stop once he is out of bed. Chosen mock-ups: `.dev/updates/wake-up-mockups/` on the Mac.

## Decided in the quiz
- Own alarm list. Way in: tap Home's clock, and Projects › JLauncher › Alarms. JLauncher's row in Projects shows the next alarm; tapping that hint opens the list.
- List: quick buttons on top (most used times, starting 7:00 7:30 8:00; "8 h"; "+"), then alarms with time, days and a switch. Tap the row = the alarm's page.
- Quick button = one alarm for the next such time, set at once, Undo bar "In 8 h 48 min".
- Every option is on the alarm's own page; a new alarm copies the last one. First alarm: 30 steps, one 5 min snooze, tap check, gets louder, vibrates, character screen.
- Tasks, any number, one after the other: scan a code, photograph a place, sums, steps, shake, type a sentence, NFC tag. "A surprise each day" does one of the ticked ones.
- Snoozes: number and length. Check after: Off / Tap (at 5 and 15 min, 1 min to tap) / More steps (50 within 15 min) / Lying still (still for 5 min). Failed = rings again with all tasks.
- Screens: Character, Plain, Sunrise, Red, Checklist.
- Volume is put back when turned down. Nothing but the tasks, or switching the phone off, stops a ringing alarm.
- Hold a row = Lock (same length as Lock everywhere, adds up): no switching off, changing, skipping or deleting until it ends. Also Skip next.
- Sound: the phone's alarm sounds or an own file; vibrate; gets louder over 30 s.
- Home: only the next alarm's time under the date from the evening before; tap = the alarm.
- During a call: one vibration, rings when the call ends. Nobody stops it: one hour (a setting), then quiet and "Missed".
- Assistant: set, change, turn off, skip, delete, lock. Never stops a ringing one, never touches a locked one.

## How
- `alarm/` pure and tested: `Alarm` (model, JSON), `AlarmTimes` (next ring, skip, words), `AlarmRun` (state machine: ringing, snoozed, checking, over), `AlarmTasks` (sums, sentence, steps, shakes, photo match).
- `AlarmStore` (prefs `alarms`, in the backup), `AlarmClock` (setAlarmClock, checks with setExactAndAllowWhileIdle), `AlarmReceiver` (fires, boot, update, time change), `AlarmService` (foreground, sound, volume, calls, wake lock), `AlarmActivity` (over the lock screen).
- The run is written to disk with the phone's boot number: process killed = goes on; phone restarted = over.
- A task that can't be done (nothing saved, sensor, camera or NFC missing, permission off) becomes steps; without a step counter the movement sensor counts. Five photos that don't match = 60 steps.
- Lock = `RowLocks` on the alarm's page.
- Refused while an alarm rings, snoozes or is being checked: changing or deleting it, on the phone and by the assistant; app updates wait.

## Tasks
plan, opinions, rules, ring, tasks, list, home, assistant, text, test, ship (T3 Updates).

## Known limits
- After a restart alarms are set again only once the phone has been unlocked once.
- NFC needs the phone unlocked; the page asks for that.

## Notes
