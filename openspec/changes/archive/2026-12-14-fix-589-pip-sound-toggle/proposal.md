## Why

The sound button at the top-left of the PiP window (AgentPip) is a one-shot "restore sound": after the task auto-mutes, one tap lets the current app's sound out, but tapping again has no reverse effect — the sound keeps playing, and the only way to stop it is closing the whole PiP window and waiting for task finalization (issue #589; #588 is a duplicate). The root cause: once `AppMuter.unmute()` puts the key into the `unmuted` set, nothing on the chain has a "re-mute" entry.

## What Changes

- `AppMuter` gains the symmetric user operation `muteAgain(packageName, user)`: on an explicit user press it mutes directly via `AudioMute.mute` (skipping the auto-mute `wanted`/main-screen-visibility judgment), moving the key from `unmuted` back to `muted`; it also exposes the `unmuted` set as a `StateFlow` so the button can show the real state.
- `TaskRun` turns the overlay's `unmute()` into a toggle on current state: when the target app's sound has been restored by the user, take the "re-mute" branch; otherwise keep today's "restore sound"; the takeover path takes the mute direction via `TakeoverPort`'s `setSound(pkg, false)`. A new external `StateFlow` for the PiP sound state (composed of the target app + unmuted records).
- `AgentPip`'s sound button follows the real state for icon and copy (`Restore sound` / `Mute`), toggling on tap; with no state information it keeps showing "Restore sound" as today.
- New `pip_mute` copy, synced alongside the existing `pip_unmute` into 8 locale directories.
- Unit tests: `AppMuterTest` gains `muteAgain` semantics (mutes directly, returns to automatic management, finalization restoreAll still restores, failure loses no record).

Unchanged: the auto-mute determination rules (`wanted`, main-screen visible, do-not-touch packages); the settings "mute opened apps" switch; `restoreAll`'s restore responsibility at finalization; the routing logic of the takeover/virtual-screen paths.

## Capabilities

### New Capabilities
- `pip-sound-toggle`: two-way toggle behavior of the PiP sound button — both the button action and its displayed state are based on the task mute ledger's real records.

### Modified Capabilities

(None — `AppMuter`'s existing auto-mute requirements stand; this only adds one explicit user reverse operation.)

## Impact

- `app/src/main/java/com/wangzan101/vexia_zovex/task/AppMuter.kt`: new `muteAgain` and `userUnmuted` StateFlow.
- `app/src/main/java/com/wangzan101/vexia_zovex/task/TaskRun.kt`: `unmute()` becomes a toggle, new PiP sound state flow.
- `app/src/main/java/com/wangzan101/vexia_zovex/takeover/Takeover.kt` / `TakeoverPort`: the takeover path gains the mute direction.
- `app/src/main/java/com/wangzan101/vexia_zovex/ui/`: `ChatViewModel` (action and state), `ChatScreen`/`MainActivity` (wiring), `AgentPip.kt` (button stateful).
- `app/src/main/res/values*/strings_chat.xml`: new `pip_mute`.
- `app/src/test/java/com/wangzan101/vexia_zovex/task/AppMuterTest.kt`: new cases.
- Risk: the reverse mute is still by package (another instance of the same package on the main screen goes silent with it) — same mechanism as the existing auto-mute, uniformly restored at finalization; explicit user intent takes precedence, symmetric with `unmute`.
