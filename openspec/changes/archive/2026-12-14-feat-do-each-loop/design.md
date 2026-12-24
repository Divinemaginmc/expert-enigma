# Design: cross-screen loop primitive `do_each`

## Context

Current batch capability matrix (from explore conclusions):

| Tool | Surface | Shape | Can loop? |
|---|---|---|---|
| `do_steps` | single screen | linear batch (with expect conditions) | no (plain-text "same screen") |
| `phone_run` | cross-screen | linear sequence (30 commands, re-locating each target) | no |
| `web_script` | web page | one whole JS program | yes (high bar: write a program) |
| `phone_wait` / `web_wait_for` | each screen | conditional wait | — (saves polling, but neglected) |

Real run-record evidence (`20261114-223716-79pbvk`, "watch ads for rewards"): 35 turns = 3 ads × (wait-polling ~5 + close ×3 + claim ×1); tool distribution `wait` 9, `phone_observe` 8, `phone_tap` 12, `phone_wait` 2, `do_steps` 0, `phone_run` 0; input tokens 15K→148K (history O(N²), 95% cache hits).

The hole to fill: on the phone side there is no "cross-screen loop" shape at all; meanwhile the decision layer has no "repetition → batch" teaching — it is pulled the wrong way by the `effect`/`guard` vocabulary instead.

## Goals / Non-Goals

**Goals:**

- One `do_each` primitive, surface-agnostic, expressing cross-screen loops like "open → act → back ×N".
- Declarative, low barrier — a step array like `do_steps`, not a JS program.
- The loop body reuses `do_steps` step semantics (expect conditional waits, local validation, stop on first failure, controlled-action gating).
- Decision layer: teach "repetition → do_each" at the wording level first, without touching the runtime yet.

**Non-Goals:**

- No runtime repetition detection / planning phase (a later direction; this design only reserves the summary shape, no detection logic).
- No change to `web_script` (kept as the escape hatch for arbitrary programs `do_each` cannot cover).
- No parallel sub-agent "one item one agent" variant (that is the sub-agents-parallel problem, orthogonal).

## Decisions

### D1: loop structure is surface-agnostic; only item location and action execution dispatch

`do_each` is one tool (`Verb.DoEach`) attached to both the phone and web tool groups. The loop engine (find next → skip already-done → run body → decide termination → aggregate) is fully shared; the two places dispatch by surface:

- **item location**: on the phone, matching over the a11y tree (role/text/resourceId + optional container); on the web, matching over the DOM (cssSelector/role/text).
- **action execution**: goes through the existing `ActionExecutor` (`phone_tap`/`web_tap` already share the execution and recording paths).

The `mixed_surface` check follows `do_steps`'s: items and body within one `do_each` must be on the same surface; mixed surfaces are rejected outright.

### D2: loop head = explicit `@item` in the body, not an implicit "open"

The body is a **complete single-item step sequence**, whose first step usually "opens the current item" via the special reference `@item` for the item located in this round; the final "return to the list" step is written by the model in the body itself (usually `back`). This is more flexible than "engine implicitly opens + implicitly returns":

- "tap open → greet → back": `body = [ tap @item, tap "Greet", back ]`.
- "in-place loop" (scroll collection, bulk mark-as-read, never leaving the list): the body uses neither `@item` nor `back`, and expresses it just the same.

**Rejected alternative**: engine-implied open/return — it would drop the `@item` template step, but blocks the "some loops neither open nor return" variants, and would need an extra `navigate` flag to toggle, which is more verbose instead.

### D3: argument shape (draft, to be tightened during prototyping)

```
do_each(
  item: ItemPattern,        // {role?, text?, resourceId?, cssSelector?} fields taken per surface
  body: [Step],             // steps per item; may use @item
  until?: Until,            // {count: N} | {text: ...} | default "no more items and reveal exhausted"
  skip?: Skip,              // {text_matches: ...} skip matching items
  reveal?: "scroll"|"none", // when no undone item is on screen, scroll to find more (list tasks default to scroll)
  max_items?: N,            // safety cap (defaults to the per-call resource limit)
)
```

`Step` reuses the step shape of `do_steps`/`phone_run` (tap/type/scroll/swipe/key/back/wait/assert/observe) with `expect`/`expect_gone`/`wait_stable` conditional waits — so "wait for the ad to finish and the claim button to appear" is one conditional-wait step in the body instead of 14 external polling rounds.

### D4: per-round guard and compact summary

Each body round goes through the normal execution and recording paths, reusing `BatchRunner`'s stop rules: a body step fails, the app switches, visual re-check is needed, expect unmet, until hit — all stop, recording which item and which step. **Key**: what the model gets at the end is a **compact summary**, not step-by-step screenshots:

