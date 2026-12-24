# Design: operating pace per-app override (#574)

## Context

Current pipeline (from explore conclusions):

```
Settings › During work › Operating pace (single choice: Fast/Standard/Human) FeatureFlags.operatingPace() (prefs "operating_pace")
  └─ TaskRun.kt:699  pace = evalHooks.operatingPace ?: settings value
       ├─ pace.appPacing() → AppPacing instance (FAST→Off; STANDARD→normal limits set; HUMAN→full CAREFUL limits)
       │    └─ PhoneCapability → AppDwell(pacing, pace=lambda)
       │         pace lambda = PlacePace.of(catalog.appPace(pkg))  ← App knowledge APP.md `pace: careful`
       │         CAREFUL → careful limits (longer dwells, read by word count, screen cap 24, slower typing)
       └─ pace.typing(placePace) → TypingPacing
```

Pain points: the careful list (8 built-in apps) is invisible and uneditable by the user; under a global "Fast", `AppPacing.Off` also disables the careful judgment; a single app cannot be slowed down or sped up independently.

Precedents: `AppAccessStore` (JSON file + StateFlow) is the storage precedent for per-app settings; `AppAccessScreen` is the per-app list screen precedent (`launchableApps` lists apps + search + ListRow/VexiaZovexDialog); `SettingsScreen` routes sub-pages with the `SettingsPage` enum.

## Goals / Non-Goals

**Goals:**
- Every app can independently set Fast/Standard/Human; uncovered apps follow the global tier; the built-in careful list becomes the list's initial content (visible, editable, deletable).
- The phone's dwell, typing, and screen-cap behaviors resolve by the "effective tier"; eval hooks take precedence and are deterministic.
- Changes concentrate on the core pace engine's inputs and the app's settings/wiring; the web (sitePace) is untouched.

**Non-Goals:**
- No finer dimensions by task type / time window / network environment (the issue explicitly defers these).
- No change to web PagePacing / site careful judgment.
- No change to the gestures' own pacing (GesturePacing's three tiers are all human-like; orthogonal to this setting).

## Decisions

### D1: effective tier resolution — "override ?: global", snapshot timing identical to the global tier

Resolved once at task start: `effective(pkg) = overrides[pkg] ?: global`. Consistent with the global tier's "takes effect from the next task"; changing settings mid-task does not affect the current run. When an eval hook sets a tier, overrides are treated as empty (determinism).

### D2: all three tiers resolve per-app; the AppPacing instance no longer deforms with the global tier

The instance is uniformly `AppPacing.human(random)` (both the normal and careful limits sets); only the global tier feeds `effective()`:
- effective=FAST → that app does not dwell (the engine's off), typing is Instant, screens not counted, no cap;
- effective=STANDARD → PlacePace.NORMAL (normal limits);
- effective=HUMAN → PlacePace.CAREFUL (careful limits + read time + slower typing).

When everyone is FAST (global FAST with no overrides), the `AppPacing.Off` fast path is kept, behavior identical to today.
The rejected alternative (keeping `OperatingPace.appPacing()`'s instance deformation): global HUMAN + one app overridden to STANDARD cannot be expressed with a single instance's limits set.

### D3: screen cap decoupled from "slow" — the cap follows only "overridden to Human"

Today: under global HUMAN all apps use CAREFUL limits, but only knowledge-careful apps count screens under the cap. Mapping every effective=HUMAN to PlacePace.CAREFUL would suddenly put all apps under the 24-screen cap under global HUMAN (a behavior regression). So the core side splits "pace speed" from "screen-capped" into two inputs:
- pace: `AppTempo` (new three-state FAST/NORMAL/CAREFUL, phone domain only; `PlacePace` stays two-state and unchanged, still used by the web side);
- cap: `capped: (String) -> Boolean`, supplied by the app layer as `overrides[pkg] == HUMAN`.

After seeding, capped derives only from user overrides; the 8 built-in apps are pre-seeded HUMAN → behavior identical to today's STANDARD; deleting a preset removes the cap (matching "delete = follow global").

### D4: storage via SharedPreferences (JSON string), lazy seed

A new `app_pace_overrides` key in the same `FeatureFlags` prefs file (`{"pkg":"HUMAN",...}` JSON). On first read (empty value), write `GuideCatalog.carefulApps()` (new query) and return it; afterwards the runtime never queries knowledge again. The list is expected to hold <20 items, prefs suffice; no AppAccessStore-style file storage (that one has a complex classifications structure; this does not). Writes use `commit()` (consistent with FeatureFlags' existing style).

### D5: core wiring keeps default behavior compatible

The per-app pace parameters of `TaskTools`/`PhoneCapability` still default to resolving from app knowledge (`AppTempo.of(skills?.appPace(pkg))`, capped from the same source); core unit tests / CLI default paths unchanged; `TaskRun` explicitly passes the per-app resolution results. `AppDwell.pace`'s parameter type `(String) -> PlacePace` becomes `(String?) -> AppTempo` (FAST is expressed inside the engine, no separate off lambda needed).

### D6: UI — settings sub-page + add dialog

`SettingsPage` gains `AppPace`, entered from a new entry under `DuringWorkScreen`'s operating-pace group. The sub-page reuses AppAccessScreen's shape: override rows as ListRow (label + tier, tap opens a Fast/Standard/Human/Delete four-way picker), "Add" opens a VexiaZovexDialog (launchableApps + search, excluding already-covered items). New strings filled into all 11 locale directories.

## Risks / Trade-offs

- [Future careful apps added to app knowledge no longer auto-join existing users' lists] → the issue author explicitly accepts this ("no more exceptions the user cannot override"); fresh installs still seed the latest list.
- [Hand-written/corrupted prefs JSON fails to parse] → parse failure is treated as empty (the next read re-seeds); no crash.
- [AppDwell/AppPacing signature changes ripple into existing unit tests] → update AppPacingTest/AppDwellTest case semantics (tempo/capped) in lockstep; the full core test suite gates it.
- [M3 RadioRow is not adb-tappable on some ROMs (known AGENTS pitfall)] → on-device verification relies on writing prefs directly plus task-behavior evidence, supplemented by UI screenshots.

## Migration Plan

No existing-data migration: a missing prefs key simply seeds on first use. Rollback = revert the commit; the extra prefs key is read by nobody, no side effects.

## Open Questions

None — the issue already gives the acceptable simplification scope, and this design covers its full request (three tiers, add/edit/delete, built-in presets).
