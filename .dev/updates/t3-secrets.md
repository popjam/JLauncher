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
- 2026-12-21 T3 Mod lane (Mac): server side done and pushed to t3-mod main: 698662f79c (ask_yes_no + desktop card),
  42ca7d0083 (T3 lock rule), 9d4b1331c6 (phone routes, SecretNotes, userNote, pushes), 5330779697 (inbox items, link/secret,
  approval note, alerts), b734153c5a (Raycast filter), 50ba0587fa (AGENTS.md), eca048751f (note fix found by hand).
  Checked by hand on a scratch server: secret item shape (fields, delivery, message), POST /secrets with fields mismatch
  (400), bad JSON (400), save with note (200, agent got userNote), second answer (409 already_answered), yes/no item
  (quiz.yesNo, detail, options no/yes) answered with a note (agent got yes + note); no value or note in any log.
  Differences from the spec, for the JLauncher lane:
  - Every refusal of POST /secrets is `{error, reason}`; reasons: already_answered, not_found, agent_stopped (409),
    fields_mismatch (400), outdated (409 "<machine> needs a T3 update."), insecure_link (403, peer link not
    Tailscale/loopback). 503 offline and 404 mod off stay `{error}` only. Key the toasts on `reason`.
  - requestId (turn item id) contains `%` and `:`; URL-encode both path segments.
  - A body that isn't valid JSON is 400 "The request body is not valid JSON."; a body that doesn't decode is 400
    "The answer is not valid." (no echo). Over 16 KB: 413.
  - SecretNotes is set just before SecretRequests.answer, not inside its lock (keeps upstream untouched); a note is
    placed only if none waits for that request, and a failed answer removes only its own.
  - ask_yes_no's tool row reuses the quiz summary kind (no t3ToolSummary change).
  - Evals (evals/) not run for the new tool description.
  - Approval note checked by unit test only (no live approval prompt on the scratch server).
  Installed on the Mac as T3 Mod 0.1.68 (t3-mod main eca048751f), running. PC install left to the orchestrator.
