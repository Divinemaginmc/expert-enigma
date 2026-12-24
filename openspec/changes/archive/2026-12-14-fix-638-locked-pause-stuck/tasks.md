# Task: LockState polling self-healing (#638)

## 1. Implementation

- [x] 1.1 `DeviceStateWatcher.kt`: `LockState`'s poll guard changes from `last.interactive && last.locked` to `last.locked`;
      on subscription start (watched turning true), call `refresh()` once immediately before entering the polling loop
- [x] 1.2 Rewrite the `LockState` / `Reading` comments: delete the old "don't read while the screen is off, wait for SCREEN_ON" convention,
      state "re-read while locked, broadcasts are only an acceleration signal", referencing #638 (matching the #590/#627 comment style)

## 2. Tests

- [x] 2.1 Rework `LockStateTest.unlockSeenWithoutAnotherBroadcast`: also read while the screen is off;
      assertion changed to "with all broadcasts lost, polling sees screen-on → unlock in two steps and the gate releases"
- [x] 2.2 Add `LockStateTest.screenOnAndUnlockSeenWithoutAnyBroadcast`:
      starting from screen-off and locked, never calling refresh() once, the gate releases within two ticks (#638 minimal reproduction)
- [x] 2.3 Add `LockStateTest.staleLockedHealsOnSubscribe`: re-read at subscription start, a stale "locked" corrected on the spot
- [x] 2.4 Review existing cases for no regression: `unlockSeenWhenKeyguardClearsBeforeDevice`, `noReadsWithoutSubscribers`

## 3. Verification and delivery

- [x] 3.1 Local full unit tests: `./gradlew :core:test :core:cliTest :app:testDebugUnitTest` all green
- [x] 3.2 Build the debug package and run on a device: regression-verify the lock-screen pause path still works (screen off mid-task → the "waiting for you to unlock the phone" banner appears),
      screenshots into evidence/
- [x] 3.3 Evidence written to evidence/ (timeline + screenshots), noting that unlock auto-recovery is covered by unit tests
      (this machine's PIN lock cannot be adb-unlocked, so end-to-end unlock is impossible; stated honestly in the PR)
- [ ] 3.4 Commit, push to the fork, open a PR linking #638, body containing root cause, fix, test results, and limitation notes
