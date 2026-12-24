## ADDED Requirements

### Requirement: operating pace overridable per app

The user can specify an operating-pace tier (Fast / Standard / Human) for an individual app in settings. During a task run, each app's effective tier SHALL be "that app's override value, or the global tier when there is no override", resolved once at task start (consistent with the existing "takes effect from the next task" semantics of the global tier).

#### Scenario: override beats global

- **WHEN** the global operating pace is Standard and the user overrides one app to Human
- **THEN** in the task that app runs with Human dwell and typing pace, while other uncovered apps still run at Standard

#### Scenario: deleting the override returns to following global

- **WHEN** the user deletes an app's override while the global tier is Fast
- **THEN** that app runs at Fast in subsequent tasks with no separate pace of its own

### Requirement: built-in careful list as the list's initial content

When the per-app list first initializes, the built-in apps marked `pace: careful` in app knowledge SHALL be pre-seeded as Human. After initialization, the phone's operating-pace judgment SHALL consult only the per-app list and the global tier, no longer querying app knowledge's pace at runtime; site (web) knowledge's pace judgment is unaffected.

#### Scenario: first use seeds the built-in list

- **WHEN** the per-app list has never been initialized (storage empty)
- **THEN** after initialization the built-in careful apps (WeChat, Xiaohongshu, Douyin, etc. — 8 in total) all appear in the list at the Human tier, with behavior identical to before seeding

#### Scenario: deleted presets are not pulled back by knowledge

- **WHEN** the user deletes the override of a pre-seeded careful app while the global tier is Standard
- **THEN** that app runs at the global Standard even though app knowledge still marks it careful

### Requirement: per-app semantics of the Fast tier

When an app's effective tier is Fast, that app SHALL not dwell between actions, SHALL type in one shot, and SHALL have no screen cap; at Human it SHALL dwell carefully (longer, read by word count, type slower) and have a screen cap; at Standard it dwells normally. A global Fast no longer strips the slowdown from apps overridden to Human.

#### Scenario: Human-overridden apps stay slow under global Fast

- **WHEN** the global operating pace is Fast and one app is overridden to Human
- **THEN** that app runs with careful dwell and typing pace while the other apps do not dwell

#### Scenario: the screen cap follows only Human overrides

- **WHEN** the global tier is Human with no overrides at all
- **THEN** all apps dwell and type carefully, but only apps overridden to Human count screens and fall under the cap (identical to today: the cap only applies to apps that limit browsing speed)

### Requirement: per-app settings UI

Settings › During work › Operating pace SHALL provide a "Set per app" entry: the list shows each covered app's current tier, supports adding from installed apps (with search), changing the tier, and deleting the override; apps not on the list are explained as following the global tier.

#### Scenario: tier change writes through immediately

- **WHEN** the user changes an app from Human to Fast in the per-app list and confirms
- **THEN** the list displays Fast and, from the next task, that app runs at Fast

### Requirement: eval hooks stay deterministic

When an evaluation/acceptance hook sets the operating pace, per-app overrides SHALL be ignored and all apps run at the hook's tier.

#### Scenario: eval overrides the per-app list

- **WHEN** the eval hook sets the operating pace to Fast and the user's per-app list contains a Human override
- **THEN** in that eval run all apps run at Fast
