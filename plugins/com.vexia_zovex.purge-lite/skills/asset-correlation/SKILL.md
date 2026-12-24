---
name: asset-correlation
display: Lead correlation ledger
description: Organize the public leads already collected into a relationship table: correspondences between the same domain/company/product/person, timelines, mutually contradictory records. Send no requests - only organize and judge.
---

# Lead correlation ledger

After a dozen or so leads, the hard part is no longer searching more but **knowing which lead and which lead are the same thing**. This workflow only organizes: connect the entries in the ledger, mark evidence strength, point out contradictions.

## When to enter

- The ledger already has ten-plus entries and the user asks "how do these relate" or "what is the overall picture".
- One entity has several names, several domains, several product lines that look alike but may not be.
- Two sources conflict and someone must judge which is more credible.

## Steps

1. **Extract entities first**: pull the companies, products, domains, people and time points that appear in the ledger, one row each.
2. **Connect only lines with evidence**: every connection must rest on a ledger record (with a link). Connections made because "the names look alike" are marked **speculation** and never blended into fact.
3. **Mark the timeline**: order one entity's events by time; when the time is unknown write "time unknown" rather than slotting it in the middle as filler.
4. **Mark contradictions**: when two sources disagree, keep both, state each one's source and the exact point of difference - do not reconcile them for them.
5. **Grade them**: `verified` (two independent sources) / `single source` / `speculation` (indirect evidence) / `doubtful` (counter-evidence exists).
6. **Close into a table**: entities one row, relationships one row, each relationship followed by its source. Use `ledger` to record any new conclusive entries.

## Where it goes wrong

- **Mistaking co-occurrence for causation**: two domains on the same IP only mean "same server", not "same company".
- **Filling gaps with speculation**: when a link in the chain is missing, write that it is missing - do not casually insert an "it must be".
- **Ignoring time**: the same entity renamed itself or changed owner; records from different periods cannot be merged into one.
- **Over-merging**: merging because names look similar makes the whole table wrong from the root.
- **Keeping conclusions but dropping counter-evidence**: counter-evidence is often more informative than confirming evidence.

## What counts as done

- Every relationship can be traced back through the ledger to its source.
- Speculation and fact are visually separable in the table; at a glance you can see which rows still need proof.
- Contradictions were not smoothed away - they were written down.
- After reading it, the user can say "which few are worth investigating next".

## When to stop and hand back to the user

- Only speculation remains at a key node; connecting further is inventing a story.
- Judging needs internal material (equity, contracts, personnel) - public channels do not reach there.
- The user wants "how to exploit this relationship" rather than "what this relationship is" - beyond organizing; say so directly.
- Personal identity information is involved; stop at public roles and public identity.
