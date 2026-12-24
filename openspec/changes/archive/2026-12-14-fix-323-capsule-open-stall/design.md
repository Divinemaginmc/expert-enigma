## Context

`OverlayMotion` (`CapsuleCardContent.kt:272-314`) is the shared show/hide motion of the capsule's two overlay windows: it only animates `graphicsLayer` scale/alpha — no layout changes, no per-frame window work. The collapse path was hardened in three rounds: `runOverlayClose` uses `withTimeoutOrNull((CARD_OUT_MS * scale) + CLOSE_GRACE_MS)` as a frame-stall backstop (MotionDurationScale up to 10×), falling back to `snapTo(0f)` + `closed()` on timeout; plus a watchdog (97053397) and explicitly hiding the overlay root view after close (ce037717). The expand path (`open = true` branch) has no timeout at all:

```kotlin
if (shown.value == 0f) repeat(SETTLE_FRAMES) { withFrameNanos { } }   // frame stall → hangs forever
opened()                                                                // cardOut=true, syncWindowVisibility
shown.animateTo(1f, tween(CARD_IN_MS, easing = VexiaZovexMotion.Decelerate)) // frame stall → stuck at an intermediate value
```

The card window's `onOpened` callback sets `cardOut` to true (the side window `CapsuleOverlay` then stops drawing that capsule) and syncs window visibility. A frame stall during the SETTLE phase → `opened()` never runs → the side capsule keeps drawing (the "floating ball hidden behind it" in #323) and the window state sticks at opening; a stall during the animateTo phase → the card freezes at a scale of 0.6–1.0 with `transformOrigin` pointing at the docked edge (symptom: partial screen, shrunk toward the right). The side window itself (`CapsuleOverlay`, always `open = true`) waits on the same SETTLE the same way; on a stall the capsule never appears at all.

The reporting device is a Honor 30 Pro+ / HarmonyOS 4.2; the local physical device, a Huawei Mate X2 / HarmonyOS 4.2, is in the same OS family and can provide behavioral evidence (reproducing the frame stall is not required — the state-machine-level code proves it).

## Goals / Non-Goals

**Goals:**
- The expand path gets anti-freeze protection on par with the collapse path: whether or not the frame clock stalls, `OverlayMotion`'s open branch reaches a terminal state within bounded time (`shown = 1f`, `opened()` called).
- The always-open side-window branch gets the same guard.
- `OverlayMotionTest` mirrors four scenario classes (normal, animations off, missing-frame timeout, slow-motion scale).
- Physical-device evidence for the collapse residual-frame regression + full expand-state geometry (full size, centered, no clipping).

**Non-Goals:**
- No change to the docking/centering geometry algorithms (`CardDocking`, `CapsuleDocking`).
- No change to the collapse path's existing protections; no touching window management (the semantics of `syncWindowVisibility`).
- No handling of interaction races like "user taps the capsule again during the close animation" (current behavior stays).
- No filing tickets for the reporter device's other symptoms (wireless-debugging reconnect hassles).

## Decisions

1. **Mirror `runOverlayClose` as `runOverlayOpen`, rather than wrapping the whole `LaunchedEffect` in a timeout.**
   The collapse side's `runOverlayClose(reduceMotion, animate)` already has a ready test pattern (`runTest` driving the suspend function directly, `awaitCancellation` simulating a frame stall); the expand side copies that shape: `runOverlayOpen(reduceMotion, animate)` wraps the whole "SETTLE wait + `opened()` + `animateTo`" span in `withTimeoutOrNull((CARD_IN_MS * scale) + OPEN_GRACE_MS)`. On timeout it returns false, and the call site falls back with `snapTo(1f)` while ensuring `opened()` is called exactly once extra. The alternative (wrapping the entire LaunchedEffect in withTimeoutOrNull) would drag the reduceMotion branch in too and mix the timeout granularity into coroutine management — less testable than a pure function.

2. **`opened()` keeps its "before the animation starts" timing on the normal path; the timeout fallback calls it "after the snap".**
   The normal-path order is unchanged (SETTLE → `opened()` → animateTo): the `cardOut` flag and window-visibility sync happen before the animation starts, as today. The timeout path first `snapTo(1f)` then calls `opened()`: during a frame stall there is no next frame to draw anyway, so the order only affects state — put `shown` back in place first, then let the state machine settle, so when frames resume the window is already terminal. A `var openedCalled` guarantees no double call (the non-idempotent `syncWindowVisibility` cost inside `onOpened` should also happen only once).

3. **Timeout duration `CARD_IN_MS * scale + OPEN_GRACE_MS`, with `OPEN_GRACE_MS` staying 500ms.**
   The expand animation is 240ms, the same order as the collapse's 180ms; same grace value, and the system slow-motion scale is likewise `coerceAtMost(10f)`. The two paths' constants are named independently, not shared, so a later one-sided adjustment cannot entangle the other.

4. **The side-window branch reuses the same `runOverlayOpen`.**
   `CapsuleOverlay`'s `OverlayMotion(open = true, …, onClosed = {})` shares the composable with the card; putting the guard inside `OverlayMotion` benefits both call sites automatically, with no per-call-site edits. For that branch the timeout fallback looks like: the capsule simply appears at full size (the snap's head start) — acceptable, since it should be visible the whole time anyway.

5. **Device evidence uses the existing pixel test plus new geometry assertions, with no new dependencies.**
   `CapsuleWindowDeviceTest` already has the full pattern of finding overlay nodes via Vexia Zovex's own accessibility service and pixel-comparing with `UiAutomation.takeScreenshot`. The expand-state geometry assertions follow the same pattern: after tapping the card open, take the `capsule-card` node bounds from the a11y tree and assert (a) the node is on-screen with symmetric left/right margins (horizontally centered, tolerance converted by density); (b) the visible height reaches the expected range for that scale tier. This assertion guards against #323 point-1-class "half-open/clipped" regressions without depending on reproducing the frame stall.

## Risks / Trade-offs

- [On a real device the expand animation occasionally exceeds 240ms+500ms (heavy load) and is misjudged as timed out] → the timeout fallback only does `snapTo(1f)`; the terminal state is identical to a naturally finished animation, and the only user-visible difference is the animation jumping to full size — settling the state machine is the point.
- [`opened()` is called later on the timeout path than on the normal path, so the side window draws a moment longer] → strictly better than today (never settling); a capsule shown ~500ms longer has no functional impact.
- [The reporter's frame stall cannot be reproduced locally] → the guard's value is proven by the unit test's `awaitCancellation` scenario + the state-machine code path; device evidence covers "the fix does not break normal expand/collapse" and "expand terminal geometry is correct". The PR states plainly that the original frame stall was not reproduced.
- [Geometry assertions are fragile across scale tiers / split screen] → the assertions only take the default tier and portrait main-screen scenario, matching the environment conventions of the existing device tests (`GestureTapTestActivity` + `CapsuleMode.Always`).

## Migration Plan

A single PR merged to main, no data migration; rollback = revert the single commit.

## Open Questions

(None — guard parameters, call sites, and test shapes are all settled against the collapse side.)
