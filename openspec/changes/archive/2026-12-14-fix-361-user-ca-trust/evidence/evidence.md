# fix-361-user-ca-trust on-device verification record

Date: 2026-11-11 · Device: Huawei Mate X2 (TET-AN50, API 31, screen unlocked) · Branch: `fix/361-user-ca-trust` (based on origin/main c8178d21)

## Method

Simulating issue #361's enterprise-intranet scenario, entirely on the device:

1. On the computer, create a "company internal CA" with openssl (`CN=VexiaZovex Test Internal CA`, fingerprint in ca-fingerprint.txt) plus a server certificate issued by it (SAN: IP 127.0.0.1); mock-endpoint.py runs an OpenAI-compatible HTTPS endpoint (GET /v1/models, POST /v1/chat/completions) listening on 127.0.0.1:8443.
2. `adb reverse tcp:8443 tcp:8443`; on the phone, Vexia Zovex adds a custom provider at `https://127.0.0.1:8443/v1`, so the chain does not depend on Wi-Fi.
3. The single control variable: whether the user CA is installed (System settings › Security › More security settings › Encryption and credentials › Install from storage device).

## Timeline

| Time | Step | Result |
|---|---|---|
| 15:14 | build the debug package with the fix, install, add a provider pointing at the self-signed endpoint (**CA not installed**) | **"Connection failed: cannot reach this address, check the network and endpoint"**, no HTTP request on the server side (TLS handshake rejected). Screenshot `02-before-ca-install.png` |
| 15:18 | install the test CA in system settings; the credential list shows `cn=vexia_zovex test internal ca` (user credential) | — |
| 15:20 | same app, same address, "Test and save" again | **"Connected · 1 model"**, provider saved; the server received `GET /v1/models` and `POST /v1/chat/completions` (TLS trust chain through). The hint "internal-test-model failed the test: it does not call tools" was because the mock at that time did not return tool_calls — a model-capability check, unrelated to certificates; after upgrading the mock the terminal state remained Connected. Screenshot `03-fixed-apk-ca-installed-connected.png` |
| 15:26 | (supplementary control) build the same-source APK with `<certificates src="user"/>` removed, install, replay the add flow | automated taps on the Compose form repeatedly missed "Test and save"; no stable UI conclusion obtained; this control was not included in the evidence chain. Reinstalled the fix package and re-verified the terminal state "Connected". Note: "declaring only the system anchor rejects user CAs" is documented Android platform behavior, also measured by the issue author — credible without this control |

## Conclusion

- On the fix build, with the CA installed the only variable is the test CA added to the user trust store, and behavior flips from "connection failed" to "connected", corroborated in sync by the server-side logs — with `<certificates src="user"/>` added to `base-config`, endpoints issued by an enterprise internal CA connect without root.
- Public-endpoint regression: before and after CA install, the user's "Zhipu Coding Plan" provider stayed "Connected · 12 models", unaffected.

## On-site cleanup (completed)

The test provider was deleted (the provider list holds only the user's original items); the test CA was removed from user credentials; `/sdcard/Download/vexia_zovex-test-ca.crt` deleted; `adb reverse` removed; the mock endpoint stopped. The CA private key exists only in this machine's /tmp and was never committed.
