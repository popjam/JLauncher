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

## Review notes to build in (Neon second opinion, accepted)
1. `VoiceNotes.textOnly` skips `VoiceNotes.queue` (two recognisers at once on back-to-back) and never clears `working`
   (kept failures hidden from Journal's not-written list until restart). Route it through the queue, clear `working`
   and fire the pending listeners when it finishes. `Dictation.done` must capture `onEnded`, `onText` and the file per
   recording.
2. Quizzes don't go through `T3Outbox`; they send from `QuizSession` (no queue). Add pending-voice bookkeeping to
   `QuizSession`: a "send when ready" state treated like SENDING (`T3QuizFragment`, `WhereIWasPages` never restore it),
   `QuizLogic.readyToSend` (unfinished shuffles) checked before closing, and `sendNow()` deferring while any question
   still has words pending. Failure after close: back to idle, keep `QuizDraftStore` and attachments, notify. Ignore late
   words once the quiz is answered elsewhere (409 / sweep).
3. Middle question: only set `ComposeBar.writing` in the wait-then-send branch (otherwise the arrow locks); don't mark an
   empty question SKIPPED when moving on with words pending; capture the question and the box's target (own answer or a
   ticked option's note) at stop time so the words land there.
4. `T3Push.voiceNotSent` opens the quick sheet with one notification id: give it the destination (the quiz, the reply
   page's thread, New update's project draft) and its own id. Reply / New update: check signed in before closing; stop
   the page's `onPause` save from writing the emptied draft back; move `T3OldMail.repliedTo` to when the message
   actually goes; `unreachableWaits = true`; no toast on SENT; restore a failed draft merged with anything typed since.
5. Share one helper (e.g. `t3/T3VoiceSend.kt`) between the quick sheet, replies and New update: snapshot the draft, touch
   its files' mtimes, clear the draft, redirect the words, send or restore + notify. Pure parts unit-tested.
6. Setting: move "Send voice in background" to Settings › Projects › T3 (same pref key). Explanation (Neon's draft, final
   wording in the Neon text pass): "Tapping the arrow while recording moves on or closes the page at once, then turns it
   into text and sends it in the background. Personal Assistant's Stay open keeps the sheet open."

## Progress
- Quiz done, spec written, second opinion (Neon) folded in. Build delegated to the Mac.
- 2026-12-20 Mac build agent: built. Shared helper `t3/T3VoiceSend.kt` (send for drafts, `words` for the quiz); quick
  sheet, reply pages and New update use it. `Dictation.done` captures its own `onEnded`; `VoiceNotes.textOnly` goes
  through the queue and clears `working`. Quiz: `QuizSession.voiceWords` counts pending words per question and captures
  the box target; a send while words are pending waits in the new `QuizPhase.WAITING_VOICE` (closed like SENDING; You
  decide / Shuffle at once wait too). `ComposeBar.onStopAndSend` no longer locks the arrow; `stopThenSend()` is the old
  wait path. "Voice message not sent" opens the page it came from (`T3Push.EXTRA_PAGE`), one notification per page.
  Switch moved to Settings › Projects › T3 (same key). No toast on SENT for reply / New update; WAIT and refusals still
  toast. Unit tests: `T3VoiceSendTest`, `QuizVoiceWordsTest`; all unit tests pass.
- 2026-12-20 emulator (master c3280fc7 + docs): speech fed by writing `say` PCM into the live recording. Quiz middle
  question moved on at once, words landed in its own answer; last question closed at once and the mock got both answers
  (silent first question went as skipped); reply page and New update closed at once and reached the mock; silent New
  update: "Voice message not sent" notification, tap reopened New update with the typed text back; switch off: reply page
  waited then sent. Small emulator: setting row and explanation fit. Not checked: the quick sheet path (refactored onto
  the shared helper), a quiz failure after close, an offline machine (WAIT) after close.
- 2026-12-20 phone build from master 1180b8f4 on Drive, sha256 134db634…cdfc (Mac key, push in). Emulators stopped, locks given back.
