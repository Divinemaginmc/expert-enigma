## 1. core: guard and pass-through

- [x] 1.1 `SandboxGuard.exhausted()` message prints minutes dynamically from `budgetMs`; new `SandboxGuardTest`: at default/custom budget, not exhausted does not reject, exhausted rejects (error code, usedMs, message containing the actual minutes), `capTimeout` clamps to remaining time and does not touch legitimate requests
- [x] 1.2 `SandboxCapability` gains constructor parameter `budgetMs: Long = SANDBOX_BUDGET_MS` used by `guard()`; `TaskTools.toolDispatcher` gains a pass-through `sandboxBudgetMs` parameter (default unchanged, zero changes to other callers)
- [x] 1.3 `./gradlew :core:test` all green

## 2. app: storage and wiring

- [x] 2.1 `FeatureFlags` gains `sandboxBudgetMinutes()`/`setSandboxBudgetMinutes()` (tiers 30/60/120/240, 0/invalid = default 30); new `FeatureFlagsSandboxBudgetTest`: default, tier round-trip, invalid-value fallback
- [x] 2.2 both `toolDispatcher` call sites in `TaskRun` (main task and child task) pass `sandboxBudgetMs`

## 3. app: settings entry and copy

- [x] 3.1 `SettingsSubPages.DuringWorkScreen` gains a parameter, a `ListRow` (showing the current tier's minutes) and `SandboxBudgetDialog` (RadioRow tiers, no "unlimited"); `SettingsScreen` wires state and callbacks
- [x] 3.2 `strings_settings.xml` (values + all locale directories) gains `settings_sandbox_budget`, `settings_sandbox_budget_sub`, plurals `settings_sandbox_budget_minutes_n`; `python3 tools/i18n/translations.py check` passes
- [x] 3.3 `./gradlew :app:testDebugUnitTest` all green

## 4. Verification and delivery

- [x] 4.1 Local full run: `:core:test :core:cliTest :app:testDebugUnitTest` + the cli group's two i18n checks
- [x] 4.2 On-device smoke: default tier behavior unchanged + setting 240 takes effect for a new task (logcat/run-record evidence, into evidence/)
- [ ] 4.3 `openspec validate`; branch, commit (English), PR (linking #774, with test results and evidence notes)
