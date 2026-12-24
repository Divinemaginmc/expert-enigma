# Evidence: output-reference percent escapes not decoded + main answer renders no cards

## 2026-11-20 morning (local + on-device Mate X2, HarmonyOS 4.2 / API 31)

### A. Library behavior proof (root cause of defect 2)

`commonmark-0.30.1-destinations.txt`: the project's same-version commonmark-java 0.30.1 run directly —
`[x](/workspace/my%20file.csv)` returns the destination verbatim as `my%20file.csv`; the Chinese
`%E6%8A%A5%E5%91%8A.png` likewise verbatim — the parser does not decode, and without the application layer decoding, references do not match real file names.

### B. On-device walkthrough (discovered defect 1)

Installed main (c4ef434c + the decode fix) → submitted a task via connect-computer: "generate /workspace/my report.csv (with a space) and /workspace/报告.png (Chinese name), deliver the reply with Markdown references, percent-encode link targets per URL rules" → task completed, answer containing `![…](/workspace/%E6%8A%A5%E5%91%8A.png)` and
`[my report.csv](/workspace/my%20report.csv)`.

- **01-before-main-answer-no-cards.png**: below the answer only inline text, **no cards/thumbnails at all** —
  `OutputRefs` was only attached to interjection replies (FinishedReply); the task's main answer (ExchangeStatus.Done) had none.
  (This shot was taken on a build containing only the decode fix, to characterize the missing wiring.)

### C. On-device retest (full fix: wiring + decode)

Same task re-run (fix branch includes the StatusCard wiring):

- **02-fixed-cards-rendered.png**: teal thumbnails and a file card appear below the answer.
- Pixel scan: teal RGB(0,150,136) bounding box 644×400px, aspect 1.61 = 64×40 ✓
  (the decoded path read a real image through the file gate, not a placeholder).
- **03-fixed-filecard-decoded-name.png**: the file card name shows `my report.csv`
  (CSV type badge + file name, not `my%20report.csv`).
- **04-fixed-open-csv-viewer.png**: tapping the file card opens the app viewer, title `my report.csv`,
  content `name,score / Alice,90` correct (openSent → relative → file gate, whole chain through).
- **05-fixed-open-photo-viewer.png**: tapping the image card opens the full-image viewer (teal image shown in full).

### D. Unit tests

- `MarkdownModelTest` +3, `WorkspaceRefTest` +2 (decoding shapes / bare form / literal `+` and invalid escapes / encoded out-of-bounds dropped / photo classification), targeted and full `:app:testDebugUnitTest`, `:core:test` all pass.
