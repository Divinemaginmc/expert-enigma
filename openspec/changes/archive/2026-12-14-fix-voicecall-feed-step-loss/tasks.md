## 1. Fix VoiceCallFeed's step source (first round: baseline diffing; after the 2026-11-24 upstream refactor: use full-history steps)

- [x] 1.1 (first round, committed with db9877ff) `VoiceCallFeed.onTask` changed to a "longest-common-suffix diff" filling in all new lines — after the upstream 2026-11-24 refactor (the onTasks/DeskTaskView model) this API no longer exists.
- [x] 1.2 (port) `VoiceCallFeed.steps(view)` becomes
  `(view.steps.map { it.text } + view.recent + listOfNotNull(view.line)).distinct()`;
  card steps are based on the snapshot's full history, immune to collector conflation; `withTask`'s dedup merge and the `ignored` baseline semantics stay; the old model's `newSince` diff helper is deleted.
- [x] 1.3 Update `VoiceCallFeed`'s related doc comments to match the implementation.

## 2. Unit tests (VoiceCallFeedTest, migrated to the onTasks API with the upstream refactor)

- [x] 2.1 Progress exceeding the recent window (3 lines) between two collections: intermediate steps scrolled out of the window are still filled from the snapshot's full steps (lost before the fix).
- [x] 2.2 Task already carrying progress when first landing on a card: the card opens directly with the full steps (before the fix only recent+line).
- [x] 2.3 Regression: repeated snapshots produce no steps; a single snapshot's multiple lines are all captured and the terminal line also lands on the card (upstream's existing cases keep passing).

## 3. Verification

- [x] 3.1 (first round) `./gradlew :app:testDebugUnitTest --tests '*VoiceCallFeedTest*'` all green.
- [x] 3.2 (first round) local full `:core:test :core:cliTest :app:testDebugUnitTest` pass.
- [x] 3.3 (port round) rerun the above tests after rebasing onto the latest main; the rebase event and results appended to `evidence/evidence.md`.
