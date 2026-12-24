# Per-task sandbox time limit as an adjustable tier in settings (#774)

## Why

Issue #774: when the user runs time-consuming sandbox tasks (installing dependencies, compiling, data processing), a single task's sandbox commands have only a hard-coded 30-minute cumulative budget (`SandboxGuard.SANDBOX_BUDGET_MS`); once hit, continuation is rejected and the user has no way to relax it. Settings already have peer "user-adjustable limit" precedents (task step cap, scheduled-task duration, token budget) — the sandbox time limit just needs the same tier treatment.

Of the issue's three asks this change does only "budget time": **sandbox space** is actually the phone's physical storage headroom (a 500 MB minimum-free floor) with no software knob to turn; the **upload size cap** lives on the computer-connection relay/RemoteTaskFiles chain (200 MB) — a different chain, not suitable for mixing into the same change.

## What Changes

- Settings › During work gains "Sandbox time limit per task": tiers 30 (default, identical to today) / 60 / 120 / 240 minutes, single-choice dialog, effective from the next task (same semantics as the step cap).
- `FeatureFlags` gains a storage key and read/write (only in-tier values accepted; anything else counts as the default 30).
- Wiring: both the main task's and child tasks' `toolDispatcher` in `TaskRun` pass the value → `SandboxCapability(budgetMs)` → `SandboxGuard(budgetMs)` (the constructor parameter always existed, it was just never set externally).
- The exhausted prompt no longer hard-codes "30 minutes"; it prints the actual budget's minutes dynamically.
- New strings with all-language translations; core/app unit tests.

## Capabilities

### New Capabilities

- `sandbox-time-budget`: the per-task sandbox cumulative command-time limit — default value, user-adjustable tiers, effective timing, and exhaustion behavior.

### Modified Capabilities

(No existing spec directory; not applicable.)

## Impact

- core: `SandboxGuard` (dynamic message), `SandboxCapability`/`TaskTools.toolDispatcher` (pass-through parameter, default unchanged).
- app: `FeatureFlags` (new key), `TaskRun` (two wiring points), `SettingsScreen`/`SettingsSubPages` (one settings row + tier dialog), `strings_settings.xml` × all languages.
- Behavior-unchanged items: default stays 30 minutes; the single-command 10-minute cap (`timeoutSec` 1..600) unchanged; repeated-failure loop detection (sandbox_loop) unchanged; user-opened terminals are not subject to the budget.
