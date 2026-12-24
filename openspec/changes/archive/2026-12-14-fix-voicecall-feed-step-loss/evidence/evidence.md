# fix-voicecall-feed-step-loss evidence timeline

Date: 2026-11-23. No device connected (USB unplugged); this verification round is JVM-unit-test level, with no on-device walkthrough.

## Diagnosis (code review)

- Defect introduced by: 8bd0d661 "voice-call page redesigned as a conversation flow" (merged 2026-11-23, unreleased).
- `VoiceCallFeed.onTask` (pre-fix lines 44–70): when `lines != taskBaseline`, only `lines.lastOrNull()` was appended as a step. With multiple new-state lines accumulated between two callbacks, everything but the last line was lost.
- Trigger mechanism: `VoiceCallRoute.lines` is a StateFlow; `VoiceCallController:312` collects with `combine(route.busy, route.lines)` in `callScope` on `Dispatchers.Default`. StateFlow conflates intermediate values for collectors that cannot keep up (documented semantics); during a call, audio/protocol/state collection compete in the same pool, and after the `combine` collection coroutine misses one `_lines` update within a rescheduling window, a single `onTask` callback carries multiple lines.
- Contract basis: the `VoiceCallFeed` class doc — "errands: … after that, add one step for each new state line that appears".

## Red/green comparison (JVM unit tests, :app:testDebugUnitTest --tests VoiceCallFeedTest)

The new tests first ran against the **old implementation** (`git stash`ing the VoiceCallFeed.kt fix):

```
VoiceCallFeedTest > front eviction in the rolling window keeps the diff on new lines FAILED
VoiceCallFeedTest > steps are not lost when several status lines land in one update FAILED
8 tests completed, 2 failed
```

After restoring the fix, full rerun:

```
BUILD SUCCESSFUL in 6m 15s
```

The test-results XML confirms all 8 cases executed (including the 3 new ones):
partial user speech…/ a repeated update with no new lines adds no step / the feed keeps only
the latest items / blank text is ignored / a task card collects new status lines… / front
eviction in the rolling window… / steps are not lost when several status lines land in one
update / assistant draft grows in one bubble…

## Full verification

- `./gradlew :core:test :core:cliTest :app:testDebugUnitTest` → BUILD SUCCESSFUL (6m 5s).
- `./gradlew :app:assembleDebug` → BUILD SUCCESSFUL (1m 30s, artifact 153,099,186 bytes).
- relayTest (Go) and the i18n/python checks were not run locally, left to the PR's CI; this change touches no strings or protocol layer, expected unrelated.

## Not done

- On-device call walkthrough (no device). The steps card renders with `steps.forEachIndexed` with no per-line animation dependency; the UI behavior change is only "multiple lines appearing at once on one callback", no interaction-surface change.

## 2026-11-25 rebase port (after the upstream refactor)

### Events

- PR #822 was based on a40f6a98; upstream's 2026-11-24 bbf2872d/17a30645/19c8ff89 refactored VoiceCallFeed into the `onTasks(List<DeskTaskView>)` model, making the PR dirty (kkkaqi's same-topic PR #833 likewise dirty).
- Rebased onto origin/main (6d364993); VoiceCallFeed.kt conflict: the old API `onTask(busy, lines)` no longer exists.

### Residual defect characterization (code review)

- The new model's `steps(view) = (view.recent + listOfNotNull(view.line)).distinct()`: a single snapshot's multiple lines are now fully captured; but the `recent` window is only 3 (`DESK_RECENT_LINES`), so when a task produces more than 3 distinct progress lines between two `desk.active` collections, lines scrolled out of the window never appear in any collected snapshot and are permanently lost on the card.
- `DeskTaskView.steps` full history (≤60 steps) is maintained line by line by `FrontDesk.updateView` and carried with every snapshot, but VoiceCallFeed does not use it.

### Fix

- `steps(view)` becomes `(view.steps.map { it.text } + view.recent + listOfNotNull(view.line)).distinct()`;
  the old model's `newSince` diff is deleted; the openspec planning artifacts (proposal/design/tasks/spec) are updated to the new plan in lockstep.

### Verification

- `./gradlew :app:testDebugUnitTest --tests '*VoiceCallFeedTest*'` → BUILD SUCCESSFUL (9 cases all green,
  including the 3 ported new ones: `a step that scrolled out of the recent window is still kept from the full history`,
  `a task first seen mid-run seeds its card with the steps it already has`,
  `a repeated update with no new lines adds no step`).
- Full `:core:test :core:cliTest :app:testDebugUnitTest`: 3 failures —
  `StringResourcesTest.otherLanguagesMatchEnglish` (values-ja missing a key),
  `VolcRealtimeAgentToolsTest.aNoticeEndsSpokenOnlyWhenItsResponseFinishes`,
  `DocsConsistencyTest.docsMentionOnlyThingsThatExist` (architecture.md mentions the nonexistent NeedStatusCard).
  All three also fail on a clean origin/main (6d364993) worktree, and upstream main's own check-runs show
  app/cli/core all failing — all pre-red on main, unrelated to this branch (this branch's diff is only VoiceCallFeed,
  its tests, and the openspec docs).
- `:core:cliTest` rerun alone → BUILD SUCCESSFUL.

### Device

- Not done (this round was conflict-resolution porting; the change semantics are same-domain as the first round: the card gains the filled-in step lines, rendering path unchanged).
