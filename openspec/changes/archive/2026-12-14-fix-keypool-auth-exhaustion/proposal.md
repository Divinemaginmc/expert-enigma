## Why

#747 wired dynamic round-robin into the key pool: `GeminiModel` / `OpenAiCompatModel` call back `onRateLimit` on HTTP 429, 401, 403, and the `ProviderStore` wiring site calls `KeyPoolManager.markRateLimited` uniformly (auto-reviving after a 60-second cooldown). But `KeyPoolManager.markExhausted` (permanent invalidation for 401/403, spelled out in #747's commit message as "Automatically mark rate-limited **or exhausted** keys on HTTP 429, 401, 403") has **zero calls** in production code — a bad 401/403 key only cools down for 60 seconds, revives when due, gets selected by round-robin again, 401s again, forever.

Consequence: when a multi-key pool mixes in one dead key (expired/deleted/typo'd), every turn burns one wasted request round trip; once a minute, never self-healing. The callback signature `(key, retryAfterMs) -> Unit` carries no HTTP status, so the wiring site cannot branch even if it wanted to.

## What Changes

- `GeminiModel` / `OpenAiCompatModel`'s callback carries the HTTP status: `onRateLimit: ((key: String, retryAfterMs: Long?) -> Unit)?` becomes `onKeyRejected: ((key: String, retryAfterMs: Long?, status: Int) -> Unit)?` (#747 unreleased, the rename has no compatibility burden; the old name was already misleading for 401/403). The trigger set stays 429/401/403, and the in-model swap-key retry logic is unchanged.
- `ProviderStore.buildModel`'s wiring branches by status: 429 → `markRateLimited(key, retryAfterMs)`; 401/403 → `markExhausted(key)` — actually connecting the "exhaustion" semantics.

## Capabilities

### New Capabilities

- `key-pool-auth-exhaustion`: the key pool permanently marks 401/403 (auth failure/banned) keys as exhausted instead of repeatedly reviving them via a 60-second rate-limit cooldown; 429 is still temporarily avoided per Retry-After/default cooldown.

### Modified Capabilities

(None — #747 is unreleased; `key-pooling`'s outward behavior is corrected before release, not a change to a released capability.)
