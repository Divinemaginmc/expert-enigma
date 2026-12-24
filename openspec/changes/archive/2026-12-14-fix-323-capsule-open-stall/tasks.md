## 1. Expand-path guard

- [x] 1.1 `CapsuleCardContent.kt`: add `runOverlayOpen(reduceMotion, animate)` (`withTimeoutOrNull((CARD_IN_MS * scale) + OPEN_GRACE_MS)`, scale taken from MotionDurationScale, `coerceAtMost(10f)`); the whole `OverlayMotion` open branch (SETTLE wait, `opened()`, `animateTo`) is brought under the guard; on timeout `snapTo(1f)` and call `opened()` afterwards, with `openedCalled` guaranteeing exactly once; the animations-off branch behaves as before
- [x] 1.2 Confirm the side window `CapsuleOverlay` (always `open = true`) benefits automatically through the same composable, with no call-site changes

## 2. Unit tests

- [x] 2.1 `OverlayMotionTest` gains four `runOverlayOpen` scenarios: normal completion without fallback, reduceMotion returning directly, missing frames (`awaitCancellation`) timing out and settling, slow-motion scale conversion (extreme scales capped at 10×)

## 3. Device evidence (Huawei Mate X2 / HarmonyOS 4.2)

- [ ] 3.1 The existing `CapsuleWindowDeviceTest.closedCardLeavesNoPixelsBehind` passes after the change (collapse residual-frame regression) — **blocked**: the local accessibility bind wedges after instrumentation's force-stop (Binding pending, no retry; a reboot would fix it but the PIN lock cannot be adb-unlocked), so neither device case reaches its assertion; see evidence.md
- [ ] 3.2 New expand-state geometry assertion in `CapsuleWindowDeviceTest`: after tapping the card open, the `capsule-card` node bounds are on-screen with symmetric left/right margins (centering tolerance) and height not below the tier's expected lower bound; written and compiling; blocked locally as above, pending a device where the accessibility environment works
- [x] 3.3 Evidence lands in `evidence/`: timeline + screenshots (whether they ship with the PR is the user's call) — timeline and unit-test results are in; no device screenshots because the cases could not run
- [x] 3.4 (found during implementation) Fix the test-infrastructure bug where `DeviceSupport.rebindAccessibility()` only recognizes the full component name and does not match the app's own short-form writes (`PermissionCommands.accessibilityService`), silently skipping rebinds

## 4. Build and wrap-up

- [x] 4.1 `./gradlew :app:testDebugUnitTest` (full) and `:app:assembleDebug` pass
- [x] 4.2 Commit (English commit messages), push to the fork, open a PR linking #323 with measured evidence on the first screen; state honestly that the original frame stall was not reproduced and the guard is proven by unit tests and code paths (PR #621)
