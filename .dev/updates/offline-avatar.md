# The avatar shows when the phone is offline

Moderate. Phone (JLauncher) and T3 Mod. Request: the assistant's drawing must switch to its `offline` drawing by itself when the
phone has no internet, or the assistant's computer can't be reached and no backup answers, and go back by itself. No flicker, no polling.

## Decisions
- New mood signal `noConnection`, worked out by the phone only. T3 Mod's built-in `offline` mood gets it as a third condition, so
  order and on/off stay the server's. Older phones take an unknown signal as off. It is never sent in `/assistant/signals`.
- New setting `assistant.moodOfflineSeconds` (0–300, default 10), beside the other mood settings, sent in `GET /assistant`.
- Phone rule (`helper/Reach.kt`, pure `ReachRule`, tested). Two causes:
  - PHONE: no network with internet for that long. Counts non-VPN networks, because a Tailscale VPN stays up with Wi-Fi and data off.
  - COMPUTER: requests to the assistant (PC first, then backup) fail, and one still fails that long after the first failure, with
    no answer in between. A Wi-Fi without internet counts as a first failure and then as PHONE.
  - Any answer clears COMPUTER; a returning network clears both. A restart notice doesn't count as unreachable.
- Android's callback is registered only while an avatar is on screen. Evidence comes from requests that already happen, plus
  two single looks, only with an avatar on screen: one to confirm a first failure, one on arriving at a page while the
  computer is thought away (at most once a minute). No repeating timer.
- Words follow the same state: "Phone offline" in the chat's status line, the tapped avatar's reason, a waiting message and the Usage
  page when the phone is the cause; today's words when only the computer is away.

## Tasks
- [ ] phone rule, wiring, words, unit tests (orchestrator)
- [ ] T3 Mod signal, setting, help text, tests (orchestrator)
- [ ] build, unit tests, test phone (Mac agent)
- [ ] install T3 Mod on both computers, phone build to Drive, publish

## Waiting on James
Nothing.
