## 1. Core limit injection

- [x] 1.1 `Attachments` gains `AttachmentLimits(maxFileBytes, workspaceMaxBytes)` + `DEFAULT` (= current constants); `importInto`/`withTaskFiles`/`roomFailure`/`copyOne` gain a `limits` parameter (default DEFAULT, zero behavior change)
- [x] 1.2 `FeatureFlags` gains read/write for `attachment_max_mb` (tiers 200/512/1024/2048, default 200) and `workspace_max_gb` (tiers 4/8/16/32, default 4), with out-of-tier values falling back to default
- [x] 1.3 Wire the three call sites: `VexiaZovexApp.importAttachments`, `androidWechatImages`'s room lambda, `PhoneTaskFiles.start` (the upfront sum check and room lambda)

## 2. Settings UI and copy

- [x] 2.1 `DuringWorkScreen` gains two rows (single-file limit/workspace limit) + two tier dialogs (following the `SandboxBudgetDialog` pattern); `SettingsScreen` passes state and callbacks through
- [x] 2.2 `chat_attach_too_large` gains a `%2$s` actual-tier placeholder; the render site (ChatScreen's TOO_LARGE branch) formats the current tier; all languages synced for that string
- [x] 2.3 New settings strings (titles ×2, tier labels) ×12 languages, run the i18n checks

## 3. Tests and verification

- [x] 3.1 Unit tests: FeatureFlags tier parsing (unset / in-tier / out-of-tier fallback); Attachments injection A/B (small limit rejects, DEFAULT passes); room check passes after relaxing the workspace limit
- [x] 3.2 Local full run: `./gradlew :core:test :core:cliTest :app:testDebugUnitTest` + relayTest (Go) + i18n checks all green
- [x] 3.3 On-device walkthrough: default tiers shown → tier changed and written through → defaults restored; screenshots into evidence/

## 4. PR

- [x] 4.1 Push the branch, open the PR (title in "status → change" phrasing, links #774, measured evidence on the first screen, honest test-coverage notes)
- [x] 4.2 Wait for all four CI groups green (app/cli/core/relay pass)

## 5. PR #797 review rework (Option A: tiers cover only chat attachments and device file imports)

- [x] 5.1 Rebase onto the latest main containing #800: resolve `Attachments`/`AndroidDeviceFiles`/`TaskRun` conflicts per the new structure (importOne's onCopied refactor coexisting with limits; device imports consolidated into `DeviceWorkspaceImports`)
- [x] 5.2 Roll back out-of-scope wiring: `WechatImageFiles` (room check back to fixed `WORKSPACE_MAX`, removing the construction-time tier snapshot), `PhoneTaskFiles` (upfront sum and room checks back to fixed values); both files byte-identical to main
- [x] 5.3 Wire the in-scope new entry: `DeviceWorkspaceImports` gains `limits: () -> AttachmentLimits` provider, `copy()` reads fresh per import; `TaskRun`'s construction site injects the FeatureFlags tier
- [x] 5.4 Rewrite the two settings subtitle strings ×12 languages, stating "chat attachments and device file imports only; WeChat/computer keep fixed limits"
- [x] 5.5 Unit tests: `DeviceWorkspaceImportsTest` gains cases for "tier read fresh per import, small limit rejects / relaxed passes"
- [x] 5.6 Local full run (core/cli/app unit tests + i18n checks) + openspec validate — app unit tests 3300+ all green (core/relay byte-identical to main so not rerun; CI covers them)
- [ ] 5.7 Push, update the PR description, reply to review comments, wait for all four CI groups green — the first three are done (d920103e pushed, body edited, two comments posted on the scope decision and CI notes); app/cli/relay green, core red because main's own `DocsConsistencyTest` was broken by the maintainer's 2026-11-22 planning docs (this branch's core//docs/ has zero changes; both main tips fail identically); once main turns green, rebase and push to close the loop