```
{ done: 3, failed: 0, skipped: 0, stopped_at: null,
  per_item: [ {i:1, ok, note:"greeted"}, {i:2, ok, ...}, {i:3, ok} ] }
```

The model reads back the outcomes of N items in one call; N rounds compress into 1 — exactly the "think once, execute many" payoff in tokens.

### D5: boundary with existing tools (the one-line criterion taught to the model)

| Scenario | Use |
|---|---|
| A fixed few steps on one screen (fill one form) | `do_steps` |
| A fixed route across a few screens, walked once | `phone_run` |
| **Same action applied to many items (open → act → back)** | **`do_each`** |
| Arbitrary program / data transformation / multi-tab (web only) | `web_script` (escape hatch) |

`do_each` does not replace `do_steps`/`phone_run` — those are "linear"; `do_each` is "loop". `web_script` stays long-term, but once `do_each` covers nine tenths of its "tap item by item" usage, it degenerates into a rarely used arbitrary-program port.

### D6: decision layer lands wording only (runtime untouched)

1. Append to `capabilities/batch.md`: "When the same action must be applied to many items (open each one → act → back, e.g. greeting or claiming rewards item by item), do it all in one `do_each` call instead of one round per item."
2. Change the `guard.same_state` exemption in `feedback/loop.md` from "If you are deliberately going through items one by one, carry on." to "…going through items one by one, **put the remaining items in one do_each call instead of doing them one at a time**."
3. Add `tools/do_each.md` with one real delivery-style example (open → greet → back ×N).
4. Runtime untouched: no new "same action 3 times in a row" detection, no planning phase.

## Risks / Trade-offs

- **"Find next, skip done" is the engine's hardest part** (see Q1): the ref changes every snapshot, so dedup needs a stable key (text/resourceId/position), and same-named items are ambiguous. Prototype this first, then finalize.
- **Failure semantics**: in a delivery run one greeting fails — stop or skip and continue? Default "stop and report" (safe), `on_error: skip` as an option (see Q4).
- **"Return to the list" is not always back**: the model writes the body's last step; the engine only handles "re-locate the item after returning, stop if it cannot", never guessing the return method for the model.
- **Turning "repetition" from a stuck signal into a batch signal may let real freezes slip through**: the guard's exemption already only fires when going item by item; after switching to "use do_each", if the model misjudges a freeze as a loop, `do_each`'s until/max_items caps bound the attempts — no worse than today.

## Migration Plan

Pure new tool plus two prompt-wording changes; no existing data migration. Rollback = revert the commit; until the model is taught it will never call `do_each`, behavior matches today.

## Open Questions

- **Q1 stable key (prototype-verified ✅)**: what is the dedup key for items? How are same-named items distinguished? Prototype `core/.../agent/EachCursor.kt` (+ `EachCursorTest`) works: **`role|name`, with same-name collisions falling back to `role|name#k` (ordinal within the container)**. Key finding: `resourceId` exists in real a11y trees but **list items are isomorphic** — N cards share one widget type with identical resourceIds, unable to tell item 1 from item 2, so "prefer resourceId" is rejected. The ref reorders every snapshot and cannot be used. Unique-name items get a position-independent key (stable under list reorder); only true same-name cases fall back to position. Remaining edge: position keys break when the list scrolls / items are removed — folded into Q2 (reveal).
- **Q2 reveal semantics (prototype-verified ✅)**: `ScrollCursor` works — stop condition = "just scrolled once, and that read produced no new contentKey". contentKey (`role|name`) is stable across scrolls: items scrolled off keep their keys and are not redone; `ordinal` (same-name sequence) is position-dependent, breaks after a scroll, and cannot serve as a cross-screen key. Edge case: same-named items converge to "done once" — element info is insufficient to distinguish two same-named items across scrolls; the real fix is finer item matching making contentKey unique, not the key itself.
- **Q3 in-place loops (prototype-verified ✅)**: loops that never open items (scroll collection, bulk mark-as-read/claim) **need no new mechanism** — the executor only cares whether the item succeeded; in-place removal shifts the list up but contentKey stays, and the cursor dedups as usual. v1 supports it directly, expressible with a body that uses no `@item`/`back` (`EachRunnerTest.inPlaceRemovalDedupsWhenItemsShiftUp`).
- **Q4 on_error (prototype-verified ✅)**: both `stop` (safe default; the failed item is not counted done, left to the caller to retry, later items are not done) and `skip` (failed item still counted done, continue with the rest; for delivery runs "one failure does not block the screen") must be exposed in v1; `EachRunner.OnError` runs both. The summary contains `done/failed/stoppedAt/perItem`.
- **Q5 relationship to do_steps**: eventually collapse do_steps into a `do_each` special case with `count=1`, or coexist long-term? This design coexists first, collapses after observing usage.
