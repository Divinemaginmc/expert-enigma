## Context

#747 (unreleased) introduced the key pool: `KeyPoolManager` distinguishes 429 rate-limit cooldown (`markRateLimited`, auto-thaws after 60 seconds by default) from 401/403 permanent exhaustion (`markExhausted`). The model side, `GeminiModel` / `OpenAiCompatModel`, calls back `onRateLimit(key, retryAfterMs)` on all three statuses 429/401/403 and swaps to the next key for one retry on the spot; `ProviderStore.buildModel` wires the callback to `KeyPoolManager.shared.markRateLimited` — all three statuses cool down indiscriminately.

`markExhausted` thereby became dead code (called only by tests). A dead key revives after 60 seconds → round-robin selects it → 401 → cools down again, looping forever. The callback lacks an HTTP status parameter, so the wiring site cannot branch.

kkkaqi's open PR #758 refactors the in-model "swap key retry" into `requestWithKeyRotation`, but the callback is still two-argument and still calls `markRateLimited` in full — this gap is unclaimed. This change implements independently on main; if #758 merges first, carry the status parameter into its new helper at rebase time (same-origin change, mechanical merge).

## Goals / Non-Goals

**Goals:**
- 401/403 keys are marked `Exhausted` in the pool and no longer auto-revive; 429 behavior unchanged.
- The callback carries the HTTP status code, honestly named (`onKeyRejected`).
- `:core` and `:app` unit tests cover: 429→cooldown, 401/403→exhaustion, single-key 401 still failing honestly.

**Non-Goals:**
- No change to round-robin/thaw/re-registration policy (kkkaqi's #757 is on it).
- No change to the in-model swap-key-retry structure (kkkaqi's #758 is on it).
- No guessed classification adding "quota-exhausted also permanent" to 429 — Retry-After semantics stay as-is.

## Decisions

1. **The callback gains `status: Int` and is renamed `onKeyRejected`** — #747 is unreleased, no compatibility burden; the original name `onRateLimit` is misleading for 401/403.
2. **Branching lives at the `ProviderStore` wiring site** (429 → `markRateLimited`, 401/403 → `markExhausted`); the model side only honestly reports the status and applies no policy — keeping `:core` model classes decoupled from pool policy, which is exactly the contract of `KeyPoolManagerTest`'s existing 401→exhaustion case.
3. **`Exhausted`'s revival path stays as-is** (re-saving config with unchanged key text preserves state): consistent with #757's "re-registration preserves state" direction; when all keys are exhausted, `activeApiKey` falls back to the first key and fails honestly, matching single-bad-key behavior.

## Risks / Trade-offs

- **Text conflicts with #758**: the same batch of functions; if it merges first a small rebase is needed; the change is small and the direction orthogonal (it refactors the retry structure, this change only alters the callback signature and wiring) — conflicts resolve mechanically.
- **Occasional 401s from individual gateways** (auth-backend flapping) permanently mark a key: consistent with `KeyPoolManager`'s own documented semantics ("401 Unauthorized / Invalid Key → permanently Exhausted"), resettable by re-saving the key or re-entering settings; in exchange a dead key no longer poisons the round-robin every minute — net positive.
