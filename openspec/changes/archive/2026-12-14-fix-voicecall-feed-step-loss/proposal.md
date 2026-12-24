## Why

The errand-steps card on the voice-call page loses steps. The upstream 8bd0d661 redesign's `VoiceCallFeed.onTask(busy, lines)` added only the **last** line of `lines` to the card per callback, while the producer delivers through a StateFlow, which conflates away intermediate values when the collector lags — of the multiple new-state lines accumulated between two callbacks only the last one reached the card (this change's first round already fixed it with "baseline diffing").

On 2026-11-24 upstream bbf2872d/17a30645/19c8ff89 refactored this area wholesale: `VoiceCallFeed` became `onTasks(views: List<DeskTaskView>)`, with card steps taken as `(view.recent + view.line).distinct()` then dedup-merged with the card's existing steps. After the refactor **multiple new-state lines in a single snapshot all reach the card**, but a residual gap remains: `recent` is a rolling window of only 3 (`DESK_RECENT_LINES`); if a task produces more than 3 distinct progress lines between two `desk.active` collections, intermediate steps that scrolled out of the window are still lost; meanwhile each `DeskTaskView` snapshot carries its own full **`steps` history** (up to `DESK_STEPS_MAX`=60 steps, accumulated by `FrontDesk.updateView`), which `VoiceCallFeed` does not use at all.

## What Changes

`VoiceCallFeed`'s card-step source changes from "`recent + line` (a ≤4-line window)" to "the snapshot's full-history `steps` texts + `recent + line` as fallback": the complete history any snapshot carries makes the card's steps immune to collector conflation — no matter how many intermediate snapshots were dropped, the next snapshot received still carries everything. Along the way, the old API's unit tests are ported to the new `onTasks` API, with new coverage: window-scrolled-out intermediate steps still filled from full history, a task's existing progress carried when first landing on a card, and repeated snapshots producing no steps.

## Capabilities

### New Capabilities

- `voicecall-task-steps`: the state-line collection contract of the voice-call page's errand-steps card — every newly appearing state line in a task snapshot must become a step (multiple lines in one snapshot all captured, lines scrolled out of the recent window filled from full-history steps, no new line produces no step).

### Modified Capabilities

(None — `openspec/specs/` currently has no voicecall-related spec; this fix establishes the contract as a new capability.)
