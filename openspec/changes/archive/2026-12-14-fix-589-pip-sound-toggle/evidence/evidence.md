# #589 on-device verification timeline (Huawei Mate X2, HarmonyOS 4.2, API 31)

## Environment

- Build branch `fix/589-pip-sound-toggle` @ 143e6576 (22 files +171/−25, including all fixes); debug package installed on the device.
- The task was submitted via the USB connection API `POST /api/v1/tasks`: **open Huawei Music and play the daily recommendation, keep playing, do not stop** (run `28846183-…`).
- The sound toggle was triggered via a debug-only temporary broadcast invoking `TaskRun.togglePipSound()` (the same entry as the PiP button; the temporary code was removed after verification and does not ship in the PR).

**Why a broadcast instead of tapping the button**: while the task operates apps on the virtual screen, the system input focus is held by the virtual-screen display (`mFocusedWindow=com.huawei.music`, display 94); every `adb shell input tap` is routed into the virtual screen, and the main-screen Vexia Zovex window's overlay never receives the injection; `input` has no `--display` flag (API 31), and `sendevent` is rejected by the ROM (Permission denied). This is an environment limitation of this device, unrelated to the fix itself; the button-tap chain (`AgentPip` → `ChatViewModel.togglePipSound` → `togglePipSoundIn` → `TaskRun.togglePipSound`) is covered by `ChatViewModelTest`.

## appops timeline (PLAY_AUDIO of com.huawei.music)

| Time | Action | appops | Conclusion |
| --- | --- | --- | --- |
| T0 | task opens Huawei Music (auto-mute in effect) | `ignore` | precondition holds |
| T1 | trigger the sound toggle (1st time, should restore) | `Default mode: allow` | restored ✓ |
| T2 | trigger the sound toggle (2nd time, should re-mute) | `ignore` | **reverse mute ✓** |
| T3 | trigger the sound toggle (3rd time, should restore again) | `Default mode: allow` | repeatable ✓ |
| T4 | cancel the task, finalization `restoreAll` | `Default mode: allow` | restored at finalization ✓ |

logcat showed no `could not restore/mute again` failure lines throughout.

Another independent task (`c2d97c75-…`, open Huawei Music and stay on the home page) likewise verified T0 auto-mute (`ignore`) and T4 finalization restore (`allow`).

## Unit tests

- `AppMuterTest` gains 4 cases: re-mute after restore returns to automatic management and finalization still restores; mutes even when visible on the main screen (explicit intent wins); failed re-mute keeps the restored state for retry; the `userUnmuted` flow updates with operations.
- `./gradlew :app:testDebugUnitTest :app:assembleDebug` all green; `:core:test` all green (core untouched).

## Screenshots (kept locally, not shipped with the PR)

- `vexia_zovex-pip2.png`: the expanded PiP window during a running task, with the top-left "Restore sound" button (pre-change behavior: one press restores, a second press does nothing).
- `vexia_zovex-tk2.png`: the auto-expanded preview while waiting for takeover (that layout has no control buttons; used for orientation during verification).
- `evidence-running.png`: main-screen state during verification.
