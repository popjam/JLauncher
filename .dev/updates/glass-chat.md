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

## Tasks
- [x] Second opinion on part 2 (Neon)
- [ ] Build and tests (Mac)
- [ ] Emulator: side button, Home, lockdown; all six looks over a light, a dark and a busy app, normal and 480x854; time from press to visible; memory after closing
- [ ] What's new, AGENTS.md, phone build; published from the PC
