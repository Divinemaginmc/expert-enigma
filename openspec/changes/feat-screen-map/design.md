# Design: screen map — one clickable page-structure diagram per app, injected with APP.md

## Context

Current pipeline (from the explore conclusions):

```
Task start -> RouteMatcher finds a route (template-literal similarity + one model/decision call to pick + slot filling)
  └─ Replayer replays step by step without model calls: each step reads the screen -> compares "package name + previous-screen anchors (up to 3 stable text segments) + element selector unique hit"
       -> ActionExecutor acts -> compares "post-action change / next-screen anchors"; on mismatch returns Diverged(i) to the model
Task end -> RunLearning: draft skill / extract memory / draft app knowledge (trial / promoted / archived)
Run record -> RunEvent.ActionTarget{step, tool, argsJson, target(Selector), before/after(Anchors), effective, ...}
Anchors -> RouteAnchors.texts(snapshot): package name + stable text (numbers stripped, list content stripped, input fields stripped, user-typed text stripped, first 3 kept)
Knowledge -> knowledge/apps/<x>/APP.md (prose explanation) + L2 injection (given to the model when entering the app)
```

Half of it already exists (replay + anchors + self-learning + screen-element model + knowledge injection). What is missing is **one clickable screen map per app**: screen entities, survival across tasks, relative navigation, identity confidence, and **giving it to the model as "page structure" alongside APP.md**.

## Core understanding (decides the identity contract and where it lives)

1. **Page structure is fixed; what changes is content text**: a screen's identity = the fixed skeleton (title bar, tabs, buttons, navigation), not the content (list items, inputs, user-typed text). Every screen on the map is a **structural page**; content changing does not affect it.
2. **The map is for the model**: the screen map is the app's "page structure", injected together with `APP.md`; `APP.md` is prose explanation (what the app is, pitfalls, tips), the screen map is page structure (which pages exist, where a tap goes). A complementary pair.
3. **One independent map per app**, grown by self-learning, getting fuller with use.

## Goals / Non-Goals

**Goals:**

- One clickable screen map per app: nodes = structural pages (name + anchors + level + transition edges), edges = tap navigation (tap X on screen A -> land on screen B, recording "which element tapped + which screen it reached + how many times it worked").
- The map is deterministically rebuilt from run records; screen identification makes zero model calls; names/levels are labeled by the model once and cached; levels decided by majority vote.
- The map is injected with APP.md: once the current screen is recognized, give "where you are + routes from this screen + this app's screen list and how to walk it".
- Replay connects to the map: a known complete path uses zero model calls; each step identifies the screen, a wrong landing retries once; on mismatch hand back "you are on screen X + where you can go from here".
- Relative navigation: current screen -> target screen finds a path in the map and trims the shared prefix, so even targets never walked end-to-end can be composed from segments.
- Misidentification (wrong merge / wrong attribution) must be 0.

**Non-Goals:**

- No offline crawler pre-walking apps (do not pre-tap the whole app; it grows while being used).
- No device-level / home-screen map (Android launches straight to a package; not needed).
- Does not replace the existing curated knowledge (APP.md) or the route system — the screen map is a "page structure" layer, complementary to APP.md (explanation), and routes keep working.

**Anti-goals (doing any of these counts as failure):**

- Misidentified screens / wrong app attribution: recognizing wrongly is worse than not recognizing — a wrong recognition sends the model to the wrong place, no recognition merely fails to help.
- Identity decided by per-screen model labeling, blowing up cost: identification makes zero model calls; names/levels are labeled once and cached, never per screen.
- The map storing user-typed text / content / coordinates as identity: only the fixed skeleton + semantic targets are stored.

## Decisions

### D1: screen entities and the map

Screen node (per app, one structural page):

```
Screen {
  id           // hash(app + first anchor signature), deterministic, full rebuild is byte-identical
  app          // package-name slug
  name         // semantic name (labeled by the model once and cached; default can take a placeholder from anchors)
  anchors      // set of stable skeleton texts (merged across visits) + a landing count each
  levels       // home/top/inner -> votes (majority, tie -> None)
  transitions  // (action, semantic target, effect, to screen) -> count + off_track
  visits, status // provisional | confirmed
}
```

Transition edge effect ∈ { navigated, state_changed, none, left_app, unknown }: something changed after the action but the screen did not = state_changed; screen changed = navigated; jumped to another app = left_app.

### D2: screen identification (identity) — fixed skeleton + rarity, zero model calls

From the current `ScreenSnapshot` extract the **stable skeleton text set S** (reusing `RouteAnchors.texts`: strip numbers, list/scrollable content, input fields and user-typed text; keep only title bar / tabs / buttons), compare with stored screens, rank by `(overlap count, coverage, rarity)` and take the closest; below the confidence threshold return None.

- coverage = |S ∩ anchors| / |anchors|; rarity = Σ 1 / max(1, how many screens this text appears on) — "OK/Back/Settings" are everywhere and are almost no evidence at all.
- Purely procedural, no model calls; below threshold means "don't know", never guess.
- The skeleton contract is the heart of this design: content changes, the skeleton does not, so both identification and map building only trust the skeleton.

### D3: semantic names / levels — not in this version (settled)