- 2026-12-21 JLauncher lane (Mac): built c072ffb3 (everything the spec gives the phone), 1ee0bd45 (no photos prompt on
  request pages, header icon follows the request shown, Decline's hold icon), 23e688f0 (refusals keyed on T3 Mod's `reason`;
  `outdated` and `insecure_link` keep the page and values; a 403 `insecure_link` no longer signs the phone out), and the
  last commit (slot cap counts the page header; a card or first password box stays whole). 1008 unit tests pass.
  Tested on the emulator against t3-mock (normal size, then 480x854): passwords single and two-field (eye, X, blank
  refused, note sent, Mac offline keeps values, leaving wipes), yes/no (Yes/No, own words, Yes while recording waits for
  the words), permission (Deny with note, Allow, Always; no Always when the agent can't offer it), two requests in one
  thread, answered elsewhere, no longer waiting, agent stopped, Inbox hints, hold Decline, Clear keeps passwords,
  password and yes/no notifications (no buttons) open their page, T3 lock (requests open and answerable, Inbox only
  requests, the rest refused). Non-Tailscale refusal by unit test only. Shots in `.dev/updates/t3-secrets-shots/`.
  Deviations: Yes/Allow text is white on amber (the standard card button), not black as in the mockup. On the Jelly Star
  with the keyboard up there isn't room for the request text and the controls, so the slot keeps its first control whole
  (up to 85% of the free room) and the request text and header slide behind it until the keyboard closes. t3-mock now
  sends `reason` on secret refusals. Left: nothing on the phone side; not tested against a real T3 Mod.

## Technical design

Written 2026-12-21 (Mac). Covers both lanes; the decisions above are fixed.

### Shapes chosen
- **Password** = a new inbox kind `secret`, built from upstream `secret_request` turn items (`request_secret`). Answered
  through the existing `SecretRequests.answer` (same path the desktop card uses), so the desktop card flips to
  "Saved securely" by itself.
- **Yes/no** = a new orchestrator tool `ask_yes_no` that records an **ultraquiz** with one question, options `no`/`yes`
  and a `yesNo` marker. Reuses storage, runtime request, cancel-on-run-end, inbox, pushes, `Stop update`, the T3 lock
  screen and the desktop panel. On the wire it stays `kind: "quiz"` with `quiz.yesNo: true`, so an old phone and Raycast
  still show and answer it as a one-question quiz.
- **Permission** = the existing `approval` kind; only its phone UI moves (sheet → thread page card) and it gains a note.

### API (T3 Mod `jlauncher-quiz`, all under `/api/mods/jlauncher-quiz`, `?env=` as today)
- `GET /inbox` items gain:
  - `secret`: `{kind:"secret", id:"secret:<thread>:<turnItemId>", requestId:<turnItemId>, label, reason, url?,
    placeholder?, fields?:[{name,label,placeholder?,secret}], delivery?:"file", ...ItemBase, ...InboxItemCommon}`.
    Listed only while `secretStatus == "pending"` and its run is live (same rule as `waitsOnUser`). Key is the usual
    `requestKey(env, thread, requestId)`, so snooze, `dismissedRequests` and hub routing work unchanged.
  - `quiz` items of a yes/no: `quiz.yesNo: true`, `quiz.detail?` (Markdown the agent gave); one question id `q`,
    options `no`, `yes`, `allowCustomAnswer: true`; `shuffleAvailable` false, `youDecide` false.
  - `secret`, yes/no `quiz` and `approval` all gain `message?`: the run's latest assistant message (cut at 8 000 chars),
    for the page body when the request has no text of its own.
- `POST /secrets/<thread>/<requestId>?env=`, body (max 16 KB) mirrors `SecretRequestAnswerInput.answer` plus a note:
  `{answer:"save", secret:"…"}` | `{answer:"save", values:{<field>:"…"}}` | `{answer:"decline"}`, each with optional
  `note` (≤ 2 000 chars). `200 {}`. Errors: 409 `already_answered` / `not_found` / `agent_stopped` (their upstream
  sentences), 400 `fields_mismatch`, 503 `<machine> is offline.`, 404 mod off. Never queued, never retried by the phone.
- `POST /quizzes/<thread>/<request>/answers` (unchanged) answers a yes/no: `[{questionId:"q", status:"answered",
  picks:[{optionId:"yes"|"no"}], customAnswer?:<note>}]`.
- `POST /approvals/<thread>/<request>` body gains `note?` (≤ 2 000). After the decision the owner sends the note to the
  thread as an ordinary phone reply (`creationSource: "mobile"`, same intake as `POST /threads/<id>/reply`):
  `About "<summary>" (Allowed | Always allowed | Denied): <note>`.
- Peer link: `POST link/secret {key, answer…, note?}` (owner check like `link/approval`); `link/approval` gains `note`.
  The hub reports a peer's 404 as 409 `"<machine> needs a T3 update."`.
- Note for a password: the owner keeps it in an in-memory `SecretNotes` map (turnItemId → note, 15 min TTL, cleared on
  read) set just before `SecretRequests.answer`; `requestSecret` (hook `mod:jlauncher-quiz` in
  `OrchestratorMcpService.ts`) adds `userNote` to whichever result it returns (`saved` or `declined`). Contract:
  optional `userNote` on every `OrchestratorMcpRequestSecretResult` variant ("What the user wrote with the answer").
- Pushes: new `PushKind` `"secret"` (title `<Project> · <thread>`, body = the request's `label`), yes/no goes as
  `quiz` with body = the question; both carry `pushId` and take part in receipts/resends; `resolved` clears them.
  AlertRouter: `secret` follows the `quiz` alert rule (no new setting). Mac `t3LockAlertAction` "Urgent only" lets
  `secret` and yes/no quizzes through like approvals; "By type" uses the approvals switch for them.
- Logging: the secret route logs only `{answer type, field names, hasNote}`; body decode errors are replaced with a
  fixed sentence (no echo); no span attributes from the body; `SecretNotes` never logged.
- Raycast: `raycast/src/lib/inbox.ts` leaves `secret` items out (answer on the phone or in T3).

### Old peers
- New phone + old server: no `secret` items, no yes/no (tool missing), `note` on approvals silently dropped (Schema
  ignores extra keys). Nothing breaks.
- Old phone + new server: `secret` items and pushes are skipped by `T3Models.item` / `T3Kind.of` (unknown kind);
  yes/no shows as a plain one-question quiz; approvals unchanged.
- Machines on mixed builds: an old peer never lists secrets; answering through a peer that lacks `link/secret` → 409
  "needs a T3 update".

### Yes/no ask for agents (T3 Mod)
- Tool `ask_yes_no` (orchestrator toolkit, `mod:ultraquiz`, `alwaysLoad`, hidden like `ultraquiz`): input
  `{question (≤300), detail? (Markdown ≤4 000), timeoutMs?, clientRequestId?}`. Description: "Ask the user one yes/no
  question. Blocks until answered. Returns yes or no plus anything the user wrote."
- Handler: same active-run checks as `ultraquiz`; `UltraquizService.record({… questions:[q], yesNo:{detail?}})` then
  `await`. Result: `{status:"answered", answer:"yes"|"no"|"other", note?}` (`other` = only a note) |
  `{status:"cancelled"|"timed_out", note}`. Fails `capability_denied` when Ultraquiz is off ("Ask in chat instead.").
- `UltraquizItemState.yesNo?: {detail?}`; shuffle, mockups and You decide refused (400) for it.
- Desktop (`apps/web/src/mods/ultraquiz/UltraquizPanel.tsx`, `PendingInputPanel.tsx`): a yes/no quiz renders as a
  compact card in the thread: the question, `detail` as Markdown, the panel's own-answer box as the note, No (outlined)
  and Yes (filled) buttons that send at once. No nav, shuffle or You decide. Tool row in
  `packages/shared/src/t3McpToolPresentation.ts` and `packages/client-runtime/src/t3ToolSummary.ts`.

### JLauncher: the thread's page
- "The thread's page" is `T3SummaryPageFragment` for every kind. `T3Open.route`: `SECRET`, `YESNO`, `APPROVAL` →
  `T3SummaryPageFragment.route(item)` (no pager; left out of the finished-replies swipe). `T3ApprovalSheet` is deleted.
- The page asks `T3Requests.pendingFor(items, threadId)` (oldest `at` first) on start and on every inbox change, so a
  finished reply's page of the same thread shows the request too. Body text: the request's own text (secret `reason`,
  yes/no `detail`, approval `detail`) else `message`; Markdown as in replies. Header icon: `T3Icons.KEY`
  (password/permission) or `QUESTION` (yes/no).
- Slot: new `ui/t3ui/RequestSlot.kt` (a vertical `LinearLayout`) inserted into the page's existing `bottom` bar
  directly above the `ComposeBar` (below the amber "N added" line). The bar already rides on the keyboard through the
  page's IME padding, so the slot rides with it; the cards' scroll view's bottom margin follows the bar's height (the
  existing layout listener). The slot is capped at 45% of the space above the keyboard and scrolls inside
  (focused field kept in view), so 8 fields or a long command still fit at Jelly Star.
  - Password: one `SecretField` per field (or one for a no-fields request): orange 1.5 dp rounded outline
    (`T3Colors.AMBER`), the field label (or `placeholder`/`label`) as the hint inside, eye toggle and X (clears, does
    not decline) at the end. `secret: false` fields (e.g. email) show plain text without the eye.
  - Yes/no: outlined card: question (Markdown, bold), No (outlined) and Yes (filled, page colour) standard card buttons.
  - Permission: outlined card: title by `approvalKind` ("Run a command", "Change files", else "Allow?"), `summary` in
    monospace on a dark amber box (max 6 lines, scrolls), Deny / Always (only when `canAlwaysAllow`) / Allow.
- Arrow and voice: with a password slot the arrow sends the password (refuses with a toast while any secret field is
  empty) and the box's text as `note`; with a card the arrow toasts "Tap an answer" and the buttons send. While
  recording, any of these sends uses `ComposeBar.stopThenSend` (waits for the words, no background send), so the note
  is in before the answer goes; Instant voice send is off on these pages while a slot shows.
- Arrow hold menu adds "Open sign-in page" (secret with a safe `url`, `T3Links.safe`), opened with
  `FilePicking.active` set so Back returns to the page.
- After a successful answer: toast "Sent", draft cleared, page closes and returns where you were (the quiz's close path
  and `BackToApp`). 409 → slot removed, toast "Request closed". 503 → toast "<machine> offline", page and typed values
  stay (still in memory). Other errors → toast with the server's sentence.
- Answered elsewhere / agent stopped: while a slot shows the page refreshes the inbox every 5 s (only while started)
  and on `resolved` pushes; when the request is gone the slot is removed, fields wiped, toast "Request closed".

### JLauncher: keeping the password only in memory
- `ui/t3ui/SecretField.kt` (`AppCompatEditText`): `isSaveEnabled = false`, `freezesText = false`, input type password
  (eye → visible password, still no suggestions), `IME_FLAG_NO_PERSONALIZED_LEARNING`, `importantForAutofill = NO`
  (no "save password?" prompts), copy/cut removed from its selection menu (paste kept), `wipe()` clears the Editable.
- Wiped in the fragment's `onStop` (Home, another app, screen off, theme `recreate()`), `onDestroyView`, after a send
  and when the request goes. No field, static, prefs, draft (`T3Drafts`), outbox (`T3Outbox`), progress or kept item
  ever holds a value; `T3Drafts.keepItem` keeps only the request's description.
- `WhereIWasPages.boxOf`/`applyBox` skip `SecretField`, so Where I was keeps only the message box.
- Sent only by `T3Api.answerSecret` → `raw()` with the paired token (no `Log`, `T3Failure` carries only the server's
  error sentence); the JSON string is built in the call and dropped. FLAG_SECURE not set (decision).

### Inbox, hints, hold menu, lock, notifications (JLauncher)
- `T3Kind` gains `SECRET("secret")` and `YESNO("yesno")` (`YESNO` = a parsed `quiz` with `yesNo`). Hint words
  `Password`, `Yes or no`, `Allow?` (approval's word changes), never with "· machine" (`T3Inbox.hint`); offline and
  snoozed hints as today. Inbox summary plurals for the T3 row: passwords and yes/no count with quizzes.
- Hold menu: `SECRET` → Snooze… + Decline (`answer:"decline"`, no confirm sheet, toast "Declined"); `YESNO` and
  `APPROVAL` keep Snooze + Stop update.
- T3 lock: new `T3Lock.Surface.REQUEST`, never locked; `T3Gate.refusesItem` maps the three kinds to it; summary pages
  showing a request pass `lockedPage` and `T3Grace`. During a lock the Inbox list opens when it has a request and shows
  only those rows (`T3Inbox.duringLock`); the T3 folder's Inbox row stays tappable then. Everything else in T3 stays
  locked. `T3Hold.route`: `SECRET`/`YESNO` follow the approvals rule (Urgent only lets them through).
- Notifications: `SECRET` and `YESNO` post on the quiz channel with quiz loudness, no action buttons; tap opens the
  thread page (`T3Open.fromNotification`, over the current app with `BackToApp`). Approval notifications keep Allow /
  Deny / Snooze.

### t3-mock (`.dev/bin/t3-mock`, local)
- Sample items: PA "Bank sign-in" secret (label "Bank password", reason with a link, `url`), a Mac secret with fields
  `email` (secret false) + `password`, a yes/no quiz with `detail`; each with `message`.
- `POST /secrets/{t}/{r}?env=`: logs and records in `/_state.secrets` only `{answer, fields:[names], hasValue, note}`,
  never values; 409 after `/_answered/…` or `/_vanish/…`; `/_stopped/{t}/{r}` makes it 409 `agent_stopped`; 503 while
  the Mac is offline; 400 when field names differ. Approvals record `note`.
- `POST /_add {"kind":"secret"|"yesno"}`; `GET /_push?kind=secret|yesno` prints the test broadcast.

### Tests
- T3 Mod: `inbox.test.ts` (secret items listed only while pending and live, fields, `message`, dismissed hidden;
  approval note sent as a reply after the decision); new `SecretNotes.test.ts` (set/read-once/TTL); answer route mapping
  of every `SecretRequestError` to status, body limit, no value in logged annotations; hub forwarding and peer-404 → 409
  (`routing.test.ts`); `UltraquizService.test.ts` (yes/no record, result mapping yes/no/other/cancelled/timed_out,
  shuffle refused); `OrchestratorMcpService.activity.test.ts` (`userNote` on saved and declined); `t3Lock.test.ts`
  (urgent lets secret and yes/no through); `UltraquizPanel.browser.test.tsx` (compact yes/no card sends with note).
- JLauncher (`app/src/test`): `T3ModelsTest` (secret single/fields, yes/no → YESNO, unknown kinds skipped);
  `T3InboxTest` (three hints without machine, `duringLock`); new `T3RequestsTest` (oldest pending per thread, secret
  body: `secret` vs `values`, blank field refused, blank note left out; yes/no and approval bodies; outcome by status:
  200 close, 409 closed, 503 keep); `T3HoldTest`, `T3LockTest` (REQUEST never locked).

### Files
- T3 Mod: `packages/contracts/src/mods/ultraquiz.ts`, `packages/contracts/src/orchestratorMcp.ts` (`userNote`),
  `packages/contracts/src/mods/t3Lock.ts`; `apps/server/src/mcp/{OrchestratorMcpService.ts,toolkits/orchestrator/tools.ts,
  toolkits/orchestrator/handlers.ts}`; `apps/server/src/mods/ultraquiz/{UltraquizService.ts,quizState.ts}`;
  `apps/server/src/mods/jlauncher-quiz/{phoneWire.ts,http.ts,PhoneService.ts,PushService.ts,SecretNotes.ts (new)}`;
  `apps/server/src/mods/inbox/{items.ts,LocalInbox.ts,InboxHub.ts,linkHttp.ts,linkWire.ts,AlertRouter.ts}`;
  `apps/web/src/mods/ultraquiz/{UltraquizPanel.tsx,PendingInputPanel.tsx}`; `packages/shared/src/t3McpToolPresentation.ts`,
  `packages/client-runtime/src/t3ToolSummary.ts`; `raycast/src/lib/inbox.ts`; `AGENTS.md` (phone API, upstream touch points).
- JLauncher: `t3/{T3Models.kt,T3Api.kt,T3Inbox.kt,T3Push.kt,T3Hold.kt,T3Lock.kt,T3Requests.kt (new)}`;
  `ui/{T3Pages.kt,T3Folders.kt,T3Gate.kt,T3Grace.kt,WhereIWasPages.kt}`; `ui/t3ui/{ComposeBar.kt,RequestSlot.kt (new),
  SecretField.kt (new)}`; delete `ui/t3quiz/T3ApprovalSheet.kt`; `res/values/strings.xml`; `assets/whats_new.md`;
  tests above; `AGENTS.md` (T3 project section); `.dev/bin/t3-mock` + its README.

### Tasks
- [ ] T3 Mod lane (Opus subagent on the Mac checkout, then PC + Mac installs): secret items + route + link + SecretNotes +
  `userNote`; approval note; `ask_yes_no` + desktop card; pushes/alerts/lock rule; Raycast filter; tests; AGENTS.md.
- [ ] JLauncher lane (Opus subagent): kinds and parsing, `T3Requests`, slot/fields on the thread page, ComposeBar hooks,
  wipe + Where I was, Inbox hints/Decline, lock pass, notifications, strings, What's new, tests, t3-mock.
- [ ] Orchestrator: Neon pass on user-visible text, emulator check against t3-mock (normal + Jelly Star), release.

### Risks and open questions
- Plain http on the LAN: the password crosses the same channel as the token today (Tailscale is encrypted, home Wi-Fi
  is not). Option: refuse secrets unless the server URL is Tailscale (`100.64.0.0/10`, `*.ts.net`) or loopback/emulator.
  Not in the decisions; left as is unless James says otherwise.
- Approval note as a follow-up reply: it reaches the agent as a steer after the decision; on providers whose steer
  restarts the run it may interrupt the step just allowed. Fallback if testing shows that: send it with
  `explicitQueue` (arrives after the run).
- `requestSecret` result change touches upstream code (one marked hook + optional contract field); keep it tiny for
  `t3-patch`.
- The decisions say notifications have no answer buttons; this design keeps the approval notification's existing
  Allow / Deny (applies the "no buttons" rule to the two new kinds only). Confirm.
- "Tap an answer" toast for the arrow with a card showing is a new UI string; alternative is sending the box text as
  the own answer (yes/no `other`). Picked the toast to keep the answer explicit.

## Second opinion (Neon, 2026-12-21): what we act on
Full review: T3 thread "Second opinion: T3 secrets spec" on the PC. These override the Technical design where they differ.
1. Request pages get their own non-pager destination for `T3SummaryPageFragment` (the summary destination is
   `T3SummaryPagerFragment`, whose `pagerOrder` would swipe into DONE/STOPPED replies, leaking them during a T3 lock).
2. Yes/no pushes carry `yesNo: "true"` in the FCM data; the phone parses `quiz`+`yesNo` as YESNO before routing (so
   `T3Hold` lets it through a lock); `AlertRouter` checks `item.quiz.yesNo` before `t3LockAlertAction`.
3. `InboxHub.isRequestEvent` also refreshes on `secret_request` turn items (live push and resolved). Check AlertRouterCore,
   `desktopUrl`, `alertText` handle `secret`.
4. Transport: the phone sends a password only when the server URL is https, Tailscale (100.64.0.0/10,
   fd7a:115c:a1e0::/48, *.ts.net) or loopback (plus 10.0.2.2 in debug builds). Otherwise the arrow toasts
   "Connect to Tailscale to send passwords" and nothing is sent. The PC-Mac peer link for `link/secret` must also be
   Tailscale or loopback, else refuse.
5. Logging: strip Schema ParseError `cause` from errors on `POST /secrets` and `link/secret` (it embeds the input);
   `InboxHub.callPeer` never logs bodies. `SecretField`: `TYPE_TEXT_FLAG_NO_SUGGESTIONS` too, no drag-and-drop or
   share/process-text, overwrite the Editable before clearing; zero the request bytes after writing. The Where I was
   snapshot runs before `onStop`: skip `SecretField` (and any password inputType) and never keep request pages.
   Autofill stays off for all fields (decision: values never kept; leaving the page wipes).
6. While a request shows: hide `RecentShotView` and the "N added" line, and the arrow's hold menu keeps only Copy all
   and Open sign-in page. `FilePicking.active` is cleared on resume after Open sign-in page. `T3Drafts.keepItem` and
   `T3ItemJson` round-trip the new descriptive fields (never values). The icon is `FolderIcons.KEY`.
7. `ComposeBar.stopThenSend(action)` takes the action to run when the words are in (so Yes, No, Allow, Always, Deny work
   while recording); request buttons and the arrow are disabled while transcribing and while the POST is in flight.
   Status 0 (unreachable) keeps the page and values like 503. Non-secret fields must not be blank either.
8. Several requests in one thread: after a successful answer, if `pendingFor` still has one for this thread, stay,
   toast "Sent" and show it; close and go back only when none is left.
9. Inbox Clear skips SECRET items; during a T3 lock the Clear button, queued and closed rows are hidden;
   `T3Gate.lockedPage` allows INBOX when `T3Inbox.duringLock` is non-empty; the T3 row hint counts only requests then.
   A slot that disappears during a lock closes the page at once (`T3Grace.recheck`). No "gone" toast for this
   phone's own answer.
10. `SecretNotes`: set inside `SecretRequests.answer`'s lock right before dispatch; deleted if dispatch fails.
11. Jelly Star with the keyboard up: the slot is capped so at least ~72 dp of body stays visible; the request header is
   compact; Deny, Always, Allow wrap (Always to a second row) rather than clip at +30-50% T3 text size. Check the
   hold-menu word "Open sign-in page" wraps acceptably; if not, use "Sign-in page".
12. Approval notifications keep their existing Allow and Deny buttons (an existing feature; the "no buttons" pick covers
   the two new kinds). `SECRET` and `YESNO` use the quiz channel; no new channels.
13. Approval note: Deny sends it as a normal reply; Allow and Always use `explicitQueue` (after the run). A failed note
   send still returns 200 and is logged without its text. The arrow on a yes/no card with text in the box sends it as
   `other` (note only); with an empty box, or on a permission card, it toasts.
14. Words: Inbox hints Password, Yes or no, Allow?. Toasts: Sent, Declined, "No longer waiting" (vanished), "Already
   answered" (409 already_answered), "Agent stopped" (409 agent_stopped), "Pick Yes or No" (yes/no card, empty box),
   "Pick Allow or Deny" (permission card), "Enter <label>" or "Fill in all fields" (empty password), "Connect to
   Tailscale to send passwords". Permission card titles: Run a command, Change files, else Permission. The T3 row's
   hint counts passwords on their own ("1 password", "2 passwords"). Placeholders prefer the request label.
