# Annotated quotes: select several passages from one long reply, annotate each with one line, send back in one go

## Why

Vexia Zovex's replies are often long (analyses, reports, multi-step plans). When a user hits several points they do not understand, want to follow up on or want to correct, today they can only:

- quote the **whole** message (swipe-left or the long-press menu's "quote"), with no way to circle just the few sentences they care about;
- hang **one** quote above the input box at a time, with no way to accumulate several and ask at once;
- wanting to say "what does this sentence mean" or "where did this number come from", they must retype the original by hand — tedious.

The result is either a whole-message quote plus one vague sentence (the model cannot tell which points are being asked about) or several back-and-forth rounds. What the user wants is **like marking up a long document: select paragraph by paragraph, annotate paragraph by paragraph, send back once**.

In one sentence: **several doubts in a long reply — select once, annotate once, ask once.**

## What Changes

- New "**quote and annotate**" entry: in "select text" mode, after selecting a passage, the system selection toolbar gains a "quote and annotate" action that sends the selected fragment into the **pending list** above the input box (v1 limited to fragments of the same message).
- The pending list: each item = source fragment + optional annotation input + delete (✕); order = selection order, no drag reordering. An empty annotation = a plain quote.
- On send, the list plus the free text the user typed in the input box compose **one** message: the multiple "quote + annotation" pairs are represented as numbered block text, stored into `userText` **as-is** in today's plain-text way — no new fields, no cache changes.
- The existing single quote folds into the same list: the long-press menu's "quote" plus #1436's swipe-left gesture (absorbed into this feature, no separate proposal); a single quote = one list item with no annotation, no second UI set.

## Capabilities

### New Capabilities

- `annotated-quote`: multi-passage quotes with annotations — select several passages from one message, attach an optional annotation to each, and compose numbered block text sent with the next message.

### Modified Capabilities

- `quote` (the existing quote): the single quote changes from "owning a small strip above the input box" to "an item in the pending list"; the data model grows from one item to a list; the format stays backward compatible (single-quote text already stored in old conversations parses and displays as before).

## Impact

- core: `QuoteMessage` gains multi-passage types and `compose/parse` (numbered block format, backward compatible with the old single-passage format).
- app: `ChatUi.quote` goes from single to list; "select text" mode provides a custom selection toolbar (adding the "quote and annotate" action, reading the selected text); a new pending-list UI above the input box (fragment + annotation + delete); the send path composes the list into the message.
- Behaviour changes: one more action after selecting text; a quote goes from "one small strip" to "a list that can hold several, annotatable items"; the send/persist logic is unchanged.

Non-Goals and anti-goals are in the design doc.
