## Context

`app/src/main/res/xml/network_security_config.xml`'s current `base-config`: `cleartextTrafficPermitted="true"` (cleartext opened for LAN http model services, see the comments and the `LocalHosts` hint), trust-anchors declaring only `system`. Android's rule: once anchors are explicitly declared, user CAs are never trusted — so even with a company CA installed, self-signed endpoints cannot be connected to (#361). Outbound HTTPS channels are numerous (model API, search, downloads, browser, MCP, OTLP, …), with OkHttp clients built separately in 12 places (though there is a `NetProxy.shared.client()` wrapping point, not everyone goes through it).

## Goals / Non-Goals

**Goals:**
- User-installed CAs are trusted by all outbound HTTPS channels; enterprise intranet self-signed endpoints work without root.
- Minimal change (one declarative line + comments), no Kotlin networking code touched.

**Non-Goals:**
- No settings switch / per-endpoint pinned trust (the issue's options 2/3): client construction is scattered and runtime hot-switching would be uncontrollable; the maintainer can tighten on this foundation if needed.
- The existing cleartext http permission stays; the core module untouched.

## Decisions

**Add `<certificates src="user"/>` to `base-config`, not a runtime custom TrustManager.**
- One declaration covers all channels (including future new clients) with no missed surface; the TrustManager approach means editing 12 client sites one by one, and one miss produces the "some connect, some don't" mystery disease.
- Consistent with the existing precedent: the config already opens global cleartext http for "user-hosted services"; trusting user CAs is the same posture and a smaller relaxation (installing a CA requires an active user confirmation in system settings, cleartext has zero barrier).
- debug/release share this one main config, so debugging benefits too.

**The guard test goes in `app/src/test` (Robolectric/JUnit reading the resource and parsing the XML), with no behavioral device automation.**
- Certificate-trust behavior is decided by the system network stack parsing that XML and cannot be constructed in unit tests; manual on-device testing (install CA → connect to self-signed endpoint) carries the behavioral verification, and the test only guards against "someone deletes this line in the future".

## Risks / Trade-offs

- [Traffic can be decrypted after a malicious user CA is installed on the device] → the attack premise is that the attacker can already install certificates in the victim's system settings; under the same premise the cleartext permission has long allowed unencrypted direct connections, so the attack surface does not grow because of this. The PR description spells out this trade-off to the maintainer.
- [The maintainer may prefer a settings switch (default off)] → this change does not conflict: when the switch lands, the anchor can go back to `system` with the switch mounting `user`; noted in the PR.
- [Does Robolectric parsing of resources actually see xml/] → xml/ resources can be read in unit tests via `XmlResourceParser` or a direct file stream; verify the read path at implementation time, and fall back to reading the file by repo-relative path and asserting (still guarding the same fact).

## Migration Plan

Effective on merge, no data migration; rollback = delete that line.
