# Side button opens a quick overlay

James's phone: Unihertz Jelly Star, 480x854 px, about 320x570 dp.

## What he chose (quiz, final)
- The side button opens a small overlay at the bottom of whatever app is on screen. The app behind stays bright. Only the text box, with the
  assistant's face beside it. Above it one line: previews of what's attached on the left (red cross each), five round buttons on the right
  (Screen, Screenshots, Camera, Pictures, File).
- Recording starts at once. Pressing the side button again stops and sends. It closes at once; the reply comes as a notification.
- A picture of the app underneath is attached by itself, taken before the overlay shows. Nothing leaves the phone until he sends.
- No automatic picture in banking, payment and password apps (not authenticators). The phone finds them; the list can be edited. The Screen button still works there.
- Tap a preview = draw on it full screen: finger draws at once, four colours (red, yellow, blue, white), Undo, Text, Done. Text = type, then drag it into place.
- Swipe the overlay up, or tap the face = the full chat over the app, everything comes along.
- Closed without sending: typed words, added things and drawn-on pictures come back next time. The recording and the untouched automatic picture go.
  A cross in the box clears everything.
- Lockdown: works as usual, picture included. Assistant locked (T3 lock covering it, its block, its row's lock) = doesn't open. Phone locked = nothing.

## How
- `T3SideButton.OVERLAY` ("overlay") is the default; a stored "chat" is dropped once so the phone switches. Card, Chat, Voice note stay choices.
- Compact mode of `QuickSheetFragment` (the Card), assistant only, sharing its draft, mic and sending. Share still opens the Card. The Card stands in when
  the chat can't be used (signed out, older server), never when the assistant is locked.
- `ui/t3ui/ScreenSight.kt` + pure `t3/SightRules.kt`: before the overlay's window is added, on a worker with a 200 ms limit, ask the accessibility service which
  apps are in front and whether a password box is focused. Unknown, private app, password box, any JLauncher page but bare Home = no picture. Then take it; the overlay
  is invisible until the picture is in memory, at most 700 ms (a late one is dropped). The mic starts straight away. Black or refused = silently none.
- The automatic picture's id is remembered (`autoShot`), so an untouched one is dropped on close and on the next open. Drawing on it makes a new file with a new id.
- If nothing was said, typed or added by hand, the side button closes instead of sending a bare automatic picture. The red arrow sends it.
- Left by Home, a call or the screen going off: a recording under the "ask before discarding" time (10 s) goes, a longer one is written into the draft as today.
  Tap beside or Back asks first past that time, as Back does now.
- Draw: `DrawOverlay`/`DrawView` get optional colours and movable text; the quiz's look stays.
- Settings `pa.screenOnOpen` (on) and `pa.privateApps` (list), rows on the Side button page; T3 Mod's page plan gets the overlay choice and both rows.

## Tasks
overlay, screen, draw, settings, words, test, release (ids in Updates). Owner: the main thread.