Screen identity **self-describes** through skeleton anchors (the anchor "About phone" is the screen's name); no need for a vision model to label a semantic name. The `ScreenNode.name` / `ScreenNode.levels` fields stay but remain empty in this version, to be labeled later if needed. Levels (home/top/inner) likewise do not vote in this version.

### D4: map building — replay run records, deterministic, read-only at runtime

- At task end (same background stage as `RunLearning`) replay this run's `RunEvent` stream: each `ActionTarget`'s before/after visits / creates screens and adds transition edges. The runtime side runs the same logic in memory (no disk writes) and only persists at task end — the two agree because there is exactly one replay implementation.
- Screen id is `hash(app + first anchor signature)`, replay order is fixed -> a full rebuild is byte-identical (verifiable, can `rebuild` from scratch).
- The raw material is `ActionTarget.before/after` skeleton anchors; if rarity needs "the complete skeleton text set per screen", extend the run record to capture it (add fields compatibly with the existing record format).

### D5: replay connects to the map

- Every replay step: read screen -> `identify(snapshot)` for the current screen, checked against the step's `before` anchors (recognized screen == expected screen, or anchors still hit); after acting, `identify` the landing screen; an unexpected landing retries once (still wrong -> Diverged).
- On mismatch the hand-back wording upgrades from "step N mismatched" to "you are on screen X (or unrecognized), from this screen the map has walked these routes / these target screens are reachable".

### D6: relative navigation

Given current screen `a` and target screen `b` (from a route goal or a screen the task pointed at), find the shortest `a->b` path in the map:

- If two routes share a prefix, trim the shared part (pick up from the current screen) — switching routes does not restart from zero.
- This is the core of "getting smarter": a route is one notation of a complete path; the map is the composable intermediate state.

### D7: merge gate / confidence

Two gates that must stay 0 (as `screen-map` self-checks / tests, not runtime metrics):

- **wrong-merge**: two screens labeled with different semantic names recognized as the same screen.
- **wrong-owner**: an event attributed to the wrong app (system / unknown attribution is allowed, just not recorded).

Identifications below confidence return None, which is the runtime expression of this gate.

### D8: storage and injection — given to the model with APP.md

- **Storage**: one structure file per app, living next to `APP.md` (`knowledge/apps/<x>/`). The map is machine-grown and writable (stored separately from the read-only curated `APP.md`, see below).
- **Injection**: when the model enters that app (the step that now injects `APP.md`), **inject both together**:
  - `APP.md` — prose explanation (what it is, pitfalls, tips).
  - the screen map — page structure (which pages exist, where a tap goes), rendered as a compact "map" text block, truncated when too long (it must not crowd out the element list).
- **Writing**: atomic write + revision check (following the `AppKnowledgeFiles` / `FileRouteStore` precedent); a read/write failure equals "no screen map" and the task proceeds — all failures are only counted, never affecting the task.
- Concrete disk layout: curated lives in `resources/knowledge/apps/<x>/` (read-only), self-grown screen maps are written to the writable area `files/knowledge/apps/<x>/` (sibling of AppKnowledgeFiles' `files/knowledge/app-drafts/`), and both are merged at injection.

### D9: page updates and "one page, multiple structures"

**Pages change (updates / iterations) — not by version numbers but by "fail safe on unrecognized + self-heal":**

- Every replay step identifies the screen, the element selector hits uniquely and the landing screen is checked: an old route meeting a new page never taps wrong, it only goes "cannot walk -> hand back to the model"; consecutive misses retire the route with LRU eviction (already in place today).
- Identification mismatch -> return "don't know", fall back to normal screen poking; the new structure gets re-learned as a new screen in later normal tasks (self-heal).
- Screen identity is vote-based (anchor landing counts, level votes): old evidence is naturally pushed out by new evidence, with no explicit "version / expiry" fields.
- When needed, rebuild whole from the "last N runs" window (deterministic); old screens that never reappear fade out naturally.

**One page, two structures — three tiers by how different they are:**

1. Only content changes (empty list vs populated): the skeleton is identical, only the skeleton is trusted, unaffected.
2. Structure changes but shares a skeleton (banner present/absent, logged-in state, collapsed/expanded, AB variants): coverage threshold < 1.0 tolerates a missing part; anchors = union + counts, stable parts weigh more and occasional parts are down-weighted by rarity -> recognized as the same screen.
3. Structures are truly disjoint (different skeletons, e.g. navigation before vs after login): split into two screens (better split than wrongly merged), the map records "this page has looks A/B", and whichever is recognized is walked.

**Why better split than wrongly merged**: over-splitting is only redundant nodes (harmless, later converging by anchor counts); a wrong merge treats two different pages as one and navigation goes wrong (dangerous). The merge gate (wrong-merge must be 0) only blocks the merging direction; the split direction has no threshold.

### D10: decisions left to the builder (self-decidable, does not affect direction)

- The concrete format of the screen map structure file (JSON, serialized to compact text at injection) and its file name.
- How the screen id's "anchor signature" is taken (hash of the first few segments concatenated / hash of the full skeleton set).
- The identification confidence threshold and the initial weights for overlap / coverage / rarity (defaults first, tune on device).
- Truncation/folding strategy for the map at injection (full skeleton vs only the currently reachable screens).
