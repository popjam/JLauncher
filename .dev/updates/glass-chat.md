# Side button: picture on any screen, Glass chat and the reply bubble

Main thread: PC (Jomes) "Side button picture on any screen". Builds, tests and emulator: the Mac.

## Part 1: picture on any screen
The automatic picture existed only for the Overlay; James's side button opens the Chat. Chat and Card now take it too. Brief in the
Mac thread "Side button picture on any screen (Mac)". Released on its own, before part 2.

## Part 2: the see-through chat
James, 2026-12-30: "when you press the side button, the full assistant chat pops up, however it's transparent and you can see the
screen behind it … a glassy look … optional … clicking on the blank space could get you off the Assistant." On the mock-ups: "All
optional, default glass messages only".

Decisions (James):
- A new choice in Side button opens, "See-through chat", beside Overlay, Chat, Card and Voice note. What the side button opens now doesn't change by itself.
- Its look is a setting with all six looks: Clear, Light frost, Heavy frost, Glass messages only (default), Glass panel, Fade to dark.
- A tap on empty space closes it.
- Mock-ups: `glass-chat-mockups/` (0 = the chat today).

Decisions (made here):
1. It is the Chat in every rule: `T3QuickRules.opens`, `takesSideButton`, `rowRefuses`, `locked`, `T3Gate.cardsOnly`, the chat already in front, After sending, Record on
   open, pills, the automatic picture. One "is it the chat" test instead of a second path. Tests: for every lock state it refuses exactly as Chat does.
2. Settings `pa.sideButton` = `glass`, `pa.glassLook` (faded unless See-through chat is chosen), both `SettingDef`s, so the assistant can change them.
3. The app behind shows live through the translucent window. Frost is a small blurred copy of the picture taken at the press (one capture for both uses), made off the main
   thread, kept in memory only and dropped on close. No live or repeated captures.
4. No picture allowed (private app, password box, protected window) or none in time: no blur, a darker tint instead. Skip rules are never relaxed for the look. With
   "Add screen picture" off, the picture may still be taken for the frost only; it is then never saved or attached.
5. Readable on any screen: every fill under words keeps at least 4.5:1 contrast over white and over black (pure rule, tested). Words that stand on the page itself
   (status, "N added", waiting notes, dots) get a glass backing too. The chat's own colours (its style) tint the glass.
6. Empty space = anything that isn't a message, card, the face, pills, icons, or the box's row; a scroll or drag isn't a tap. Typed text stays as the draft; a recording
   longer than "ask before discarding" asks first, as Back does. In the normal chat a tap on empty space still opens the keyboard.
7. Lockdown: an app that becomes blocked (lockdown starts, a limit runs out, an app lock) while the see-through chat is over it is covered just as without the chat, and time
   spent with it showing isn't a way round a limit. Check how that works for the Overlay today and hold both to it.
8. A locked or blocked assistant, a request card and the lock page look as they do in the Chat.
9. Swipe up from the Overlay keeps opening the normal chat.

### After the second opinion (these win over the list above)
Names: the choice is "Glass chat", its setting "Glass chat style" directly under "Side button opens"; Clear, Light frost, Heavy frost, Glass messages (default),
Glass panel, Fade to dark.

10. Limits (7): `ForegroundStats` ends an app's time when a translucent JLauncher window opens over it, while the app stays visible. While Glass chat or the Overlay shows
    over another app, that time counts for the app, its limit is checked on time, and a block for it closes our window and shows the block. Tests for the counting rule.
11. "Is it the chat" also covers `T3Pages.phoneDim`, `QuickSheetActivity.show` (`fits`) and `onNewIntent`.
12. The page turns solid, and a tap no longer closes, whenever the assistant is blocked, only cards may show, or a request card is open, also when that starts while the chat is open.
13. Frost picture (4): Clear and Fade to dark never take one of their own. The skip check is separate from the "Add screen picture" switch, so a frost-only picture passes
    every skip rule; it never touches drafts, `autoShot` or a file. The small copy is made before the full picture is saved or recycled.
14. Speed: no hiding or waiting for Clear and Fade to dark when no picture is to be attached; frost-only waits 400 ms at most. The chat shows as soon as the picture is taken, with
    the tint first, and the frost fades in. One tiny blurred bitmap (about 100 px wide) shared by everything through one shader in screen coordinates, no allocation while
    drawing, dropped on close. The mic never waits.
15. Full-screen frost and fade sit behind `PullDismissLayout` and fade out with the pull. Rotation or a size change drops the picture for the tint.
16. Contrast (5): solved for the worst case over white and black, scrim included, by raising the fill's opacity. A fill of none gets a glass fill in this mode. Low-alpha words and the
    "Reply" hint are raised; `heldBubble` loses its whole-view alpha here; accents are checked against the glass, not `pageInk`.
17. Backing, only as wide as its content: reply suggestions, outline pills, the quote strip, words shown while speaking, names under icons, time stamps, the mood line, the status, "N added",
    queued and "Send again" lines, notes, the dots, the name label (no solid ring), a face without a shape.
