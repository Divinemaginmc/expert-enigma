## ADDED Requirements

### Requirement: the PiP sound button toggles both ways

The sound button on the expanded PiP window MUST serve both "restore sound" and "re-mute": when the target app's sound has been restored by the user, pressing it re-mutes (reusing the task mute ledger, restored as usual at finalization); otherwise pressing restores the sound (keeping today's behavior). The button's icon and copy MUST follow the real state: once restored it shows "Mute", when not restored it shows "Restore sound".

#### Scenario: pressing again after restoring mutes it back

- **WHEN** the user restores the sound of a task-auto-muted target app from the PiP window and presses the sound button again
- **THEN** the app is muted again and the button returns to "Restore sound"

#### Scenario: finalization still restores after a re-mute

- **WHEN** the user re-mutes previously restored sound and the task then finalizes normally
- **THEN** the finalization's unified restore returns the app's sound to the original mode from before the task started

#### Scenario: failed re-mute is retryable

- **WHEN** "Mute" is pressed but the mute operation fails (e.g. shell temporarily unavailable)
- **THEN** the button stays in the "Mute" state, pressing again retries, and the finalization backstop restore is unaffected

#### Scenario: the takeover path toggles too

- **WHEN** the task is in the takeover state ("handed to the user") and the user restores sound from the PiP window then presses again
- **THEN** the taken-over app is likewise re-muted, with the button state identical to the virtual-screen path

#### Scenario: state shown truthfully

- **WHEN** the current target app's sound has not been restored by the user (including never-muted and auto-muted)
- **THEN** the button shows "Restore sound", identical to before the change; one press restores, and the button flips to "Mute"
