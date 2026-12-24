## Why

#314: a user installing Vexia Zovex in an emulator and remotely controlling it via a bridging program through the official CLI hit two kinds of version mismatch, with errors too poor to localize: the new CLI against an old app lacking `task_recovery` only says "Update the phone app to submit a recoverable request" — without naming which capability is missing, without reporting the phone's current version (`discover()` plainly already fetched `server_version` from `GET /api/v1`), and without mentioning that "drop `--request-id` and submit anyway" is an immediately usable workaround; the steer / export / task_files gates likewise only carry one generic "update the phone app" line. The maintainer's triage (TRIAGE-2026-11-18 §2.3) scoped it: only do **explicit errors** for these two mismatch kinds, not touching the emulator scenario itself.

## What Changes

- The CLI's four capability gates (`--request-id`→`task_recovery`, `steer`→`task_steer`, `export`→`run_export`, attachments/download→`task_files`) when triggering `incompatible_api` produce unified copy: phone Vexia Zovex version (when known) + missing capability name + an executable remedy; the `--request-id` remedy must state that dropping the parameter lets you submit as usual.
- The error JSON (the `--json` output and the exit-code-2 stderr) gains structured fields `capability`, `server_version` (when known), letting bridging programs auto-degrade on them (the #314 reporter did exactly that, branching on the error code).
- The `incompatible_api` row in `companions/vexia_zovex/SKILL.md`'s error table is synced to paired guidance (capability → update the phone app / or drop the parameter and retry).
- Old CLIs not recognizing `--request-id` (argparse rejects): already-released old CLIs cannot be patched; only documented in SKILL.md's pairing notes, no code change.

## Capabilities

### New Capabilities
- `cli-capability-errors`: the CLI's error contract when the phone app's capabilities are insufficient — must be diagnosable (phone version + capability name), actionable (a remedy given), and provide structured fields for machine callers.

### Modified Capabilities

(None — `openspec/specs/` has no main spec yet; this change establishes the first spec for that capability.)

## Impact

- `companions/vexia_zovex/scripts/vexia_zovex_cli.py`: new `incompatible(info, capability, remedy)` helper; replaces the `CliError` construction at 4 gates (`run_with_files`, `execute`'s steer/export branches, `require_files`). `discover()`'s 404 / api_version-mismatch paths keep their original copy (no server_version to report there).
- `companions/vexia_zovex/tests/test_vexia_zovex_cli.py`: the 3 existing `incompatible_api` assertions gain copy and structured-field checks; a new export-gate copy assertion.
- `companions/vexia_zovex/SKILL.md`: 1 row of the error table + 1 sentence in the `--request-id` section.
- No App-side (Kotlin) changes: the API already broadcasts capabilities correctly, old APKs cannot be patched; `RemoteCliContractTest`'s happy path is unaffected.
