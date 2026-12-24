## 1. Mute ledger (AppMuter)

- [x] 1.1 `AppMuter` gains `muteAgain(packageName, user): Boolean` (direct `audio.mute`, key moves from `unmuted` back to `muted` and out of `early`; on failure it stays in `unmuted` for retry), and exposes the `unmuted` set as `StateFlow<Set<String>>` (updated on `unmute`/`muteAgain`)
- [x] 1.2 `AppMuterTest` gains cases: re-mute after restore returns to automatic management, `restoreAll` still restores after a re-mute, failed re-mute kept for retry, the `userUnmuted` flow updates with operations

## 2. Task and takeover routing (TaskRun / Takeover)

- [x] 2.1 `TakeoverPort` gains `muteAgain(packageName)` (TaskRun's anonymous implementation calls `p.audio.muteAgain` directly), `Takeover` gains the symmetric `muteBack(): Boolean`
- [x] 2.2 `TaskRun.unmute()` becomes `togglePipSound()`: target key ∈ `unmuted` → the "re-mute" branch (via `Takeover.muteBack()` during takeover, else `p.audio.muteAgain`), otherwise keep the existing restore path
- [x] 2.3 `TaskRun` exposes `pipSoundOn: StateFlow<Boolean>` (`combine` of the target-app flow and the `userUnmuted` flow; during takeover it follows the taken-over package), surfaced by TaskService for the displayed task

## 3. PiP UI and copy

- [x] 3.1 `AgentPip` sound button made stateful: a `soundOn: Boolean` parameter; when restored, icon/copy are "Mute" (`pip_mute`), tap calls `onToggleSound`; ChatViewModel/ChatScreen/MainActivity wired the same way as `frames`/`pipInput`
- [x] 3.2 New `pip_mute` copy synced to 8 locale directories (values, zh, b+zh+Hant, ko, fa, in, ar, pt)

## 4. Verification

- [x] 4.1 `./gradlew :app:testDebugUnitTest` (new AppMuter cases and existing all green) + `:app:assembleDebug` build
- [x] 4.2 On-device verification: task auto-mutes → restore sound from the PiP → press again to re-mute (appops/dumpsys evidence) → restored at finalization; screenshots and timeline stored in `openspec/changes/fix-589-pip-sound-toggle/evidence/`
