## 1. Fix

- [x] 1.1 `MarkdownModel.workspaceRefs`: after extracting Link/Image targets, do tolerant percent decoding per the `ProxyAddress` precedent (`+` pre-replaced with `%2B`, `runCatching` keeping the original string on failure), dedup after decoding before returning
- [x] 1.2 Confirm `WorkspaceRef.outputRefsParsed` needs no changes (the normalize filter still guards `..` and out-of-bounds after decoding)

## 2. Tests

- [x] 2.1 `MarkdownModelTest`: `%20`, Chinese `%E6%8A%A5`, literal `+`, invalid `%` sequences, bare `<>` form unaffected, `%2F` still confined by normalize after decoding
- [x] 2.2 `WorkspaceRefTest`: encoded references parse to the decoded `Item.path`, photo classification correct, out-of-bounds encoded references (e.g. `%2E%2E`) dropped
- [x] 2.3 Run `:app:testDebugUnitTest` with the relevant filter and full `:core:test`, confirming no regression

## 3. Main-answer wiring (found by on-device walkthrough: Done/Cancelled render no reference cards)

- [x] 3.1 `StatusCard` gains a `conversationId` parameter (passed at the `exchange()` call site); the `Done` answer and `Cancelled` summary draw `OutputRefs` under `MarkdownText`, above `ReplyActions`, with tap-to-open copying `FinishedReply`'s `openSent` + failure toast
- [x] 3.2 Rebuild the fixed version and retest on device: with `%20`/`%E6` references in the task answer, cards appear, names decode, tapping opens — screenshots as evidence

## 4. Delivery

- [ ] 4.1 Commit (English commit messages), push branch `fix/workspace-ref-percent-decode`, open a PR linking the output-reference feature background, body with unit-test results and the commonmark 0.30.1 behavior proof
- [ ] 4.2 Wait for all four CI groups (app/core/cli/relay) green; store the on-device walkthrough evidence in `evidence/` and add it to the PR
