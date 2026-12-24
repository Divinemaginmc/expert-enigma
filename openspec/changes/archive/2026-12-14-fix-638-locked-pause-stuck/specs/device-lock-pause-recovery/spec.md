# device-lock-pause-recovery capability spec (new)

## ADDED Requirements

### Requirement: lock-screen pause recovery does not depend on broadcasts arriving

After a task pauses at "waiting for you to unlock the phone" due to screen-off/lock, the recovery determination MUST be driven by actively re-reading system state: while any task is waiting on this state and the last read was still "locked" (screen off or lock screen both count), keep re-reading at the established polling period; broadcasts (SCREEN_ON / USER_PRESENT) serve only as an acceleration signal for an immediate re-read and MUST NOT be the only path to recovery.

#### Scenario: recovery still works with all broadcasts lost

- **WHEN** a task is paused awaiting unlock, the system subsequently delivers no SCREEN_ON / USER_PRESENT broadcasts at all, and the user turns the screen on and unlocks the phone
- **THEN** when the next poll reads "screen on and unlocked", the pause lifts automatically and the task continues, with the user pressing no button

#### Scenario: polling does not stop while the screen is off

- **WHEN** the last read was screen-off (interactive=false)
- **THEN** polling continues (otherwise nothing would trigger a re-read after the screen turns on)

#### Scenario: no system reads with no waiters

- **WHEN** no subscriber is waiting on this lock state
- **THEN** no periodic system reads are issued

### Requirement: stale state calibrated when subscription starts

A new subscriber waiting on the lock state should re-read system state once immediately, so a stale stopped value is calibrated the moment waiting begins rather than after the first polling period.

#### Scenario: subscribing self-heals

- **WHEN** the state holds a stale "locked" value, the system is actually unlocked now, and a subscriber starts waiting
- **THEN** the state immediately becomes "unlocked" upon subscription, releasing the waiter at once

### Requirement: recovery still judged by system truth

Recovery recognizes only the re-read truth (screen on and device unlocked); it must not release because a broadcast arrived or because an unlock flow claims success; while genuinely locked (e.g. the window where the unlock broadcast precedes the lock screen's dismissal) it must not release early.

#### Scenario: unlock broadcast first, device still locked

- **WHEN** a re-read shows the screen on but `isDeviceLocked` is still true
- **THEN** the pause is held until the device is truly read as unlocked
