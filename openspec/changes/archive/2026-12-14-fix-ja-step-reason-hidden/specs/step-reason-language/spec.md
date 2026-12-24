## ADDED Requirements

### Requirement: non-Chinese UIs hide only reasons that "look Chinese"

When the UI language is not Chinese, a model-written step reason (reason) is hidden in full and falls back to the localized action title only when judged to "look Chinese" — **contains CJK kanji (U+4E00–U+9FA5) and contains no kana (U+3040–U+30FF)**; text containing kana is treated as Japanese and shown as usual. When the UI language is Chinese (simplified/traditional), no reason is hidden.

#### Scenario: Japanese UI shows Japanese reasons

- **WHEN** the UI language is Japanese and a step's reason is 「検索ボタンをタップして連絡先を探す」 (contains both kanji and kana)
- **THEN** the step shows that reason in both the step row and the collapsed summary, without falling back to the localized title

#### Scenario: non-Chinese UI still hides Chinese reasons

- **WHEN** the UI language is English and a step's reason is 「点击搜索按钮查找联系人」 (contains kanji, no kana)
- **THEN** the step falls back to the localized action title (e.g. Tap · WeChat) and does not show the raw reason

#### Scenario: Chinese UI hides nothing

- **WHEN** the UI language is simplified or traditional Chinese and the reason is in any language
- **THEN** the raw reason is always shown (existing behavior unchanged)

#### Scenario: pure-kanji no-kana text still treated as Chinese

- **WHEN** the UI language is not Chinese and the reason is 「設定確認」 (has kanji, no kana, indistinguishable from Chinese)
- **THEN** the hidden fallback is kept (an honestly preserved residual limitation; such reasons are rare)
