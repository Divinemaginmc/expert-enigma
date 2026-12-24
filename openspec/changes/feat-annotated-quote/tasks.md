# Tasks: multi-passage quotes with annotations (annotated quote)

> **Implementation basis**: `openspec/changes/feat-annotated-quote/design.md` (D1-D6); this plan maps to them one by one.
> **Branch**: `worktree-annotated-quote` (separate worktree; do not touch main). **One shot, no phasing** — #1436 is folded in and not merged separately (the relationship is in the design doc).
> Tasks are ordered by dependency; each task is independently testable and independently committed; TDD (write the failing test first, then implement).

## Review Focus (each one pinned by its own task's test)

1. **Annotated text leaks into userText**: annotations are part of the "quote" header block, stripped when deriving the user's own words / title / plain text / for model input — if this is not nailed, the model will mistake the user's notes for what they said (task 2).
2. **Old single-quote text no longer parses**: format is backward compatible — old-format quoted text parses into one quote without annotation (task 2).
3. **Selecting text "can't quote"**: in "select text" mode the system toolbar must offer "quote and annotate" (task 4).
4. **Selecting "can't find which passage it was"**: the pending list shows the fragment + annotation + delete (task 5).
5. **Quoting several and asking them one by one**: the send path composes the whole list into one message (task 6).
6. **Two quote UIs running in parallel**: the old single quote must be the list's single-item form, with no second UI set (task 5 / task 7).

---

## English commit message conventions

Each task's commit message is written in English (precedent: this feature's own commits, such as `feat(chat): swipe left a reply to quote it (whole message), shown above the input`); use conventional commits (`feat`, `refactor`, `test`, `build`, `docs`, `chore`), one line per task, English subject + English body.

---

### Task 0: fold #1436 into this feature branch

**Files:**
- Reference: `docs/worktrees.md` (`worktree-annotated-quote` instructions)
- Inheriting from #1436's branch: `core/src/main/kotlin/com/wangzan101/vexia_zovex/core/chat/QuoteSwipe.kt` (the whole-message swipe-left quote gesture), `MessageMenuHost.kt` (quote callback), `ChatSendOps.quote()` / `ChatUi.quote: QuoteMessage.Quote?` (the single-quote base), the corresponding tests and screenshot tests

- [ ] **0.1** Bring in #1436's changes on this branch (rebase/merge, keeping its commit history); no separate merge of #1436 to main.
- [ ] **0.2** Build + tests: `./gradlew :core:test :app:testDebugUnitTest` pass, confirming no regression from the inherited changes.
- [ ] **0.3** Commit: `chore(quote): fold in #1436 (swipe-left whole-message quote) as the base for multi-passage quotes`.

---

### Task 1: multi-passage data model and format (core)

**Files:**
- Modify: `core/src/main/kotlin/com/wangzan101/vexia_zovex/core/chat/QuoteMessage.kt`
- Test: `core/src/test/kotlin/com/wangzan101/vexia_zovex/core/chat/QuoteMessageMultiTest.kt` (new file; the old `QuoteMessageTest` still passes)

**Interfaces:**
- Produces (used by later tasks): the `AnnotatedQuote` / `Quotes` types and `compose(quotes: Quotes, words: String): String?` of design D1; the numbering / Note format of D2 (total <= 1000, single quote <= 500, annotation <= 200, tunable at implementation)