18. Empty space (6): measured against what is drawn, since `HoldFrame` and the header are full width. About 10 dp around controls doesn't count, nor does the whole box area.
    The first tap closes an open hold row, menu or selection, or stops a fling. Ignored while sending, transcribing or taking a picture.
19. Glass panel grows upwards when the keyboard or a card opens, leaving a 48 dp clear strip to tap.

## Part 3: the reply bubble
James, 2026-12-30: "[the side button] opens up the recorder, and I need to stop, which then opens up the keyboard, and to minimize it just to read the reply … an assistant
bubble pops up that you can dismiss or open, and it could show a short version of the message in a text box." No more questions to him: everything below is decided.

Decisions (James, quiz 13:35):
- Speech bubble look (`glass-chat-mockups/reply-bubble.png`: face bottom left, bubble above it), "but it should use the custom char speech bubble": the character's own bubble, as on Home
  (`bubble` `{text, fill, tail, frame?}`, `t3/SpeechBubble.kt`, `t3/BubbleFont.kt`, the plain one in its colours without one), not a glass box.
- Every message from the assistant, its own included. Untouched for about ten seconds it shrinks to the face, which stays until tapped or swiped away.
- A long reply shows a written short version. A tap opens Glass chat over the same app.
- On from the start: the reply bubble, and the side button opens Glass chat (a one-time change of a stored or default Chat; he can change it back).

Decisions (made here):
20. A small `TYPE_ACCESSIBILITY_OVERLAY` window (as `helper/BreakBubble.kt`), only as big as the face and bubble, never focusable, so the keyboard and the app under it are untouched. No
    accessibility service = the notification alone. No timer or polling beyond the one shrink.
21. It starts from the assistant's push, wherever the notification would be posted, so T3 lock holds, blocks and `resolved` apply unchanged. The notification stays as it is. Requests (password,
    yes or no, approval) stay notifications and cards.
22. Not shown: screen off or locked, the assistant's chat, box or card on screen, a block screen, a call, a locked or blocked assistant. A `quiet` push, a full-screen or sideways app and an
    open keyboard get the face only.
23. Tap on the bubble or the shrunk face = Glass chat over the app through the same gates as the side button, with no recording and no keyboard, at the newest message. Swipe either way
    = gone. If the bubble showed the whole message, that marks it read; a short version doesn't. A new message replaces the old one. It leaves when the message is read elsewhere.
24. The face can be dragged up or down its edge; the place is kept. It never covers the navigation bar.
25. The bubble hides for the moment a screen picture is taken, and is never in one.
26. Settings on Side button, all with assistant actions: Reply bubble (Off, Side button replies, My answers, Every message = default), Shrinks after (seconds, 10; 0 = stays), Bubble opens
    (Glass chat = default, Chat). Each names what it does; no other new rows.
27. Side button messages: stopping with the key or the arrow sends and closes as today, so nothing opens the keyboard on the way to the reply. In Glass chat a tap on the mic to stop
    leaves the keyboard closed; it opens only when the box is tapped.
28. T3 Mod: an assistant message too long for the bubble (over about 140 characters, or with a list, table or code) gets `short`, one or two plain sentences by the inbox summary model
    (`summaryModel`), saved with the message and sent in `GET /assistant` and in a silent follow-up push. The first push isn't delayed. The phone waits up to 10 s for `short`, then
    shows the first sentences that fit. Only made while a paired phone has the bubble on. Older server or phone = the first sentences.

### After the second opinion on part 3 (these win over 20–28)
29. Gates (21–23): the notification only checks the T3 lock, so the bubble checks all four itself, on arrival and again on tap: `T3Lock.assistantLocked`, `T3Block.on`, `T3Gate.cardsOnly`,
    `RowGate.assistantLocked`. An open bubble or face goes at once when one starts or a block screen covers the app. The tap opens `QuickSheetActivity` with its own extra: Glass chat or Chat
    as set, never the card or a voice note, refused like the side button when locked.
30. Short version (28): the first push carries `shortPending: "true"` only when a short version is really being made; every other message shows at once. The short version comes as push kind
    `assistant-short` (`messageId`, `short`), high priority, 30 s to live, which touches neither the notification nor `T3Hold`. The phone waits 3 s, then shows the first sentences, and puts
    `short` in the open bubble when it comes later. `short` is one plain paragraph. The phone says `replyBubble` on `PUT /device` (on register and when switched).
31. Screen off removes the text at once (the face may stay); nothing is shown unless the screen is on and unlocked. The hide, one drawn frame and the restore for pictures live inside
    `ScreenGrab.take`, so every caller has them.
32. `BubbleFont` gets the missing common signs (`$ £ € @ # _ [ ]` and the like); curly quotes, dashes, ellipsis, bullets, new lines, Markdown and emoji are turned into what it has or
    left out. Never a `?` that wasn't written. Tested with real-looking messages.
