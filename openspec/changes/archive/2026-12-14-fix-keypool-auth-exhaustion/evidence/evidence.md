# fix-keypool-auth-exhaustion evidence

## 2026-11-20 local verification (JVM level)

Baseline: `main` @ `0c258ac9` (#747 merged, unreleased); branch `fix/keypool-auth-exhaustion`.

1. **Defect localization**
   - `grep -rn markExhausted --include="*.kt" core/ app/`: zero calls in production code (only `KeyPoolManagerTest` uses it).
   - `ProviderStore.buildModel`'s two wiring sites (OpenAiCompat/Gemini) call `markRateLimited` for 429/401/403 alike (60s default cooldown); the bad key revives when due and is repeatedly selected by round-robin.
   - #747's commit message says "Automatically mark rate-limited **or exhausted** keys on HTTP 429, 401, 403", but the exhaustion semantics were never wired.

2. **Post-fix tests** (`./gradlew` locally, JDK 17)
   - `:core:test --tests …KeyPoolManagerTest --tests …OpenAiCompatModelTest --tests …GeminiModelTest`: pass (5 new cases: 401→exhausted no revival, 403→exhausted, 429→cooldown recoverable, OpenAi callback carries status + swaps key, Gemini callback carries status + swaps key).
   - `:app:testDebugUnitTest --tests …ProviderStoreTest`: 90/90 pass (new real-wiring case `authFailureMarksKeyExhaustedThroughWiredModel`: MockWebServer returns 401/200, asserting that after `sk-bad` is marked exhausted `getActiveKey` holds only `sk-good`, and the two requests' Authorization headers are sk-bad/sk-good respectively).
   - Full regression: `:core:test :app:testDebugUnitTest`, `:core:cliTest`, `python3 -m unittest discover -s tools/i18n` (12 OK), `python3 tools/i18n/translations.py check` (3667 resources OK) — all pass.

3. **Pre-fix behavior reproduction** (the same cases' semantics on main)
   - main has no test covering this wiring; before the fix a 401 only entered the 60s cooldown (the behavior of `KeyPoolManagerTest.rateLimitedKeyBypassedAndAutoRecovers` holds for 401 equally), and once due `getActiveKey` re-selects the bad key.

## Notes

- The model HTTP layer is pure JVM code with no device-specific behavior; no dedicated on-device run (the on-device provider config is the user's daily data, untouched by convention).
- Same area, no overlap with open PR #758 (`requestWithKeyRotation` refactor): it keeps the two-argument callback and does no status branching; if it merges first, a small rebase is needed.