- [ ] **1.1 Write the failing test**: `compose/parse` round-trip for three cases — (a) multi-passage, some with annotation, some without; (b) single passage (degenerates to today's single-quote form); (c) old-format string (no numbering) parses into one quote with `note == ""`. Multi-passage `compose` output is asserted **line by line** for the D2 example (header + `> 1. `, continuation-line `> ` prefix, `>    Note:` line, blank line + free text); an empty annotation omits the note line; free text / title / plain text derived from the composed text strips the numbering and note lines (Review Focus #1).
- [ ] **1.2 Run the test and confirm it fails**.
- [ ] **1.3 Implement**: the types and format rules above; reuse the existing clip logic (`MAX_CHARS = 1000`, `clip()`), adding per-fragment budgeting; keep `parse` accepting the old format.
- [ ] **1.4 Run the test and confirm it passes** (including the old `QuoteMessageTest`).
- [ ] **1.5 Commit**: `feat(quote): multi-passage data model and numbered format (backward compatible)`.

---

### Task 2: sending and wiring (app: ChatSendOps / ChatUi)

**Files:**
- Modify: `core/src/main/kotlin/com/wangzan101/vexia_zovex/core/chat/ChatSendOps.kt` (or the app-side sending layer in `VexiaZovexApp.kt`)
- Modify: `app/src/main/java/com/wangzan101/vexia_zovex/ui/chat/ChatUi.kt`
- Test: `app/src/test/java/com/wangzan101/vexia_zovex/ui/chat/ChatQuoteSendTest.kt` (new file)

**Interfaces:**
- Consumes: task 1's `QuoteMessage.compose(Quotes, ...)`
- Produces (used by later tasks): `ChatUi.quote`'s type changes to `Quotes?` (pending list), kept with the conversation draft as today; the three actions `addQuote`, `removeQuote`, `setQuoteNote` (append a fragment / delete / set an annotation); the send path (new tasks / interjection / reply) composes the whole list into the message (design D3) — the existing `quote()`'s responsibility grows with list append/remove/note; empty list + no free text -> do not send (same as today's rule)

- [ ] **2.1 Write the failing test**: append several fragments in order -> pending list becomes N items (order preserved, empty note = plain quote); one item's annotation can be written/cleared; delete removes just that item; on send the composed text contains all N blocks in order; empty list + no free text -> do not send.
- [ ] **2.2 Run the test and confirm it fails**.
- [ ] **2.3 Implement**: `ChatUi.quote` goes single -> list; `ChatSendOps` gets the three actions and composes on send (delegating to `QuoteMessage.compose`); keep the draft persistence contract (the pending list is saved with the conversation draft as today).
- [ ] **2.4 Run the test and confirm it passes** (old single-quote send tests still pass).
- [ ] **2.5 Commit**: `feat(quote): pending list (several fragments + annotations) and send composing`.

---

### Task 3: the "quote and annotate" action in "select text" mode

**Files:**
- Modify: `app/src/main/java/com/wangzan101/vexia_zovex/ui/chat/ChatUi.kt` (the selection branch and `MessageTarget`)
- Test: `app/src/test/java/com/wangzan101/vexia_zovex/ui/chat/ChatQuoteSelectTest.kt` (new file)

**Interfaces:**
- Consumes: task 2's `addQuote`
- Produces (used by task 4): reading the selected text: in "select text" mode (`selecting == key`), read `LocalSelectionRegistrar.current.subselections` + `Selection.toTextRange()` to get the selected range -> slice out the selected text (`MessageTarget.text`) -> the "quote and annotate" action appends `AnnotatedQuote(selected text, note = "")` to the list and exits selection mode (D4)

- [ ] **3.1 Write the failing test**: in "select text" mode, after selecting a fragment, the "quote and annotate" action appears in the selection toolbar (Review Focus #3); tap it -> the fragment is appended to the list and selection mode exits; tapping copy / select all keeps today's behavior (not broken by the custom toolbar).
- [ ] **3.2 Run the test and confirm it fails**.
- [ ] **3.3 Implement** (per D4): `LocalSelectionRegistrar.subselections` reads the selection, slices the text, taps to append; in "select text" mode, a floating "quote and annotate" button appears next to the selection (design D4 spike conclusion).
- [ ] **3.4 Run the test and confirm it passes**; on-device smoke: long-press a Vexia Zovex reply -> select text -> select a fragment -> "quote and annotate" floats up -> tap -> the fragment lands in the list above the input box (evidence saved to `evidence/`).
- [ ] **3.5 Commit**: `feat(quote): "quote and annotate" action in the selection mode`.

---

### Task 4: the pending-list UI above the input box

**Files:**
- Modify: `app/src/main/java/com/wangzan101/vexia_zovex/ui/chat/ChatUi.kt` (the pending strip)
- Modify: `core/src/main/kotlin/com/wangzan101/vexia_zovex/core/ui/components/EmptyInputBox.kt` (if the input container needs an anchor)
- Screenshot tests: `core/src/test/kotlin/com/wangzan101/vexia_zovex/screenshot/test/ScreenshotsTest.kt` (add cases), snapshots under `core/src/test/snapshots/`
- Test: `app/src/test/java/com/wangzan101/vexia_zovex/ui/chat/ChatQuoteListUiTest.kt` (new file)

**Interfaces:**
- Consumes: task 2's list state; the existing "one small strip" UI (blue left bar + ✕ + swipe right to send) of the single quote
- Produces (used by task 5): above the input box, a pending list (each item: fragment summary up to 2 lines + single-line scrolling annotation input + ✕ delete), with vertical scrolling for many items; a single item with no annotation degrades visually to today's "one small strip" (no second UI set, Review Focus #4/#6)

- [ ] **4.1 Write the failing test**: two items -> two rows, each row shows the fragment + annotation input + delete; annotation input scrolls with long text; many items -> the list scrolls without pushing the input box off-screen; a single item with no annotation renders as today's "one small strip" (not a second UI).
- [ ] **4.2 Run the test and confirm it fails**.
- [ ] **4.3 Implement** the pending list UI.
- [ ] **4.4 Run the test and confirm it passes**; screenshot tests: add pending-list cases (1 item / several items) to `ScreenshotsTest`, then run the screenshot test command and generate snapshots (snapshots are committed with the change).
- [ ] **4.5 Commit**: `feat(quote): pending-list UI above the input box`.

---

### Task 5: sending several + asking once (end-to-end)

**Files:**
- Modify: `app/src/main/java/com/wangzan101/vexia_zovex/ui/chat/ChatUi.kt`
- Test: `app/src/test/java/com/wangzan101/vexia_zovex/ui/chat/ChatQuoteSendTest.kt` (extend task 2's tests) + `ChatQuoteListUiTest.kt`
- Reference: `docs/zh_CN/worktrees.md` `worktree-annotated-quote` on-device checklist

**Interfaces:**
- Consumes: tasks 1-4
- Produces: full path — select text -> several quotes land in the list -> annotations are written -> type free text / none -> one "send" composes **one** message containing all blocks (design D3); the composed text goes into `Turn.userText` and into the conversation history as today (no new fields)

- [ ] **5.1 Write the failing test**: selecting and appending fragments three times -> 3 items; annotations on some of them (one left blank); on send, the composed text = the D2 example's structure; afterwards `Turn.userText` contains all blocks and free text, with no new fields added.
- [ ] **5.2 Run the test and confirm it fails**.
- [ ] **5.3 Implement** (if there are missing seams in the send path from task 2, fill them here).
- [ ] **5.4 Run the test and confirm it passes**; on-device smoke: long-press a Vexia Zovex reply -> select text -> select a passage -> tap "quote and annotate" -> append 2 more passages -> write an annotation on one of them -> send with no free text -> the message sent is one message with three quoted blocks + one annotation (evidence saved to `evidence/`).
- [ ] **5.5 Commit**: `feat(quote): several quotes, one message`.

---

### Task 6: legacy compatibility + regression

**Files:**
- Modify/Confirm: `core/src/main/kotlin/com/wangzan101/vexia_zovex/core/chat/QuoteMessage.kt` (old-format parsing in task 1)
- Inherited from #1436, still green: `ChatQuoteSwipeTest` / `ChatQuoteSendTest` / `ChatQuoteErrorTest` / `ChatQuotePreviewTest` / `ChatQuoteHistoryTest` / `ChatQuotePreviewHistoryTest` / `ChatQuoteMessageMenuTest` / `ChatQuoteLongPressTest` (the `ChatQuote*Test` suite) + `core/src/test/kotlin/com/wangzan101/vexia_zovex/core/chat/QuoteSwipeTest.kt`
- Screenshot snapshots: `core/src/test/snapshots/ChatQuote*` (old single-quote cases stay green + new pending-list cases)

- [ ] **6.1 Write the failing test**: `ChatQuoteLegacyTest` — a message already stored in the old single-passage format parses into one quote with no annotation, displays as the old "one small strip", and on send (as a "quote the whole message" item) goes through `compose` and becomes the single-block form (no legacy code path is lost).
- [ ] **6.2 Run the test and confirm it fails**.
- [ ] **6.3 Implement**: old-format parsing falls into task 1's `parse`; the old single-quote UI's display is unified onto task 4's "single item = one small strip" (no second UI set, Review Focus #6).
- [ ] **6.4 Run the test and confirm it passes**; **full regression**: `./gradlew :core:test :app:testDebugUnitTest` (including all `ChatQuote*Test`), confirming old single-quote tests and new multi-passage tests are green together (Review Focus #5).
- [ ] **6.5 Commit**: `test(quote): legacy single-quote compatibility + full regression`.

---

## Wrap-up

- [ ] Full regression: `./gradlew :core:test :app:testDebugUnitTest` + screenshot snapshot tests all pass.
- [ ] Evidence collected into `evidence/` (from tasks 3/5/6 on-device smokes, screenshots, etc.).
- [ ] Commit history in English, one per task; `openspec/changes/feat-annotated-quote/` has all three of proposal/design/tasks.
- [ ] #1436 is merged into this feature and no longer has its own merge.
