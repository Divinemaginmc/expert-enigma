# English conversion — final report

Branch: `arena/4532c632-expert-enigma` (pushed). Base: `463161f` (values-zh source).

## Status

| Bucket | Files with CJK | Chars | State |
|---|---:|---:|---|
| companions | 0 | 0 | **done** (desk UI English-only, tests updated) |
| plugins | 5 | 140 | **done** — remainder is functional language data |
| tools | 2 | 512 | **done** — remainder is functional multilingual maps |
| eval | 90 | 1,219 | instructions done — remainder is fixture data (see carve-outs) |
| openspec | 9 | 3,322 | **done** — remainder: 4 evidence files (3,253) + feature example strings (ja-step-reason JP/CN samples, workspace-ref `报告.png`) |
| docs | 213 | 430,798 | not started (biggest: `architecture.md` 39,675, `capabilities.md` 33,064, `ui.md` 23,293) |
| core | 1,383 | 404,924 | resource-mirroring literals done; remaining = comments/KDoc + test literals |
| app | 1,835 | 449,565 | same as core |
| **total** | **3,539** | **1,290,486** | ≈27 % of the original 1.77 M chars converted |

Commits (all pushed): `53c3ba3` phase 1 → `949fa30` deep rename → `4a60995` phase-2 literals → `3809dee` map-damage repair → `453d309` desk English + de-glue repair → `a2c847a` plugins → `9d2bfa1` eval → `5f373bc` this report → `1a089a33` openspec active changes (screen-map, annotated-quote) → openspec archive (66 docs).

## What was completed this session

1. **Map-pass damage repair** (`3809dee`): the zh→en resource map contained 14 pairs with unescaped English quotes; `""`→`" "` and `、`→`", "` had broken Kotlin string literals and empty-string semantics (321 candidate lines). Replayed the map from `949fa30` excluding all 14 danger pairs and re-applied the `ChineseTexts`→`EnglishTexts` migration (2,457 files rewritten).
2. **De-glue damage repair** (`453d309`): the rename-time `VexiaZovex`→`Vexia Zovex` prose pass had overreached into code identifiers. Restored `VexiaZovex` next to `- . / _ =` — this fixed real breakage: HTTP session headers (`X-VexiaZovex-Desk` was silently dropped by clients, all desk tests returned 403), Android theme references (`Theme.VexiaZovex`), Kotlin enum refs (`QuoteMessage.From.VexiaZovex`), cert subjects (`CN=VexiaZovex`), sandbox paths (`Download/VexiaZovex`), APK artifact names (`VexiaZovex-vX.apk`), tailscale headers — and restored upstream `wangzan101/Mika` URLs. 209 files / 685 replacements. Desk tests went 0/12 → 12/12.
3. **Companions** (0 CJK): desk UI string table collapsed to English-only (193 pairs), language selector removed, all browser/unit assertions translated to the English strings, language-override tests deleted with the feature, CLI/onboarding/feishu comments and fixtures translated.
4. **Plugins** (functional remainder only): both manifests, 5 SKILL.md files, setup/language docs, example READMEs, `build.py`/`test_build.py`, all shell scripts and `persona.conf` translated; default translation target changed to English.
5. **Eval**: all 143 task goals/variants/notes + `README.md` translated; JSON structure re-validated (ids, partitions, write markers, `{run}` placeholders, check shapes).

## Verification

Green in this sandbox: plugins (24), i18n unittest, `build_catalog --check` (75 presets), sandbox/release/pull_logs/voice-models/mcp suites, companions main suite (118) + desk (12) + feishu connector (60), `py_compile`, `sh -n`, `node --check`, eval JSON invariants.

Cannot run here (no Java/Android SDK/Go): Gradle unit/instrumented tests, `core` `TaskSetTest`, `tools/check.sh` end-to-end. Feishu tests need optional deps (`lark_oapi`, `requests`, `qrcode`) — 4 errors are import-only, pre-existing.

