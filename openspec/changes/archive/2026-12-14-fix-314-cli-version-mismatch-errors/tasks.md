## 1. CLI error implementation

- [x] 1.1 `vexia_zovex_cli.py` gains `incompatible(info, capability, remedy)`: takes `server_version` from `info` (when a non-empty string), builds copy containing capability name + version (when known) + remedy, `CliError("incompatible_api", …, capability=…, server_version=…)`
- [x] 1.2 All four gates switch to the function: `run_with_files` explicit `--request-id` (remedy = drop the parameter and submit as usual), `execute`'s steer branch, export branch, `require_files`
- [x] 1.3 `discover()`'s 404 / api_version-mismatch paths stay as-is, confirmed no regression

## 2. Tests

- [x] 2.1 `test_explicit_request_id_never_downgrades_on_an_old_phone` gains assertions: copy contains `task_recovery`, `"test"` (the DISCOVERY version), `without --request-id`; `error.capability`/`error.server_version` fields correct
- [x] 2.2 `test_steer_requires_capability_and_never_falls_back_to_run` gains assertions: copy contains `task_steer`, `error.capability` correct
- [x] 2.3 New export-gate assertion (attached to the first paragraph of the existing `test_export_requires_capability_and_unknown_id_is_explicit`): copy contains `run_export`
- [x] 2.4 New/extended scenarios without `server_version`: field and version phrase absent, guidance still present
- [x] 2.5 Run the full `companions/vexia_zovex` CLI test suite (including the existing `RemoteCliContractTest` covered by cliTest)

## 3. Docs and verification

- [x] 3.1 `companions/vexia_zovex/SKILL.md`: the error table's `incompatible_api` row becomes paired guidance; the `--request-id` section gains the sentence "when the phone reports incompatible_api you can drop the parameter and submit as usual"
- [x] 3.2 Run the local equivalents of CI's four groups: `python3 -m unittest discover -s companions/vexia_zovex`, `:core:test`, `:core:cliTest` (cliTest covers the real CLI×real service contract)
- [ ] 3.3 Open branch `fix/314-cli-version-mismatch-errors`, commit in English, PR linking #314, body with real measured error-output samples
