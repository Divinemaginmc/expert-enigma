## Why

v0.1.50's #765 (f010acab) added two mutually canceling things in one commit:

1. `SystemPrompt.languageDirective("ja")` instructs the model "すべての思考、進捗メモ、ツールの理由…は日本語で" — under a Japanese UI, step reasons are written in Japanese per instruction;
2. `ChatViewModel.StepRow.shouldHideRawReason` (app/src/main/java/com/wangzan101/vexia_zovex/chat/ui/ChatViewModel.kt:142), so that "when the model disobeys and writes Chinese under a non-Chinese UI it isn't jarring", hides the **entire** reason containing any U+4E00–9FA5 kanji and falls back to the localized action title.

The discriminator has only one signal — the kanji range — while **written Japanese contains kanji in almost every sentence** (検索、設定、連絡先…; only kana can tell Japanese from Chinese). The result: users of the Japanese UI almost never see the model's step explanations — the more obedient the model, the more completely the information is lost. Languages other than Japanese are unaffected (Korean hangul and Latin scripts are outside the kanji range; the Chinese UI always shows).

The step-reason display has two entry points, both going through `StepRow.text` (ChatViewModel.kt:135): the step row itself and the collapsed state's last-line summary (`:254`) — hiding eats both at once.

## What Changes

- `shouldHideRawReason`'s "looks Chinese" test tightens from "contains kanji" to "**contains kanji and contains no kana**" (hiragana U+3040–U+309F, katakana U+30A0–U+30FF): Japanese sentences necessarily mix in kana (particles/conjugations), so they are no longer misjudged.
- Behavior matrix (after the fix):

| UI language | reason language | before | after |
|---|---|---|---|
| ja | Japanese (obedient) | hidden ✗ | shown ✓ |
| en etc. non-Chinese | Chinese (disobedient) | hidden ✓ | hidden ✓ (original purpose kept) |
| en etc. non-Chinese | Japanese (disobedient) | hidden | shown (rare corner; showing loses less than discarding) |
| zh (simplified/traditional) | any | shown ✓ | shown ✓ (unchanged) |

- Residual limitation recorded honestly: pure-kanji no-kana Japanese strings (e.g. 「設定確認」) still cannot be distinguished from Chinese and stay hidden — such reasons are rare and the fallback title is itself localized.

## Capabilities

### New Capabilities

- `step-reason-language`: under a non-Chinese UI, a step reason is hidden and falls back to the localized title only when it "looks Chinese (contains kanji and no kana)"; text containing kana (Japanese) is no longer misjudged as Chinese.

### Modified Capabilities

(None — `StepRow`'s hidden-fallback is behavior newly introduced by #765 in v0.1.50, with no earlier existing spec.)
