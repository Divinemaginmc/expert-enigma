# Evidence timeline (on-device: Huawei Mate X2, TET-AN50, API 31, 2026-11-21)

| Time | Action | Result |
|---|---|---|
| 17:32 | `./gradlew :app:assembleDebug` builds the debug package with the change | BUILD SUCCESSFUL |
| 17:33 | Pre-install checks: latest run record is 2026-11-20 (no active tasks), screenshot confirming the foreground is an empty chat home | safe to proceed |
| 17:33 | `adb install -r app-debug.apk` | Success; first launch shows the "Language preference" guide, tapped "Not now" to keep the original setting |
| 17:34 | Sidebar › Settings › Task run | the new row "Sandbox time limit per task" appears after "Longest scheduled-task run time", value at default **30 minutes** (screenshot 01) |
| 17:34 | tap that row | dialog with title + description + four single-choice tiers: 30 / 60 / 120 / 240 minutes (screenshot 02) |
| 17:35 | pick "240 minutes" | row value writes through as **240 minutes** (screenshot 03); `run-as … cat shared_prefs/feature_flags.xml` shows `sandbox_budget_limit_minutes" value="240"` |
| 17:36 | pick "30 minutes" again | prefs back to `value="30"`, device restored to default state, exit settings |

Default-behavior invariance and the guard math (rejection timing at default/custom tiers, message minutes, capTimeout clamping) are covered by `SandboxGuardTest` (core, 5 cases) and `FeatureFlagsSandboxBudgetTest` (app, 1 case); the local full four-group test run is below.

## Local tests (2026-11-21)

- `./gradlew :core:test`: all green (including the 5 new SandboxGuardTest cases)
- `./gradlew :core:cliTest`: OK
- `python3 -m unittest discover -s tools/i18n`: 12 cases OK; `python3 tools/i18n/translations.py check`: 3718 resources / 12 languages pass
- `python3 -m unittest discover -s tools -p 'test_pull_logs.py'`: OK
- `./gradlew :app:testDebugUnitTest`: all green (the first run had one TerminalHubTest.deletingProjectClosesSharedProjectTerminal 15s-timeout flake; green on individual rerun and full-group rerun, unrelated to this change — that case's 2s→15s budget is a timing-sensitive item the maintainer just adjusted in 3b513b1e)
- `./gradlew :app:assembleDebug :app:compileDebugAndroidTestKotlin` (the CI app group's composition): pass
- `./gradlew :core:relayTest` (the Go group): BUILD SUCCESSFUL

## Device cases

Not run (this change involves no device cases; local instrumentation is unavailable due to the wedged accessibility bind, see AGENTS.md — this ROM state was verified across two consecutive rounds; only a reboot clears it and the PIN lock cannot be adb-unlocked).
