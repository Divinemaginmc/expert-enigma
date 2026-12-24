# Design: LockState polling self-healing (#638)

## Context

`DeviceStateWatcher` provides a `StateFlow<Boolean>` for the main screen being "inoperable (screen off or locked)": it re-reads once when a broadcast (SCREEN_OFF / SCREEN_ON / USER_PRESENT) arrives; while someone is subscribed and the snapshot says "screen on and locked", it re-reads on a 500ms poll (introduced for #590/#627: on unlock, USER_PRESENT arrives before the lock screen dismisses, and with no further broadcasts afterwards only polling can bridge the gap). `TaskGate` checks it before screen-affecting tools; if locked it pauses into "waiting for you to unlock the phone" and suspends on `locked.first { !it }` awaiting automatic recovery.

The gap #638 exposes: after the screen turns off, the snapshot is `interactive=false`, so the poll guard `last.interactive && last.locked` is permanently false — polling stops, and recovery depends entirely on SCREEN_ON / USER_PRESENT. On HyperOS / Android 17, when a broadcast is dropped, `locked` sticks at true forever; on that ROM a transient false positive of `isDeviceLocked` is likewise never corrected.

## Goals / Non-Goals

**Goals:**
- With all broadcasts lost (neither SCREEN_ON nor USER_PRESENT arriving), the task still auto-continues within about one poll period after the screen turns on and unlocks;
- a transient `isDeviceLocked` false positive no longer causes a permanent pause (the next read of unlocked recovers);
- no change to the pause determination semantics or the pause/resume copy, no touching other gate reasons.

**Non-Goals:**
- Not solving the ROM lying "`isDeviceLocked` keeps returning true while unlocked" (needs another arbitration layer, left to the maintainer);
- no manual "Continue" button for the LOCKED pause (unnecessary once polling self-heals; and it touches gate semantics);
- not tuning the poll period, no reduced frequency while the screen is off (500ms × one binder read, only while paused — not worth the complexity).

## Decisions

1. **Guard becomes "poll while locked"**: `if (last.locked) refresh()`. Screen off (`!interactive`) also counts as locked, so polling continues while the screen is off — exactly what self-healing needs: after a missed SCREEN_ON, the first poll that reads `interactive=true` drags the snapshot back to reality. Extra reads while genuinely locked are harmless; the existing immediate-resume-on-unlock behavior is unchanged.

2. **Immediate re-read when subscription starts**: `collectLatest { watched -> if (watched) refresh(); while … }`. A waiter on a gate idling up to 500ms before the first self-heal is wasteful; read once the moment subscription starts, calibrating the stale state on the spot. (With no subscribers it still reads not at all — the `noReadsWithoutSubscribers` case is preserved.)

3. **Comments rewritten**: delete the old "don't read while the screen is off, wait for SCREEN_ON" convention, replace with "re-read while locked; broadcasts are only an acceleration signal", and reference #638 in the comment, matching the style of the existing #590/#627 comments.

4. **Tests written against behavior**, not polling implementation details:
   - rework `unlockSeenWithoutAnotherBroadcast`: also read while the screen is off (drop the "no read while off" assertion); with all broadcasts lost, polling sees screen-on + unlock;
   - add `screenOnAndUnlockSeenWithoutAnyBroadcast`: starting from screen-off and locked, only mutate system state, never call `refresh()` once, and the gate passes within two ticks — #638's minimal reproduction;
   - add `staleStateHealsOnSubscribe`: subscription start re-reads immediately, a stuck old value is corrected on the spot.

## Risks / Trade-offs

- **Continuous binder reads while the screen is off**: one `isDeviceLocked` every 500ms, only while "someone is waiting on this state" (= a task paused awaiting unlock); compared to the user loss of an hour-long freeze, the cost is negligible.
- **Pause unchanged while genuinely locked, resume earlier**: externally the behavior only improves; if the system briefly still reports locked after the screen turns on (the USER_PRESENT-before-keyguard-dismisses window), polling keeps waiting for `deviceLocked` to go false and does not release early (`unlockSeenWhenKeyguardClearsBeforeDevice` keeps covering this).
- **Snapshot concurrency**: `last` is `@Volatile`; read-modify-writes from the poll and broadcast/subscription threads remain last-writer-wins, same as today; every write path reads the system truth, so no source of hard-coded values exists.
