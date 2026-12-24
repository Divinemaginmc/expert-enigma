# Tasks: screen map

> **Implementation basis**: `openspec/changes/feat-screen-map/design.md` (D1-D10); this plan maps to them one by one.
> **Branch**: `worktree-screen-map` (a separate worktree; do not touch main). Done in one go, no phasing.
> Tasks are ordered by dependency; each task is independently testable and independently committed; TDD (write the failing test first, then implement).

## Global conventions

- New module: core side `com.wangzan101.vexia_zovex.core.screen.map`; app side persistence under `app/src/main/java/com/wangzan101/vexia_zovex/knowledge/`.
- Screen identification reuses `RouteAnchors.texts(snapshot)` (fixed skeleton: strip numbers, list/scrollable content, input fields and user-typed text; keep only title bar / tabs / buttons).
- Deterministic screen identity: screen id = `sha256(app + "\u0000" + first skeleton anchor signature)` truncated to the first 16 hex chars; rebuilding the same batch of run records twice -> byte-identical (full `rebuild` possible).
- Serialization uses kotlinx.serialization (precedent: `RouteCodec` in `core/learn/replay/Route.kt`).
- Test commands: core unit tests `./gradlew :core:test`; app unit tests `./gradlew :app:testDebugUnitTest`.
- English commit messages, one commit per task.

## Review Focus (inputs the spec does not mention but that bite people most; each is pinned by the test of its owning task)

