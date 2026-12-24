## ADDED Requirements

### Requirement: the errand-steps card never loses intermediate state lines

The voice-call page's errand-steps card (`VoiceCallFeed`) MUST put **every newly appearing** state line from a task snapshot (`DeskTaskView`) into the corresponding card: when a single snapshot carries multiple new-state lines, those lines MUST all become steps (order preserved); lines scrolled out of the snapshot's recent rolling window MUST be filled from the snapshot's own full-history `steps` — i.e. no matter how many intermediate snapshots the collector conflated away, the card's steps MUST match the front-desk ledger. When a snapshot brings no new lines, no new step MUST be produced; progress a task already has when first landing on a card MUST directly become card steps.

#### Scenario: collector conflates intermediate snapshots, window scrolls steps out

- **WHEN** a task produces several progress lines in a row, more than the recent window capacity (3) between two `desk.active` collections, with intermediate steps already scrolled out of the recent window
- **THEN** the next collected snapshot fills every scrolled-out step into the card from its full `steps`, losing none

#### Scenario: task already carries progress when first landing on a card

- **WHEN** the task was already running when the call started (the snapshot's full `steps` already has several steps) and the task lands on a card for the first time
- **THEN** the card opens with the snapshot's full-history steps rather than only the last few lines

#### Scenario: multiple new-state lines in one snapshot

- **WHEN** one snapshot's `recent`/`line` carries multiple new-state lines (a post-conflation snapshot)
- **THEN** those lines all become steps, order preserved

#### Scenario: snapshot with no new lines produces no steps

- **WHEN** a snapshot's state lines add nothing new compared to the card's existing steps (a repeated notification)
- **THEN** the steps card's content is unchanged
