## Context

Current pipeline for PiP sound: the task auto-mutes (`AppMuter`, mutes via appops by "package + user", recording the original mode in a persistent ledger) → the user taps "Restore sound" on the PiP window (`ChatViewModel.unmutePip` → `ChatActions.unmuteIn` → `TaskRun.unmute()` → `restorePipSound()` routing) → during takeover it goes `Takeover.unmute()` → `TakeoverPort.unmute` → `AppMuter.unmute()`; otherwise it goes via the virtual-screen target app → `AppMuter.unmute()`. The latter puts the key into the `unmuted` set (so it is not auto-muted again this task), and the whole chain has no reverse operation. `AudioMute.mute()` itself is a safe re-mute entry: when the key is not in the ledger it first records the current (already-restored) original mode, and the final `restoreAll` can still restore as before.

## Goals / Non-Goals

**Goals:**
- The PiP sound button works both ways: after sound has been restored, pressing again re-mutes the target app, with icon/copy switching on the real state.
- The virtual-screen path and the takeover path behave identically.
- The reverse mute reuses the existing ledger mechanism; task finalization still restores the sound (the mid-process kill recovery logic covers this too).

**Non-Goals:**
- No change to the auto-mute determination (`wanted`, main-screen visibility, "do-not-touch packages") or the settings switch.
- No fine-grained per-media-stream/volume control; still muting by package (same mechanism as today).
- No change to the core `TaskState`/main-loop semantics.

## Decisions

1. **State source is `AppMuter`'s `unmuted` set, exposed as `StateFlow<Set<String>>`** — it is the real ledger of "the user explicitly restored sound"; the button state flips on it, continuing the principle of "never fake a toggle state unrelated to real audio". The rejected alternative "query the actual appops mode at render time": an async shell call, cannot refresh reactively, and the target app switches frequently.

2. **`AppMuter.muteAgain()` calls `audio.mute(key)` directly, skipping the `wanted()`/main-screen-visibility judgment** — symmetric to `unmute()` calling `audio.restore(key)` directly: both are explicit user intent, taking precedence over heuristics. On success the key moves from `unmuted` back to `muted` (returns to automatic management); on failure it stays in `unmuted` (the button keeps showing "Mute" for retry, with the final `restoreAll` as backstop) — symmetric to `unmute()`'s failure semantics.

3. **`TaskRun.unmute()` becomes a toggle, `togglePipSound()`**: if the current target key ∈ `unmuted` → take the "re-mute" branch, else keep today's "restore sound". The takeover path adds `muteAgain(packageName)` on `TakeoverPort` (TaskRun's anonymous implementation calls `p.audio.muteAgain` directly), and `Takeover` gains the symmetric `muteBack()`; do not borrow `setSound(pkg, false)` — its current implementation maps to `opened()`, which in takeover scenarios would be rejected by the "visible on main screen → don't mute" judgment and falsely report "may be making sound".

4. **State wiring reuses the `frames`/`pipInput` bypass-StateFlow pattern**: inside `TaskRun`, `combine(target-app flow, userUnmuted flow)` yields `pipSoundOn: StateFlow<Boolean>`, surfaced through TaskService (following the displayed task), received as a parameter by ChatScreen and as `soundOn: Boolean` by `AgentPip`. Not entering `PipUi`/`TaskState` — that would leak the appops-mute concept into the core published state.

5. **With no records the button keeps showing "Restore sound"**: when auto-mute is off or the target was never muted, the key ∉ `unmuted`, and the button shows exactly as today; one press enters `unmuted` (today's behavior), after which reversing works. No extra "never muted" form is distinguished, avoiding a second toggle state.

## Risks / Trade-offs

- [Re-muting is still by package; another instance of the same package visible on the main screen goes silent with it] → same mechanism as the existing auto-mute; it only happens when the user explicitly presses, and finalization/recovery restores it as a backstop — the risk window exists only during the task.
- [`unmuted` lives only in `AppMuter` memory, lost on process restart, button back to "Restore sound"] → after a restart the task also rebuilds mute state during its recovery flow, consistent with today; no persistence (today's `unmuted` is not persisted either).
- [State briefly lags when the target app switches fast] → `combine` recomputes reactively on switch; no debounce added.
- [Re-muting during takeover affects the main-screen app's sound in the user's hand] → that is exactly what pressing the button asks for; the copy says "Mute" explicitly.

## Migration Plan

Pure incremental behavior change, no data migration. Rollback = restore the code; re-mute records in the ledger are cleaned up as usual by the final `restoreAll` / startup recovery, leaving no dirty state.
