# T3 secrets and yes/no on the phone (moderate update)

Started 2026-12-21 on the PC (Opus 5.5 orchestrator). Updates entry: "JLauncher · Passwords and yes/no answers in T3 pages".
Asked for by the Personal Assistant: it signs in to websites by asking for passwords with T3's `request_secret`
(`delivery: "file"`, see `C:\Users\james\Personal-Assistant\notes\sign-ins.md`), and James answers from his phone.

## Decisions (quiz, 2026-12-21)

Scope
- Three kinds of request answerable on the phone: password requests (`request_secret`), yes/no questions (new), and
  permission requests (the existing approvals).
- Shown on: the thread's page (bottom, above the message box), an own Inbox row, a phone notification. Not the
  Personal Assistant quick sheet.
- One update covers T3 Mod (sends the requests, takes the answers; PC and Mac) and JLauncher.

Inbox row
- Hint is the kind only, no machine: `Password`, `Yes or no`, `Allow?`.
- Holding the row offers Decline (next to Snooze) for a password request.

Password box (mockup `t3-secrets-mockups/password-box.png`)
- A single orange-outlined box directly above the message box; the request's label is the placeholder inside it;
  an eye button shows/hides the text (dots by default); an X clears what's typed (it does not decline).
- No Decline on the page: not answering is how you decline (plus Decline in the Inbox row's hold menu).
- Several values in one request: one such orange box per field, stacked, each named inside (my pick).
- The red arrow sends the password; anything in the message box goes along as a note (typed or voice).
- The sign-in link moves to the arrow's hold menu as "Open sign-in page" (my pick).

Yes/no card (mockup `t3-secrets-mockups/yes-no-card.png`)
- Outlined card above the message box: the question, then No (outlined) and Yes (filled) buttons.

Permission card (mockup `t3-secrets-mockups/permission-card.png`)
- Same card: a title, the command in monospace, Deny, Always, Allow. Tapping a permission row in the Inbox opens the
  thread's page with this card (the old pop-up goes).

Answering
- Text in the message box (typed or recorded) goes with the answer, like a quiz's own answer.
- After sending a password or tapping an answer: a short toast, the page closes and returns to wherever you were
  (like sending a quiz).

Safety
- Eye button to reveal; dots by default.
- Screenshots are allowed (no FLAG_SECURE).
- Leaving the page (Home, another app, screen off) wipes what was typed at once. Never saved anywhere, never logged,
  never in drafts, Where I was or the outbox.
- During a T3 lock all three kinds still get through (their Inbox rows and thread pages open); nothing else in T3 does.

My picks (You decide)
- Yes/no: a new T3 Mod ask for agents (question + Yes/No), shown on T3 Mod's desktop thread too; agent gets "yes"/"no"
  plus any note.
- Notifications: same loudness and channel as quizzes; no answer buttons on the notification.
- Several requests in one thread: the oldest shows first; the next appears after answering.
- Answered on the computer or the agent stopped: the box/card disappears with a toast.
- The orange box and cards ride above the keyboard with the message box, at Jelly Star size too.

## Facts found
- JLauncher: approvals today are `ui/t3quiz/T3ApprovalSheet.kt` (a Sheet opened from the Inbox, `T3Folders.kt:606/620`).
  `T3Kind` has QUIZ, APPROVAL, STOPPED, DONE, WAITING; nothing for secrets.
- T3 Mod: `packages/contracts/src/secretRequest.ts` (answer `save` with `secret` or `values` per field, `decline`);
  the jlauncher-quiz mod doesn't expose secret requests yet.

## Tasks
- [ ] spec: technical design (T3 Mod API for secrets and yes/no, phone side), second opinion (Neon)
- [ ] server: T3 Mod jlauncher-quiz inbox items + answer routes for secrets and yes/no; the new yes/no ask
- [ ] phone: JLauncher bottom-of-page requests, Inbox rows, notifications, T3 lock pass, t3-mock routes
- [ ] test, release

## Progress
- 2026-12-21: quiz finished; decisions above.
