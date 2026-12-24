## ADDED Requirements

### Requirement: user can customize the computer-connection listening port

Settings › Connect to computer › Advanced SHALL provide a "Listening port" edit entry, allowing the port to be changed to an integer within 1024–65535 (the default 8765 can be restored with one tap). Invalid input SHALL be caught inside the dialog and never written to storage.

#### Scenario: change the port and take effect immediately

- **WHEN** the computer connection (either USB or network) is on and the user changes the port from 8765 to 9123
- **THEN** the service listens again on the new port; `connect-computer.sh` is rewritten to forward 9123; the USB connection info file `mcp-usb.json` is republished (`port`/`api_url`/`forward` all the new port); the foreground service notification shows 9123

#### Scenario: change the port while nothing is listening

- **WHEN** the computer connection is off and the user changes the port
- **THEN** the setting is saved and the script rewritten for the new port; the next time the connection is turned on it listens on the new port directly

#### Scenario: invalid port rejected

- **WHEN** the user enters 80 or 70000 or non-digits in the dialog
- **THEN** the apply button is disabled with the range stated; the setting is not persisted

### Requirement: port reading compatible with existing behavior

With nothing customized everything SHALL stay as-is: default 8765; a legal `port` field already written into `mcp.json` (previously only hand-editable) SHALL still be read and listened on.

#### Scenario: custom port in an old settings file

- **WHEN** `"port": 9123` has been hand-written into `mcp.json`
- **THEN** the UI shows 9123 and listens on 9123, identical to before the change
