## ADDED Requirements

### Requirement: missing-capability errors must be diagnosable and actionable

When the CLI throws `incompatible_api` because the capabilities broadcast by the phone's Vexia Zovex app lack what the current operation needs, the error message MUST contain all of: the missing capability name (`task_recovery` / `task_steer` / `run_export` / `task_files`), the phone's broadcast `server_version` (if and only if `GET /api/v1` returned that field), and one executable remedy (update Vexia Zovex on the phone, or drop the corresponding parameter to proceed as usual).

#### Scenario: explicit --request-id against an old app without task_recovery

- **WHEN** `vexia_zovex task run --request-id UUID` and the capabilities returned by `GET /api/v1` do not include `task_recovery` (with `server_version` present)
- **THEN** it exits with `incompatible_api` (no POST is issued); the error message contains the capability name `task_recovery`, that `server_version`, and states that dropping `--request-id` and retrying submits as usual

#### Scenario: steer against an old app without task_steer

- **WHEN** `vexia_zovex task steer` and the capabilities do not include `task_steer`
- **THEN** the `incompatible_api` error message contains the capability name `task_steer` and the remedy guidance

#### Scenario: export / attachment download against the corresponding missing capability

- **WHEN** `vexia_zovex task export` with no `run_export`, or attachments/`download` with no `task_files`
- **THEN** the `incompatible_api` error message contains `run_export` / `task_files` respectively plus the remedy guidance

### Requirement: error output carries structured capability fields

The JSON output of an `incompatible_api` error (the `--json` stdout and the non-zero-exit stderr as documented) MUST carry a `capability` field (the missing capability name); when the phone has broadcast a version it MUST also carry a `server_version` field, so bridging programs can auto-degrade on fields.

#### Scenario: bridging program degrades on structured fields

- **WHEN** a missing capability triggers `incompatible_api` with `--json` output
- **THEN** the output's `error` object contains `capability` (and `server_version` when available), with no free-text parsing needed

### Requirement: clear guidance preserved when no version can be reported

When `GET /api/v1` returns 404 (an old APK with no task API) or `api_version` mismatches, the error message MUST keep the "install a build with CLI support" guidance and MUST NOT omit the remedy for lack of `server_version` or throw an undefined error.

#### Scenario: old APK 404

- **WHEN** `GET /api/v1` returns 404
- **THEN** it reports `incompatible_api` with guidance to install a CLI-capable build, showing no version field and not crashing
