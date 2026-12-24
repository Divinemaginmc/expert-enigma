## ADDED Requirements

### Requirement: single uploaded file size ceiling user-settable

The size ceiling for a single file the user imports into the sandbox workspace (chat attachments, device file imports) SHALL be chosen by the user in settings from fixed tiers (200, 512, 1024, 2048 MiB), defaulting to 200 MiB (identical to existing behavior). The tiers SHALL govern only the chat-attachment and device-file-import (SAF-authorized folders, phone assistant) entries, and each import SHALL read the current tier fresh; WeChat images and computer-submitted task files SHALL keep fixed limits, unaffected by this setting. A stored value outside the tiers SHALL be treated as the default 200 MiB. The device free-space safety line (500 MiB) SHALL be unaffected by this setting and always in force.

#### Scenario: default matches today

- **WHEN** the user has never set a single-file limit and attaches a 300 MiB file to a chat
- **THEN** the file is rejected, with the same failure reason and message as before the setting existed

#### Scenario: raising the tier admits larger files

- **WHEN** the user raises the single-file limit to the 1024 MiB tier and attaches the same 300 MiB file to the chat
- **THEN** the file imports successfully into the workspace inbox/

#### Scenario: stored invalid value falls back to default

- **WHEN** the stored single-file limit is written as an out-of-tier value (e.g. 300)
- **THEN** reads treat it as 200 MiB and the settings page shows the default tier

### Requirement: workspace space ceiling user-settable

The space ceiling of a single workspace (conversation sandbox directory) SHALL be chosen by the user in settings from fixed tiers (4, 8, 16, 32 GB), defaulting to 4 GB (identical to existing behavior). The chat-attachment and device-file-import headroom checks SHALL use the current tier; the WeChat-image and computer-submitted-task-file headroom checks SHALL keep a fixed 4 GB. A stored value outside the tiers SHALL be treated as the default 4 GB.

#### Scenario: default matches today

- **WHEN** the user has never set a workspace limit and some workspace already occupies over 4 GB
- **THEN** new files are no longer imported into that workspace, with a message that the workspace reached its limit — behavior identical to before the setting existed

#### Scenario: raising the tier continues imports

- **WHEN** a workspace occupies 4.2 GB and the user raises the limit to the 8 GB tier
- **THEN** new files can continue importing into that workspace until usage exceeds 8 GB

#### Scenario: stored invalid value falls back to default

- **WHEN** the stored workspace limit is written as an out-of-tier value (e.g. 6)
- **THEN** reads treat it as 4 GB and the settings page shows the default tier

### Requirement: failure message reflects the actual limit

The failure message for an over-limit single file SHALL state the actually configured limit value and MUST NOT hard-code 200 MiB.

#### Scenario: out-of-scope entries unaffected by tiers

- **WHEN** the single-file limit is raised to the 1024 MiB tier and the user sends a 201 MiB task attachment file from a computer
- **THEN** the computer-transfer path still rejects at the fixed 200 MiB, and WeChat images still hit the protocol layer's fixed 10 MiB — behavior identical to before the setting existed

#### Scenario: message at the 512 MiB tier

- **WHEN** the limit is at the 512 MiB tier and the user attaches a 600 MiB file
- **THEN** the chat failure message for that file states 512 MiB (or an equivalent readable capacity), not 200 MiB
