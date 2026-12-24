# Design: customizable computer-connection port (issue #392)

## Context

`McpSettings` (mcp.json) already supports `port` on read (1024–65535, default 8765), but has no write entry; the runtime is fully dynamic end to end:
- `McpRuntime.startServer` builds the `RemoteHost` from `settings.port` (bind failure throws → `McpServerState.Failed`)
- `sync()` publishes `mcp-usb.json` with the actually bound port while USB is on (`McpUsb.info(port,…)`, the `forward` command shares the source)
- `writeUsbScript()` generates `connect-computer.sh` from `settings.port` (content includes the port, rewritten only on change)
- The CLI reads the port from `mcp-usb.json` on every call — no change needed
- `McpService` notification copy carries the port, `onStartCommand` rebuilds it each time

## Goals / Non-Goals

**Goals:** the Advanced section can change the port, taking effect hot on save (rebind / rewrite script / republish / swap notification); existing manual configurations stay fully compatible.

**Non-Goals:** CLI/Skill side, the relay gateway (relay), automatic port-switching retry (on occupancy, error out and display — same as today).

## Decisions

1. **`McpSettings.setPort(port: Int)`, `port` changes from `val` to `@Volatile private var` + getter.**
   The read-side validation rule (1024–65535) applies to the setter as-is: beyond `require` no silent correction — the range constraint is caught first in the UI dialog, with the storage layer as backstop. `save()` already writes the `port` field, no format change needed.

2. **Port-change rebind lives in `sync()`: `host != null && (hostListen != want || host!!.boundPort != settings.port)` → `stopListener()`.**
   `RemoteHost` binds the exact port (throws on occupancy), and `boundPort` is the actual listening port, usable as the change-detection basis. No extra hostPort field introduced.

3. **Entry point `McpRuntime.setPort(port)` = `settings.setPort` + `writeUsbScript()` + `apply()`.**
   `apply()` reuses the toggles' existing path: if any is on → `ensureRunning()` restarts the service → `onStartCommand` rebuilds the notification + `sync()` (rebind + republish info); if all off → just save settings and rewrite the script. `writeUsbScript` is idempotent (no disk write when content unchanged).

4. **UI goes in the "Advanced" section (which today only has the USB/network toggles and the port footnote).**
   Upgrade the port footnote into a tappable "Listening port" row + dialog: preset "Default 8765" + numeric input (up to 5 digits, digits only), the apply button enabled only within 1024–65535. `ComputerAccessUi` gains `onPortChange: (Int) -> Unit` passed down, isomorphic with other callbacks.

## Risks / Trade-offs

- [Changing the port mid-run drops already-connected computer sessions] → that is exactly the point of changing the port (move to a usable one); `mcp-usb.json` is republished + the script shows the new `forward` command, and the computer side reconnects — consistent with and no worse than the destructiveness of changing a token.
- [A brief unavailability during the hot rebind] → toggle flips already stop/start the service, same path; on bind failure `McpServerState.Failed` shows the reason as usual and the user can change again.
- [Range validation in two places (UI + require)] → the UI handles experience, the storage layer backstops, with the rule from the same source constant (1024..65535 already on the read side).

## Migration Plan

Purely incremental: default behavior unchanged; users who hand-wrote `port` keep working. Rollback = restore the code; the extra legal `port` field written to mcp.json is still readable by old code.
