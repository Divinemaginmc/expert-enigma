# Design: multi-passage quotes with annotations (annotated quote)

## Context

Today:

- "quote" can only quote a whole message: `ChatUi.quote: QuoteMessage.Quote?` (single), triggered by swipe-left / long-press menu, hanging one small strip above the input box, sent with the next sentence.
- Format (`QuoteMessage.compose`): `> [Quoting your earlier reply]` + each quoted line prefixed `> ` + a blank line + the user's words, up to 1000 characters, **stored into userText as-is** (no new fields, no cache touched).
- "select text" already exists: long-press -> select text -> system selection (`SelectionContainer`), and after selecting you can only copy.

This design connects "select text" with "quote", and grows "single quote" into "multiple passages + annotations", keeping the "plain text, no new fields, no cache changes" rule.

## Decisions

### D1 data model (core)

```kotlin
// inside QuoteMessage.kt
data class AnnotatedQuote(val text: String, val note: String = "")   // empty note = plain quote
data class Quotes(val from: From, val items: List<AnnotatedQuote>)
```

- All fragments come from the same message, `from` is shared (Vexia Zovex / You).
- The old type `Quote(from, text)` is kept only for old-format parsing compatibility; new writes always go through `Quotes` (single = `Quotes(from, [AnnotatedQuote(text)])`).

### D2 message format (numbered blocks, backward compatible)

```
> [Quoting your earlier reply]
> 1. Light rain tomorrow morning...
>    Note: which day does "tomorrow" mean here?
> 2. Bring an umbrella; clearing in the afternoon.
>    Note:
> 3. Gusts force 5; mind the laundry.

(free text added by the user)
```

Rules:

- The header is unchanged (reuses `From.header`; the model relies on it to know "quote + annotations follow").
- Each passage starts a line with `> N. ` followed by the quote; when the quote contains newlines, continuation lines still use the `> ` prefix (same as the current single-passage form).
- The annotation gets its own line `>    Note: ...`; **when the annotation is empty the whole line is omitted** (the example's passage 2 is blank -> no note line).
- After a trailing blank line comes the user's free text (same quote + words structure as today's `compose`).
- The total quote budget keeps `MAX_CHARS = 1000`, reusing the clip logic, truncated by accumulated length; a single passage's quote <= 500 characters, a single annotation <= 200 (tunable at implementation).

The exact markers (`1.`, `Note:`) are pinned by unit tests: `compose -> parse -> original object` round-trips. `parse` must also:

- accept the old single-passage format (no numbering -> treated as one quote without annotation);
- when splitting out the user's free text, strip the numbering and note lines too, so title/plain-text derivation stays clean.

### D3 state and sending (app)

- `ChatUi.quote`'s type changes from `Quote?` to `Quotes?` (the pending list), kept with the conversation draft (as today).
- Add / delete / edit annotation are three actions landing in `ChatSendOps` (extending today's `quote()` responsibility).
- On send, `QuoteMessage.compose(quotes, words)` joins them into one message stored in `Turn.userText`; the send paths for new tasks / interjections / replies are unchanged.
- Empty list and no input -> do not send (same as today's "quote but nothing said -> do not send").

### D4 selection entry (custom selection toolbar)

- In "select text" mode (`selecting == key`), provide the message with a `LocalTextToolbar` that adds a "quote and annotate" action to the system selection toolbar (keeping copy / select all).
- The action reads: the message's `from` and full `text` are already held by `MessageTarget`; the selected range comes from the toolbar state's `TextRange` -> slice to get the selected text -> `AnnotatedQuote(selected text, note = "")` appended to the list -> exit selection mode.
- **Entry (settled by spike)**: do not use a custom selection toolbar — Compose 1.7.6's `TextToolbar.showMenu` only gets a `Rect` and copy/paste callbacks, not the selected range. Instead: in "select text" mode, read `LocalSelectionRegistrar.current.subselections` + `Selection.toTextRange()` for the selected range, slice the selected text out of `MessageTarget.text`, float a "quote and annotate" button next to the selection, tap to append to the list and exit selection mode.

### D5 input-area UI

- Above the input box: the pending list (each item: fragment summary up to 2 lines + annotation input + ✕); below, free text is typed as usual.
- A single item with no annotation degrades visually to today's "one small strip" (blue left bar + ✕), no second UI set.
- The annotation input is single-line and scrolls when long; the list scrolls when there are many items.

### D6 non-goals / anti-goals

- Non-goals (v1): selecting passages across multiple messages; drag reordering; editing the quoted source text; quoting images / attachments; rich-text annotations.
- Anti-goals: no new storage fields, no touching history or prompt caches; no breaking display and parsing of single-quote text already stored in old conversations; no second quote UI running in parallel with the existing single quote.

## Relationship to the existing PR

#1436 (swipe-left whole-message quote) is **the same feature** as this one and gets no separate proposal: its swipe-left gesture is this feature's quick entry for "quote the whole message", and its code foundation (`MessageMenuHost` holding the `quote` callback, the `QuoteSwipe` gesture) is adopted directly as this feature's base. Implementation starts from #1436's branch (or folds its changes into this feature's branch); **#1436 is no longer merged separately** — it is finished and tested together with this feature as part of it.

## Left to the implementer

- The exact length limits for a single quote / annotation (initial values given above);
- The folding strategy when the list has too many items;
- After the D4 spike confirms it, the concrete implementation path of the selection toolbar and what lands in storage.