1. **Misidentification**: when two screens share generic words like "OK / Back / Settings", those must never judge the two as the same screen — rarity must down-weight them (task 2's test).
2. **No guessing below the threshold**: when a screen has only vague anchors, or the map has no such screen, `identify` must return None rather than force-matching the nearest screen (task 2's test).
3. **One page, two structures**: with a banner missing / empty state the skeleton still matches (coverage threshold < 1.0); when skeletons are truly disjoint, split into two screens and never wrongly merge (tasks 2 and 3's tests).
4. **Old routes after a page update**: replay landing wrong, one retry still wrong -> Diverged, never keep tapping (task 7's test).
5. **Read/write failure equals no map**: when the map file is corrupted or conflicted, identification and injection idly do nothing and the task is unaffected (task 6's test).

---

### Task 1: screen entity + deterministic screen id (core)

**Files:**
- Create: `core/src/main/kotlin/com/wangzan101/vexia_zovex/core/screen/map/ScreenNode.kt`
- Test: `core/src/test/kotlin/com/wangzan101/vexia_zovex/core/screen/map/ScreenNodeTest.kt`

**Interfaces:**
- Produces (used by later tasks):
  - `enum class TransitionEffect { NAVIGATED, STATE_CHANGED, NONE, LEFT_APP, UNKNOWN }`
  - `data class Transition(val action: String, val target: String?, val effect: TransitionEffect, val to: String?, val count: Int = 0, val offTrack: Int = 0)`, `key()` = `(action, target, effect, to)`
  - `data class ScreenNode(val id: String, val app: String, val name: String = "", val anchors: Map<String, Int> = emptyMap(), val levels: Map<String, Int> = emptyMap(), val transitions: Map<String, Transition> = emptyMap(), val visits: Int = 0, val status: String = "provisional")`
  - `object ScreenId { fun of(app: String, signature: String): String }` — sha256 truncated to the first 16 hex chars
  - `object ScreenNodeCodec { fun encode(n: ScreenNode): String; fun decode(s: String): ScreenNode }`

- [ ] **1.1 Write the failing test**: `ScreenNodeTest` — `ScreenId.of` same input twice gives the same value, different app/signature gives different, stable (does not change with time); `ScreenNodeCodec` round-trip (encode -> decode equals the original object); `Transition.key()` consistent for the five-tuple.
- [ ] **1.2 Run the test and confirm it fails** (class does not exist). Run: `./gradlew :core:test --tests "*ScreenNodeTest"`, expect FAIL.
- [ ] **1.3 Implement `ScreenNode.kt`**: the types above + `@Serializable`; `ScreenId.of` uses `sha256(app + "\u0000" + signature)` truncated to the first 16 hex chars; `key()` computed inside `Transition`.
- [ ] **1.4 Run the test and confirm it passes**.
- [ ] **1.5 Commit**: `feat(screenmap): screen entity and deterministic screen id`

---

### Task 2: screen identification `ScreenRecognizer` (core, pure functions, zero model calls)

**Files:**
- Create: `core/src/main/kotlin/com/wangzan101/vexia_zovex/core/screen/map/ScreenRecognizer.kt`
- Test: `core/src/test/kotlin/com/wangzan101/vexia_zovex/core/screen/map/ScreenRecognizerTest.kt`

**Interfaces:**
- Consumes: `ScreenNode`, `RouteAnchors.texts` (`core/learn/replay/Route.kt`, signature `fun texts(s: ScreenSnapshot): List<String>`)
- Produces:
  - `data class Recognition(val id: String, val confidence: Double, val matched: Set<String>)`
  - `fun identify(texts: Set<String>, nodes: List<ScreenNode>, confidenceMin: Double = 0.5): Recognition?` — rank by `(overlap, coverage, rarity)`, return null below the confidence threshold; see design D2.

**Rarity**: `rarity(text) = 1.0 / max(1, how many nodes' anchors contain this text)`; `confidence` = the score of coverage (|S∩anchors| / |anchors|) weighted with rarity; initial weights `0.5*coverage + 0.5*normalized rarity`, tune on device (design D10).

- [ ] **2.1 Write the failing test**: `ScreenRecognizerTest` covering —
  - multiple anchors of the same screen hit -> recognized correctly; one anchor missing (coverage still met) -> still recognized (the "banner missing" case of one page with two structures);
  - generic words ("OK", "Back") appearing on many screens -> down-weighted by rarity, never merging two screens into one (Review Focus #1);
  - only vague anchors / no such screen in the map -> return null (Review Focus #2).
- [ ] **2.2 Run the test and confirm it fails**.
- [ ] **2.3 Implement `identify`**: first filter the skeleton text set by `RouteAnchors.texts`'s contract, then rank by overlap/coverage/rarity; return null below `confidenceMin`.
- [ ] **2.4 Run the test and confirm it passes**.
- [ ] **2.5 Commit**: `feat(screenmap): screen identification (skeleton anchors + coverage + rarity + confidence)`

---

### Task 3: map building `ScreenMapBuilder` (deterministic rebuild from run records)

**Files:**
- Create: `core/src/main/kotlin/com/wangzan101/vexia_zovex/core/screen/map/ScreenMapBuilder.kt`
- Test: `core/src/test/kotlin/com/wangzan101/vexia_zovex/core/screen/map/ScreenMapBuilderTest.kt`

**Interfaces:**
- Consumes: `ScreenNode`, `Transition`, `RunEvent.ActionTarget` (`core/run/record/RunEvent.kt`, with `before/after: Anchors`, `tool`, `target`), `RouteAnchors`
- Produces:
  - `class ScreenGraph(val app: String, val nodes: Map<String, ScreenNode>)`, `fun nodes(): List<ScreenNode>`
  - `class ScreenMapBuilder { fun apply(runId: String, events: List<RunEvent>): Map<String, ScreenGraph> }` — returns "app slug -> map"; visits/screen creation, transition edges added (effect classification in design D1).

**effect classification** (adjacent anchors of a `RunEvent.ActionTarget`): before package != after package -> LEFT_APP; after screen id != before screen id -> NAVIGATED; effective and same screen -> STATE_CHANGED; otherwise NONE.

- [ ] **3.1 Write the failing test**: give a synthetic `RunEvent.ActionTarget` sequence (two screens, one tap changing screens), assert on the produced map: screen ids deterministic, transition edges' action/target/effect/to correct, visits counts correct; **the same batch of events run twice -> the two `Map`s serialize byte-identically** (determinism, design D4).
- [ ] **3.2 Run the test and confirm it fails**.
- [ ] **3.3 Implement `apply`**: visit before/after in event order (`ScreenId.of(app, first skeleton anchor signature)` creates the screen, signature = sorted stable skeleton texts concatenated); on match, status provisional -> confirmed, anchors count +1, levels vote; transition edge keys deduplicated and counted.
- [ ] **3.4 Run the test and confirm it passes**.
- [ ] **3.5 Commit**: `feat(screenmap): deterministic screen-map rebuild from run records`

---

### Task 4: relative navigation `ScreenGraph.path`

**Files:**
- Modify: `core/src/main/kotlin/com/wangzan101/vexia_zovex/core/screen/map/ScreenMapBuilder.kt` (or split out `ScreenGraph.kt`)
- Test: `core/src/test/kotlin/com/wangzan101/vexia_zovex/core/screen/map/ScreenGraphTest.kt`

**Interfaces:**
- Consumes: `ScreenGraph` (task 3)
- Produces:
  - `fun ScreenGraph.path(from: String, to: String): List<Transition>?` — BFS shortest path; null when unreachable
  - `fun commonPrefix(a: List<Transition>, b: List<Transition>): Int` — shared prefix length (for replay to trim the common part, design D6)

- [ ] **4.1 Write the failing test**: an existing path returns the correct transition sequence; unreachable returns null; two paths with a shared prefix get the right length from `commonPrefix`.
- [ ] **4.2 Run the test and confirm it fails**.
- [ ] **4.3 Implement**.
- [ ] **4.4 Run the test and confirm it passes**.
- [ ] **4.5 Commit**: `feat(screenmap): relative navigation on the map and shared prefix`

---

### Task 5: map rendering `ScreenMapRender` (compact map text for the model)

**Files:**
- Create: `core/src/main/kotlin/com/wangzan101/vexia_zovex/core/screen/map/ScreenMapRender.kt`
- Test: `core/src/test/kotlin/com/wangzan101/vexia_zovex/core/screen/map/ScreenMapRenderTest.kt`

**Interfaces:**
- Consumes: `ScreenGraph`, `ScreenNode`
- Produces:
  - `fun renderPosition(graph: ScreenGraph, currentId: String?): String` — "you are now on screen X" (or empty when unrecognized)
  - `fun renderMap(graph: ScreenGraph, currentId: String?, maxScreens: Int = 12, maxChars: Int = 1200): String` — screen list + transition edges from the current screen ("tap X -> go to Y"); truncated over the limits (must not crowd out the element list, design D8)

- [ ] **5.1 Write the failing test**: renders "screen name + edges from the current screen"; truncates over `maxScreens`/`maxChars`; empty map / unrecognized returns an empty string or a "no map" placeholder.
- [ ] **5.2 Run the test and confirm it fails**.
- [ ] **5.3 Implement**.
- [ ] **5.4 Run the test and confirm it passes**.
- [ ] **5.5 Commit**: `feat(screenmap): render the screen map as compact map text for the model`

---

### Task 6: storage `ScreenMapStore` / `FileScreenMapStore` (core interface + app persistence)

**Files:**
- Create: `core/src/main/kotlin/com/wangzan101/vexia_zovex/core/screen/map/ScreenMapStore.kt` (interface)
- Create: `app/src/main/java/com/wangzan101/vexia_zovex/knowledge/FileScreenMapStore.kt`
- Test: `app/src/test/java/com/wangzan101/vexia_zovex/knowledge/FileScreenMapStoreTest.kt`

**Interfaces:**
- Consumes: `ScreenGraph`, `ScreenNodeCodec`
- Produces:
  - `interface ScreenMapStore { fun load(app: String): ScreenGraph?; fun save(app: String, graph: ScreenGraph); fun apps(): List<String> }`
  - `FileScreenMapStore(dir: File)` — persists to `files/knowledge/apps/<app-slug>/screens.json`, atomic write + revision check (precedent `AppKnowledgeFiles`); read failure / corruption -> `load` returns null

- [ ] **6.1 Write the failing test**: save -> load round-trip; atomic write (a half-written file never corrupts the old one); revision conflict does not overwrite; corrupted file -> load returns null without throwing (Review Focus #5).
- [ ] **6.2 Run the test and confirm it fails**.
- [ ] **6.3 Implement the interface and persistence**.
- [ ] **6.4 Run the test and confirm it passes**.
- [ ] **6.5 Commit**: `feat(screenmap): screen-map persistence (atomic write + revision)`

---

### Task 7: replay connects to the map (`Replayer` identifies screens + wrong-landing retry + hand-back wording)

**Files:**
- Modify: `core/src/main/kotlin/com/wangzan101/vexia_zovex/core/learn/replay/Replayer.kt`
- Modify: `core/src/main/kotlin/com/wangzan101/vexia_zovex/core/agent/RouteReplay.kt`
- Test: `core/src/test/kotlin/com/wangzan101/vexia_zovex/core/learn/replay/ReplayerScreenMapTest.kt`

**Interfaces:**
- Consumes: `ScreenRecognizer.identify` (task 2), `ScreenGraph`/`ScreenMapStore` (tasks 3/6), the existing `Replayer` (`core/learn/replay/Replayer.kt`)
- Produces: `Replayer` uses `identify` at every step's before-screen check (recognized screen == expected, or anchors still hit); after the action `identify` the landing screen, an unexpected landing retries once (still wrong -> Diverged); `RouteReplay`'s hand-back wording changes from "step N failed" to "you are on screen X + routes from here" (`ScreenMapRender.renderMap`).

- [ ] **7.1 Write the failing test**: wrong landing -> retry once -> still wrong -> Diverged with correct `executed` semantics (Review Focus #4); matches -> Completed; hand-back wording contains "screen X / walkable from here".
- [ ] **7.2 Run the test and confirm it fails**.
- [ ] **7.3 Implement**: wire `identify` into `Replayer.run`'s per-step before/after checks; add the wrong-landing retry; the Diverged branch of `RouteReplay.run` appends `renderMap`.
- [ ] **7.4 Run the test and confirm it passes** (and run the full `:core:test` to confirm no existing replay test broke).
- [ ] **7.5 Commit**: `feat(screenmap): replay connects to the map (identify + retry + hand-back map)`

---

### Task 8: knowledge injection (give the screen map with APP.md)

**Files:**
- Modify: `core/src/main/kotlin/com/wangzan101/vexia_zovex/core/agent/AgentLoop.kt` (around `injectKnowledge` and `appendRuntimeState`)
- Modify: `core/src/main/kotlin/com/wangzan101/vexia_zovex/core/agent/ContextBuilder.kt` (if injection lives there)
- Test: `core/src/test/kotlin/com/wangzan101/vexia_zovex/core/agent/AgentLoopScreenMapTest.kt`

**Interfaces:**
- Consumes: `ScreenMapStore.load`, `ScreenRecognizer.identify`, `ScreenMapRender.renderPosition/renderMap`
- Produces: when entering an app that has a map, a screen-map block (page structure) is appended after `APP.md`; when the current screen is recognizable, "where you are" comes first, then "screen list + how to walk from here".

- [ ] **8.1 Write the failing test**: given an app with a map and one recognizable snapshot frame, assert the injected context contains the APP.md text + the screen-map text; empty map / read failure injects nothing and the task proceeds.
- [ ] **8.2 Run the test and confirm it fails**.
- [ ] **8.3 Implement**: append `renderMap` after the existing `injectKnowledge` path (the `APP.md` injection point); carry `renderPosition` in `runtimeState`.
- [ ] **8.4 Run the test and confirm it passes**.
- [ ] **8.5 Commit**: `feat(screenmap): inject page structure with APP.md on entering an app`

---

### Task 9: end-of-run map growth (`RunLearning` replays run records to update the map)

**Files:**
- Modify: `core/src/main/kotlin/com/wangzan101/vexia_zovex/core/agent/RunLearning` (or the corresponding wiring in `app/.../task/RunLearning.kt`)
- Modify: `app/src/main/java/com/wangzan101/vexia_zovex/task/TaskRun.kt` (where `RunAftermath` is handed over; pass `events` to map growth)
- Test: `core/src/test/kotlin/com/wangzan101/vexia_zovex/core/agent/RunLearningScreenMapTest.kt`

**Interfaces:**
- Consumes: `ScreenMapBuilder.apply` (task 3), `ScreenMapStore.save` (task 6), `RunAftermath.events`
- Produces: in the task-end background stage, replaying this run's `events` yields the screen/edge fragments **seen in this run**, merged into the stored map **by screen id** (same id -> anchors/visits/transitions counts accumulate, status provisional -> confirmed; new id -> appended) -> persisted; failures are only counted and never affect the task (design D4).

- [ ] **9.1 Write the failing test**: given a successful run's `events`, assert that afterwards that app's map gained the corresponding screens/transition edges; empty events or a failed map write does not throw and does not affect the task outcome.
- [ ] **9.2 Run the test and confirm it fails**.
- [ ] **9.3 Implement**: in `RunLearning.learn` (or the end-of-run background coroutine) call `ScreenMapBuilder.apply` + `ScreenMapStore.save`, wrapped in `guarded`.
- [ ] **9.4 Run the test and confirm it passes**.
- [ ] **9.5 Commit**: `feat(screenmap): replay run records at task end to grow the map`

---

### Task 10: merge-gate self-check (wrong-merge / wrong-owner down to zero)

**Files:**
- Create: `core/src/main/kotlin/com/wangzan101/vexia_zovex/core/screen/map/ScreenMapMergeGate.kt`
- Test: `core/src/test/kotlin/com/wangzan101/vexia_zovex/core/screen/map/ScreenMapMergeGateTest.kt`

**Interfaces:**
- Consumes: `ScreenNode`, `ScreenRecognizer` (task 2)
- Produces:
  - `fun wrongMerge(nodes: List<ScreenNode>, labeled: Map<String, String>): List<Pair<String, String>>` — returns pairs "recognized as the same screen but labeled differently" (should be empty)
  - `fun wrongOwner(events: List<RunEvent>, graphs: Map<String, ScreenGraph>): List<String>` — returns entries "event attributed to the wrong app" (should be empty)

- [ ] **10.1 Write the failing test**: construct two nodes labeled differently but with anchor overlap high enough for `identify` to call them the same screen -> `wrongMerge` non-empty (the gate catches it); an event attributed to the wrong app -> `wrongOwner` non-empty; normal data -> both empty.
- [ ] **10.2 Run the test and confirm it fails**.
- [ ] **10.3 Implement**.
- [ ] **10.4 Run the test and confirm it passes**.
- [ ] **10.5 Commit**: `feat(screenmap): merge-gate self-check`

---

## Wrap-up

- [ ] Full regression: `./gradlew :core:test :app:testDebugUnitTest` (plus `:core:cliTest` if needed) green.
- [ ] On-device smoke test (before release): run one task with a map installed and check the three spots work — "screen map injected on entering an app / replay walks the map / end-of-run map growth"; evidence goes into `evidence/`.
- [ ] Commit history in English, one per task; `openspec/changes/feat-screen-map/` has all three of proposal/design/tasks.
