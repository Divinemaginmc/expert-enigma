# Screen map: one clickable page-structure diagram per app, given to the model with APP.md

## Why

Vexia Zovex can already record proven ways of doing things as "routes" and replay them step by step without model calls at task start (`core/learn/replay`). But a route is a **flat linear path**: each step's "before/after screen anchors" are computed on the fly and thrown away, and there is no concept of a "screen" that survives across tasks. Consequences:

- Switching to a route never walked end-to-end re-plans the whole thing from scratch, even when most of the screens in the middle were visited before.
- A replay landing on the wrong screen only reports "step N mismatched" and cannot say "which screen am I on now, and how can I get from here".
- Screen identity is only a coarse fingerprint of "package name + up to 3 stable text segments", with no confidence about "is this really the screen I think it is".

More fundamentally: many apps have **a fixed page structure where only the content text changes**. That fixed structure (which pages exist, where a tap goes) is something the model has to feel out from zero every time — it should be distilled into a map and given to the model together with `APP.md`.

In one sentence: **get smarter over time (know where you are, that you can get from here to there, and see the app's structure map) and work more steadily (known paths never derail, wrong landings are recognized and retried).**

## What Changes

- New **clickable screen map per app**: nodes = structural pages (name + anchors + level + transition edges), edges = tap navigation (tap X on screen A -> screen B). The map grows by **replaying run records**, deterministic and rebuildable in full.
- Screen identification (identity): replace today's coarse "first 3 stable text segments" matching with ranking by "skeleton anchors + coverage + rarity"; below confidence say "don't know", never guess. **Only the fixed skeleton is trusted, never content text** (content changes every time, the skeleton does not).
- The screen map is injected with `APP.md`: `APP.md` is prose explanation, the screen map is page structure; the model entering an app gets "explanation + map", and once it recognizes the current screen it also gets "how to walk from here".
- Replay connects to the map: identify the screen each step, retry once on a wrong landing; on mismatch hand back "you are on screen X + routes from here" instead of only "step N failed".
- Relative navigation: current screen -> target screen finds a path in the map and trims the shared prefix, so targets never walked end-to-end can be composed from segments.

## Capabilities

### New Capabilities

- `screen-map`: the screen map — screen entity storage, deterministic rebuild from run records, screen identification (skeleton anchors + rarity + confidence), transition accounting, relative navigation, merge-gate self-check.

### Modified Capabilities

- `replay`: replay changes from "follow a fixed route" to "walk the map" — identify each screen, retry a wrong landing, hand back "current screen + available routes" on mismatch.
- Knowledge injection (the step that injects `APP.md` on entering an app): also injects the screen map (page structure), complementing `APP.md` (explanation).
- The run record's existing `RunEvent.ActionTarget` before/after anchors continue as map-building raw material (whether to extend capture with more screen fingerprints is design D4).

## Impact

- core: new `screenmap` module (screen entities, map, identification, rebuild, navigation); `Replayer`/`RouteReplay` wired to identification and landing checks; `RunLearning` replays run records at task end to grow the map; `RouteAnchors`'s stable skeleton text extraction is reused for identification; the knowledge injection path gains a screen-map block.
- app: screen map persistence (writable knowledge area `files/knowledge/apps/<x>/`, sibling and complement to `APP.md`), atomic write + revision check.
- Behaviour changes: background learning after a task gains a "grow the map" step; the context on entering an app gains a "page structure map" block; a replay mismatch's hand-back changes from "step N failed" to "you are on screen X, walkable from here".

Non-Goals and anti-goals are in the design doc.
