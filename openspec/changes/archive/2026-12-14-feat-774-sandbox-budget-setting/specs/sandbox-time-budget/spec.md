## ADDED Requirements

### Requirement: per-task sandbox time limit user-settable

The cumulative runtime limit for sandbox commands within one task SHALL be chosen by the user in settings from fixed tiers (30, 60, 120, 240 minutes), defaulting to 30 minutes (identical to existing behavior). The setting takes effect at task start; running tasks are unaffected by changes. A stored value outside the tiers SHALL be treated as the default 30 minutes.

#### Scenario: default matches today

- **WHEN** the user has never set a sandbox time limit
- **THEN** sandbox commands in a task are rejected once they accumulate 30 minutes, behavior identical to before the setting existed

#### Scenario: raising the tier takes effect from the next task

- **WHEN** task A is running and the user changes the limit from 30 minutes to 120 minutes
- **THEN** task A is still rejected at 30 minutes; the next task B runs at 120 minutes

#### Scenario: stored invalid value falls back to default

- **WHEN** the stored sandbox time limit is written as an out-of-tier value (e.g. 45 or negative)
- **THEN** reads treat it as 30 minutes and the settings page shows the default tier

### Requirement: exhausted prompt reflects the actual limit

The prompt returned to the model when the sandbox time runs out SHALL state the actually configured minutes and MUST NOT hard-code 30 minutes.

#### Scenario: message at the 120-minute tier

- **WHEN** a task at the 120-minute tier accumulates 120 minutes of sandbox commands
- **THEN** the tool returns `sandbox_budget_exhausted` with the prompt stating 120 minutes

### Requirement: child tasks share the same tier

A child agent's sandbox time limit SHALL use the same tier as the main task that spawned it, each accumulating independently without consuming the other's allowance.

#### Scenario: child accumulates independently

- **WHEN** the main task has used 25 minutes of sandbox time at the 60-minute tier and then spawns a child task
- **THEN** the child accumulates from 0 and is only rejected at 60 minutes; the main task continues accumulating against its own 60 minutes
