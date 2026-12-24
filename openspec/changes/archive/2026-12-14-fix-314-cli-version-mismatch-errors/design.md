## Context

The CLI (`companions/vexia_zovex/scripts/vexia_zovex_cli.py`, pure Python stdlib) discovers phone capabilities via `GET /api/v1`: `server_version` + `capabilities` (`tasks` / `task_recovery` / `task_steer` / `run_export` / `task_files`…). Four gates throw `CliError("incompatible_api", …)` when a capability is missing, but the copy is a single "update the phone app" line with no structured fields — #314's bridging users can only blind-guess the degradation path from the error code.

Constraint: **do not touch the emulator scenario itself** (scoped out by the maintainer's triage); no App-side changes (old APKs cannot be patched retroactively, the new app's capabilities broadcast is already correct); the CLI targets agents/bridges, keeping errors in English and stdout-JSON-only conventions unchanged.

## Goals / Non-Goals

- Goals: the four gates' errors become diagnosable (version + capability name) and actionable (a remedy line); the `--json` error object gains structured `capability` / `server_version` fields; SKILL.md's error table synced.
- Non-Goals: no exit-code change (gate failure stays = 2); no CLI/App version-number lookup table in code (the capability broadcast is already the contract, version numbers are human-readable only); no argparse behavior change (old CLIs rejecting `--request-id` cannot be patched retroactively — only documented in SKILL.md).

## Decisions

1. **A single helper `incompatible(info, capability, remedy)`** constructs all four errors instead of inline string-building at each site — guaranteeing the three elements "version (when known) + capability name + remedy" never get dropped. `server_version` is written into the copy and fields only when it is a non-empty string.
2. **Remedy lines differ by operation**: the `--request-id` case says "you can drop the parameter and submit as usual" (the task will run, only crash-recovery is lost); steer/export/files have no parameter to drop and only point at "update Vexia Zovex on the phone". These are the two real escape routes the #314 reporter needed.
3. **Structured fields ride `CliError(details)`** (existing mechanism: `**exc.details` merged into the error object), so bridges do zero text parsing. Field names are directly `capability` / `server_version`, same as the API broadcast fields.
4. **`discover()`'s 404 and api_version-mismatch paths stay untouched**: no server_version is available there, and the existing copy ("install a build with CLI support") is already the right guidance — adding more would be empty.
5. **Test assertions use the existing fake server** (`api(respond)` + `DISCOVERY`, whose `server_version` is `"test"`): assert the copy contains the capability name, `"test"`, and key remedy words; assert `error.capability` / `error.server_version` field values. Do not assert whole sentences (avoid brittle copy tests).

## Risks / Trade-offs

- [Nobody reviews the copy wording] → keep the same style as existing English errors (imperative, short sentences); the PR body attaches real output samples for the maintainer.
- [New `--json` fields may surprise callers with strict schemas] → only new keys, no changes to existing keys; the error object already has a details-extension precedent (`http_status`, `task_id`).
- [SKILL.md ships with the skill] → change only 1 row of the error table and 1 sentence in the `--request-id` section; no structural reordering.

## Migration Plan

Pure single-file CLI change, no state, no protocol changes; neither the app nor old CLIs need action. Rollback = revert the single commit.

## Open Questions

None.
