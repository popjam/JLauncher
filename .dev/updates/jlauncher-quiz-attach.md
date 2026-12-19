# Quiz pictures and attachments (goosepipe `jlauncher-quiz-attach`, moderate)

Orchestrator: Claude Opus 5.5 (PC thread). Repos: JLauncher (`~/JLauncher`, master) and T3 Mod (`~/t3-mod`, main).

## Decisions (quiz 2026-12-19)
- Both parts in one update: fix blank mockups, and the quiz box can add items like the other T3 boxes.
- Quiz box gets: Attach file, Take photo, Attach image, Screenshots (the recent-screenshots strip), same as New update and the summary reply.
- Not added: Add screen, Skills, Ask about it on mockups.
- Answers kept if the quiz is closed: user thinks it already works; check it, and make typed text and added items survive closing and reopening the quiz.
- Areas: You decide. Picks (orchestrator):
  - Added items belong to the question they were added on (T3's own ultraquiz does this: `attachmentsByQuestionId`). The agent receives them as file paths in that question's answer; a question with only files counts as answered.
  - Shown as the standard `T3AddedStrip` squares above the box on that question's page; tap opens, hold removes with Undo. Screenshot strip as on New update.
  - Arrow hold menu: the quiz actions first (Mock it up / New mockups, Shuffle, You decide), then Attach file, Take photo, Attach image, Screenshots.
  - Limits as New update: 10 items per send (whole quiz), images shrunk to ~2000 px JPEG, 10 MB images, 50 MB files. Uploaded one at a time on send, to the quiz's own machine (`?env=`), before the answers go.
  - Offline machine: existing quiz 503 handling; answers and added items are kept.

## Tasks
- t1 Mockups render (JLauncher, Opus). Root cause: `MockupRenderer` draws in a WebView never attached to a window; newer phone WebViews draw nothing, the blank bitmap is accepted, the dark empty slot shows. Fix: render in a WebView attached under the quiz page (bottom child of the fragment root, exact size, VISIBLE, hidden by the pager on top), removed before destroy; reject an all-transparent/flat capture (falls back to text only). Keep a placeholder while loading.
- t2 Server (T3 Mod, Opus subagent): phone answer accepts `attachmentIds` per answer; owner machine resolves them via the uploads map (`PhoneService.takeUploads`) into `attachmentsByQuestionId`; hub forwarding keeps them; send `width`/`height` for HTML mockups if known. Tests. Rebuild and install on PC and Mac.
- t3 Quiz box attachments (JLauncher, Opus): hold-menu actions, per-question added strip, screenshot strip, upload on send, answer JSON carries `attachmentIds`.
- t4 Drafts survive closing the quiz (JLauncher): verify; fix if not.

## Progress
- Plan agreed. Diagnosis done (see t1).
