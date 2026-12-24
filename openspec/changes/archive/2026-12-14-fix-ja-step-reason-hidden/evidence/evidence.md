# fix-ja-step-reason-hidden evidence

Date: 2026-11-21 · Branch: `fix/ja-step-reason-hidden` (based on main 7101e997, v0.1.50)

## Defect localization (code reading + character-range facts)

- Introducing commit: f010acab (#765, released in v0.1.50).
- The original `shouldHideRawReason` in `ChatViewModel.kt`: under a non-Chinese UI, `reason.any { it in '\u4e00'..'\u9fa5' }` → hide.
- `languageDirective("ja")` (introduced in the same commit) requires the model to write all reasons in Japanese; written Japanese necessarily mixes kanji (検索/設定/連絡先…, all inside U+4E00–9FA5), and kana (U+3040–30FF) is the only reliable character-level Japanese/Chinese discriminator.
- Conclusion: under a Japanese UI the model's instructed reasons are almost always hidden, and `StepRow.text` (both entry points: the step row and the collapsed summary) degenerates to the localized title.

## Behavior matrix (before → after)

| UI | reason | before | after |
|---|---|---|---|
| ja | Japanese (kanji+kana) | hidden | shown |
| en etc. non-Chinese | Chinese | hidden | hidden (unchanged) |
| en etc. non-Chinese | Japanese | hidden | shown (rare disobedient scenario, showing loses less) |
| zh simplified/traditional | any | shown | shown (unchanged) |
| non-Chinese | pure kanji no kana (設定確認) | hidden | hidden (cannot be distinguished from Chinese, honestly kept) |

## Test verification

Added/modified: `app/src/test/java/com/wangzan101/vexia_zovex/ui/StepRowLanguageTest.kt`
- `testShouldKeepJapaneseReasonInNonChineseLocale`: under a non-Chinese UI, 「検索ボタンをタップして連絡先を探す」「「微信」アプリを開く」 are not hidden; Japanese under a Chinese UI shows as usual.
- `testShouldHideKanjiOnlyReasonInNonChineseLocale`: 「設定確認」 stays hidden (residual limitation).
- `testStepRowTextShowsJapaneseReasonUnderJapaneseUi`: with ui_locale=ja, `StepRow.text` returns the Japanese reason directly (end-to-end assertion).

**Counterfactual verification** (guarding against vacuous tests): temporarily flipping the discriminator back to the old `reason.any { it in '\u4e00'..'\u9fa5' }` made
`StepRowLanguageTest > testShouldKeepJapaneseReasonInNonChineseLocale FAILED` and
`StepRowLanguageTest > testStepRowTextShowsJapaneseReasonUnderJapaneseUi FAILED` (BUILD FAILED in 8s);
restoring the fixed version turned the same cases green (BUILD SUCCESSFUL in 6s). The temporary change was swapped in and out via exact string replacement, not `git checkout`, and a post-hoc `git diff` review showed only the official change (4 lines of implementation + 34 lines of tests).

## Full local tests

- `./gradlew :core:test :core:cliTest :app:testDebugUnitTest` → BUILD SUCCESSFUL (5m; cli 89 tests OK)
- `python3 -m unittest discover -s tools/i18n` → 12 tests OK
- `python3 tools/i18n/translations.py check` → 3699 resources across 12 UI languages passed
- relayTest (Go) not run locally: the change only touches app-side display discrimination, no core/relay code; rechecked via CI.

## Not done (honestly)

- No on-device walkthrough: it needs an end-to-end task with a Japanese UI and a real model outputting reasons in Japanese — expensive and dependent on model behavior; the discrimination logic is covered by unit tests with an injected ui_locale stub (including the counterfactual).
