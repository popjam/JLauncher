# Live voice typing (moderate)

Asked 2026-12-22 by James through the Personal Assistant. T3 thread 51503d08 (PC). Base: master 9ee7f522, which has both
recording fixes (1bdd12c0, 6da222e5). They must keep working.

## What James wants
- Mic button and side key: same single press. Speech becomes text while he speaks instead of after he stops.
- Setting 1 "how": live (default) or record, then write out (today's way).
- Setting 2 "show words": all at the end (default; words sidetrack him) or as he speaks.
- The recording is always made and is the backup: live unavailable, failing or ending early = today's write-out from the file.
- Every mic: T3 boxes (reply, assistant chat, New update, quiz), the side key sheet, the Journal's popup, Voice note.

## Facts
- Today (`VoiceNotes.transcribe`): after stop, the WAV is fed through a pipe (`EXTRA_AUDIO_SOURCE`) to the on-device
  `SpeechRecognizer` in a segmented session, at speaking speed, so a 60 s message takes about 60 s. This works on his phone, so
  his recogniser takes fed audio, survives pauses of 1.5 s and long messages, and never opens the mic itself.
- So live needs no second use of the mic: `Recorder` keeps owning it and writing the file, and the recogniser is fed from the
  file as it grows. The keyboard's own voice typing can't be called by another app.
- Unknown until his phone runs it: silences longer than 1.5 s inside one live session, and how long the last words take.

## Design
- `helper/LiveDictation.kt`, one per recording. One thread reads the recording's file up to what is written and cuts it into stretches: one starts
  just before a sound and ends at a 2 s pause, when the recording is paused, or at the end. Each stretch is one recogniser session, fed whole in real
  time (1.25x when behind) plus 1 s of silence, then closed by us, so the recogniser never sees a long silence and always gets to finish.
- A stretch counts only if the session ended after we closed it, nothing is half-heard and there are enough words for the sound. Otherwise it is
  tried again from the file once (no words twice = it was noise; a busy recogniser gets more tries; an unsupported way of listening moves to the next of `DictationAudio.attempts`), then live is given up.
- Stop: not all in 10 s after the last sound was due = given up.
- Given up = the file goes through today's queue unchanged. The file is deleted only when words are delivered.
- One recogniser at a time: no live while a recording is being written out; the queue waits while live is running.
- `Dictation.done`, `redirect`, `onEnded` keep their meaning, so leaving a page, background send and quizzes need no change.
- As he speaks: words so far (settled + half-heard) above the recording strip in `ComposeBar` (3 lines, newest in view) and in the
  Journal popup. Never in the box or draft until he stops.
- Settings › Notes, beside Dictation language; `SettingDef`s `notes.voiceToText` (live|after) and `notes.liveWords` (end|speaking), so
  the assistant can change them. Kept on the phone in prefs `voice_notes`.
- Log of the last 20 recordings without any words (when, length, live or the recording and why, wait after stop), shared with the
  assistant, so the result on his phone can be read without asking him to test.

## Testing
Unit tests for the rules. Emulator on the Mac: a clip fed into the mic or file, with pauses of 3, 8 and 20 s, long message (3 min),
forced fallback, both settings, every page, recording fixes still hold.
Only his phone can show: his recogniser with long silences, accuracy on his voice, wait after stop.

## Progress
- Spec written.
- Second opinion (Neon): reopening after the recogniser ended by itself could drop a short word unseen, skipping pauses while behind could skip soft
  speech, and a blocked pipe could hang. Taken: we end each stretch ourselves, nothing inside a stretch is skipped, the pipe never blocks.
- Code written on the PC, not compiled yet.
- Mac, 2026-12-23: compiled first time, unit tests and assistant tests pass. Two fixes: a stretch that failed and then
  gave no words is no longer dropped as noise; a stretch gets 30 s to end (was 10). On the emulator: 3 min live with
  nothing lost or doubled and 0.9 s wait; side key twice, pause/resume, recogniser killed mid-recording, After I stop,
  Journal in the background all right. Not run there: quiz, New update, screen off, assistant settings end to end.
  Only the phone can show: long silences, accuracy, real wait, and whether the first stretch ever hangs.
- Second round on the Mac: cold start patch (`live-voice.patch`), timings, two messages in a row, settings through the assistant, CPU.
- Release: one shared phone build with the recording fix (thread fca14d1f, still testing) and automatic updates (thread 29042624, 4cb7906b).
  Only after the recording fix thread says its checks passed. Build from a clean origin/master, copy to Drive, then in WSL
  `python3 tools/release/publish.py --tested "<what>" --sha256 <Mac's>`; tell thread 29042624 the commit. Don't publish 252b5d06….

- The shared build also carries the smarter assistant's phone parts (thread 6af39c84, 18518c29): tell that thread the published commit too. "Not responding"
  was seen on the emulator by three threads on a busy Mac; the live voice agent is checking the traces.


## Round 2 results (2026-12-23, emulator, 8 s clip)
- Stop to words, side key sheet: cold live 6.6, 9.3, 6.8, 6.5, 7.1 s; warm live 7.7, 5.8, 6.0, 6.0, 6.0 s; cold "After I stop" 11.6, 14.5, 18.6 s. All live runs stayed live.
- Warm under 3 s not reached on the emulator. Partial results, names and catch-up speed switched off one at a time made no real difference.
- 60 s in the chat box: app CPU 46% live, 54% "After I stop"; recogniser 49% while recording live; stop to words 29 s live, 47 s after.
- Seen once: a session that never reported ready for over 60 s, just after the app was force-stopped.
- Not run: the assistant settings end to end (the emulator has no assistant pairing).
