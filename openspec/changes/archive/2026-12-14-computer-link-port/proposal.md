# Computer-connection port customizable (issue #392)

## Why

Some phones' system services occupy port 8765, and Vexia Zovex's computer connection (MCP/CLI) fails to bind and becomes unusable (issue #392). The settings storage `McpSettings` actually already supports a `port` field (read and validated 1024–65535, default 8765), and the whole runtime chain (service binding, `mcp-usb.json` connection info, `connect-computer.sh`, the `adb forward` hint, the CLI dynamically reading the port) already uses this value — there is simply no write entry: no setter, no settings UI. Adding that last link completes it.

## What Changes

- Settings › Connect to computer › Advanced gains a "Listening port" row: tap to open a dialog to edit (1024–65535, with a quick "restore default 8765" item), effective on save.
- After saving: a currently-listening service hot-rebinds to the new port (both USB and network modes count); `connect-computer.sh` is rewritten for the new port; with USB on, `mcp-usb.json` is republished; the foreground service notification's port updates in sync.
- Port validation reuses the read side's existing rule (1024–65535); invalid input is caught in the dialog and never persisted.
- Docs (docs/mcp.md etc.) gain a line saying the port can be changed in settings.

Not doing: CLI/Skill side changes (the `vexia_zovex` command already reads the port dynamically from `mcp-usb.json`); the relay gateway (relay, public deployment, unrelated to the phone's local port).

## Capabilities

### New Capabilities
- `computer-link-port`: the computer-connection listening port's setting, hot rebind, and script/info-publication linkage.

### Modified Capabilities

(No existing specs.)

## Impact

- `:app`
  - `settings/McpSettings.kt`: `port` writable (`setPort`, range validation, persisted)
  - `mcp/McpRuntime.kt`: `setPort()` (write settings + rewrite USB script + `apply()`); `sync()` rebinds the listener on port change
  - `mcp/ui/McpScreen.kt`: Advanced section "Listening port" row + edit dialog (`ComputerAccessUi` gains `onPortChange`)
  - `res/values*/strings_mcp*.xml` (10 languages)
- `docs/mcp.md` (or the corresponding computer.md section): one explanatory line
- Unit tests: McpSettings port save/load/validation (app); if `McpUsb` already has port pass-through tests, add an assertion that the script contains the new port (core)
