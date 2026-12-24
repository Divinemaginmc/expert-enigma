# #638 lock-screen pause wedge — verification evidence

## Unit tests (proof of the fix)

`./gradlew :core:test :core:cliTest :app:testDebugUnitTest` all green (2026-11-16).
All 5 `LockStateTest` cases pass, among them:

- `screenOnAndUnlockSeenWithoutAnyBroadcast` (new, #638 minimal reproduction): starting from screen-off and locked, with neither SCREEN_ON nor USER_PRESENT ever arriving, polling keeps reading while the screen is off (`reads > dark`), and once system state becomes screen-on + unlocked the gate passes within two ticks. The old code fails this case at its very first step (the screen-off snapshot's interactive=false blocks the poll, reads do not grow).
- `staleLockedHealsOnSubscribe` (new): subscription start re-reads immediately; a missed unlock does not wait for the first 500ms.
- `unlockSeenWithoutAnotherBroadcast` (reworked): the "no read while off" assertion removed; when USER_PRESENT arrives first but the device is still locked, polling continues until deviceLocked=false before releasing.
- `unlockSeenWhenKeyguardClearsBeforeDevice`, `noReadsWithoutSubscribers` (existing, no regression).

## On-device regression (proof of no regression)

Huawei Mate X2 (TET-AN50, HarmonyOS 4.2 / API 31), debug build of this branch, real model glm-5.3-flash, task injected via the computer-connection API (run 20261116-090428-bdn5xo):

1. Screen off at task creation (power button, before the PIN-lock delay) → about 10 seconds later the task API status is `paused`
   — the screen-off-pauses-as-locked path works (`!interactive` judgment, untouched by the change).
2. Power button turns the screen on → task API status returns to `running` with no manual intervention;
   `dumpsys window` shows the focused window as `com.android.settings.HWSettings` — after resuming the task really continues operating the phone (the first steps in events.jsonl open Settings). **Screen-off pause → auto-continue on screen-on: the chain is complete.**
3. Afterwards the task repeatedly retried on the "return to home screen" step (navigation-bar lookup failed, shell commands rejected) — a model-capability issue unrelated to this change; cancelled once the verification goal was met (the whole run is archived in `run-090428-events.jsonl`).

Limitation: this machine has a PIN lock that adb cannot unlock, so the end-to-end "lock → enter PIN → auto-continue" chain cannot be completed locally (on this ROM a brief screen-off does not trigger PIN entry; what was measured above is the screen-off/screen-on variant); that scenario is deterministically covered by `screenOnAndUnlockSeenWithoutAnyBroadcast` with a virtual clock (recovery even with all broadcasts lost).

Screenshot `01-task-running-after-resume.png`: the chat UI running after resume (state reading is based on the API/event stream).

## Process notes

- During verification a local test-environment pitfall was found and incidentally fixed: when swapping providers.json for an experiment, the app rewrites provider-keys.json at runtime and discards provider keys not in the current configuration — **swapping providers must back up/restore provider-keys.json together**, otherwise the real model channel reports "API Key invalid".
  (This pitfall is unrelated to this PR and has been recorded in the local AGENTS.md process notes.)
