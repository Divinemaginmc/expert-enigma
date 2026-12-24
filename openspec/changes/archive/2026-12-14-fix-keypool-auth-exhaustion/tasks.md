## 1. Model callbacks carry the HTTP status

- [x] 1.1 `GeminiModel`: `onRateLimit: ((String, Long?) -> Unit)?` becomes `onKeyRejected: ((key: String, retryAfterMs: Long?, status: Int) -> Unit)?`, with both callback sites (complete / completeStreaming) passing the actual status code; swap-key retry logic untouched.
- [x] 1.2 `OpenAiCompatModel`: same as 1.1 (two call sites across complete / completeStreaming).

## 2. Wiring site branches by status

- [x] 2.1 `KeyPoolManager.markRejected(providerId, key, status, retryAfterMs)`: 429 → `markRateLimited`, 401/403 → `markExhausted`; both `ProviderStore.buildModel` wiring sites switch to it.
- [x] 2.2 `activeApiKey`'s existing fallback to the first key when the whole pool is exhausted is kept (single bad key fails honestly; the test `authFailureMarksKeyExhaustedThroughWiredModel` does not touch that path).

## 3. Tests

- [x] 3.1 `:core` model layer: MockWebServer returns 401/403/429, asserting the callback receives the corresponding status and swaps the key to retry (OpenAiCompatModelTest +2, GeminiModelTest +1).
- [x] 3.2 `:app` wiring layer: `ProviderStoreTest.authFailureMarksKeyExhaustedThroughWiredModel` — real buildModel through MockWebServer, after 401 only the good key remains in the pool.
- [x] 3.3 Regression: `./gradlew :core:test :app:testDebugUnitTest :core:cliTest` + `tools/i18n`'s 12 checks + `translations.py check` all green.

## 4. Verification and wrap-up

- [x] 4.1 Mock-endpoint behavioral evidence written to `evidence/evidence.md` (the model HTTP layer is pure JVM code, no dedicated device run).
- [ ] 4.2 Commit the branch, push to the fork, open the PR (title per the "status → change" convention), wait for all four CI groups green.
