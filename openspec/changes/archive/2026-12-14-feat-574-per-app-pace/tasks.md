# Task: operating pace per-app overrides (#574)

## 1. core: pace engine supports per-app three states and separated screen capping

- [x] 1.1 Add `AppTempo` (FAST/NORMAL/CAREFUL, `of("careful")` parsing) in `core/cap/phone`; swap `AppPacing.noteAction`/`capReached`'s pace input for tempo + capped judgment (FAST records no dwell; only capped counts/screens-caps), keeping the Off fast path
- [x] 1.2 Replace `AppDwell`'s `pace: (String) -> PlacePace` with `tempo: (String?) -> AppTempo` + `capped: (String) -> Boolean`; `before` neither waits nor gates for FAST
- [x] 1.3 `PhoneCapability`/`TaskTools` pass the new parameters through; defaults still resolve from app knowledge (`AppTempo.of(skills?.appPace(pkg))`, capped from the same source)
- [x] 1.4 `OperatingPace` gains per-tempo typing-pace helpers (FAST→Instant, CAREFUL→CAREFUL typing); `GuideCatalog` gains `carefulApps()` (package names of built-in pace=careful apps)
- [x] 1.5 core unit tests: AppPacing/AppDwell FAST does not wait, CAREFUL+capped counts and caps screens, NORMAL does not count; GuideCatalog.carefulApps returns the 8 built-in packages; rewrite existing cases affected by the signature change

## 2. app: override storage and task wiring

- [x] 2.1 `FeatureFlags` gains `appPaceOverrides()` (prefs JSON; when empty, seed `GuideCatalog.carefulApps()`→HUMAN and persist) and `setAppPace(pkg, OperatingPace?)`; parse failure re-seeds as empty
- [x] 2.2 Add pure-function resolution `effective(pkg)=overrides[pkg]?:global`, `capped(pkg)=overrides[pkg]==HUMAN`, and the all-FAST determination (shared by unit tests and TaskRun)
- [x] 2.3 `TaskRun` three wiring points: `appPacing` (all-FAST→Off, else human(random)), `appPace` (tempo/capped resolved), `typing` (by effective); when an eval hook sets a tier, overrides are treated as empty
- [x] 2.4 app unit tests: every branch of the resolution functions (override/global/cap/all-fast), seed-first-persist and corruption fallback

## 3. UI: settings entry and per-app sub-page

- [x] 3.1 Add the `AppPace` route to `SettingsPage`; add a "Set per app" entry row under `DuringWorkScreen`'s operating-pace group
- [x] 3.2 `AppPaceScreen`: override row list (label+tier), four-way picker dialog (Fast/Standard/Human/Delete), add dialog (launchableApps+search, excluding covered apps)
- [x] 3.3 New strings filled into values and all 11 locale directories

## 4. Verification and wrap-up

- [x] 4.1 Local full test run: `./gradlew :core:test :core:cliTest :app:testDebugUnitTest`
- [x] 4.2 On-device verification: with global Fast + one app overridden to Human, that app's step intervals are visibly slower while the rest are fast; tier changes do not misfire the screen cap during tasks; evidence into evidence/
- [x] 4.3 Commit (English commit messages), push to the fork, open a PR linking #574, wait for CI to pass
