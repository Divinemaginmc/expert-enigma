# On-device walkthrough evidence: sandbox storage tier settings (#774 follow-up)

Device: Huawei Mate X2 (TET-AN50, API 31); package: app-debug.apk (built from this branch, based on main 3ad11d66).
Pre-walkthrough checks: phone not locked, Vexia Zovex on the home project list, no running tasks (screenshot 2026-11-22 07:28 kept in /tmp, not committed).

## Timeline (2026-11-22 07:29–07:32)

| Time | Step | Result |
|---|---|---|
| 07:29 | after `adb install -r app-debug.apk`, open Settings › Task run | the two new setting rows appear: "Single uploaded file limit = 200 MB" and "Single workspace limit = 4 GB", matching the default tiers → `01-defaults-200mb-4gb.png` |
| 07:30 | tap "Single uploaded file limit" | dialog with four tiers 200/512/1024/2048 MB, subtitle stating the applicable scope and default → `02-attachment-dialog-tiers.png` |
| 07:30 | pick 1024 MB | row value writes through as "1024 MB" → `03-attachment-1024mb-set.png` |
| 07:31 | tap "Single workspace limit" | dialog with four tiers 4/8/16/32 GB → `04-workspace-dialog-tiers.png` |
| 07:31 | pick 16 GB | row value writes through as "16 GB" → `05-workspace-16gb-set.png` |
| 07:31 | `run-as … cat shared_prefs/feature_flags.xml` | `attachment_file_limit_mb=1024`, `workspace_limit_gb=16` persisted |
| 07:32 | restore both rows to 200 MB / 4 GB | row values and prefs both back to defaults (`attachment_file_limit_mb=200`, `workspace_limit_gb=4`) → `06-restored-defaults.png` |

## Conclusion

- Zero default-behavior change: with nothing set, both rows show 200 MB / 4 GB, matching the previously hard-coded values.
- Tier selection, row echo, prefs persistence, and default restoration all work end to end (the row echo is itself behavioral evidence that the app reads prefs; no screenshot reading was relied upon).
- The device is the user's daily driver; no tasks ran during the walkthrough and no other apps were touched.

Local tests: `:core:test` `:core:cliTest` `:app:testDebugUnitTest` `relayTest` (Go) all green;
`python3 -m unittest discover -s tools/i18n`, `translations.py check` (3916 resources ×12 languages),
`test_pull_logs.py`, `:app:assembleDebug`, `:app:compileDebugAndroidTestKotlin` pass.
Device cases (connectedDebugAndroidTest) were not run per convention (this machine's ROM wedges accessibility binds, see AGENTS.md).
