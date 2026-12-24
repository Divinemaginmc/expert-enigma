## ADDED Requirements

### Requirement: expand motion reaches a terminal state within bounded time
The floating capsule overlay's expand motion (card expanding, side window appearing) SHALL reach a terminal state within bounded time: the animation value reaches 1 and the expand-complete callback has been called. A stalled frame clock (the suspend point waiting for a frame never returns) MUST NOT leave the expand state at an intermediate value or prevent the expand-complete callback from ever running.

#### Scenario: expand still settles on a frame stall
- **WHEN** the frame clock stalls while the overlay is expanding (the suspend point waiting for a frame never resumes)
- **THEN** after a deadline computed from the animation duration and the system animation-speed scale, the animation value snaps directly to 1 and the expand-complete callback is called exactly once

#### Scenario: normal expand unaffected
- **WHEN** the frame clock is normal and the system has not slowed down
- **THEN** the expand animation plays out naturally over its original duration, the animation value reaches 1, the expand-complete callback is called before the animation starts as usual, and no fallback intervenes

#### Scenario: enough time under system slow motion
- **WHEN** the system animation-speed scale is greater than 1 (slow motion)
- **THEN** the fallback deadline is scaled accordingly (extreme scales count at most 10×), and a normal slow-motion expand is not interrupted by the fallback

#### Scenario: animations off goes straight to place
- **WHEN** the system has animations turned off (reduce motion)
- **THEN** the expand plays no animation, goes straight to place and calls the expand-complete callback, never taking the timeout path

### Requirement: card geometry at the expand terminal state is complete
After the card finishes expanding, its visible state SHALL match the design geometry: the card takes its full width for the scale tier, horizontally centered on the main screen, with no edge clipping or half-open scale.

#### Scenario: card fully centered after expand
- **WHEN** on the portrait main screen at the default scale tier, the floating capsule's card is tapped open and expansion completes
- **THEN** the card region lies entirely within the screen with roughly symmetric left/right margins (centered), and its visible height is at least the tier's expected lower bound
