# Proposal: lock-screen pause no longer wedges — polling self-heals when broadcasts are lost (#638)

## Why

#638: after a task stops at "waiting for you to unlock the phone", the user turns the screen on, unlocks, and uses the phone normally — yet the pause banner does not disappear for an hour, the promised "auto-continue after unlock" never fires, and the UI has no "Continue"; the only option is stopping and resubmitting. The root cause is deterministic: `DeviceStateWatcher.LockState`'s poll guard only re-reads when the previous snapshot says `interactive && locked`; after the screen turns off the snapshot sticks at interactive=false, and the code comment explicitly states "don't read while the screen is off, wait for SCREEN_ON" — recovery depends entirely on the two broadcasts SCREEN_ON / USER_PRESENT. If the ROM (HyperOS / Android 17 etc.) drops either one, `locked` sticks at true forever with no later event ever triggering another read. On that ROM a transient `isDeviceLocked` false positive (caught again ~50s after recovery) would wedge equally under the current code, because nobody corrects it.

## What Changes

- `LockState`'s poll guard changes from "re-read only when screen on and locked" to "re-read while locked" (screen off is also a kind of locked): whenever the last read was locked, keep re-reading system state every 500ms and resume the moment an unlocked read appears;
- when someone starts subscribing to this state, re-read once immediately (not waiting for the first 500ms), self-healing the stale state at once;
- update the class comment and `LockStateTest`: the old "don't read while off, wait for SCREEN_ON" convention is void; add the regression case "all broadcasts lost (neither SCREEN_ON nor USER_PRESENT arrives), the task still auto-continues after screen-on + unlock".

Unchanged: the pause determination semantics (still `!interactive || deviceLocked`), the pause copy, the unattended-unlock path, other pause reasons (moved away / assistant disconnected / user interacting on the page).

## Capabilities

### New Capabilities
- `device-lock-pause-recovery`: after a task pauses due to screen-off/lock, how recovery is detected and the task auto-continues (not assuming broadcasts always arrive).

### Modified Capabilities

(None — this change alters no other requirement of any existing spec.)

## Impact

- Code: `app/src/main/java/com/wangzan101/vexia_zovex/task/DeviceStateWatcher.kt` (`LockState` polling and comments only).
- Tests: `app/src/test/java/com/wangzan101/vexia_zovex/task/LockStateTest.kt` (1 case reworked, 2 added).
- Cost: while the screen is off and someone is waiting, two extra system queries every 500ms (isInteractive from a local cache, isDeviceLocked one binder call), only during "task paused awaiting unlock" — acceptable.
- Risk: while genuinely locked the pause may be deferred by up to one poll period (≤0.5s), no functional impact; if the ROM's `isDeviceLocked` returns true persistently (not transiently) while unlocked, this fix does not solve it and the maintainer must arbitrate separately — stated honestly in the PR.
