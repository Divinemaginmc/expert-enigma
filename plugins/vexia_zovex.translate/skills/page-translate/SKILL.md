---
name: page-translate
description: Translate the foreign-language page currently open in the Vexia Zovex browser into the language the user wants (default English; Traditional Chinese, Japanese, Korean or any other language also work). Use when the user says "translate this page", "what does this page say, translate it", "translate to English", "translate to Traditional Chinese", "translate this passage". Also used to translate just a small selected piece of text.
---

# Page translation

The plugin `vexia_zovex.translate` is installed. The tool `plugin_vexia_zovex_translate_translate` (asks the user for a one-time nod on its first call in a task) does the chunking and translating; this skill only covers "read the page -> translate -> how to present it".

## 1. Read the page first

Try in order and stop at the first success:

1. **The user selected text** -> translate only that selection (pass just this piece in step 2; do not read the whole page).
2. `web_read_page` with `maxChars` set to `30000`: read the full body of the current tab. When the body exceeds 30,000 characters, continue with the returned `nextOffset`.
3. `web_read_page` unavailable (returns `background_read_unavailable` or `page_not_loaded`) -> fall back to `run_command` to pull the HTML and extract the body:
   ```
   curl -sL --max-time 30 "<page url>" | sed -e 's/<script[^>]*>.*<\/script>//g' -e 's/<[^>]*>/ /g' | tr -s ' \n' ' \n'
   ```
   Pages that need a login cannot be read this way - tell the user directly: "This page needs a login, I can't translate it in the conversation; please paste a passage."

Do not use the screenshot + look-at-image route: slow and inaccurate.

## 2. Translate

Decide the target language first - **whatever the user said wins; if they said nothing, English**:

- "translate this page" / "translate to English" -> `target: English`
- "translate to Traditional Chinese" / "use Taiwan wording" -> `target: 繁體中文`
- "translate to Japanese / Korean / German ..." -> pass the word exactly as they said it: `target: 日本語` / `한국어` / `德语` are all fine
- they want two at once ("give me a Chinese and an English copy") -> call twice on the same body, changing `target`

Do not translate the language name into English yourself before passing it; pass it as the user said it and the script normalizes on its own (Simplified/Traditional, Japanese/Korean/English all have aliases; other languages go to the model as-is). Only when the user mentioned no language and no default is configured does it fall back to English.

Call `plugin_vexia_zovex_translate_translate`:

- `text`: the page body, **passed whole and verbatim** (no need to split yourself; the plugin chunks at natural boundaries, one endpoint call per chunk).
- `target`: per the rules above; leave empty only when the user did not say (the script falls back to `VEXIA_ZOVEX_TRANSLATE_TARGET`, then to English).
- `source`: fill in when you can tell (`English`, `日本語`); leave empty otherwise.
- `style`: usually empty; `literal` when the user explicitly wants a literal translation, `polish` when they want it to read smoothly.

Call it once per task (twice when two languages were asked for). **Do not** split the body into many calls - chunking and rate limits are handled inside the plugin.

The response has two shapes:

- `mode: "translated"` -> use the `translation` field directly.
- `mode: "segments"` -> the user has not configured a translation endpoint. Then **translate it yourself**: reassemble each chunk's translation by `n`, keep terms and proper nouns consistent, and leave URLs, code and personal names from the original untouched. When done, append one sentence to the reply:
  "This pass was translated by the conversation's main model. To keep page text out of the conversation - faster and cheaper - just set the three environment variables described in `translate_setup`."

On errors, read `error`:

- `api_failed` -> relay the HTTP status and the server's own words from `message` **verbatim** (usually an expired key or wrong model name), then ask whether to reconfigure; do not retry the same error repeatedly.
- `too_long` -> the page is too long; page through with `web_read_page`'s `offset`, about 20,000 characters per pass, then continue reading the next page.
- `empty_text` -> the body was not read; go back to step 1.

## 3. How to present it

The user wants to **understand the page**, not receive a report. Default layout:

1. First line: a **one-sentence verdict** of what the page is about (judge from the first paragraph and the title; do not invent content the title does not have).
2. Then the translation, following the original's sections/paragraphs. **For long pages (body over 3,000 characters) do not paste the whole thing**: give "the first 3-5 paragraphs in full + a one-line summary of each following section", and end by asking "which section should I translate in full?"
3. Short pages (within 3,000 characters) may be pasted whole, keeping the original's subheadings and lists.
4. Terminology tables / data / dates: numbers, URLs, codes and product model numbers from the original stay **exactly as they are**.

**Do not**: say things like "I cannot access web pages" (try step 1 first); paste a large chunk of original text followed by the translation (the user wants English); add your own commentary inside the translation; summarize with boilerplate like "this article discusses ..." - just translate.

## 4. Handy follow-ups after translating

- User says "save it so I can look later" -> write the translation to a workspace file with `write_file` and give the file name in the reply.
- The same page gets translated repeatedly -> point out "this page was just translated" and hand over the previous result directly.
- User asks "how do I make it faster / keep it out of the conversation" -> call `plugin_vexia_zovex_translate_translate_setup` and read out the three environment variables from it.
- User asks "which languages can it translate" or "how do I change the default language" -> call `plugin_vexia_zovex_translate_translate_languages` and answer per what it says.
