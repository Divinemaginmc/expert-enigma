# Design: adjustable sandbox storage limits (#774 follow-up)

## Context

PR #780 already turned the sandbox command cumulative-time limit into a tiered single choice on the Task-run page; the pattern is:
FeatureFlags new key (only accepts in-tier values, out-of-tier falls back to default) → call sites read flags and pass through →
settings page tier dialog (the `SandboxBudgetDialog` pattern) → new strings ×12 languages.
This change applies the same isomorphic treatment to #774's two remaining hard-coded limits:

- single file 200 MiB: `Attachments.MAX_BYTES`, checked as accumulated per chunk in `copyOne`;
- workspace 4 GB: `Attachments.WORKSPACE_MAX`, compared in `roomFailure` (chat attachments) and in the
  room checks that `WechatImageFiles`/`PhoneTaskFiles` carry themselves.

All three import paths converge on `Attachments.importInto` / `Attachments.withTaskFiles`.

## Goals / Non-Goals

**Goals**
- Both limits adjustable by tier, with default behavior byte-for-byte identical to today (unset = 200 MiB / 4 GB).
- Tiers cover chat attachments and device file imports (#800's `DeviceWorkspaceImports`: SAF-authorized folders + phone assistant),
  reading the tier fresh on every import (not a construction-time snapshot).
- Over-limit messages show the actual tier value instead of hard-coding 200 MiB.

**Non-Goals**
- Computer transfer (core `RemoteTaskFiles`'s `MAX_BYTES` 200 MiB, app `PhoneTaskFiles`'s fixed workspace check)
  does not take tiers — the computer-side CLI has no settings UI, and splitting the two sides' limits would mislead; kept fixed and written into the settings copy (PR #797 review).
- WeChat images do not take tiers — the protocol layer's `WechatImages.MAX_BYTES` (10 MiB) applies independently at download/verify time, and the whole-`ByteArray` in-memory approach is not suitable for opening up to hundreds of MB; the app-side room check keeps the fixed `WORKSPACE_MAX`.
- The device free-space safety line `MIN_FREE` (500 MiB, device safety) is untouched.
- Browser upload staging `UploadStaging` (web-automation domain, a separate matter), the share caps
  `ShareRules.MAX_BYTES` / `SHARE_MAX_BYTES` (sandbox→user export, foolproofing purposes), and
  `AttachSources.MAX_BYTES` (UI decode cache, not a user contract) are untouched.
- No custom numeric input, tiers only (consistent with the tier conventions of task steps/duration/token budgets).

## Decisions

1. **Limits injected via a small value object, not scattered parameters.**
   Add `data class AttachmentLimits(val maxFileBytes: Long, val workspaceMaxBytes: Long)` to `Attachments`
   with companion `DEFAULT` (= the current constants). `importInto`/`withTaskFiles`/`roomFailure` gain a
   `limits: AttachmentLimits = AttachmentLimits.DEFAULT` parameter.
   The alternative (two loose Long parameters per method) threads through three layers on the `withTaskFiles`
   chain and is tiring to read; the alternative (making Attachments a stateful class) moves too much surface.
   The constants themselves stay —
   `MIN_FREE`, tests, and WechatImageFiles/PhoneTaskFiles's existing references keep using them.

2. **Tier values: single file 200/512/1024/2048 MiB, workspace 4/8/16/32 GB.**
   Like the duration tiers: "default at the first tier, doubling upward". Capped at 32 GB: the rootfs and all
   workspaces share the phone's user partition, and larger would risk eating through the system disk; single file
   capped at 2 GiB: beyond that, steer the user to computer connection/file manager — the chat-attachment channel
   should not carry multiple GB.
   prefs store MB (`attachment_max_mb`) and GB (`workspace_max_gb`) numbers,
   read as `takeIf { it in tiers } ?: default` — the same defense as `sandboxBudgetMinutes`.

3. **The settings entry goes on the Task-run page (DuringWorkScreen), right next to the sandbox duration tiers.**
   From #774's user perspective the sandbox limits are a group of three (time/space/single-file); the duration is
   already on DuringWorkScreen; moving it would split the group. The UI copies `SandboxBudgetDialog` (single-choice
   tiers, no "unlimited"). Display values reuse `SandboxCopy.size`'s existing capacity formatting.

4. **Over-limit copy: `chat_attach_too_large` gains `%2$s` (the actual tier value), formatted at the render site
   from the current tier.** The render site (ChatScreen's AttachmentFailureReason.TOO_LARGE branch) already has a
   context; it reads FeatureFlags once and formats — no byte count carried in
   `AttachmentFailure` (the reason enum is mapped by ChatViewModel; extending the model ripples widely).
   The tier read is one SharedPreferences getInt, rendered infrequently — no performance issue.

5. **Wiring points: two entries, tier read fresh each time.**
   Inject `limits: () -> AttachmentLimits` providers at `VexiaZovexApp.importAttachments` (chat attachments) and
   where `TaskRun` constructs `DeviceWorkspaceImports`; `copy()` reads fresh on every import and passes to
   `Attachments.importOne` (#800 consolidates device imports into this class; SAF `fromFolder` and assistant
   `fromHelper` share `copy`, so one wiring point covers both routes).
   WeChat and computer paths are not wired (see Non-Goals). Settings changes take effect immediately (the next
   import reads the new value) — storage limits have no "in-flight task" consistency problem; imports are
   per-file instant.

## Risks / Trade-offs

- [Larger tiers fill up the user partition] → the `MIN_FREE` 500 MiB safety line is re-checked every 16 MiB in
  copyOne, unaffected by tiers, keeping the backstop.
- [Adding a placeholder to `chat_attach_too_large` misses one language] → `tools/i18n`'s parity
  check goes red; CI blocks it.
- [Scope misread as effective on all entries] → the settings subtitle states "chat attachments and device file imports only; WeChat/computer keep fixed limits";
  `DeviceWorkspaceImportsTest` asserts the provider is read fresh per import (changing a tier on the same instance takes effect, guarding against a regression to a construction snapshot).

## Migration Plan

Pure new prefs keys, defaults = current behavior, no migration; rollback = delete the settings rows (leftover prefs keys are read by nobody).

## Open Questions

None — the tier set and entry location follow the pattern #780 already had accepted by the maintainer.
