# Page translation: configuring the endpoint

The plugin itself carries no keys. Translation goes through **your own OpenAI-compatible endpoint**, via three environment variables:

| Variable | Required | Purpose | Example |
|---|---|---|---|
| `VEXIA_ZOVEX_TRANSLATE_BASE` | yes | Full chat/completions URL | `https://ark.cn-beijing.volces.com/api/v3/chat/completions` |
| `VEXIA_ZOVEX_TRANSLATE_KEY` | yes | API key for that service | `ark-xxxx` |
| `VEXIA_ZOVEX_TRANSLATE_MODEL` | yes | Model name (must be callable at the URL above) | `doubao-seed-2-0-mini-260428` |

## Setting it up in Vexia Zovex

1. Open Settings → Environment variables.
2. Create the three variables above, pasting the values verbatim.
3. After creating them, **restart Vexia Zovex once** so the app process picks up the new environment.
4. Back in the browser, open a foreign-language page and tell Vexia Zovex "translate this page" - it calls `translate` first to check the channel, then does the work.

## Works without configuration too

When `translate` finds `VEXIA_ZOVEX_TRANSLATE_BASE` empty it does not error; it splits the text into numbered chunks at natural boundaries and returns them with `mode: segments`, for Vexia Zovex to translate itself with whatever main model the conversation is using. Only three things differ:

- it uses the model you already chat with, so **the page text goes through the conversation** (the same provider as your everyday chats);
- long pages are slower;
- quality depends on the current main model.

If you do not want the text leaving your chosen channel, configure the three variables.

## Common services

| Service | BASE | MODEL |
|---|---|---|
| Volcano Ark | `https://ark.cn-beijing.volces.com/api/v3/chat/completions` | `doubao-seed-2-0-mini-260428` |
| DeepSeek | `https://api.deepseek.com/chat/completions` | `deepseek-chat` |
| Tongyi Qianwen (compatible mode) | `https://dashscope.aliyuncs.com/compatible-mode/v1/chat/completions` | `qwen-plus` |
| Zhipu | `https://open.bigmodel.cn/api/paas/v4/chat/completions` | `glm-4-flash` |
| Local Ollama | `http://127.0.0.1:11434/v1/chat/completions` | `qwen2.5` |

## Reading the errors

The `error` field in `translate`'s response:

- `api_failed` + `message` carries the HTTP status and the server's own words - usually a bad key, wrong model name or empty balance;
- `too_long` - more than 40 chunks at once; page through with `web_read_page`'s `offset` and translate in two passes;
- `empty_text` - the body text never arrived;
- `mode: segments` - see "works without configuration too" above.

## Privacy

Once the variables are set, **the characters being translated** on the page are sent to the endpoint you named. The full page body never enters Vexia Zovex's conversation history, nor Vexia Zovex's main model.