33. Two tight windows, the bubble's removed on shrink, so touches beside them reach the app. The bubble is at most about a third of the screen high: smaller cells first (as `HomeBubble`),
    then cut at a sentence or with "...". Below the face when the face is in the upper half. The face keeps clear of the status and navigation bars; its place is a fraction of the height, checked again on rotation.
34. Read (25 stays for pictures): a swipe marks read only when the open bubble shows the full text, the message has no pictures, sounds, jobs or links to threads, and nothing earlier is unread
    (`markRead` is a cursor). Otherwise it only removes the bubble.
35. Which replies (26): the push and the message carry `messageKind` and `replyTo` (the answered `clientRequestId`s); the phone keeps the ids sent from the side button (pruned).
36. `resolved` for the assistant carries `messageId`; the bubble goes when its message is read, whoever holds the notification, and an older `resolved` leaves a newer bubble. Full screen =
    no status bar window; the chat is on screen = `AssistantPageFragment.front` or the side button's window. Nothing at all for `appInstalled` or during Bedtime.
37. Battery: a still face from the kept avatar data (no `AvatarNow.phone()`, no idle motion), one delayed shrink, no extra accessibility events, bitmaps freed.
38. Settings under a heading "Reply bubble" on Side button: Reply bubble (Off, Side button replies, Replies to me, Every message), Bubble shrinks after (5, 10, 20, 30 seconds, Never), Bubble
    opens (Glass chat, Chat); the last two faded when Off. In T3 Mod's `settingsPagesPlan.ts` with the phone's own fallback.
39. Keyboard (27): what opens it today is a tap on the recording strip (`ComposeBar.throwAway(keyboard = true)`); in Glass chat it stays closed, and the box doesn't take focus when a recording ends.

### On Home (James, 2026-12-30 14:49)
"Can you make it also show up on the home screen, the short bubble, and clicking on it should dismiss it. Also optional."
40. On a bare Home the message is said by the avatar already there, in its own bubble (`ui/HomeBubble.kt`, placed and sized as its lines are), not by a second face. A tap on the bubble only
    dismisses it, on Home; the avatar's tap still opens the chat. James, 14:49: "it should come from the Avatar. Like how the text
    generations do." So never a separate pop-up on Home: with no avatar there, only the notification and unread sign. Everywhere else a tap opens the chat.
41. It closes by itself after "Bubble shrinks after" (the avatar with its unread sign is what is left; Never = stays). The gates, read rule (34; a tap counts as the swipe), short version and
    `resolved` are the same. A message comes before a line the avatar was saying, and is never counted as one of its lines (weekly numbers, earned lines, `LineMemory`).
42. A message that came while another app was in front isn't said again on Home once its bubble was dismissed; if it had shrunk to the face, coming Home drops the floating face and leaves the
    unread sign.
43. Own switch `pa.replyBubbleHome` "Show on Home" under the heading Reply bubble, on by default, faded when Reply bubble is Off, with its assistant action like the others.

### Holding the bubble: dismiss or lock (James, 2026-12-30 14:50; wins over 24)
"when holding the bubble, instead of dragging it to the bottom to dismiss it, you should be able to drag it to the top to lock it, which makes it just constantly appear on the screen no matter
what. And you can always open the assistant from it."
44. Hold the bubble or face and drag: a zone with a cross at the bottom dismisses, a zone with a lock at the top locks it on screen (both appear only while dragging, icons only, a tick of
    haptics on reaching one). Dropped anywhere else, the face stays at that height on the nearer side edge. A quick swipe sideways still dismisses an unlocked one.
45. Locked = the face stays over every app until it is held and dragged to the bottom: full screen, keyboard, calls, Bedtime, after the screen was off, after a restart of the phone or the app
    (kept in prefs, put back when the accessibility service connects). A sideways swipe doesn't remove it, nor does reading the message elsewhere. New messages open their bubble from it and shrink back; quiet ones only
    mark it unread. A small lock on the face shows it is locked.
46. A tap on a locked face always opens the assistant as "Bubble opens" says, with or without a new message, through the same gates as the side button. While the assistant is locked or blocked the
    face stays without words, faded, and a tap shows the usual block. It never sits over a block screen, the phone's lock screen, the chat itself or a screen picture, and not on Home while
    the avatar is there. It opens nothing lockdown refuses.
47. Setting `pa.replyBubblePin` "Keep on screen" (off until he locks it) mirrors the lock both ways, with its assistant action; Reply bubble Off removes the face. No animation, polling or
    redraw while it just sits there.

## Tasks
- [x] Second opinion on part 2 (Neon)
- [ ] `short` for long assistant messages (T3 Mod, Mac)
- [ ] Glass chat and reply bubble: build and tests (Mac)
- [ ] Emulator: side button, Home, lockdown; all six looks over a light, a dark and a busy app, normal and 480x854; time from press to visible; memory after closing
- [ ] What's new, AGENTS.md, phone build; published from the PC
