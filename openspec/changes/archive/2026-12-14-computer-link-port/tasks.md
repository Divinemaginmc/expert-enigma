## 1. Settings and runtime

- [x] 1.1 `McpSettings`: `port` mutable + `setPort()` (1024–65535 validation, persisted), app unit tests (save/out-of-range/default read, hand-edited old value compatibility)
- [x] 1.2 `McpRuntime.setPort()`: write settings + `writeUsbScript()` + `apply()`; `sync()` rebinds when `boundPort != settings.port`
- [x] 1.3 `McpScreen` Advanced section "Listening port" row + dialog (default-8765 quick item + numeric input validation), `ComputerAccessUi.onPortChange` wired

## 2. Copy and docs

- [x] 2.1 Strings ×10 (port row, dialog title/description/range hint/restore default/apply)
- [x] 2.2 docs/mcp.md (or the corresponding section) gains a line that the port is changeable

## 3. Verification

- [x] 3.1 `./gradlew :core:test :core:cliTest :app:testDebugUnitTest` all green; i18n validation and updateReadme confirmed
- [x] 3.2 On device: change port to 9123 → script/`mcp-usb.json`/notification/`curl :9123` full-chain verified → restore 8765 and verify again; evidence in `evidence/`
- [ ] 3.3 Commit, push to the fork, open a PR linking #392
