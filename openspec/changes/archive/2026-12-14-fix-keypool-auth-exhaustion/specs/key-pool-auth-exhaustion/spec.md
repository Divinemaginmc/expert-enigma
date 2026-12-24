## ADDED Requirements

### Requirement: auth-failed keys permanently marked exhausted

Pool keys that hit HTTP 401/403 (invalid key, banned) are marked exhausted (Exhausted) and no longer auto-revive after a rate-limit cooldown expires to repeatedly participate in round-robin selection.

#### Scenario: dead keys no longer revive and poison the round-robin

- **WHEN** the pool holds keyA (dead, requests return 401) and keyB (valid), and a task keeps running past the rate-limit cooldown duration (60 seconds)
- **THEN** keyA is marked exhausted right after its first 401, and subsequent round-robins only select keyB; the loop of "keyA's cooldown expires → revived → selected → 401 → cools down again" no longer occurs

#### Scenario: the 401 callback carries the status code for the wiring site to branch

- **WHEN** a model request returns any of 401/403/429
- **THEN** the model callback hands the HTTP status code, along with the key and Retry-After, to the key-pool wiring site, which chooses "rate-limit cooldown (429)" or "mark exhausted (401/403)" by status

### Requirement: rate-limit cooldown behavior unchanged

Keys hitting HTTP 429 are still temporarily avoided per Retry-After (or the default cooldown) and automatically return to round-robin when the cooldown expires.

#### Scenario: 429 still only cools down

- **WHEN** a key in the pool gets a 429 (with or without Retry-After)
- **THEN** that key is marked rate-limited with the cooldown duration, auto-thaws into round-robin when the cooldown expires; keys whose cooldown has not expired are not selected

#### Scenario: single-key pool still fails honestly on 401

- **WHEN** the pool's only key gets a 401
- **THEN** that key is marked exhausted and the request throws the auth error along the original path (no swallowing the error or infinite loop for lack of a key to swap to)
