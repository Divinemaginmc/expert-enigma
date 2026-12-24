## ADDED Requirements

### Requirement: task answers render output-reference cards

A task's final answer (`Done`) and the post-stop account (`Cancelled` summary) containing `/workspace` references SHALL render reference cards below the answer text (photos in a grid, files as cards), through the same rendering entry as interjection replies (`FinishedReply`); tapping SHALL go through the file gate to read the conversation workspace, prompting "file not found" when it cannot be read.

#### Scenario: task answer with encoded references

- **WHEN** the task's final answer contains `![img](/workspace/%E6%8A%A5%E5%91%8A.png)` and
  `[my report.csv](/workspace/my%20report.csv)`
- **THEN** below the answer a blue image thumbnail and a file card named `my report.csv` render; tapping the file card opens the workspace's `my report.csv` through the file gate

#### Scenario: post-stop account with references

- **WHEN** the account (summary) written after a task is stopped contains `/workspace` Markdown references
- **THEN** reference cards render below the account the same way

### Requirement: output references decode percent escapes

The `/workspace` link/image targets extracted from answers SHALL be tolerantly percent-decoded per URI escapes before rendering: valid `%HH` sequences decode as UTF-8; invalid escape sequences and literal `+` SHALL be kept verbatim; the decoded path SHALL still pass the out-of-bounds filter (references with `..` or pointing outside the workspace are dropped).

#### Scenario: space written as %20

- **WHEN** the model's reply contains `[report](/workspace/my%20report.csv)`
- **THEN** the reference card shows the file name `my report.csv`, and tapping reads the workspace's `my report.csv` through the file gate

#### Scenario: Chinese file name URL-encoded

- **WHEN** the model's reply contains `![img](/workspace/%E6%8A%A5%E5%91%8A.png)`
- **THEN** the parsed reference path is `/workspace/报告.png`, and the thumbnail renders as a photo

#### Scenario: literal plus not treated as space

- **WHEN** the reference target is `/workspace/a+b.png`
- **THEN** the parsed path remains `/workspace/a+b.png`

#### Scenario: invalid percent sequence kept verbatim

- **WHEN** the reference target is `/workspace/100%.csv` (`%.c` is not a valid escape)
- **THEN** the parsed path remains `/workspace/100%.csv`, and the reference is not dropped due to a decode failure

#### Scenario: decoding still subject to out-of-bounds filtering

- **WHEN** a reference target decodes to contain `..` or point outside the workspace
- **THEN** that reference does not render as a card
