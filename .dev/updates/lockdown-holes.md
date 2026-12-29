# Close the ways around lockdown; Assistant chat as a block option

Moderate update. Thread b932b98b (Mac). Hard rule: only stricter. Never end, pause or weaken James's running lockdown (until Wed 30 Dec 7:59 am,
Reddit app locks until about 1:40 pm), not for testing either. Tests use an emulator and a test pairing only. The PC part is dropped (James, 29 Dec).

"Held" = lockdown on (breaks count), an app lock or a T3 lock running.

## 1. Lockdown tool (tools/lockdown-pa, tools/assistant)
- While held, `plan` and `confirm` refuse every loosening change, whatever the unlock or grace: end, unblock, easier unlock, more break time,
  removing schedules, places, screen time locks, `unlock <n>`. A break earned and the stricter changes stay.
- `t3-settings` counts opening something as loosening. Settings that loosen are refused in `settings set`. Undo that loosens: the phone refuses it, the tool
  refuses cancelling a waiting lockdown change while held.
- `status` lists the assistant's chat. `block "Assistant chat" --phone`.

## 2. Phone
- Commands from the assistant that loosen are refused while held, unlock proof or not (`AssistantRules.check`, `RemoteRules`).
- `end`, `set` and `blockItem` that loosen are refused from anywhere while "Don't allow ending early" is on or a timer runs. The shared list can't unblock then either.
  A Mac change made before this lockdown began still counts.
- "Assistant chat" is an item of the block list (kind app, package `app.olauncher.assistant.chat`), phone only, off until James ticks it. The other devices can't
  enforce it: on the Mac the chat is inside T3 Mod.
  - Blocked: chat page by any route (face, swipe up, notification, recents card, Where I was, links, T3 Mod's /assistant in the phone's browser), its Memories, Changes and Jobs.
  - Works: side button box, voice note, notifications and inline reply, avatar with moods, bubble, sounds.
  - Password, approval, yes/no, quiz and waiting cards open the page with only the cards.
  - Break = open; end of break closes an open chat, draft kept. Held on breaks too if ticked twice (red), as for apps.
  - "Lock Personal Assistant" is unchanged: T3 lock's switch, also shuts the side button.

## 3. Mac app
- Never-end respected everywhere: menu, pending `end`, an unlock window left open, grace, the taps page.
- Taps: software clicks and machine-even clicking don't count.
- Lockdown closes browsers whose address it can't read (apps that open web links and aren't known), and known ones while Accessibility is off. Never T3, Finder, Settings, terminals.
- Harder to remove: a guard that puts the app and its login agent back within 30 s; a root version needing his password; quitting before a lockdown brings it back when it starts;
  pairing kept in a second place.

## 4. Rules in both AGENTS.md; Assistant section and help.

## Still possible for an owner (tell him)
Admin password, writing to the database by hand, installing an older build by hand, a new phone, safe mode.
