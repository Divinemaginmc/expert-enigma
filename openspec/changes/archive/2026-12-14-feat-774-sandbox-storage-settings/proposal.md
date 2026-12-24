## Why

Issue #774 reported three hard-coded sandbox limits: budget time (turned into adjustable tiers by PR #780), workspace space (4 GB), and single uploaded file size (200 MiB). The latter two remain hard-coded in `Attachments` constants: chat attachments / WeChat images / computer-submitted task files all hit the 200 MiB single-file and 4 GB workspace ceilings, with no way for the user to relax them — forced to watch "upload failed: exceeds 200 MiB". Following the same pattern as the merged sandbox duration tiers, open these two storage limits as tiered single choices in settings.

## What Changes

- New FeatureFlags keys and readers: `attachment_max_mb` (tiers 200/512/1024/2048, default 200, zero change to existing behavior), `workspace_max_gb` (tiers 4/8/16/32, default 4).
- `Attachments`'s single-file and workspace ceilings change from object constants to injectable parameters (defaults = current constants; existing callers and tests that pass nothing behave identically). Tiers cover only the two device-side import entries: chat attachments (VexiaZovexApp.importAttachments) and device file imports (#800's `DeviceWorkspaceImports`, both the SAF-authorized folder and phone-assistant routes), reading the tier fresh on every import; computer transfer (`RemoteTaskFiles`/`PhoneTaskFiles`) and the WeChat protocol layer (`WechatImages` 10 MiB) are out of scope and keep fixed limits (the scope decision made explicit in PR #797's review).
- The Task-run settings page gains two tiered single-choice rows (following the SandboxBudgetDialog pattern): single-file limit, workspace limit.
- The chat failure copy "exceeds the 200 MiB limit" changes to carry the actual limit value (`chat_attach_too_large` gains a placeholder, with all translations synced).
- The device free-space floor `MIN_FREE` (500 MiB) is a device safety line and stays closed.

## Capabilities

### New Capabilities

- `sandbox-storage-limits`: the single uploaded file size ceiling and the workspace space ceiling can be adjusted by the user in settings from fixed tiers, defaulting to the existing 200 MiB / 4 GB; the tiers govern only the chat-attachment and device-file-import entries, while computer transfer and WeChat images keep fixed limits, with the settings copy stating the scope.

### Modified Capabilities

(None — `sandbox-time-budget` is the previously merged capability; its requirements are untouched here.)

## Impact

- `app/src/main/java/com/wangzan101/vexia_zovex/cap/sandbox/Attachments.kt`: constants → injectable parameters.
- `app/src/main/java/com/wangzan101/vexia_zovex/settings/FeatureFlags.kt`: two new keys + tier validation.
- `app/src/main/java/com/wangzan101/vexia_zovex/VexiaZovexApp.kt`: chat-attachment call site wired to FeatureFlags.
- `app/src/main/java/com/wangzan101/vexia_zovex/task/DeviceWorkspaceImports.kt` (new in #800): inject `limits: () -> AttachmentLimits` at construction, `copy()` reads fresh per import and passes to `Attachments.importOne`; `TaskRun.kt`'s construction site wired to FeatureFlags. WeChat/computer paths unchanged (`WechatImageFiles.kt`, `PhoneTaskFiles.kt` byte-identical to main).
- `app/src/main/java/com/wangzan101/vexia_zovex/settings/ui/SettingsSubPages.kt`, `SettingsScreen.kt`: settings rows + tier dialogs.
- `app/src/main/res/values*/strings_chat.xml`: `chat_attach_too_large` gains a `%2$s` placeholder, synced across all languages.
- `app/src/main/res/values*/strings_settings.xml`: new strings ×12 languages.
- Unit tests: FeatureFlags tier parsing, Attachments limit injection (small limit rejects / relaxed limit passes), copy formatting.
