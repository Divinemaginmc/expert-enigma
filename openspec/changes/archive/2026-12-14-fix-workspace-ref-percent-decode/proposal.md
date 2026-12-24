# Proposal: percent escapes in output-reference `/workspace` link targets do not decode

## Why

main `b63f358d` (output references, not yet released) has two gaps, both hit during the on-device walkthrough (PR #748):

1. **The main answer renders no reference cards at all**: `OutputRefs` is only attached to interjection replies (`FinishedReply`); task answers (`ExchangeStatus.Done`) and the post-stop account (`Cancelled.summary`) draw only `MarkdownText`, yet prompt `6e927608` plainly tells the task sandbox "deliver result files via Markdown references" — the model complies, but the user sees no cards. Measured on device: the task answer contained `![…](/workspace/%E6%8A%A5%E5%91%8A.png)` and `[my report.csv](/workspace/my%20report.csv)`, while the UI showed only inline text — no thumbnail, no file card.
2. **Link-target percent escapes are not decoded**: `MarkdownModel.workspaceRefs` does not percent-decode Markdown link/image targets (measured: commonmark-java 0.30.1 returns `my%20file.csv` and `%E6%8A%A5%E5%91%8A.png` verbatim). When the model references a file name with a space per CommonMark rules it must write `%20` (a bare space is illegal inside a `[](...)` target), and it often writes the `%E6%8A%A5` form for Chinese names per URL convention — even if rendered, these references become cards whose names carry the encoding; tapping them runs the file gate against the literal path, finds nothing, and must show "file not found"; image thumbnails show empty placeholders. Fix before release.

## What Changes

- `StatusCard` (`ChatScreen`) gains `OutputRefs`: the `Done` answer and the `Cancelled` account (summary) render reference cards below `MarkdownText`, opening through the existing `AttachFiles.openSent` (shaped like `FinishedReply`, with `conversationId` passed as a new parameter).
- The link/image targets extracted by `MarkdownModel.workspaceRefs` first undergo **tolerant percent decoding** (`%HH` decoded as UTF-8; invalid escapes kept verbatim), before dedup and the subsequent `SandboxPaths.normalize` filter.
- Decoding follows the repository's existing precedent (`ProxyAddress.decodeCredential`): replace `+` with `%2B` before `URLDecoder`, so a literal `+` in a file name is never turned into a space; if decoding throws, keep the original string (literal-`%` file names remain referenceable via the bare `[](<...>)` form).
- Add `MarkdownModelTest` (decoding shapes) and `WorkspaceRefTest` (decoded paths land in `Item.path`, photo classification correct); wiring tested per the maintainer's stance for this feature (parsing-layer unit tests + on-device walkthrough).

## Capabilities

### New Capabilities
- `workspace-ref-parsing`: extraction and pre-render parsing of `/workspace` output references in answers (including percent-escape decoding semantics and out-of-bounds filtering).

### Modified Capabilities

(None — the feature just landed on main; there is no corresponding spec under openspec/specs yet.)

## Impact

- `app/src/main/java/com/wangzan101/vexia_zovex/ui/MarkdownModel.kt` (one spot in workspaceRefs, about +10 lines)
- `app/src/test/.../MarkdownModelTest.kt`, `WorkspaceRefTest.kt` (new cases)
- Downstream `WorkspaceRef.kt`/`ChatAttachments.kt`/`AttachSources.openSent` need no changes — once they receive the decoded path, display and opening recover.
