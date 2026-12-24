# Per-task sandbox time limit as an adjustable tier in settings (#774)

## Context

`SandboxGuard` (core/cap/sandbox) accumulates each sandbox command's `durationMs` from task start; once past `SANDBOX_BUDGET_MS = 30 minutes`, `exhausted()` returns a rejection result and `capTimeout()` squeezes a single command's `timeoutSec` into the remaining time. The constructor already has a `budgetMs` parameter (JVM tests used small budgets), but the app side never passed it — always the default. Settings already have three similar precedents: task step cap (custom number), scheduled-task duration (fixed tiers 15/30/60/120, null = unlimited), token budget — the tier-dialog paradigm is taken from scheduled-task duration (`TriggerRunLimitDialog`: RadioRow listing tiers).

## Goals / Non-Goals

**Goals:**
- The user can pick the per-task sandbox cumulative command-time limit from 30/60/120/240 minutes, default 30 (identical to today), effective from the next task.
- The minutes in the exhausted message match the actual budget (no more hard-coded 30).
- Child agents get the same tier's budget as the main task (each accumulates independently, consistent with their independent step budgets).

**Non-Goals:**
- No "unlimited" tier: the time guard is the backstop for battery/heat, repeated-failure loops have their own `sandbox_loop` guard — loops are not guarded by the time cap.
- The single-command `timeoutSec` validation of 1..600 seconds is untouched.
- "Sandbox space" (physical storage headroom + 500 MB floor) and "upload size" (the relay chain's 200 MB) — the issue's other two asks — are handled separately.
- Not entering SelfConfig (`settings_set`): peer limits like scheduled-task duration are likewise not exposed to the model.

## Decisions

- **Tiers 30/60/120/240, stored as minutes (Int), 0 = unset → default 30.** Same style as `TRIGGER_RUN_MINUTES`: only in-tier values are accepted, stored invalid values count as unset. 240 as the cap covers long dependency-install+compile runs without making the guard vacuous.
- **core takes `Long` milliseconds; the app side converts.** `FeatureFlags.sandboxBudgetMinutes(): Int` for UI/storage; `TaskRun` wiring multiplies `* 60_000L` into `toolDispatcher(sandboxBudgetMs = …)` (a new parameter defaulting to `SANDBOX_BUDGET_MS`, zero changes to core unit tests and other callers).
- **`SandboxCapability` gains a `budgetMs` constructor parameter**, `guard() = SandboxGuard(budgetMs)`; the `SANDBOX_BUDGET_MS` constant stays as the default and conversion base.
- **The exhausted message goes dynamic**: `"Sandbox commands in this task have used their ${budgetMs / 60_000} minutes. …"` — English for the model, differing from the existing copy only in the minutes.
- **The settings entry goes on the "During work" page**, right after "longest scheduled-task run time" (both are task-duration-class limits), reusing `VexiaZovexIcons.Clock`, `RadioRow`, `trPlural`.

## Risks / Trade-offs

- A 240-minute foreground task drains battery/heat — the user chooses and owns it; not offering an "unlimited" tier is already the minimal compromise; the default tier is unchanged, zero behavior change for existing users.
- Child tasks each with a full budget could theoretically stack to 240×N sandbox minutes — child tasks are orchestrated by the main task and each has its own step budget; the status quo (30 each) is already like this, proportion unchanged.
- New strings need syncing across 11 locale directories, backed by the `tools/i18n` checks.
