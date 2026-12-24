## Why

#323 (Honor 30 Pro+ / HarmonyOS 4.2): tapping the floating ball to expand leaves the card half-open — the picture shrunk and biased toward the docked edge ("the opened app screen is not full screen"); tapping × in the top-right slides the whole card toward the docked edge yet leaves half of it on screen; the capsule on the side still draws behind the residual card, and tapping it returns to half-open. The three symptoms loop, and the reporter re-tested on v0.1.37 with the same result. The collapse path already has three layers of anti-freeze protection (`runOverlayClose` frame-stall timeout, the 97053397 finishing watchdog, ce037717 forced hidden after close + a pixel-comparison device test), but **the expand path has no comparable guard at all**: in `OverlayMotion`, `repeat(SETTLE_FRAMES) { withFrameNanos {} }` and `animateTo(1f)` both hang off the frame clock — once the overlay stops receiving frames they hang forever: `opened()` never runs, `cardOut` is never set (the side capsule keeps drawing), the window-visibility state machine wedges at opening, and the card freezes at an intermediate scale.

## What Changes

- Add a frame-stall guard to `OverlayMotion`'s expand path symmetric to the collapse side, `runOverlayOpen`: compute the timeout from `MotionDurationScale`, fall back with `snapTo(1f)` on a stall and call `opened()` afterwards, ensuring the state machine (`cardOut`, `syncWindowVisibility`) always settles.
- The side window (`CapsuleOverlay`, always `open = true`) waits on the same `SETTLE_FRAMES` and is covered by the guard too: the capsule can no longer never appear because of a frame stall.
- Unit tests mirror `OverlayMotionTest` across four scenario classes: normal animation, animations off, missing-frame timeout, system slow-motion scale.
- Physical device (Huawei Mate X2 / HarmonyOS 4.2, same OS family as the reporter's) evidence: run the existing `CapsuleWindowDeviceTest.closedCardLeavesNoPixelsBehind` (collapse residual-frame regression), plus a new expand-state geometry assertion — the card's visible size reaches the full size of its scale tier, horizontally centered, with no edge clipping (the cross-section of #323 point 1).

## Capabilities

### New Capabilities
- `capsule-overlay-motion`: frame-stall protection for the floating capsule overlay's motion (card expand/collapse, side-window appearance) — both the expand and collapse paths must settle to a terminal state within bounded time; a stalled frame clock must not wedge the state machine mid-way.

### Modified Capabilities

(None — `openspec/specs/` has no main spec yet; this change establishes the first spec for that capability.)

## Impact

- `app/src/main/java/com/wangzan101/vexia_zovex/capsule/CapsuleCardContent.kt` (`OverlayMotion`, new `runOverlayOpen`)
- `app/src/test/java/com/wangzan101/vexia_zovex/capsule/OverlayMotionTest.kt` (new cases)
- `app/src/androidTest/java/com/wangzan101/vexia_zovex/capsule/CapsuleWindowDeviceTest.kt` (new expand-state geometry assertion; for device evidence)
- No docking-geometry changes, no touching the `CardDocking`/`CapsuleDocking` pure functions, no other overlay behavior involved.
