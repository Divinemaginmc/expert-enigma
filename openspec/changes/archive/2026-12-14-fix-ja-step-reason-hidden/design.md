## Context

`StepRow.shouldHideRawReason` (app/src/main/java/com/wangzan101/vexia_zovex/chat/ui/ChatViewModel.kt) is a pure-function discriminator introduced by #765 (v0.1.50): non-Chinese UI + reason contains kanji → hide. Callers `StepRow.text` and the collapsed last-line summary both depend on it. The existing unit test `StepRowLanguageTest` (app/src/test/.../ui/StepRowLanguageTest.kt) covers scenarios like hiding Chinese under an en UI and not hiding under a zh UI via an injected `isChineseLocale` parameter.

## Goals / Non-Goals

- Goal: Japanese reasons written per instruction under a Japanese UI are no longer misjudged as Chinese and hidden; the original purpose of hiding Chinese-disobedient reasons under non-Chinese UIs stays intact.
- Non-Goal: no per-UI-language whitelists (e.g. allowing everything under a ja UI); no translation; no changes to `languageDirective` or the prompt side.

## Decisions

- **The discriminator tightens to "contains kanji and contains no kana"** (kana is one range `\u3040`–`\u30ff`, covering both hiragana and katakana), rather than special-casing by UI language:
  - kana is the only reliable character-level Japanese/Chinese discriminator, language-agnostic;
  - special-casing the ja UI to allow everything would also allow Japanese-disobedient reasons under an en UI, making the rule more convoluted while still not solving the real question "what language is this text".
- The residual limitation (pure-kanji no-kana Japanese strings still hidden) is accepted and recorded honestly in proposal/spec: character-level distinction is impossible, and the fallback title is itself localized, so the information loss is limited.
- Fix the implicit global dependency in the default parameter while at it? **No.** `isChineseLocale: Boolean = uiLocale().language == "zh"` depends on `UiText.source` (stubbed in unit tests); keep as-is for the smallest change surface.

## Risks / Trade-offs

- Under an en UI the model disobeys and writes Japanese (previously hidden, now shown): showing a foreign language loses less information than discarding the model's explanation, and this scenario is far rarer than the ja UI's main path.
- A Chinese reason quoting a single kana character (e.g. a 「ナ」 dropped into a Chinese sentence) would be judged Japanese and shown: natural Chinese text contains no kana, theoretical only.

## Migration Plan

No state migration; behavior takes effect with the next release. Already-displayed historical steps are unaffected (display is computed at read time).
