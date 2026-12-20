# Instant voice send in T3 boxes

Goosepipe slug: `jlauncher-instant-voice` (tasks t1 quiz, t2 reply pages, t3 New update). Size: moderate.
Build machine: Mac (heavy work machine, per `machines`).

## Request
Tapping the red arrow while recording in a T3 box (anything but the Personal Assistant sheet) waits for the words to be
written out before it sends. It should send instantly instead, like the Personal Assistant sheet already does
(`QuickSheetFragment.stopAndSend`: closes at once, `Dictation.redirect` + `T3Outbox.send` when the words arrive).

## Decisions (quiz, 2026-12-20)
1. Applies to every `ComposeBar` box outside the Personal Assistant sheet: quiz questions (`ui/t3quiz/QuizPages.kt`),
   reply pages' bar (`ui/T3Pages.kt`), New update (`ui/T3NewUpdateFragment.kt`).
2. Quiz, a question that isn't the last: the arrow moves on to the next question at once; the words are added to that
   question's own answer when they're ready (same as typed text: next to any picks).
3. Last question / reply / New update: the page closes at once; the phone keeps writing the words out in the background
   and sends the message (through `T3Outbox`, same `clientRequestId` rules) as soon as the words are in. A quiz whose
   earlier questions are still being written out sends once all its pending words are in.
4. Writing out fails after the page has closed: "Voice message not sent" notification (`T3Push.voiceNotSent`), the
   recording stays in the Journal's not-written list (`keepOnFailure`), the draft (typed text, picks, files) is kept so it
   can be sent again. For a quiz: its picks and typed answers stay in `QuizDraftStore`.
5. Setting: the existing "Send voice in background" switch (`T3QuickStore.sendInBackground`, now under Settings ›
   Projects › T3 › Personal Assistant) controls it everywhere. Off = today's wait-then-send. Its label/explanation must
   say it covers every T3 box; consider moving it to Settings › Projects › T3 (builder's call, keep the pref key).
6. Back-to-back: starting a new recording on the next question while the previous one is still being written out
   works at once; recordings are written out one after another. Note: `Dictation.start` clears `onEnded` and `done`
   reads `onEnded`/`onText` from the singleton, so each pending recording must capture its own callbacks.
7. Going back to a quiz question whose words are still pending: nothing extra; consistent with the rest (the box looks as
   it does now right after a recording stops, and the words drop in when ready). No new indicator.
8. Closing a reply page or New update after the arrow: no toast; the page just closes and the message turns up in the
   Inbox once sent (offline machines still show "Waiting for <machine>" in the Inbox as today).

## Tasks
- t1 Quiz questions (middle: move on; last: close and send when all words are in). Owner: Mac build agent.
- t2 Reply pages bar. Owner: Mac build agent.
- t3 New update page. Owner: Mac build agent.
- Unit tests for any pure rules added (e.g. pending-words bookkeeping); `whats_new.md` dot point; AGENTS.md T3 section
  updated.

## Progress
- Quiz done, spec written.
