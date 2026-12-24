# fix-323-capsule-open-stall evidence timeline (2026-11-14)

## Code and unit tests (local machine)

- `OverlayMotionTest`: 8/8 passing (the 4 collapse scenarios were pre-existing; the 4 expand scenarios are new in this change:
  `reducedMotionSkipsTheOpenAnimation`, `normalAnimationFinishesBeforeOpenTimeout`,
  `missingFramesCannotKeepTheOverlayOpeningForever`, `openSystemSlowMotionGetsEnoughTimeToFinish`).
  Result file: `overlay-motion-unit-tests.xml`.
- `./gradlew :app:testDebugUnitTest :core:test`: all passing (BUILD SUCCESSFUL).
- `./gradlew :app:compileDebugAndroidTestKotlin`, `:app:assembleDebug`: passing.

## Physical device (Huawei Mate X2 / TET-AN50 / HarmonyOS 4.2 / API 31, USB)

Goal: run `CapsuleWindowDeviceTest` (collapse residual-frame regression + the new expand geometry assertion). **Not executed — blocked by the environment**; the record below is faithful:

1. First `connectedDebugAndroidTest` (class filter CapsuleWindowDeviceTest): both cases failed with
   `IllegalStateException: Vexia Zovex accessibility service is not enabled` (DeviceSupport.kt:50).
   Consistent with DeviceSupport's docs: instrumentation force-stops the app at startup, the accessibility
   service is recorded as crashed and is not automatically rebound; normally `rebindAccessibility()`'s
   "take off and put back on" triggers the rebind.
2. Manual rebind attempts (all ineffective):
   - writing `settings put secure enabled_accessibility_services` back — note the first write mistakenly used the short form
     `com.wangzan101.vexia_zovex/.a11y.VexiaZovexAccessibilityService`, later changed to the full form
     `com.wangzan101.vexia_zovex/com.wangzan101.vexia_zovex.a11y.VexiaZovexAccessibilityService` (DeviceSupport string-matches the full form);
   - take off → force-stop → put back on; full off/on cycles; lengthened intervals (5s/15s) cycles;
   - driving the system settings UI (screenshots + visual-model navigation): Accessibility → Downloaded services → Vexia Zovex (status "service stopped") →
     "Use Vexia Zovex" toggle → system confirmation dialog "Allow Vexia Zovex to use accessibility services?" → allow.
3. The system state stayed at `Bound services:{} / Binding services:{com.wangzan101.vexia_zovex/...VexiaZovexAccessibilityService}`,
   with `Crashed services:{}` empty; the app process was alive (`dumpsys activity services` showed no ServiceRecord for that service,
   i.e. the bind never reached the app side), and logcat showed no retry attempts.
4. Recovery assessment: a reboot would most likely clear the pending bind, but this device has a PIN lock that adb cannot unlock (known in AGENTS.md), and
   rebooting would lock out subsequent sessions, so it was not performed.
5. During the session the connected tests were re-run three times, failing the same way at service() instance acquisition (an environment problem, not introduced by this change —
   the first failure happened on a freshly installed package before any source change; and the change does not touch accessibility/service paths).
6. Along the way a test-infrastructure bug was located and fixed (with this PR): the app's own recovery logic
   (`core/device/shell/RecoveryPermissions.kt`'s `PermissionCommands.accessibilityService`) writes
   `enabled_accessibility_services` in the short form (`package/.a11y.VexiaZovexAccessibilityService`), while
   `DeviceSupport.rebindAccessibility()` only string-matches the full form — on any machine where the app's auto-repair has run,
   the rebind was silently skipped (SPMN logs on this machine confirm the rewrite at app startup; the maintainer also noted in 41468b39 that "this pixel test has not yet been run in the required accessibility environment" — likely the same cause). DeviceSupport now accepts both forms (both are stripped on removal).
   This machine's pending-bind problem is independent of that bug: after the fix matching works and the rebind cycle runs, but the system-side pending bind still does not clear,
   so the tests still cannot reach the assertions on this machine.

Conclusion: this local physical device does not meet the environment conditions to run that device test (the accessibility bind wedges after instrumentation's force-stop, and
the ROM stops retrying). The device tests (including the new `openedCardReachesFullCenteredGeometry`) must run on a device where accessibility rebinds normally —
the upstream CI/maintainers have been running CapsuleWindowDeviceTest on physical devices (fixed twice in 51bd6d8f and a0c1ea33);
treat their results as authoritative. The PR body states this plainly.

## Appendix: #323 original symptoms and their code-side counterparts

- Reporter (Honor 30 Pro+ / HarmonyOS 4.2, v0.1.33–0.1.37): tapping the floating ball to expand shows the card partially — shrunk, biased toward the docked edge ("the opened app screen is not full screen");
  tapping × slides the whole card toward the docked edge leaving half on screen; the capsule hides behind the residual card and tapping it returns to half-open — a loop.
- Code counterpart: `OverlayMotion`'s collapse path has a timeout backstop (`runOverlayClose`) + watchdog (97053397) + forced hidden after close
  (ce037717) + pixel regression tests; the expand path's `repeat(SETTLE_FRAMES){ withFrameNanos{} }` and `animateTo(1f)`
  have no protection at all — a frame stall freezes an intermediate value forever, `opened()` (→`cardOut`, window-visibility sync) never runs, and the side capsule keeps drawing
  — the three symptoms are uniformly explained by "expand stuck mid-state" (the docked-edge-biased shrink ≈ an intermediate scale value whose transformOrigin points at the docked edge).
- This fix does not depend on reproduction: the guard is proven by the unit test's `awaitCancellation` (frame-stall) scenario, and the behavioral impact is only the post-timeout snapTo(1f) fallback,
  with the terminal state identical to a naturally completed animation.
