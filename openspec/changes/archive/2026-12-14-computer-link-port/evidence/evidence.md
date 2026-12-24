# computer-link-port verification evidence (issue #392)

Branch `feat/392-computer-link-port` (based on main `8d61573e`).

## Unit tests (all green)

- `:core:test :core:cliTest :app:testDebugUnitTest` pass; i18n validation (2187 resources ×10 languages),
  `updateReadme` (no diff) pass.
- New cases (`McpSettingsTest`):
  - `portChangePersistsAndReloads`: change to 9123 persists, takes effect on reload, does not affect the toggles
  - `portOutsideRangeIsRejected`: 1023/65536/0/-1 throw IllegalArgumentException, nothing persisted
  - `handEditedPortInFileStillRead`: a port hand-written into mcp.json before the change is still read from it (existing-config compatibility)

## On-device verification (Huawei Mate X2, TET-AN50, 2026-11-08)

- Package: `:app:assemblePerf` arm64 perf build, `adb install -r` upgrade install (0.1.38 → this branch).
- The whole verification ran with the USB computer connection on (bootstrapped via `connect-computer.sh`), i.e. the hot path.

| # | Step | Result | Evidence |
| --- | --- | --- | --- |
| 1 | Baseline: default-port bootstrap connection | `mcp-usb.json` port 8765, after `adb forward tcp:8765` `/api/v1/tasks` responds normally | — |
| 2 | Settings › Connect to computer › Advanced | new "Listening port" row shows 8765, footnote "Port 8765. USB access turns off after a phone reboot." | 01-port-row-default.png |
| 3 | tap the row to open the dialog | "Default (8765)" quick item + custom input (digits only, 5-digit cap), full description copy | 02-port-dialog.png |
| 4 | apply custom 9123 | row value becomes 9123; `connect-computer.sh` content becomes `tcp:9123`; `mcp-usb.json`'s `port`/`api_url`/`forward` all 9123; the old port 8765 refuses connections (hot rebind done); after `adb forward tcp:9123` the API works; foreground service notification "Connected via USB, port 9123 (listening locally only)" | 03-port-changed.png |
| 5 | restore "Default (8765)" | row value back to 8765, script/info/notification all back to 8765, API usable again | 04-port-restored.png |

- Midway, curl to 8765 briefly failed; traced to the computer side's `adb forward` being lost after a phone lock/unlock round trip (`adb forward --list` showed only 9123) while the phone-side listener was alive all along (`/proc/net/tcp6` loopback 8765) — not an app problem, rebuilding the forward recovered it; recorded here to avoid misjudgment.
- All screenshots are Vexia Zovex's own settings pages with no personal information; each was visually inspected.
- After verification the USB connection was turned off and all adb forwards cleared; no state changes left on the phone.
