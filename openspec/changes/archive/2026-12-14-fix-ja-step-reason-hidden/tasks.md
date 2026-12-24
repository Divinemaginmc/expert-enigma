## 1. Implementation

- [x] 1.1 `ChatViewModel.StepRow.shouldHideRawReason`: the discriminator becomes "contains kanji (U+4E00–U+9FA5) and contains no kana (U+3040–U+30FF)", with the comment updated to state that kana is the Japanese/Chinese discriminator
- [x] 1.2 `StepRowLanguageTest` gains scenarios: non-Chinese UI + Japanese reason (kanji+kana) → not hidden; non-Chinese UI + pure kanji no kana → still hidden; Chinese UI + Japanese reason → shown

## 2. Verification

- [x] 2.1 `./gradlew :app:testDebugUnitTest` all green (existing StepRowLanguageTest scenarios do not regress)
- [x] 2.2 `./gradlew :core:test :core:cliTest` unaffected (app-only change, run once as backstop)
- [x] 2.3 Evidence written to `evidence/evidence.md`: before/after behavior matrix of the discriminator, test output summary
