# Choosing the language

There is no "language switch" in the plugin: **you say in the conversation which language to translate into**, and Vexia Zovex passes it as a parameter to `translate`.
So any language works, not just the ones in the list below.

## How to ask

| You want | You say | What Vexia Zovex passes |
|---|---|---|
| Default (English) | "Translate this page" | `target: English` |
| Traditional Chinese | "translate to Traditional Chinese" / "use Taiwan wording" | `target: 繁體中文` |
| English | "translate to English" | `target: English` |
| Japanese | "translate to Japanese" | `target: 日本語` |
| Korean | "translate this page to Korean" | `target: 한국어` |
| Any other language | "translate to German / French / Vietnamese / Arabic …" | `target: 德语` etc.; say it in English or in the language's own spelling |

## What "translate this page" defaults to

Default **English**. To change the default, create a variable in [Settings → Environment variables](minis://settings/environments):

| Variable | Effect | Example |
|---|---|---|
| `VEXIA_ZOVEX_TRANSLATE_TARGET` | Default target language | `繁體中文`, `English`, `日本語` |

Once set, "translate this page" uses that language; if you name a language explicitly in the conversation, that still wins.

## Two languages from the same page

Just ask: "translate it to Chinese first, then give me an English copy" - Vexia Zovex calls `translate` twice on the same page, both times with the same body text.

## What language the source is

You do not need to say. `translate` detects it; if you want to be sure, add "the original is Japanese" and Vexia Zovex passes it as `source`, which makes terms and proper nouns come back more accurately.

## Side-by-side bilingual

For the original and translation side by side, ask "give it to me side by side". Vexia Zovex lists each paragraph's original and translation as pairs instead of only the translation.
(The default is translation only - the point is to understand, not to practise translating.)
