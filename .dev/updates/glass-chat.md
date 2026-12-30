# Side button: picture on any screen, and the see-through chat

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

## Tasks
- [ ] Second opinion on part 2 (Neon)
- [ ] Build and tests (Mac)
- [ ] Emulator: side button, Home, lockdown; all six looks over a light, a dark and a busy app, normal and 480x854; time from press to visible; memory after closing
- [ ] What's new, AGENTS.md, phone build; published from the PC
