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
- `helper/LiveDictation.kt`, one per recording, main thread + one feeder thread. Reads the recording's file up to
  `Recorder.written`. All sound is fed in real time, silence too. When behind (recogniser loading) pauses over 1.5 s are skipped
  to catch up; never faster than speech otherwise (a burst lost words before).
- He pauses the recording: 1.5 s of silence is fed so the last words settle, then nothing.
- Session ends by itself: if at least 1 s of quiet had been fed and no words are half-heard, what was heard is kept and a new
  session starts at the next sound (3 chunks early). Anything else = live is given up for this recording.
- An error before any words = the next of `DictationAudio.attempts` from the file's start; none left = given up.
- Stop: rest of file + 1 s silence fed, pipe closed, segments joined with `Transcript.raw`. Not finished 15 s after that = given up.
- Given up, no words, or far too few words for the amount of sound (`LiveRules.believable`) = the file goes through today's queue
  unchanged. The file is deleted only when words are delivered.
- One recogniser at a time: no live while a recording is being written out; the queue waits while live is running.
- `Dictation.done`, `redirect`, `onEnded` keep their meaning, so leaving a page, background send and quizzes need no change.
- As he speaks: words so far (settled + half-heard) above the recording strip in `ComposeBar` (3 lines, newest in view) and in the
  Journal popup. Never in the box or draft until he stops.
- Settings › Notes, beside Dictation language; `SettingDef`s `notes.transcribe` (live|after) and `notes.liveWords` (end|speaking), so
  the assistant can change them. Kept on the phone in prefs `voice_notes`.
- Log of the last 20 recordings without any words (when, length, live or the recording and why, wait after stop), shared with the
  assistant, so the result on his phone can be read without asking him to test.

## Testing
Unit tests for the rules. Emulator on the Mac: a clip fed into the mic or file, with pauses of 3, 8 and 20 s, long message (3 min),
forced fallback, both settings, every page, recording fixes still hold.
Only his phone can show: his recogniser with long silences, accuracy on his voice, wait after stop.

## Progress
- Spec written.
