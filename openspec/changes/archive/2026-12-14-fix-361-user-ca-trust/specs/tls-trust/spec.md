## ADDED Requirements

### Requirement: outbound HTTPS trusts user-installed CAs

All of the app's outbound HTTPS connections (model API, web search, downloads, built-in browser, MCP, etc.) MUST trust CA certificates the user installed in system settings, in addition to system certificates, so enterprise intranet self-signed endpoints (internal-CA-issued OpenAI-compatible services) connect directly without root. The cleartext http permission stays as-is.

#### Scenario: connecting to an internal-CA-issued endpoint

- **WHEN** the user has installed the company's internal CA in system settings and configured a self-signed HTTPS OpenAI-compatible endpoint as a provider
- **THEN** model connections and conversation send/receive work normally with no certificate-validation failure

#### Scenario: device with no user CA installed

- **WHEN** the device has no user-installed CA at all
- **THEN** all outbound HTTPS behaves exactly as before the change (public endpoints that only trust system certificates connect as usual, self-signed endpoints fail as usual)

#### Scenario: public endpoints unaffected

- **WHEN** connecting to a normal endpoint issued by a public CA such as Let's Encrypt
- **THEN** certificate validation passes as usual, with no extra prompts or degradation