## Carve-outs — non-English data deliberately kept (functional)

- **Eval fixtures**: markers `Vexia Zovex评测-{run}…` (quoted in goals, matched by `screen_has`/`web_has`), quoted real-world content for Chinese third-party apps (search terms, account/shop names, addresses, menu labels), `answer_regex`/`answers` oracles, miniapp notice fixtures that mirror real Chinese app UI, captured run-evidence logs (`*.jsonl`/`evidence/`).
- **Multilingual maps**: `tools/mcp/build_catalog.py` presets + `assets/mcp/catalog.json` (75 presets, 10 languages), `tools/i18n/test_translations.py` fixtures, `tools/brand/readme_buttons.py` punctuation set, `translate.sh` language-alias table + per-target-language notes, `scan.sh` CJK detection patterns, language names in translate target/source examples.
- **Language-feature code**: `ArabicScriptOcr` + test, `UyghurSpeechText`, `CtcScript` + tests, `SelfCheckText`, `ReplyLanguage`, `JustifiedText`/`NumberText`, `VolcVoices`, `OnDeviceSttAdapter` lang handling, `CallMsg.zh`, `AppLanguage` enum + `LocaleManager`, `values-night/`.
- **Official license full-texts** and the MIT/Apache/BSD/protobuf/FunASR EN blocks in `licenses/THIRD_PARTY_NOTICES.md`.
- **`app/lint-baseline.xml`** inert `values-*` entries (left by decision).
- Kept as brand/upstream: `@VexiaZovex_Bot`, password `VexiaZovex_2024`, eval marker style, `rootProject.name = "Vexia Zovex"`, lowercase `vexia_zovex` CLI in docs.

## Decisions pending your review

1. **`.vexia_zovexapp` interop break** — the rename engine mapped the file extension `.mikaapp` → `.vexia_zovexapp` in `AndroidManifest` `pathPattern`s; anything outside this repo still producing `.mikaapp` files will no longer match.
2. **CN of the release/signing certificate** — comments/tests now say `CN=VexiaZovex`; the physical keystore's actual CN was not verifiable here (`tools/release` compares against its own fixture).
3. **Eval answer oracles stay Chinese** — `answer_regex` patterns like `最高…最低` and `answers` maps were left as-is; if goals are English, the model's English answers may fail those checks on a real run. Needs a real-device eval pass to re-judge.
4. **`i18n` checks in `tools/check.sh`** — you accepted that the i18n/translation checks are broken by the English-only conversion (they are excluded from `core`'s `repoTestClasses`); nothing reintroduces them.
5. **Feishu example plugin** and mock-site labels inside eval tasks remain Chinese where they mirror real products (Feishu is a Chinese product; mock sites ship Chinese UI).
6. **Half-translated garble in app/core** — some lines are English fragments mixed with Chinese (the map fired inside longer sentences). They compile but need line-by-line cleanup; a fullwidth-punctuation sweep (`、`/`：` outside strings) is also still due, because the han-only scan misses punctuation-only damage.

## What remains and how to continue

Order of attack (smallest / most visible first):

1. ~~**openspec**~~ **done** (66 archive `.md` + 6 active-change docs translated; evidence files kept verbatim).
2. **docs** (213 files / 431 K): start with the top three (`architecture.md`, `capabilities.md`, `ui.md`), then the rest; `.en.md` consolidation already happened in phase 1.
3. **app/core comments** (~854 K): Chinese KDoc/comments — safe to translate in place; after each batch run the punctuation-aware sweep and the i18n unittest as a smoke check.
4. **Final sweep**: repo-wide scan with `[\u4e00-\u9fff]` **plus** fullwidth punctuation outside strings/comments; re-run the whole verification battery; re-check the mika baseline (49 files/122 hits, all upstream) has not regressed; commit and push.

Rebuild helpers: CJK inventory = Python `re` over UTF-8 (skip binaries); `/tmp/z2e.json` is volatile and its 14 danger pairs must never be re-applied.
