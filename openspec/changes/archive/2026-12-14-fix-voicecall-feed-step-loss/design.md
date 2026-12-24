## Context

Pipeline after the upstream 2026-11-24 refactor (bbf2872d/17a30645/19c8ff89):

- `FrontDesk.updateView` (`core/.../frontdesk/FrontDesk.kt`) maintains `views: StateFlow<List<DeskTaskView>>` per task-state event: each task's `recent` is the last 3 distinct progress lines (`DESK_RECENT_LINES`=3, rolling eviction), `steps` is every step walked over the whole run
  (`DeskStep(text, atMs)`, capped at `DESK_STEPS_MAX`=60, appended at the tail).
- `VoiceCallController` in `callScope` does `desk.active.collect { feed.onTasks(it) }` —
  when a StateFlow collector cannot keep up, intermediate snapshots are conflated away.
- `VoiceCallFeed.onTasks`/`withTask` (`VoiceCallFeed.kt`): card steps take
  `steps(view) = (view.recent + listOfNotNull(view.line)).distinct()`, merged with the card's existing steps by `!in` dedup. A single snapshot's multiple lines are fully captured; but the `recent` window is only 3 lines — when a task produces more than 3 distinct progress lines between two collections, lines scrolled out of the window never appear in any collected snapshot and are permanently lost on the card — even though every snapshot's `steps` field always carries the full history.

## Goals / Non-Goals

**Goals:**
- Card steps become immune to "the collector conflates snapshots away": the snapshot's own full-history `steps` is authoritative, so no matter how many intermediate snapshots were dropped, the card's steps match the front-desk ledger.
- When a task first lands on a card (already running when the call started, or only collected on the first snapshot after dispatch), the card directly carries all existing progress.
- Preserve existing behavior: a single snapshot's multi-line `recent + line` all still land on the card; repeated snapshots produce no steps; the `ignored` baseline semantics for finished old tasks staying off the card are unchanged.

**Non-Goals:**
- No change to `FrontDesk`'s `recent`/`steps` maintenance (the window behavior is the front desk's display contract; the card side simply uses the full history to become conflation-immune).
- No change to `VoiceCallController`'s collection wiring, no cap on the step-card count, no rendering-style changes.

## Decisions

1. **Step source becomes "full-history steps first, recent + line as fallback".**
   `steps(view) = (view.steps.map { it.text } + view.recent + listOfNotNull(view.line)).distinct()`.
   `distinct()` preserves first-occurrence order; `steps` itself is appended chronologically, so the order is naturally correct; `recent + line` stays as a fallback covering shapes `steps` did not record (e.g. a non-moving phase's `line`). The downstream `withTask` dedup-merge logic (`card.steps + seen.filter { it !in card.steps }`) is untouched.
2. **No diffing on the card side.** The old plan's baseline diffing was designed for "snapshots only carry the window"; once snapshots carry full history, diffing degenerates into redundant state (and baseline invalidation to handle) — a plain full dedup-merge is simpler and stronger.
3. **`DeskTaskView.steps`'s 60-step cap is acceptable.** For ultra-long tasks over 60 steps, dropping the oldest steps is the front-desk ledger's own trade-off; the card staying consistent with the ledger is enough.

## Risks / Trade-offs

- First landing on a card carries the full history: an ultra-long task has a full card of steps the moment the card opens (the old implementation carried ≤4 lines). This is the direct implication of "no step lost", and the UI only shows the latest two steps, so a full card carries no visual burden.
- If `view.steps`'s semantics are changed upstream in the future (e.g. into a summary), the `recent + line` fallback remains, behavior degrades to today's — never worse.
