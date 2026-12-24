# Design: percent-decoding the targets of output-reference links

## Context

- The output-reference pipeline: `MarkdownModel.workspaceRefs` (commonmark-java walks Link/Image targets) →
  `outputRefsParsed` (`SandboxPaths.normalize` filters out-of-bounds) → `AttachmentMessage.Item(path)` →
  card name / thumbnail (`AttachImage.Sent` → `AttachFiles.relative` + file gate) / tap-to-open
  (`AttachFiles.openSent`, the same gate).
- Evidence (local JDK + the project's commonmark-java 0.30.1): for `[x](/workspace/my%20file.csv)` the
  destination comes back verbatim as `my%20file.csv`; the bare `[](<...>)` form likewise — the parser does not decode, and the application layer uses whatever it gets. Current code has no decoding, so encoded targets do not match real file names.
- Repository precedent: `ProxyAddress.decodeCredential` uses `URLDecoder.decode(v.replace("+", "%2B"), "UTF-8")`; `WebUrlPolicy`/`SearchEngine` use `runCatching { URLDecoder.decode(...) }` for tolerance.

## Goals / Non-Goals

**Goals:**
- Escaped references the model writes per CommonMark/URL convention (`%20`, `%E6%8A%A5`, …) display the correct file name, open on tap, and load thumbnails.
- Literal `+` in file names and literal invalid `%` sequences are not corrupted.

**Non-Goals:**
- No change to `openSent`/thumbnail path resolution (they receive the final path already; no dual-candidate fallback needed).
- Not handling the edge where `/opt/vexia_zovex/skills` references render but cannot open (a separate matter, untouched here).

## Decisions

1. **The decoding point sits at the `workspaceRefs` extraction** (not `outputRefsParsed` or further downstream).
   Rationale: a single caller (`WorkspaceRef.kt`), so one decode fixes the whole chain (name, classification, thumbnail, open) naturally; dedup also happens after decoding, so `a%20b` and `a b` do not double-count as two cards.
2. **Use `java.net.URLDecoder` with a pre-substitution of `+`, keeping the original string on failure**, following the `ProxyAddress` precedent:
   `runCatching { URLDecoder.decode(dest.replace("+", "%2B"), "UTF-8") }.getOrDefault(dest)`.
   - `+` must be protected: file names can contain a literal `+`, which URLDecoder would treat as a space.
   - On failure (invalid `%` sequences throw IllegalArgumentException) keep the original string: a file name literally containing `%` (e.g. `100%.csv`) can still be referenced via the bare `[](<...>)` form and is not dropped wholesale.
3. **Decode before `SandboxPaths.normalize`**: a `%2F` decodes to `/` and participates in normalization as a path separator, still confined within `/workspace` — no new out-of-bounds surface.
4. **The main-answer wiring follows `FinishedReply`'s shape, added at `StatusCard`**: a `Done` answer and a `Cancelled` account (summary) are both "answer-like text"; draw `OutputRefs` under `MarkdownText`, above the action area (`ReplyActions`), with tap-to-open copying `FinishedReply`'s `AttachFiles.openSent` + failure toast. `conversationId` enters as a new `StatusCard` parameter from `exchange()` (the value already exists there). `Failed.reason` is a failure reason, not an answer — not wired; the streaming draft (`DraftText`) is not wired either (`FinishedReply` likewise only draws after speaking finishes). Test stance follows the maintainer's precedent for this feature (7edc0747): parsing-layer JVM unit tests + on-device walkthrough, no Compose tests at the rendering layer.

## Risks / Trade-offs

- [A literal `%20` file name referenced via bare `<>` gets misdecoded into a space] → accepted: a `%` in a link target is by URI semantics an escape character (same as browsers); the probability of the model generating a literal-`%` file name is far lower than encoding spaces/Chinese per the rules. The edge is recorded in design and tests.
- [After decoding `Item.path` changes — do already-rendered old cards in historical conversations break?] → old cards came from old-version rendering and were already affected by the same defect (could not open); after decoding, a re-render goes from unopenable to openable — no regression surface.

## Migration Plan

A single-commit fix plus unit tests; no data migration. Rollback = restore the one spot in `workspaceRefs`.

## Open Questions

(None)
