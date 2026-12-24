# Operating pace settable per app (#574)

## Why

"Operating pace" only has one global tier (Fast/Standard/Human), while app knowledge carries a separate `pace: careful` list (8 built-in apps) that the user can neither see nor change: risk-controlled apps get sped up under a global "Fast", and the user cannot slow down or speed up any single app. Issue #574 asks to turn this hidden judgment into a visible, editable, revocable per-app list; apps not on the list follow the global tier.

## What Changes

- Add per-app operating-pace overrides: each app can be set to Fast / Standard / Human individually; uncovered apps follow the global tier; effective tier = override ?: global (snapshotted at task start, consistent with the existing "takes effect from the next task").
- The 8 built-in `pace: careful` apps are pre-seeded as "Human" when the list first initializes; afterwards the runtime never queries app knowledge's pace again (deleting a preset returns to following the global tier — no more exceptions the user cannot override); site (web) knowledge's pace judgment is unchanged.
- A new "Set per app" entry under Settings › During work › Operating pace: the list shows each app's current tier, supports adding (from installed apps, with search), changing tier, and deleting.
- The core pace engine supports the per-app three states: Fast = no dwells for that app, typing written in one shot, no screen cap; Standard/Human = the existing normal/careful dwell and typing. The screen cap (the page_limit gate) follows only "overridden to Human" — global Human no longer implicitly caps every app (keeping today's behavior: the cap only applies to apps that limit browsing speed).
- When an eval hook sets the operating pace, determinism is preserved: per-app overrides are ignored and everything runs at the hook's tier.

## Capabilities

### New Capabilities

- `per-app-pace`: per-app operating-pace resolution — override storage and initialization, effective-tier/cap judgment, and the composition rules with the global tier and eval hooks.

### Modified Capabilities

(No existing spec directory; not applicable.)

## Impact

- core: `AppPacing`/`AppDwell`'s pace input switches from `PlacePace` to the per-app three states with the cap judgment separated (`PlacePace` itself is untouched, the web side unaffected); `PhoneCapability`/`TaskTools` gain corresponding pass-through parameters; `GuideCatalog` gains a careful-app list query; `OperatingPace` gains per-tier typing-pace helpers.
- app: new override storage (SharedPreferences), `TaskRun`'s three wiring points switch to per-app resolution, the settings page gains the entry and per-app sub-page, new strings ×11 languages.
- Behavior change: under a global "Fast", apps overridden to "Human" get slowed down (exactly what the issue wants); careful apps newly added to app knowledge no longer auto-join existing users' lists (explicitly accepted by the issue).
