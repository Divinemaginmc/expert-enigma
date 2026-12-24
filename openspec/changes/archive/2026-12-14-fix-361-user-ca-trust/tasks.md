## 1. Configuration and guard test

- [ ] 1.1 Branch `fix/361-user-ca-trust` from the latest main (using a worktree, leaving the user workspace's uncommitted changes alone)
- [ ] 1.2 `network_security_config.xml`: add `<certificates src="user"/>` to trust-anchors, update the comments explaining the rationale (same origin as the cleartext http precedent)
- [ ] 1.3 Add a guard test in `app/src/test`: parse that XML, assert trust-anchors contains both `system` and `user`, and `cleartextTrafficPermitted` is still true

## 2. Verification

- [ ] 2.1 `./gradlew :app:testDebugUnitTest` all green
- [ ] 2.2 On-device verification: start a self-signed HTTPS endpoint locally → with no CA installed the app fails to connect → after installing the user CA (phone must be unlocked) it succeeds; screenshots/UI dumps as evidence into `openspec/changes/fix-361-user-ca-trust/evidence/`
- [ ] 2.3 Public-endpoint regression: normal provider connections unaffected (connect to a model once or open an https page in the built-in browser)

## 3. Wrap-up

- [ ] 3.1 Commit in English, write the PR description (link #361, measured evidence on the first screen, spell out the security trade-off and Non-Goals), push to the fork and open the PR after the user confirms
