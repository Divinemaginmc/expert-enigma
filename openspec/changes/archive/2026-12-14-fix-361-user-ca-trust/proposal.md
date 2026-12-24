## Why

Enterprise-intranet self-hosted OpenAI-compatible endpoints (GPUStack / vLLM style) use the company's internal CA to issue certificates, and Vexia Zovex cannot connect: once `network_security_config` explicitly trusts only system certificates, Android no longer accepts user-installed CAs (#361). The existing config already opened global cleartext http for the same scenario (LAN model services); the posture for the HTTPS self-signed route should be the same — trusting user-actively-installed CAs is lower risk (the installation itself requires the user to confirm in system settings).

## What Changes

- `app/src/main/res/xml/network_security_config.xml`: the `base-config` trust-anchors gain `<certificates src="user"/>`, with system certificates still trusted as before.
- Update that XML's comments, explaining why user CAs are accepted (same reasoning as the cleartext http precedent: the user's own device, their own services).
- Unit test: a guard test asserting the config declares both `system` and `user` anchors (preventing a future accidental deletion that would regress #361).

## Capabilities

### New Capabilities
- `tls-trust`: which certificate anchors outbound HTTPS connections trust (system + user-installed), covering the certificate-trust baseline of all outbound channels — model API, search, downloads, browser, etc.

### Modified Capabilities

(None — `openspec/specs/` is currently empty; this is the repository's first spec.)

## Impact

- Code: a single declaration in `app/src/main/res/xml/network_security_config.xml`, no Kotlin behavior changes; the trust chain of all outbound HTTPS (model API, web search, APK updates, browser, MCP, OTLP and other OkHttp channels) takes effect at once.
- Security trade-off: with user-installed CAs accepted, someone who installed a malicious CA on the device can MITM-decrypt Vexia Zovex's traffic — compared to the already-existing global cleartext http permission this does not widen the attack surface (cleartext has no encryption at all), and installing a CA requires active user confirmation in system settings.
- Not done: no settings switch (OkHttp clients are scattered across 12 sites, runtime switching would be uncontrollable; the issue #361 options 2/3 are left for the maintainer to do when needed); the core module unchanged.
