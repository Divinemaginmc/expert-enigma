# Vexia Zovex full review: architecture, cleanup, and patch-style implementations (2026-12-14)

Based on commit `6d5885c9a` (0.1.61). This document is a working brief for the people and agents who pick up the work later: every item has an id, a location, evidence, a fix, a risk, and a confidence, and can be claimed individually by id.

## 0. How to use this document

### Scope and three hard constraints

This round is optimization only; three constraints run through every item:

- **No new features.**
- **No page UI changes**: the appearance and interaction of Compose pages stay as they are. Business logic mixed into page files, duplicated state, and unused Composables can be changed.
- **No external behavior changes**: tool names and arguments, CLI commands, the MCP protocol, the relay protocol, the readability of on-disk data formats, and the scope of what is blocked or allowed all stay the same.

Some items are high-value but touch the third constraint; they're marked "touches external behavior" and placed in batch four, needing the maintainer's sign-off first — don't act on them alone.

### Method and confidence

The repository is roughly 300,000 lines of production code, reviewed read-only in eight areas (core main loop, models and providers, capability layer and device adaptation, app trunk, voice and calls, channels and MCP, learning and mini apps, repository-wide cross-cutting scan). No builds or tests were run, and nothing was tried on a device.

"Nobody calls it" conclusions come from whole-word searches across app, core's main / test / androidTest, manifests, resource xml, companions, and tools, without compile verification. Grep once more before deleting, and run the matching section of `tools/check.sh` afterwards.

Each item's "confidence": high = the evidence is conclusive; medium = the current state is conclusive but the fix or its blast radius is uncertain; low = a lead only. "Re-checked" means independently verified again during consolidation. Anything marked "unverified" must be clarified before acting.

### Path abbreviations

- `A/` = `app/src/main/java/com/wangzan101/vexia_zovex/`
- `C/` = `core/src/main/kotlin/com/wangzan101/vexia_zovex/core/`

Line numbers are as of `6d5885c9a` and will drift; find by symbol name.

### Project rules to follow while working

- Fix a class of problem, never patch a single case. Each item's "same cause" lists other paths with the same cause that must be covered together; tests pin the general rule, not just the case in the report.
- In reports state: what the root cause is, and which other paths this change also covered.
- Don't casually add defensive code, validations, or fallbacks.
- Brand adaptation goes only through the device profile `C/device/DeviceProfile.kt`, with unrecognized models falling back to generic AOSP behavior.
- Component full names registered in the manifest must not change; the small packages `a11y/`, `assist/`, `sandbox/`, `shell/`, and `setup/` are entry points kept for that reason, not leftovers.
- No file line caps; split only when responsibilities are genuinely mixed.

### Relationship to the 12-07 analysis

[`2026-12-07-project-optimization-analysis.md`](2026-12-07-project-optimization-analysis.md) focuses on feature gaps (release artifacts, model failure paths, device adaptation, diagnosability), while this one focuses on architecture, cleanup, and patch-style implementations; the two complement each other. The two items named there but still unhandled (`CircuitBreaker`, the wrap-up verification path) have been folded into CLEAN-2 and CLEAN-6 here.

## Progress (updated 2026-12-14)

Batches one and two (including 2-E and 2-F) are done, committed on main. The item bodies below are kept as-is as a record; when claiming work, follow this section, and don't redo what's finished.

### Done

| Item | Commit | Notes |
|---|---|---|
| BUG-1, ARCH-10 | `0d1fd3b43` | Preference-ciphertext registration supports the "JSON map" shape, registering image/video keys; `BackupPrefs.encryptedKeys` became the single registry, with `PlainData` and `ENCRYPTED_FILES` derived from it; tests check "every preference key written with a cipher is registered" and that the two backup xml files agree; the writerless web_fetch registration was deleted. The system backup xml isn't generated from the registry — only a consistency test was added |
| BUG-2, ARCH-11, CLEAN-8 | `a4c1e0d2c` | Guard codes collapsed into the `GuardCode` enum (wire values unchanged), `StopRules.guard` exhaustively matched; `same_state` and `state_cycle` now get the line "keeps returning to the same few screens"; `repeating_action` and its surroundings (including the always-empty `beforeAction` and the stop-on-guard-hint) deleted; three State names used for steer coordination collapsed into constants |
| CLEAN-3 | `a4c1e0d2c` | The whole per-task token budget chain deleted; `TaskStarted.tokenBudget` kept for reading old records, the proactive capability's daily budget untouched |
| PATCH-1 | `a4c1e0d2c` | Numeric keypads recognized structurally only, see "behavior changes" below |
| PATCH-2 | `a4c1e0d2c` | Replay now decided by `RunSpec.replay`, disabled via `EvalHooks.skipReplay` when evals force the web channel; 7 eval tasks that only mentioned "use the web" in their goal got a `channel` |
| PATCH-11 | `33a8e1887`, `9ffad9b93` | Three sites moved to `DeviceProfiles`; guarded by `RepoRulesTest.vendorBuildFieldsOnlyReadThroughDeviceProfiles`; device profiles pre-read in the background at startup |
| PATCH-12 | `ddc483130` | `core/run/ChannelPairing.kt`; four channels' runtimes lost unused imports along the way |
| CLEAN-4 | `5ee2db017` | `ShellTransport` deleted outright, the engine collapsed to the one path actually taken |
| CLEAN-6 | `43b43b39d`, `a4c1e0d2c`, `9f5c17a69` | `ComponentLib.kt` untouched (pending) |
| CLEAN-7, ARCH-33 | `f0c77909a`, `9ffad9b93` | `persona` untouched (pending); only the "restore" side of animation-off survives |
| CLEAN-9 | `c34b3ab83` | |
| CLEAN-10 | `251f2cd0a` | `voice-input.md` updated to match reality |
| CLEAN-11 | `f1ea06113` | |
| CLEAN-12 | `9f5c17a69` | |
| CLEAN-13 | `43b43b39d`, `064160edf`, `5e2e07b0b` | Not deleted: `MemoryRuntime.wipeAll` (used by the eval runner), the `pass` in `ToolDispatcher.execute` (credential only obtainable at the execution entry), `MiniAppIndex.render`'s `bound` (needs a ContextBuilder change too), `CallAudioPreflight` (pending) |
| CLEAN-14 | `064160edf` | Deleted 29 keys (23 from the list plus 6 that died with the code) and 39 empty files |
| CLEAN-15 | last commit | Lint baseline 379 → 333 entries |
| CLEAN-16 | `ea1aa5383` | The GitHub noreply address kept |
| CLEAN-18 (stale references, plugin examples, attribution) | `ea1aa5383` | Whether one-off docs and plans stay is pending; the comments under calls/ carrying upstream version numbers are porting provenance and stay |
| CLEAN-19 | `ea1aa5383` | 14 moved to `openspec/changes/archive/2026-12-14-*`; `feat-screen-map` left in place |
| PATCH-13 | `153d0d920` | Clients recognize only the terminal and needs-a-human sets, everything else counting as in progress; `RemoteCliContractTest` pins the full `RemoteStatus` set and checks the CLI and Feishu; the CLI's api_version check collapsed into `speaks_api`, and `pyproject.toml`'s version reads `vexia_zovex_cli.VERSION` |
| PATCH-14 | `2018d878a`, `ee14c5e13` | `build_catalog.py --check` is in CI; `build_logos.py --check` needs the network for unpkg, so it wasn't added |
| ARCH-26 | `f47bf35b2` | The HTTP client goes through `mcpHandshake`, the version constant in `McpProtocol.kt`; phone tools moved into `core/remote` (`DeviceTools` and kin, `RemoteTool`, `RemoteToolError`), remote going through the `ProtocolEndpoint` interface, guarded by `PackageDependencyTest.remoteDoesNotKnowMcp` |
| ARCH-31 | `6984eb60e` | Reader-less fields dropped from the export contract, format→backend now one table in `ExportProcessor`; `ExportWarning.Code` enum, `ExportLabels.line/time` shared in core |
| ARCH-9 | `f339b09a7` | `RunRecordStore`, held once by VexiaZovexApp, the static `dirStates` becoming an instance field |
| ARCH-13 | `ce1ae6c3f` | `media/ChatMedia`, `chat/ChatAssembly`, `StartupChores` (as a list, each still launching on its own) |
| CLEAN-22 | `50b7c66aa`, `efb32047d` | Device info through `DeviceIdentity` / `DeviceProfiles.identity`; finding a task by conversation via `TaskCenterState.run`; the three pocket Java files converted to Kotlin; download file names keeping only `WebDownloads.cleanName`; `SystemPackages.SYSTEM_UI`. Merging `ON_PHONE_NOTE` touches external copy, so not done |
| PATCH-17 | `e4636e499` | Wrap-up now waits on the run flow (still via `hasActiveRuns`); `AutomaticUpdates`' downloader has no state flow, so polling stays |
| ARCH-29 | `1c6fbdf3d` | Copy moved into cap, main UI opened by component name, accessibility events subscribed and dispatched, the sandbox no longer knowing chat types; guarded by `PackageDependencyTest.appCapabilitiesDoNotKnowFeatures` |
| ARCH-32 | `525c535a1` | `core/model/Pcm16.kt`: WAV headers, decoding, volume (scale as a parameter); resampling and sentence splitting differ algorithmically, so they're only moved, not merged |
| CLEAN-20 | `dccfb881a` | Every `Log.w/e` swapped for `VexiaZovexLog`, guarded by `diag/LogRuleTest` |

### Behavior changes (the maintainer should know)

- **PATCH-1 numeric keypads**: the exemption is "a complete ten-key pad + a number being edited above it + not on a payment page + no other irreversible control on screen". "A number being edited" includes not just a focused or editable field but "a self-drawn box showing a number", because the real-device data in the original PR #256 had a price field that was neither editable nor focused. To tighten it, delete `name.any(isDigit)` in `NumericKeypadEditing.editingNumber`.
- **PATCH-2 replay**: real users saying "use the web…" now also match learned routes first.
- **BUG-2 new copy**: `task_fail_guard_circling` — "keeps returning to the same few screens without progress", present in all 13 languages; `GuardWhy.Other` and its copy deleted.

- **Download file names** (CLEAN-22): the browser's download-name cap drops from 100 to 80 characters and strips invisible characters; the agent's download names replace `:*?"<>|` with underscores.
- **WAV decoding** (ARCH-32): a corrupt file with a huge chunk length now returns null instead of throwing an out-of-bounds exception.
- **Startup cleanup** (ARCH-13): cleanup that used to launch late in onCreate now launches together with the first block, starting slightly earlier.

### Found during the work (not acted on)

- `ActionOutcome.before` (and the same-named fields on `Refused`, `Ran`, `Cancelled`, the `before` parameter of `Refusals.content`, and `BatchRunner`'s and `AgentLoop`'s checks of it) are always empty after `beforeAction` went away, leaving `val before = emptyList<GuardVerdict>()` in `ActionExecutor.aimed`.
- Nobody in production passes true for the `autonomous` parameter of `ConfirmDecision`, `ActionExecutor`, or `AgentLoop`.
- Used only by tests: `ProactiveBudget.limitOf`, `RealtimeSelectionController.callFollows`, `WebLogin.logout(host)` (androidTest only).
- Production only uses defaults for: `TaskTools(sandboxBudgetMs)`, the `limits` of `DeviceWorkspaceImports` / `AndroidDeviceFiles`, `AndroidSandbox`'s `workspaceMax`, `VoiceCatalogStore.markVerification`'s `scope` (which affects the on-disk format).
- `AnimationHold`'s restore side and `releaseAnimations` only matter for phones that had animations turned off by the previous version; deletable after one version.
- `feature_flags.xml` and `web_search.xml` hold Keystore ciphertext but aren't excluded from system backup, so undecryptable ciphertext rides along into cloud backups and device transfers; both files also hold ordinary settings, so they can't be excluded wholesale.
- `CallSettings`' `volc_credentials_v1` now has only the old-data read path, kept registered for backup per CLEAN-23.
- The about page's `licenses_note_calls` (13 languages) still says "realtime voice runs through Volcano Engine"; it's UI text, unchanged this round.
- `persona` / `setPersona` in `app/.../chat/ConversationStore.kt` are noted as "no longer used" in `docs/dev/persona.md`, unverified.
- `docs/dev/roadmap.md:58`'s "web tasks don't enter experience replay" no longer matches reality after PATCH-2.

- Other "stateful yet polling" cases: `task/RunPhoneStage.kt`'s `while (otherRunHasDisplay) delay(...)` and `selfcheck/AndroidSelfCheck.kt`'s `taskBusy()`.
- Two more file-name sanitizers: `cap/sandbox/Attachments.safeName` and `channel/ChannelImages.safeName`.
- `AndroidSandbox.workspaceEnv`, `NotificationData`, and `ScreenAccessibility`'s access-list filtering fetch business objects via `(applicationContext as VexiaZovexApp)`, which no package-level rule can catch; they should be injected at the assembly layer.
- `CallRecorder`'s third resampler and `TtsModel.finalizeStreamingWavHeader`'s own chunk-search loop weren't folded into `Pcm16` (different algorithms or stop conditions).
- The gateway console applies `statusClass` to conversation turns too, and turn states (succeeded, unverified) aren't in the mapping, so they never get a color.
- `ExportLabels`' `answer` and `screens` are unread; deleting them means deleting strings in 13 languages too.
- `cap/phonedata/DeviceData.kt`'s model-name composition differs from `DeviceIdentity.modelName`; it's tool output, so untouched.

### On-device regression (2026-12-15, Honor Android 14, Vexia Zovex Dev)

- 34 on-device test classes relevant to these three batches were picked (tasks, muting, confirmation, takeover, reports and timelines, export, switches, self-check, accessibility, sandbox, read-aloud, conversation page, small window, browser, backup dialogs, pairing page, channel image intake); 12 of 187 failed. Running the same groups on `70e20870f` before the changes failed the same 12 for the same reasons, all pre-existing: `TaskServiceTest`'s `scheduledPartialOutcomeKeepsOneShotPlan` and `stopLeavesASummaryAsTheAnswer`, `CancelLeakDeviceTest.quickCancelLeavesNoDisplay`, `TakeoverTest.handOverMovesToMainAndBack`, three in `TaskReportScreenTest`, `RunTimelineDeviceTest.opensFromTaskCard`, four in `ChatScreenDeviceTest`.
- One real task was run by hand: cold start, phone assistant handoff, opening settings on the secondary screen, stopping to ask a question, stopping, and the run-progress page all worked.
- An experience problem noticed (not changed this round): while a task is "waiting for your answer", words sent from the dialog get dispatched by the front desk as a new task while the original task still waits for its answer.

### Not done yet

Batches three and four (section 6) and the pending items in section 7 are untouched.

## 1. Overall judgment

The foundation is cleaner than 2,300+ commits' worth of volume would suggest; these areas need no investment:

- The single execution entry holds: `ActionPass()` is constructed only at `C/action/ActionExecutor.kt:69` across the repository.
- The trunk (agent, run, tool, action, safety, etc.) has no hard-coded brand names, package names, or model names; the only tool-name-based judgment is one site, `C/eval/RunFacts.kt:86`.
- The conversation protocol adapters (`OpenAiCompatModel`, `AnthropicModel`, `GeminiModel`, `ResponsesModel`) have no special cases keyed on model or provider name; all differences go through `Capabilities`, `ListedModel`, and presets.
- The remote half is well contained: LAN, USB, and relay all enter the same `RemoteEndpoints.handle`, and HTTP and MCP share `RemoteTaskService` and `PhoneTools`.
- Speech recognition and read-aloud both go through `VoiceAdapterRegistry`, with no copy-paste between vendor adapters; only 3 WebSockets exist.
- The user browser reuses `cap/web`'s `WebTab`, `WebSites`, and `PageScript`, with no duplicate WebView wrapper.
- Screen reads and phone actions have no special cases for individual app package names.
- Atomic writes are unified in `C/workspace/AtomicFiles.kt`.
- Of 5,058 string keys only 23 are unused; drawables, assets, and xml have no orphans; TODO, FIXME, and commented-out code blocks in production code are all 0; all 35 dependencies have imports.
- No real keys; `*.jks`, `local.properties`, `.env`, and the root `build/` are untracked.
- Built-in knowledge (apps, sites) has no brand-exclusive content or hard-coded coordinates.

Debt clusters in three categories:

1. **Dual paths left unclosed after big changes**: the provider table layered over the old registry, legacy voice configuration running parallel to the voice catalog, single-task model alongside parallel tasks, two generations of channel implementations.
2. **Logic and tests left behind after features were retired**: proactive learning's management operations, wrap-up verification, per-task token budgets, transport selection, hard-coded switches.
3. **Word lists and special cases stacked by language or by individual case**: irreversibility judgment, memory intent, sensitive words, notification splitting, settings page copy, capability guessing by model name.

## 2. Defects that are wrong right now (BUG)

These two aren't cleanup; fix them first.

### BUG-1 Image and video service keys can't be decrypted after a backup and device transfer

- **Location**: `A/backup/BackupPrefs.kt:42-80`; `A/settings/MediaServiceKeys.kt:15-39`; `A/settings/ImageModelSettings.kt:174`; `A/settings/VideoSettings.kt:129`.
- **Evidence** (re-checked): `image_service_keys` and `video_service_keys` live in `feature_flags.xml` with values being JSON of "service id → Keystore ciphertext". `BackupPrefs.encryptedKeys` registers only two voice keys for `feature_flags.xml`, so these two go into the backup package as ciphertext and can't be decrypted after a device transfer. `BackupAliasRegistryTest` only checks whether aliases are registered, and the alias these two use, `vexia_zovex-provider-keys`, is registered because provider-keys.json registered it, so the test passes.
- **Root cause**: encrypted prefs keys rely on manual registration, and the test checks aliases rather than keys.
- **Fix**: let storage declare "which prefs key is ciphertext, in what shape (whole value, or each value of a JSON map)", and derive backup registration from those declarations; change the test to check "every prefs key written with a cipher is registered". The current registry only supports whole values (`Exact`, `Prefix`), so a "JSON map" shape is needed.
- **Same cause**: `BackupPrefs.kt:51-53`'s `web_fetch.xml` / `vexia_zovex-web-fetch-key` has no writer left in main code — a stale registration, delete it too. This and ARCH-10 are two halves of one thing and can be done together.
- **Risk**: medium, changes post-restore results (in the fixing direction). **Confidence**: high.

### BUG-2 Two guard stops fall through to "other" with no copy

- **Location**: `C/agent/StopRules.kt:48-58`; `C/safety/guard/OperationGuards.kt:203,211`.
- **Evidence** (re-checked): guards actually emit `no_progress`, `same_state`, `state_cycle`, `no_new_state`, `read_loop`, `too_many_failures`, `sandbox_loop`. `StopRules.guard`'s `when` has no `same_state` or `state_cycle` branch (nor `no_new_state`), falling through to `GuardWhy.Other`.
- **Root cause**: guard codes are bare strings, each producer and mapper writing its own, see ARCH-11.
- **Fix**: with ARCH-11, turn guard codes into an enum with wire names so the `when` becomes exhaustive.
- **Risk**: small, changes the copy for these failure kinds. **Confidence**: high.

## 3. Architecture and design (ARCH)

### ARCH-1 The provider table isn't the only source: "which vendor is this address" has 6 matchers

- **Location**: `A/settings/ProviderPresets.kt:38`, `A/settings/ProviderKeySites.kt:10`, `C/model/VendorVideos.kt:44,105,172,222`, `A/voice/model/VoiceVendors.kt:232-282`, `C/model/ModelFacts.kt:36`, `A/settings/AllowanceRoute.kt:23`, `C/model/usage/DeepSeekPricing.kt:26`.
- **Evidence**:
  - MiniMax's host list is 4 entries in video (`VendorVideos.kt:105`) and 3 in voice (`VoiceVendors.kt:265`).
  - Key-request URLs exist twice with different content: `Vendor.keyUrl` and `ProviderKeySites.byHost` (Bailian, Zhipu, Volcano, and Gemini all disagree), and `A/settings/ui/models/ModelsVendorForm.kt:128` reads both.
  - DeepSeek's `/v1` alias is special-cased only at `AllowanceRoute.kt:23`.
  - "Is this official OpenAI" via `host == "api.openai.com"` is written in 5 places: `C/model/ResponsesModel.kt:155`, `A/settings/ProviderTypes.kt:139`, `C/model/OpenAiVideos.kt:49`, `C/model/OpenAiSpeechModel.kt:110,157`.
- **Root cause**: the provider table added in `7e2a24a35` is a "kinship layer" laid over the older registries; the data never moved house.
- **Fix**: each vendor declares its official addresses once (including aliases and plan addresses), and everything else fetches attributes through `Vendors.of(provider)` (keyUrl, balance, pricing, video, voice). `ProviderKeySites` folds into the table. "Is this the vendor's official address" becomes one function.
- **Risk**: medium, no behavior change. **Confidence**: high.

### ARCH-2 Provider "what it can do" has two sources of truth

- **Location**: `A/settings/ui/models/ModelsVendors.kt:78` (`keyAbilities`), `A/settings/Vendors.kt:47,53`, `A/settings/VideoSelection.kt:46`, `C/model/ArkSeedance.kt:32`, `C/model/VendorVideos.kt:44`.
- **Evidence**: provider row copy uses `v.abilities.filter(v::sharesKey)`, ignoring `imageFor(p)` and ignoring `VideoBackend.serves(baseUrl)`. The image page uses `Vendors.imageFor`, the video page `VideoBackends.forBaseUrl`. By the code, rows for plan addresses like "Volcano Ark Coding Plan" and "Bailian Token Plan" would read "images · video" while neither page lists them. **Not verified on a device.**
- **Fix**: add `Vendors.abilitiesOf(provider)` used by row copy, the image page, and the video page. Keep `Vendor.video`'s string id and core's host list in one place.
- **Risk**: medium, corrects one wrong piece of copy. **Confidence**: medium.

### ARCH-3 Presets use Chinese display names as primary keys

- **Location**: `A/settings/Vendors.kt:80-118`, `A/settings/AllowanceRoute.kt:24-28`, `A/settings/ui/models/ModelSetupUiState.kt:122`, `A/settings/ui/models/ModelsCopy.kt:211`.
- **Evidence**: `presets = listOf("通义千问", …)` (Qwen and friends), `when (label) { "硅基流动" -> … }` (SiliconFlow), `preset == "Cloudflare Workers AI"` — literal Chinese provider names used as keys. `ProviderPreset` has no id, so changing a display name breaks the association.
- **Fix**: give `ProviderPreset` a stable id, tables and checks referencing the id; label only for display. First check what `RepoRulesTest`'s "provider presets" rule guards.
- **Risk**: small to medium. **Confidence**: high.

ARCH-1, 2, 3, and PATCH-4 are one thing; make them one task: the provider table becomes the single source for "who this is and what it can do".

### ARCH-4 Voice keeps two complete runtime paths, "legacy config" and "voice catalog"

- **Location**: forked by `.migrated` in 27 places (re-checked count). `A/VexiaZovexApp.kt:509-524`, `A/voice/VoiceInput.kt:55,103`, `A/task/TaskRun.kt:100,631`, `A/media/AndroidTranscribePort.kt:44`, `A/calls/CallVoiceOps.kt:22-166`, `A/calls/CallWorkRun.kt:96`, `A/voicecall/ui/VoiceCallController.kt:138-148,339`, `A/voice/ui/VoiceModelScreen.kt:61`, `A/voice/ui/SpeechModelScreen.kt:223`, `A/settings/ProviderServices.kt:207`, `A/settings/VoiceSettings.kt:22-48`.
- **Evidence**: `LegacyVoiceMigration` (added 11-22) migrates once at startup and falls back to the old path forever on failure. The whole old path is still there: `A/voice/SpeechChoice.kt` with `SpeechSettings` (334 lines), `VoiceChoice` with the old `readAloud` (`A/media/ReadAloud.kt:13`), `ProviderStore.ttsModel`, `CallVoiceProfiles` and its pages, `VoiceModelContent`, `LiveSpeechSetup`. `VoiceSettingsState` stores `choice.voice/speed` and `voice/speed` separately. There are two same-named `TtsProtocol` enums (settings package and voice.model package). The new path even borrows the old shape: `CallRealtimeProvider.connect(profile, credentials…)`'s parameters are ignored on the catalog path, with `CallVoiceOps.kt:177` directly passing an empty `CallVoiceProfile()`.
- **Fix**: treat the old storage as migration input only, with the runtime recognizing only the catalog. Change migration failure to "catalog empty, prompt to retry", then delete the old branches, old pages, and old storage reads/writes.
- **Risk**: medium to large. Affects only old installs whose migration failed; normal users unchanged. **Confidence**: high on the current state, medium on deleting it all in one go. **Needs the maintainer's sign-off** (see section 7).

### ARCH-5 Four channels in two generations of implementation

- **Location**:
  - Archives: `A/wechat/WechatStore.kt:81-126`, `A/telegram/TelegramStore.kt:87-132` versus `A/discord/DiscordStore.kt:107-123`, `A/slack/SlackStore.kt:116-132`.
  - Images: `A/telegram/TelegramImageFiles.kt:61-184`, `A/wechat/WechatImageFiles.kt:58-129` versus `A/channel/ChannelImages.kt:69` (`StoredRemoteImages`); `A/discord/DiscordImageFiles.kt` versus `A/slack/SlackImageFiles.kt` (about 20 lines apart after renaming).
  - Sending and intake: `A/discord/DiscordChannel.kt:54-99,139-167` versus `A/slack/SlackChannel.kt:58-100,164-193`.
- **Evidence**: WeChat's and Telegram's `setEnabled` / `setUnlockAllowed` / `canUnlock` / `writeAtomic` are nearly identical line by line; Discord and Slack are written another way and are copies of each other. All four stores have their own `MAX_ACKNOWLEDGED_MESSAGES = 512` and pending/acknowledged ledger. The "unsupported → text only → with image → image intake failed" four stages are written once per vendor.
- **Fix**: extract `ChannelJournal` (pending + acknowledged + dedup) and `ChannelUnlockGrant` shared by all four; migrate WeChat's and Telegram's image persistence onto `StoredRemoteImages`; fold "one normalized message → `PendingChannelMessage`" into `ChannelInbox`, leaving channels only mapping protocol to normalized message; extract `send` into a shared skeleton with `sendText` / `sendImage` hooks. Estimated 600–800 lines deleted.
- **Constraint**: archive file formats stay compatible.
- **Risk**: medium. **Confidence**: high.

### ARCH-6 Channel settings pages put the binding state machine in Composables, once per vendor

- **Location**: `A/discord/ui/DiscordSettings.kt` (527 lines), `A/slack/ui/SlackSettings.kt` (574 lines), `A/telegram/ui/TelegramSettings.kt` (523 lines).
- **Evidence**: after renaming, Discord and Slack differ in only 189 lines. Verify token → generate pairing code → `awaitPairing` → switch / test message / unbind are all in-page `remember` plus `scope.launch`.
- **Fix**: extract a `ChannelBindingController` (pure logic) plus a shared "bound" section, page appearance unchanged.
- **Risk**: medium, no UI change. **Confidence**: high.

### ARCH-7 Four ways to get a dependency, and same-named `get(context)` with inconsistent instance semantics

- **Location**: `A/VexiaZovexApp.kt:85-91` (the class comment claims "other code gets them through constructor parameters"), `A/chat/ConversationStore.kt:1068`, `A/settings/FeatureFlags.kt:418`, `A/voice/SpeechChoice.kt:330`, `A/settings/VideoSettings.kt:131`, `A/settings/ImageModelSettings.kt:176`, `A/settings/NetProxyStore.kt:81`, `A/settings/ProviderStore.kt:255`.
- **Evidence**:
  - Owner interfaces: ProviderStore, SandboxState, VoiceSettings.
  - Static `instance`: NetProxyStore, DecisionSettings, EnvVarStore, MiniApps.
  - A fresh copy each time: FeatureFlags, SpeechSettings, VideoSettings, ImageModelSettings, DeviceImportStore. The last three settings classes hold `MutableStateFlow`s internally, and the comment at `VexiaZovexApp.kt:249` already records that "two instances can't see each other's set".
  - Direct casting: `as VexiaZovexApp` 137 times across app; `ConversationStore.shared()` 38 times, coexisting with `app.conversations` 14 times.
  - VexiaZovexApp detours too: `:118` uses `PhoneServices.of(this)`, `:521` uses `ProviderStore.get(this)`.
- **Fix**: set one rule. Anything with in-memory state is held once by VexiaZovexApp, with `get()` only looking it up; only pure prefs read/write classes may be constructed freely. Start by collecting the "fresh copy with a StateFlow" kind.
- **Same cause**: ARCH-8 and ARCH-9 are two concrete instances of the same rule.
- **Risk**: medium, no external behavior involved. **Confidence**: high.

### ARCH-8 The schedule store is the only ledger not held by VexiaZovexApp

- **Location**: `A/task/TriggerRuntime.kt:44-45,205-212,276-277`; `A/task/FileTriggerStore.kt:23-123`.
- **Evidence**: `store(context)` constructs a new `FileTriggerStore` on every call (re-reading two files, computing sha256), held together by an `object`-level `@Synchronized` and a static `recovered` flag. `runStore` / `outbox` / `followUpQueue` are all single copies in VexiaZovexApp (`VexiaZovexApp.kt:268` notes "one file can't have two instances"). `TriggerDefinition` split into a main file plus a `.conditions` sidecar, reconciled by hash and `previous`, needing four edits per new field; now at 14 fields.
- **Fix**: VexiaZovexApp holds one store and one engine. Merging the sidecar back into a single file is step two (needs a one-time migration).
- **Unverified**: whether the sidecar exists so "old versions can read the main file" and whether a backup-restore-to-old-version scenario remains.
- **Risk**: medium, step two changes the on-disk format. **Confidence**: high on the instance problem, medium on merging the sidecar.

### ARCH-9 Two same-named `RunStore`s, with the run-record one constructed everywhere

- **Location**: `A/record/RunStore.kt:44` (run records) and `C/run/RunStore` (the run ledger, `VexiaZovexApp.kt:269`); `RunStore(context)` appears 13 times: `VexiaZovexApp.kt:171,294`, `A/ui/MainActivity.kt:965,972,981`, `A/task/RunPrepStages.kt:75`, `A/task/RunToolStage.kt:230`, `A/capsule/CapsuleController.kt:169`, and so on.
- **Evidence**: state is shared among instances via the companion's static `dirStates` table; VexiaZovexApp can only tell the two classes apart by fully qualified name.
- **Fix**: rename the record one (e.g. `RunRecordStore`) and hold one copy in VexiaZovexApp.
- **Risk**: small. **Confidence**: high.

### ARCH-10 Backup and migration lists are maintained by hand in five places

- **Location**: `A/backup/BackupEngine.kt:145-165` (`ENCRYPTED_FILES`), `A/backup/BackupPrefs.kt:42`, `A/backup/PlainData.kt:25-41`, `app/src/main/res/xml/data_extraction_rules.xml` (cloud backup and device transfer sections identical), `backup_rules.xml`.
- **Evidence**: ordinary files rely on walking filesDir, so new storage can't be missed; but every new encrypted or plaintext-migrated store means editing 3 to 5 places, and no test checks the two xml files against each other.
- **Fix**: one storage registry (path, alias, secret or not, in system backup or not), with the code's tables derived from it, plus a test checking the xml. Do it together with BUG-1.
- **Same cause**: `docs/dev/architecture.md` §24 says "replay without the personal assistant" while `excludedDirs` has no such entry — the doc has drifted.
- **Risk**: medium, no external behavior involved. **Confidence**: high.

### ARCH-11 Guard codes and run state names are bare strings, and the mapping has already drifted

- **Location**: `C/agent/StopRules.kt:49-57`, `C/agent/StuckAdvice.kt:26`, `C/action/ActionExecutor.kt:282,290`, `C/safety/guard/OperationGuards.kt:156-292`, `C/cap/sandbox/SandboxGuard.kt:64`, `A/task/ui/RunTimelineViewModel.kt:344-346`, `A/task/TaskRun.kt:493-495`.
- **Evidence**: see BUG-2. Also `RunEvent.State` has 25 names, all literals, and `TaskRun` drives steer coordination off three strings like `e.name == "reply_interrupted"`.
- **Fix**: turn guard codes into an enum with wire names used by `GuardVerdict.code`; collapse State names used as control flow into constants or subtypes. Wire values unchanged.
- **Risk**: medium. **Confidence**: high.

### ARCH-12 The single-task era's "displayed task" model coexists with per-conversation task lookup

- **Location**: `A/task/TaskCenterState.kt:70-145`, `A/task/TaskRunState.kt:20-45,97`, `A/chat/ui/ChatActions.kt:20-45`, `A/VexiaZovexApp.kt:580-603,616`.
- **Evidence**: 14 `Mirrored` flows plus `shownLock` copy every Run's state into a global again. In that global copy, `state` / `takeoverStage` / `sharedFiles` / `audios` / `photos` / `videos` / `miniapps` / `endedRunId` / `activities` / `steers` / `shownTask` are each read only at the single place VexiaZovexApp assembles ChatViewModel, and `frames` / `pipInput` / `pipSoundOn` only by MainActivity. The same ChatViewModel also takes the per-conversation entry group `runState` / `runStage` / `runActivities`. `TaskCenterState`'s mutable flows like `_runs` / `_state` are public.
- **Fix**: two steps. Step one is CLEAN-9 (delete the no-argument actions, small). Step two has ChatViewModel derive only from `runs` for the on-screen conversation, dropping the mirrors and `shownLock`.
- **Risk**: step two is large, schedule separately. **Confidence**: medium.

### ARCH-13 VexiaZovexApp carries business logic and assembly besides being a container

- **Location**: `A/VexiaZovexApp.kt:486-557` (workspace audio, video playback, read-aloud, covers); `:565-724` (ChatViewModel's ~60 parameters, 160 lines of assembly, including the front-desk brain and title logic); `:757-855` (~15 startup cleanup items each launched once).
- **Fix**: move media playback into a class under chat or media; move chat assembly into an assembly function under `chat/`; collapse startup cleanup into one list. Pure moves.
- **Risk**: small. **Confidence**: high.

### ARCH-14 AgentLoop does more than scheduling

- **Location**: `C/agent/AgentLoop.kt:594-665` (`handleAnswer`), `:783-822` (`handleTool`).
- **Evidence**: `emptyNudged` / `leakNudged` / `followUpNudged` / `resultReadNudged` / `languageNudged` / `gapsNudged` / `endQuestioned` / `changeWentThrough` / `paymentHandedOver` / `progressOnlyTurns>=3` — these "have we reminded yet" states and their ordering all live in the loop, with `TurnPolicy` only composing copy. Two English reminders are inline in the loop (`:545`, `:644`) instead of going through `Feedback`.
- **Fix**: collapse into a chain of "gates before handing in an answer", each carrying its own one-shot state, with the loop only iterating; move the two inline reminders into `feedback/loop.md`.
- **Risk**: medium, order-sensitive, covered by existing snapshot tests. **Confidence**: medium.

### ARCH-15 Leaked tool calls turned into text: two implementations, two marker tables

- **Location**: `C/model/LeakedToolMarkup.kt` (called only from `OpenAiCompatModel.kt:377,470,492`) and `C/agent/LeakedToolCall.kt:12-18` (called from `AgentLoop.kt:621`).
- **Evidence**: the former restores or strips by DeepSeek DSML and Qwen `<tool_call>`; the latter lists another set of markers like `<|python_tag|>` and `[TOOL_CALLS]` for fallback. Only the compatible interface does restoration.
- **Fix**: compose one "leaked format" table at the model layer (marker plus optional parser), have adapters handle it uniformly, and when restoration fails mark the `ModelReply`, with the loop reading only the marker.
- **Risk**: medium. Other interfaces would start restoring too, which is a behavior improvement — **touches external behavior**, so batch four. **Confidence**: medium.

### ARCH-16 User-facing copy has two localization mechanisms

- **Location**: `C/agent/StopSummary.kt:43-55,81-97,112-125,303ff` (`StopPhrases`), versus `C/agent/FailureCode.kt` + `FailureTexts`; `C/agent/AgentLoop.kt:851,854`.
- **Evidence**: the architecture doc says "core doesn't pick languages for the UI", with failure copy injected by the app. But `StopSummary` carries its own multilingual phrase table and `isZh` branch inside core, replacing examples in the prompt by Chinese literal with `rolePrompt.replace("例:\n已经停下…")` — silently a no-op once the prompt file changes. `VERIFYING_NOTE = "正在核实结果"` and `UNCONFIRMED_NOTE = "未确认:"` are the same kind.
- **Fix**: stop-summary phrases go through the same injection point as `FailureTexts`; the examples become `{{example}}` placeholders in the prompt. Copy unchanged.
- **Risk**: medium. **Confidence**: high.

### ARCH-17 Realtime voice's generic interface carries Volcano naming, with the OpenAI dialect stuffed into the same class

- **Location**: `A/calls/VolcRealtimeClient.kt` (869 lines, `openAi` appears 44 times); `CallVoiceProtocol` (`A/calls/CallVoiceProfiles.kt:18`) versus `RealtimeProtocol` (`A/voice/model/VoiceCatalog.kt:112`).
- **Evidence**: `VolcRealtimeEvent`, `VolcRealtimeCredentials`, and `VolcRealtimeException` are used as generic types by 23 files (cascade, voicecall, briefing, etc.); there are two protocol enums.
- **Fix**: rename the events, credentials, and exceptions neutrally and merge into one protocol enum; split OpenAI's frame parsing and sending into an independent session implementation of the same interface.
- **Risk**: medium, pure refactor, many tests. **Confidence**: high.

### ARCH-18 "Voice-briefed errands" bypass the unified realtime entry

- **Location**: `A/calls/briefing/VoiceBriefingController.kt:93,279`, `A/calls/ui/CallVoiceBriefingHost.kt:43`, `A/calls/briefing/AndroidVoiceBriefingAudio.kt:58-90`, versus `A/voicecall/VoiceCallAudio.kt:95-150`.
- **Evidence**: briefing calls `VolcRealtimeClient(endpoint).connect` directly instead of `CallRealtimeProvider` / `RealtimeSelectionController`, so it can't use the standard engine (cascade) or the catalog's credential resolution. It also carries its own `AudioRecord`, focus, and AEC, a second stack beside `VoiceCallAudio` (which goes through `PcmRecorder`).
- **Fix**: briefing takes `CallRealtimeSession` and reuses `VoiceCallAudio` for audio.
- **Risk**: medium, touches briefed errands' audio behavior, needs on-device verification. **Confidence**: high on the current state.

### ARCH-19 Three separate implementations of the "realtime events → playback queue / transcript / tools" loop

- **Location**: `A/calls/CallPcmBridge.kt:140-260`, `A/voicecall/VoiceCallSession.kt:381-465`, `A/calls/briefing/VoiceBriefingController.kt:165-200`.
- **Evidence**: all three have assistant-text buffering with caps, `queue.invalidate()` on interruption, and `UserTranscript` final / currentTurn decisions. "OpenAI's function_call may arrive before the transcript, hold 3 seconds" exists only in `VoiceCallSession.kt:382-400,590`, while the phone side handles the same timing problem through different logic.
- **Fix**: extract a shared turn state machine, with the three sites only wiring their own side effects (farewell, front-desk gate, authorization); vendor-timing waits like `HELD_CALL_MS` sink into the session layer.
- **Risk**: medium. **Confidence**: medium.

### ARCH-20 Three video "submit → poll → fetch result" implementations; images and video use two registration models

- **Location**: `C/model/AsyncVideoModel.kt:27` (the new base class, used by 5 vendors), `C/model/OpenAiVideos.kt:170-254`, `C/model/ArkSeedanceModel.kt` (around :230); `A/settings/ImageModelSettings.kt:24-52,109-123`, `C/model/VendorImages.kt:32-45`, `C/model/VideoBackend.kt:28`.
- **Evidence**: three copies each of `transient()`, `MAX_POLL_ERRORS = 5`, and the polling loop. Video is a core `VideoBackend` registry; images are the app's `ImageProtocol` enum mapped one-to-one to core's `ImageDialect` enum, then `when(dialect)` in 4 places, with OpenAI and Gemini image capabilities written separately in the app's `ImageModelSettings.capabilities()`.
- **Fix**: add optional "cancel job" and "download needs auth" hooks to the base class, migrate OpenAI and Ark onto it. Model images after `VideoBackend` as an `ImageBackend` registry, merging the two enums into one.
- **Risk**: medium, pure refactor. **Confidence**: high on polling, medium on the image registry.

### ARCH-21 Account sign-in has three representations

- **Location**: `A/settings/ProviderConnections.kt:87`, `A/settings/ProviderTypes.kt:150`, `A/settings/ProviderServices.kt:330-335`, `A/settings/ui/models/ModelsAccounts.kt:62`, `A/settings/ui/models/ModelSetupSignInOps.kt:179`.
- **Evidence**: ChatGPT is `Kind.ChatGpt`, xAI is `Kind.Xai`, OpenRouter is `OpenAiCompat` plus `signIn="openrouter"`. `Kind` mixes protocol with sign-in method, and 56 sites in the app reference these two Kinds. `tokensFor` / `accountTokensFor` and `signOutAccount` / `signOutOpenRouter` run in parallel pairs.
- **Fix**: put an `auth` on `Provider` (ApiKey / some account sign-in), with `Kind` meaning protocol only and the predicate collapsed into `provider.isAccountLogin`.
- **Risk**: large, touches storage reads and writes. **Confidence**: medium. Batch four.

### ARCH-22 Four HTTP error-mapping skeletons, same frame with forked details

- **Location**: `C/model/ModelHttp.kt:31,125`, `C/model/AnthropicModel.kt:186`, `C/model/ResponsesModel.kt:249`.
- **Evidence**: Gemini's "context too long" writes a weaker check of its own (`ModelHttp.kt:138`) instead of the shared `saysContextTooLong`.
- **Fix**: a shared skeleton with per-protocol pre-hooks, with context-too-long uniformly going through `saysContextTooLong`.
- **Same cause**: voice-side provider error-code mapping is duplicated between `A/voice/vendors/VendorTts.kt:123,146` and `VendorStt.kt:117,182`; it could collapse into `VendorHttp` mapping per vendor in one place.
- **Risk**: small. **Confidence**: medium.

### ARCH-23 Seven single-file JSON stores each written separately, with three policies for corrupt files

- **Location**: `A/memory/EncryptedMemoryFile.kt`, `TaskMemoryFile.kt`, `FileProfileBackend.kt`; `A/proactive/TopicPoolFile.kt`, `ContactPoolFile.kt`, `DigestFile.kt`, `NoticeJournalFile.kt`; `A/knowledge/FileScreenMapStore.kt:26-29` (hand-rolled tmp + `Files.move`, not using `AtomicFiles`).
- **Evidence**: TopicPoolFile and ContactPoolFile differ only in a version number after renaming; the two memory files are identical line by line. Corrupt-file policies: memory saves aside per an exception blacklist, proactive per a `StoreCodec` whitelist, Digest deletes outright, Profile throws untouched. `EncryptedMemoryFile` now writes plaintext — its name is already stale.
- **Fix**: extract `JsonFileStore<T>(file, cipher, serializer, version, onBroken)`, taking `StoreCodec`'s policy as the standard, and the seven become declarations.
- **Risk**: medium, memory and profile corrupt-file behavior will unify. **Confidence**: high.

### ARCH-24 One notification listener, two separately implemented intake paths

- **Location**: `A/proactive/NoticeListenerService.kt:46-50`, `A/proactive/NoticeMapper.kt:66-106`, `A/miniapp/NoticeFeedDispatcher.kt:100-108,258-279`.
- **Evidence**: the mini app data source pulls title and body from extras itself, dedups itself (`SEEN_MAX`), truncates itself, and recognizes "its own package" with `== packageName`; the proactive capability uses `NoticeMapper` + `NoticeFilter.sanitize` and recognizes itself with `startsWith("com.wangzan101.vexia_zovex")` (so variants like .dev reach different conclusions). Bind/unbind coordination is scattered across `ProactiveRuntime.kt:440-461`, `NoticeFeedListener`, and `ListenerReconnect`.
- **Fix**: the listener service produces "sbn → sanitized NoticeRecord" once and both consumers subscribe to the same copy; "should we stay connected" becomes one decision.
- **Risk**: medium. Mini apps would receive sanitized bodies — **slightly touches external behavior**. **Confidence**: medium.

### ARCH-25 Two interfaces for read-only projections of phone conversations

- **Location**: `A/task/PhoneHistory.kt` (`/api/v1/history/conversations…`, used by the CLI desktop page) versus `A/chat/RemoteConversationReader.kt` + `C/remote/CompanionApi.kt` (`/api/v1/conversations`, `/running`, used by the relay web page).
- **Evidence**: both paginate, truncate, and name fields their own way, and authorize differently: the former checks the "allow viewing history" switch, the latter only whether companion was injected. `C/remote/RemoteEndpoints.kt:35`'s comment says the relay "never local history", yet the relay reads conversations precisely through companion. `CompanionApi.kt:102-126` also re-copies `RemoteTaskApi`'s `query` / `method` / `invalid` / Accept validation.
- **Fix**: keep both routes (external protocol unchanged) but merge the underlying reader and truncation rules; hoist the HTTP helpers to a shared place; correct that comment.
- **Unverified**: whether the authorization difference is intentional.
- **Risk**: medium. **Confidence**: medium.

### ARCH-26 Two MCP client handshakes; `core/remote` and `core/mcp` depend on each other

- **Location**: `C/cap/mcp/McpHandshake.kt:25` versus `C/cap/mcp/HttpMcpClient.kt:181-330`; `PROTOCOL_VERSION = "2025-03-26"` written once each in `HttpMcpClient.kt:165` and `StdioMcpClient.kt:111`. `C/remote/RemoteTaskApi.kt:28,39,93` depends on `mcp.PhoneTools` and `McpTaskTools.ToolError`; `C/mcp/McpTaskTools.kt` depends on `remote.RemoteTaskService`.
- **Fix**: `HttpMcpClient` also goes through `mcpHandshake(request, notify)`, with the protocol version constant in `McpProtocol.kt`. `PhoneTools`, `Tool`, and `ToolError` are protocol-agnostic, so move them into `remote` and leave only JSON-RPC adaptation in `mcp`.
- **Risk**: small to medium. **Confidence**: medium-high.

### ARCH-27 Two calendar-event writers with inconsistent semantics

- **Location**: `A/cap/phonedata/CalendarData.kt:75-126` (`save`); `A/cap/phone/a11y/CalendarBulkWriter.kt:19-78` (`insert`, called from `AndroidScreen.kt:319`).
- **Evidence**: both write "pick a writable calendar + assemble Events fields" independently. All-day events store `utcMidnight` in one and `beginMs` in the other. Calendar picking falls back to invisible calendars in one and only accepts visible ones in the other.
- **Fix**: extract a small calendar-writing module (calendar picking, all-day rules, default duration) shared by both. Cap packages don't reference each other, so it needs a common location.
- **Risk**: medium, unifying changes one of the paths' behavior, **slightly touching external behavior** (in the fixing direction). **Confidence**: high.

### ARCH-28 Settings-page auto-tapping: two Navigators each carrying the same helper functions

- **Location**: `A/cap/phone/setup/DeveloperOptionsNavigator.kt:210-307`; `WirelessPairingNavigator.kt:156-277`.
- **Evidence**: finding the settings package, `Resources?.strings`, `findOffSwitch`, `findRow`, `matchesHeading`, `matches`, `runAction`, the dialog id table, and `systemPromptPackages` / `consentPackages` each written twice. The "developer options" heading table exists three times (`DeveloperOptionsNavigator.kt:36`, `WirelessPairingNavigator.kt:35`, `DeveloperOptionsProfiles.kt:67`).
- **Fix**: extract a `SettingsPageDriver` (find package, read resource strings, find rows / switches, judge dialogs, scroll), leaving each Navigator only its own flow; collapse the label tables into one. Do it with PATCH-8.
- **Risk**: small. **Confidence**: high.

### ARCH-29 The capability layer depends backwards on UI and other business domains

- **Location**: `A/cap/phone/setup/PairingNotifier.kt:18-19`, `PairingCoordinator.kt:16-17` (depending on `settings.ui.PhoneSetupCopy` and `ui.MainActivity`); `A/cap/phone/a11y/ScreenAccessibility.kt:15,107` (calling `calls.onCallerLabelEvent` directly); `A/cap/sandbox/SandboxUsage.kt:3-4`, `WorkspaceKey.kt:3` (depending on `chat.*`).
- **Evidence**: `PackageDependencyTest` only covers core; the app side has no rule against cap referencing UI, calls, or chat.
- **Fix**: move copy objects out of `settings/ui`; turn accessibility events into subscribe-and-dispatch, with calls registering itself.
- **Risk**: small. **Confidence**: high.

### ARCH-30 Touch and input channel fallback order defined ad hoc per site

- **Location**: `A/cap/phone/a11y/TouchInjector.kt:73-93`; `TextInput.kt:52-260`.
- **Evidence**: `touch` is accessibility gesture → assistant point-by-point injection (only when paced) → `injectTap`. `drag` reverses to assistant-first when paced, and uses accessibility only when unpaced. Text input has five channels with fallback conditions scattered across the `if`s of `typeField` / `typeAt` / `typeUnseen`.
- **Fix**: make "channel + may only switch when definitely not sent" an ordered policy table. Structural tidying only, no behavior change.
- **Risk**: medium, easy to disturb on-device behavior. **Confidence**: medium (the text-input part wasn't read line by line).

### ARCH-31 Reader-less abstractions in the export contract; Markdown and HTML backends duplicated

- **Location**: `C/export/ExportContracts.kt:26-65`, `C/export/ExportBackend.kt:42-61`; `C/export/markdown/MarkdownExportBackend.kt:61-71,170`, `A/export/html/HtmlExportBackend.kt:191-199`.
- **Evidence**: `ExportCapability`'s 11 values are declared by three backends and `descriptor.capabilities` is read nowhere. All three `ExportPresentation` (theme / pageSize / imageQuality) call sites pass defaults, and backends don't read it. `presentationKeys`, `maxBlocksPerVolume`, `nameKey`, `defaultKind`, and `includeSystemPrompt` exist only as declarations. The warning-code→copy `when` (5 string codes) and the time format are each copied per backend.
- **Fix**: delete fields with no readers, demote Registry to a "format → backend" map; make `ExportWarning.code` an enum and share `ExportLabels.line(warning)` and the time format in core.
- **Risk**: small. **Confidence**: high.

### ARCH-32 PCM helpers scattered

- **Location**: WAV headers in 4 places (`A/voice/Pcm16.kt:55`, `C/model/TtsModel.kt:116`, `A/calls/CallRecorder.kt:276`, `A/cap/phone/shell/ShellSystemAudio.kt:111`); WAV decoding in 2 (`Wav.decode`, `Pcm16.parseWav`); RMS in 4 with different full scales (`Pcm16.kt:47` divides by 32768, `PcmRecorder.kt:104` by 8000, `VoiceCallSession.kt:551,558`); resampling in 2 (`Pcm16.resample`, `A/calls/OpenAiCallProtocol.kt:163`); sentence splitting in 2 (`A/media/ReadAloud.kt:81`, `A/calls/cascade/SentenceSplitter.kt`).
- **Fix**: unify in `Pcm16` (may sink into core). Leave volume scales un-unified for now; unifying changes waveform appearance.
- **Risk**: small. **Confidence**: high.

### ARCH-33 `FeatureFlags` is misnamed

- **Location**: `A/settings/FeatureFlags.kt:125-129,138-304`.
- **Evidence**: the same `callbackFlow { OnSharedPreferenceChangeListener… }` block is written 9 times although the `booleanChanges` helper already exists. `setAppPaceOverrides` hand-assembles JSON while reading uses kotlinx. The class mixes theme, skin, logo, and capsule position; the `feature_flags` prefs file is also shared by VoiceSettings, SpeechSettings, ImageModelSettings, and VideoSettings.
- **Fix**: extract a generic `changes(keys, read)`; split appearance and capsule into their own classes, prefs file names unchanged. Do it with CLEAN-7.
- **Risk**: small. **Confidence**: high.

### ARCH-34 `assistant/` and `assist/` are one feature split into two packages

- **Location**: `A/assist/` (4 system components, 87 lines); `A/assistant/` (session, panel, role).
- **Evidence**: both packages belong to "default digital assistant" and have nothing to do with the retired personal assistant.
- **Fix**: may be left alone. If merging, merge into one package keeping `assist/`'s component class names. Low priority.
- **Risk**: small. **Confidence**: high.

## 4. Code cleanup (CLEAN)

### CLEAN-1 The whole management-operation set proactive learning kept after its UI was withdrawn

- **Location**:
  - `A/proactive/LearnTopicOps.kt:21` (`deleteTopic`), `:50` (`mergeTopic`), `:129` (`deleteSensitive`), `:132` (`clearApp`), `:135` (`deleteContact`), `:148-158` (`setContactRelation`, `allowDeletedTopics`, `allowDeletedContacts`)
  - `A/proactive/LearnDigestOps.kt:126` (`deleteNote`), `:189` (`digestToday`), `:198` (`deleteDay`), `:282,294` (`digestWeek`, `digestMonth`), `:307` (`deleteSpan`)
  - `A/proactive/LearnJournalOps.kt:127` (`rawFor`)
  - `A/proactive/LearnRunner.kt:120-144` (seven StateFlows: `digestDays` / `Weeks` / `Months` / `Removed` / `RemovedDays` / `topicsBlocked` / `digestNotes`)
  - `C/proactive/TopicPool.kt:363` (`mergeCandidates`), `C/proactive/ContactIdentity.kt`'s `ContactIdStrategy.Key`
- **Evidence**: no callers in main; only `LearnRunnerTest.kt` (3,384 lines, about 80–130 references) uses them. The "what Vexia Zovex has learned" page was withdrawn in `29109aac4`, and architecture doc §21 states topics, contacts, and digests aren't in the UI.
- **Same cause**: `A/proactive/ProactiveRuntime.kt:133`'s `sensitive = { false }` and `:136`'s `digest = { true }` are hard-coded, so the whole `allowSensitive` / `includeSensitive` / `PURGE_SENSITIVE` branch is unreachable.
- **Fix**: delete the caller-less operations and their tests; drop the sensitive switch's parameter, hard-coding "don't do it".
- **Unverified**: after deletion, which marks in `purge` / `LearnPurges` still have real sources.
- **Risk**: medium (volume), no behavior involved. **Confidence**: high. **Needs the maintainer to confirm this UI isn't coming back**.

### CLEAN-2 The whole wrap-up verification path is unreachable in the product

- **Location**: `C/safety/verify/Verifier.kt` (317 lines), `C/agent/AnswerReview.kt:59-85`, `C/agent/AgentLoopFinish.kt:105-119`, `TurnPolicy.unconfirmed`, `core/src/main/resources/prompts/roles/verifier.md`, `RunEvent.Verifier` / `AnswerCheck` / `Unconfirmed`.
- **Evidence** (re-checked): `A/task/RunAgentStage.kt:113` and `A/task/RunToolStage.kt:127` both hard-code `reviewFinalAnswer = false`; `Verifier(` has no construction site in main code; the default at `C/agent/AgentLoop.kt:177` is true, so tests by default take a path the product doesn't have.
- **Keep**: `Grounding.check` is still used by `C/eval/Checks.kt`; `EvidenceLedger` is still in use; event types in old records must stay deserializable.
- **Fix**: pick one. If it won't be turned back on, delete Verifier, the review branch, and the related reminders, keeping only `sourcesOnly` and Grounding; if keeping it, change the core default to false.
- **Risk**: medium, large deletions but no product behavior change. **Confidence**: high. **Needs the maintainer's sign-off**.

### CLEAN-3 The whole per-task token budget chain is unreachable in production

- **Location**: `C/run/RunContracts.kt:26`, `C/model/usage/RunUsageTally.kt:17,48`, `C/model/ModelError.kt:15`, `C/agent/StopRules.kt:42`, `C/agent/ModelCaller.kt:153,245`, `C/agent/AgentLoop.kt:271`, `C/model/usage/TokenBudgetLimits.kt`.
- **Evidence** (re-checked): nothing in main code assigns a non-null `RunSpec.tokenBudget`; `docs/dev/ui.md:198` states "tasks have no budget". `A/settings/FeatureFlags.kt:82`'s `proactiveDailyTokenBudget()` is a constant, and `FeatureFlagsTokenBudgetTest` only tests that constant.
- **Keep**: the `TaskStarted.tokenBudget` field reading old records; the proactive capability's daily budget (`ProactiveBudget`) is still in use — don't delete it by mistake.
- **Fix**: delete down to `RunUsageTally` only tracking cost.
- **Risk**: medium, touches the agent package, no behavior change. **Confidence**: high.

### CLEAN-4 The built-in phone assistant's transport selection is retired but its branches remain

- **Location**: `A/cap/phone/setup/BuiltinShellManager.kt:81-89,134,235-242,429`; `C/device/shell/BuiltinShellEngine.kt:145-418` with about 15 `ShellTransport.Shizuku` / `WirelessDebugging` sites plus `selectTransport` (:282); `C/device/shell/BuiltinShell.kt:136-139`; `A/cap/phone/setup/BuiltinShellRecovery.kt:181`; `A/settings/Prerequisites.kt:47`.
- **Evidence**: in production `transport()` always returns `Auto` (the comment says "no longer chosen in settings"); `selectTransport` is called only by tests; the `_transport` flow is always Auto; `KEY_TRANSPORT` is written but never read. The selection UI was removed in `954babb5d`.
- **Fix**: delete the enum's selection semantics, leaving the engine only the Auto logic (Shizuku ready → root → wireless debugging), along with the prefs key and its tests.
- **Risk**: medium (many engine branches), no external behavior. **Confidence**: high.

### CLEAN-5 "Unpair" has no production entry point

- **Location**: `C/device/shell/BuiltinShellEngine.kt:680` (`unpair`); `C/device/shell/BuiltinShell.kt:152`; `C/device/shell/RecoveryPermissions.kt:201` (`revokeAll`); `docs/dev/capabilities.md:79,96,107`.
- **Evidence**: `unpair` has only its definition in main code; `revokeAll` is called only by tests, its call site removed in `94a0e1cc8`. The docs still say "unpairing revokes the items already in effect".
- **Fix**: if it's confirmed retired deliberately, delete both methods, their tests, and the doc paragraphs. If the entry point was lost, that's a feature regression handled separately, not this round.
- **Risk**: small. **Confidence**: high. **Needs the maintainer's confirmation**.

### CLEAN-6 Blocks in core used only by tests

| Location | Notes |
|---|---|
| `C/model/CircuitBreaker.kt` (about 145 lines) | Nobody takes `CircuitBreaker.shared`; only `KeyPoolManagerTest:225-263` tests it (re-checked) |
| `C/model/KeyPoolManager.kt:207,217,229` | `hasAvailableKey`, `allKeys`, `activeKeyCount` |
| `C/learn/replay/RouteShare.kt` (115 lines), `RouteImport.kt` (85 lines) | Route export/import, no app-side entry, and `strings_routes_share.xml` is already empty |
| `C/mcp/McpServer.kt:81` `class McpServer` | Comment calls itself a "local transport stub", only `McpServerTest` uses it |
| `C/mcp/McpTaskTools.kt:270-280` | Six aliases like `DEFAULT_WAIT_S`, `newConversation` / `isConversation`, the `(tasks, pollMs, device)` secondary constructor |
| `C/run/ChildRuns.kt:28` `MemoryChildRunStore` | A test double in main; can move to testFixtures |
| `C/screen/map/ScreenNode.kt:54` `ScreenNodeCodec` | |
| `C/screen/uistate/Interfaces.kt:346` `actionAfter` | |
| `C/cap/sandbox/Sha256.kt` | Only `Sha256Test` uses the whole file |
| `C/agent/StopRules.kt:63` `userReason` | |
| `C/trigger/ExecutionWindow.kt:71` `isWithinExecutionWindow` | |
| `C/run/Outbox.kt:67` `pendingRecovery` | |
| `C/agent/ContextBuilder.kt:27` `clipKnowledge` | |
| `C/learn/knowledge/KnowledgeStore.kt:64` `packageFor` | |
| `C/miniapp/ComponentLib.kt` | Only tests use it to check skill examples; keep or not depends on whether it's intentional |

Confirm one by one before deleting that none is reserved for an upcoming feature. The whole `C/eval/` package (1,278 lines) isn't imported by main code, but the androidTest eval runner uses it — that's normal, leave it alone.

- **Risk**: small. **Confidence**: high.

### CLEAN-7 Hard-coded switches and dead branches

Eleven functions in `A/settings/FeatureFlags.kt:51-99` are constants (re-checked):

| Switch | Value | Call sites and knock-on effects |
|---|---|---|
| `animationsOffInTasks()` | always false | `A/task/RunPhoneStage.kt:150` never executes; takes with it the "turn animations off" side of `A/task/AnimationHold.kt` (77 lines) and `TaskRecovery.holdAnimations` (`A/task/TaskRecovery.kt:211`). Keep the "restore" side one more version so phones that had animations turned off by the last version get restored |
| `triggerRunMinutes()` | always null | The `withTimeout` branch in `A/task/TaskLaunchOps.kt:251-256` and the `task_trigger_time_limit` copy are dead |
| `taskStepLimit()` | always null | `A/task/RunPrepStages.kt:215` |
| `keepScreenOn()` | always true | The else branch of `A/task/TaskRun.kt:791` |
| `muteTarget()` | always true | `A/task/PhoneRuntime.kt:286` |
| `pipOperate()` | always true | `A/ui/MainActivity.kt:789` |
| `parallelMax()`, `sandboxBudgetMinutes()`, `attachmentMaxMb()`, `workspaceMaxGb()`, `proactiveDailyTokenBudget()` | constants | Move into their modules as constants; `workspaceMaxGb()` is only used by `workspaceMaxBytes()` in the same file, so merge them |

- **Same cause**:
  - `persona()` (`FeatureFlags.kt:222-227`): `setPersona` is called only by tests, and nothing in production can turn it off. Only old installs where it was manually turned off read false, so decide what happens to those users before deleting.
  - `SPEED_UPGRADES` v2 through v5 (`FeatureFlags.kt:375-383`) are fully covered by v6 (v6 sets all six true; pending upgrades are done in one fold), so keep only v6.
  - `openspec/changes/feat-774-sandbox-budget-setting` and `feat-774-sandbox-storage-settings` describe settings that are now hard-coded, so their content no longer matches reality.
  - `FeatureFlagsFixedDefaultsTest` and `FeatureFlagsTokenBudgetTest` pin these constants specifically — handle them together.
- **Not dead switches**: `SpeedFlags`' 6 items are for the eval runner's comparisons; `deepLinks` is off by default and only enableable in debug builds, consistent with the "deep links deferred" decision.
- **Fix**: delete the accessors and dead branches.
- **Risk**: small. **Confidence**: high.

### CLEAN-8 The `repeating_action` guard has no producer, and a ring of surroundings remains

- **Location**: `C/safety/guard/OperationGuards.kt:290,302-303` (`GuardScope.loop` / `loopWarnedAt`), `C/safety/guard/GuardRules.kt:35` (`repeatLadder`), `C/agent/StopRules.kt:51`, `C/agent/FailureCode.kt:99,184`, `core/src/main/resources/prompts/feedback/tools.md:42`, `A/task/TaskFailureCopy.kt:77`, `A/task/ui/RunTimelineViewModel.kt:344`.
- **Evidence** (re-checked): no `verdict("repeating_action"…)` anywhere in the repository. `repeatLadder` is used only by `GuardRulesTest`, and `loopWarnedAt` is never read or written. Architecture doc §3 still says "repeating the same action" stops a task.
- **Fix**: delete the whole chain and update the doc; if old run records carry this code, the detail page's translation can stay. If the producer was deleted by mistake, that's another matter — check git log first. Do it with ARCH-11.
- **Risk**: small. **Confidence**: high.

### CLEAN-9 `TaskActions`' ten no-argument methods

- **Location**: `A/chat/ui/ChatActions.kt:20-45`; the implementation at `A/VexiaZovexApp.kt:580-603`.
- **Evidence**: `cancel()` / `resume()` / `takeOver()` / `handBack()` / `finishedMyself()` / `skip()` / `answer()` / `approve()` / `approveForTask()` / `decline()` are the interface's abstract methods, with `xxxIn(conversationId)` versions defaulting back to them. `A/chat/ui/ChatSendOps.kt:556-584` goes entirely through `xxxIn`, leaving the no-argument versions only in the interface's default fallback, VexiaZovexApp's implementation, and test fakes.
- **Fix**: make `xxxIn` the abstract methods and delete the no-argument versions; update the test fakes. This is step one of ARCH-12.
- **Risk**: small. **Confidence**: high.

### CLEAN-10 Leftovers of voice packs' "import from file / copy download URL"

- **Location**: `A/voice/ondevice/VoicePackInstaller.kt:67-80,111,172-199,221-309` (`ImportInput`, `ImportResult`, `import`, `importInto`, `isZip`, `downloadUrls`); `docs/dev/voice-input.md:104,113`.
- **Evidence**: the UI and `VoicePackOps` were deleted in `72ca48545`, and only `VoicePackInstallerTest` calls them now.
- **Fix**: delete them along with the test and the doc paragraphs; if `packFileName` is only used by import, delete it too.
- **Unverified**: core's `AudioCapability(saveEnabled, askBeforeSave)` parameters still exist — confirm whether they now receive constants.
- **Risk**: small. **Confidence**: high.

### CLEAN-11 The image page's "services you added" is read-and-delete only

- **Location**: `A/settings/ImageModelSettings.kt:96`, `A/settings/ui/models/ImageModelScreen.kt:73,75`.
- **Evidence**: `ImageModelSettings.addService` has no caller in main code; only `ImageModelSettingsTest` and `MediaServiceScreenTest:90` use it. Video's `addService` is still used by Kling (`VideoModelScreen.kt:193`) — don't delete that by mistake.
- **Fix**: delete `addService` and its tests, keeping old data's read and delete paths.
- **Risk**: small. **Confidence**: high.

### CLEAN-12 `files/personal/` user notes are a dead path

- **Location**: `A/task/RunPrepStages.kt:56-57`; `C/learn/knowledge/KnowledgeStore.kt:139`; `A/chat/PersonalHistoryImport.kt:23-32`.
- **Evidence**: every task start reads `files/personal/{apps,sites}`, but nothing in the repository writes them; `PersonalHistoryImport` also deletes the whole `files/personal/` recursively at every startup.
- **Fix**: delete `loadNotes` and `KnowledgeStore`'s `userNotes` path. `PersonalHistoryImport` itself is a migration added 12-11; keep it.
- **Risk**: small. **Confidence**: high.

### CLEAN-13 Scattered dead code

**Unused by production and tests:**

| Location | Declaration |
|---|---|
| `A/calls/ui/CallVoiceSetup.kt:294` | `callAudioSummary` |
| `A/calls/CallRuntime.kt:305` | `callVoiceFollows` |
| `A/voice/ui/VoiceSetup.kt:338` | `voiceServiceCount` |
| `A/ui/components/Rows.kt:583` | `PickRow` (only mentioned by `LiveSpeechSetup.kt:149`'s KDoc) |
| `A/memory/ui/MemoryScreen.kt:214` | `private SwitchRow` |
| `A/capsule/region/RegionRedaction.kt:112` | `mosaicBlock` (the old rectangular mosaic, superseded by the stroke version) |
| `A/capsule/region/RegionGeometry.kt:24,53-54` | `intersects`, `contentW`, `contentH` |
| `A/capsule/region/RegionCaptureOverlay.kt:108` | `textPlace` |
| `A/assistant/AssistantRole.kt:28` | `shellReady` |
| `A/settings/ui/StatusCopy.kt:74` | `accessibilityValue` |
| `A/cap/phone/a11y/OverlayHost.kt:478` | `hiddenWhile` (still referenced by two KDocs) |
| `A/terminal/TerminalSession.kt:91` | `echoInput = false` |
| `C/action/Origin.kt:111` | `typealias Invoker = Origin` |
| `C/learn/skills/SkillFetch.kt:52` | `latestCommit` |
| `C/cap/discord/DiscordApi.kt:167` | `createDm` |

**Used only by tests (app):**

| Location | Declaration |
|---|---|
| `A/settings/ProviderRoleOps.kt:107` | `setMainFallback` (the comment says "keep the old signature fully compatible"; 27 references in tests, switch them to the generic function) |
| `A/settings/ProviderModelFactory.kt:227` | `modelForConfig` |
| `A/settings/ProviderTypes.kt:163` | `MAX_MAIN_FALLBACKS` |
| `A/settings/ModelOptions.kt:28` | `canSee` |
| `A/capsule/region/RegionRedaction.kt:122,370` | `mosaicPixels`, `cropPixels` |
| `A/voice/model/LegacyVoiceMigration.kt:253` | `toLegacySelection` |
| `A/calls/RealtimeSelectionController.kt:123-127` | `isAudioVerified`, `markAudioVerified` |
| `A/voice/ui/VoiceCatalogViewModel.kt:181,214` | `updateEndpoint`, `probeAsync` |
| `A/task/ui/TaskReportScreen.kt:35` | `TaskReportEntries` |
| `A/chat/ui/ChatEvidence.kt:24` | `evidenceSource` |
| `A/memory/MemoryRuntime.kt:117` | `wipeAll` |
| `A/cap/phone/setup/ShizukuController.kt:223` | `stopHelperAsync` |
| `A/cap/sandbox/RootfsInstaller.kt:168` | `clearWorkspaces` |
| `A/cap/web/WebTabPool.kt:266` | `clearSiteData` (androidTest only) |

**Unreferenced copy constants**: `A/settings/ui/models/ModelsCopy.kt:62,63,66,326,363` (`KEY_SAVED`, `KEY_NONE`, `NEW_KEY_HINT`, `SPEECH_LABEL`, `IMAGE_LABEL`), `A/settings/ui/models/ModelSetupScreen.kt:683` (`KEY_HINT`), `A/capsule/CapsuleContent.kt:105` (`CapsuleCopy.TALK`), `A/capsule/ui/CapsuleSettingsScreen.kt:50-56` (`SUBTITLE`, `IDLE_OPACITY_DETAIL`, `CARD_SIZE_DETAIL`). The string keys these constants reference also become unused once deleted — check those too.

**Minor blemishes:**

- `A/settings/ui/models/ModelSetupForm.kt:107`: `if (!f.urlEditable) 0.dp else 0.dp`.
- Dangling KDocs (no declaration following): `A/VexiaZovexApp.kt:412,444,451` (`:451` is a leftover "long-lived personal main session" from the personal assistant era), `A/settings/ProviderServices.kt:225`.
- `A/VexiaZovexApp.kt:822`'s "WeChat channel" comment now refers to generic `channels`.
- 6 `@Suppress("UNUSED_PARAMETER")` sites: `A/settings/ProviderServices.kt:116,123` (`source`), `VoiceCallFeed.kt:62`, `Surfaces.kt:282` (`icon`), `MiniAppIndex.kt:36` (`bound`), `ToolDispatcher.kt:234`.
- `C/proactive/ContactIdentity.kt:12`: a field whose comment says "no longer used".
- Four channel Runtimes keep unused imports from before the base class was extracted: `channelTaskGateway`, `startChannelService`, `MemoryOwnerIdentity`, and `MutableStateFlow` appear only on import lines in all four; `ChannelNetworkWatch` in three and `kotlin.math.min` in two likewise. Locations: `A/telegram/TelegramRuntime.kt:3-40`, `A/discord/DiscordRuntime.kt`, `A/slack/SlackRuntime.kt`, `A/wechat/WechatRuntime.kt`.
- All four write `remoteUnlock = true`, so the switch at `A/channel/RemoteChannels.kt:20,66` makes no difference.
- `ERR_PERMISSIONS` around `A/plugin/PluginManifest.kt:71` is never produced anywhere, only matched at `A/plugin/ui/PluginsScreen.kt:248`.
- `A/cap/sandbox/SkillsSync.kt:62-63`: a migration line clearing the old `skills.sha256` marker.

**Up to the maintainer**: `A/cap/phone/shell/CallAudioPreflight.kt:14` is a `@Keep` app_process manual diagnostic entry point with no caller anywhere in the repository (docs and CLI included).

**Not dead code, don't delete**: `A/shell/ScreenInspectMain.kt` is started by class-name string from `companions/vexia_zovex/scripts/vexia_zovex_cli.py`; `NioFdSys`'s comment says it's JVM-tests-only; `SANDBOX_PACKAGES` is read by `tools/sandbox/build-runtime.py`.

- **Risk**: small. **Confidence**: high.

### CLEAN-14 Unreferenced strings and empty files

- **23 unreferenced keys** (about 300 lines including 12 translations):
  - `personal_replay_close / empty / live / live_screen / loading / pause / play / recorded_screen / return_live / title` (from `strings.xml:151`, missed when the personal assistant was retired in `292839981`)
  - `appaccess_allowed`, `desk_card_steps`, `device_access_save`, `mcp_request_received`, `memory_fact`, `model_reasoning_inherit`, `no_thanks`, `notice_hint_open`, `settings_saved_data`, `settings_status`, `skin_pick`, `vendor_signin_sub`, `voice_hub_services_sub`
- **39 empty string files**: `strings_phonedata.xml`, `strings_routes_share.xml`, and `strings_workflows.xml` have no entries at all, three in each of the 13 language directories.
- **Note**: `tools/i18n/translations.py check` only ensures each language matches the default language; it doesn't check "present in the default language but unused in code". Production code has no `getIdentifier` and no assembled keys, so judging by name is safe.
- **Fix**: delete the keys and empty files, then run `python3 tools/i18n/translations.py check`. Consider adding an "unreferenced key" check to that script to stop future accumulation.
- **Risk**: none. **Confidence**: high.

### CLEAN-15 `lint-baseline.xml` is stale

- **Location**: `app/lint-baseline.xml`, 381 entries.
- **Evidence**: 4 point at deleted files (`proactive/ProactiveLearnScreen.kt` ×2, `strings_checklists.xml`, `strings_pause.xml`); 16 carry personal worktree paths (from `:1189`, `$HOME/coding-projects/VexiaZovex/.claude/worktrees/agent-a3702b…`); `:139,150` keep entries for deleted code; among 3 UnusedResources entries, `mcp_servers_help` now has a reference.
- **Fix**: regenerate the baseline once CLEAN-14 is done.
- **Risk**: none. **Confidence**: high.

### CLEAN-16 Private traces in docs

None in code — all in docs and tests:

| Location | Content |
|---|---|
| `docs/design/plans/2026-11-22-voice-model-integration.md:15` | A `.claude/worktrees/…` path under a personal home directory |
| Same file `:561` | A test device's adb serial number (appears twice) |
| `docs/design/plans/2026-11-23-front-desk-handoff.md:7,36,77,79` | Personal home directory, `.claude` plugin cache paths, memory directory paths; the whole file is a handoff sheet for agents |
| `docs/design/plans/2026-11-25-*.md`, 6 files | `Co-authored-by` lines with 4 external contributors' email addresses (about 13 lines) |
| `app/src/test/java/com/wangzan101/vexia_zovex/settings/ui/models/ModelSetupViewModelTest.kt:320,418` | `192.168.2.231:8091`, looking like a real LAN machine — replace with an example address |
| `app/lint-baseline.xml:1189ff` | See CLEAN-15 |

Not a problem: the xAI OAuth client id at `C/model/oauth/XaiAuth.kt:173` is a public client id; `res/drawable-nodpi/wechat_qr.jpg` is the about page's QR code; `app/signing/vexia_zovex.lineage` is a deliberately tracked signing-lineage proof with no private key.

- **Risk**: none. **Confidence**: high.

### CLEAN-17 Large files and unreferenced media

- `docs/media`: 108 files, 23.6MB, of which 12 aren't referenced by any .md / .html / .kt, totaling 13.8MB: `wechat-group.gif`, `xhs-summary.gif`, `amazon-cart.gif`, `boss-greet.gif`, `google-flights.gif`, `hacker-news.gif`, `wechat-send-side.gif`, `conversation-usage.png`, `food-order.jpg`, `job-greet.jpg`, `music-vip.jpg`, `star-banner-v2.png`. **Only repository-internal references were checked**; if external issues or release notes reference them by raw link, deleting breaks those.
- `docs/design/prototypes`: 111 files, 18.4MB. `2026-11-25-empty-chat-greeting.html` alone is 11MB (embedded images); `2026-11-25-empty-chat-ideas.html` 1.4MB, `2026-12-12-visual-pass.html` 1.1MB, `readme-draft/hero/hero.mp4` 1.7MB. Of the 107 outside readme-draft, 100 are referenced nowhere.
- `openspec/changes/fix-workspace-ref-percent-decode/evidence/*.png`: two files, 1.2MB total.
- `libvexia_zovexrun.so` under `app/src/main/jniLibs` has its source at `app/src/main/cpp/vexia_zovexrun/vexia_zovexrun.c`, but gradle has no NDK build — it's compiled by hand and committed. Registering only, not recommended to touch this round.
- `.git` packs to 372MB, mainly from `rootfs.tar.xz` (57.8MB across 6 historical versions) and `sherpa-onnx-2.0.3-static.aar` (38.1MB). Slimming means rewriting history, not recommended this round.
- **Up to the maintainer**: what to delete, and how many prototypes to keep.

### CLEAN-18 Stale docs

- **One-off docs under `docs/dev`** (all still listed in the indexes of `docs/dev/README.md` and `.en.md`):
  - `triage-2026-11-18.md` (222 lines, a triage snapshot of the then-95 open issues)
  - `triage-2026-11-29.md` (72 lines, based on v0.1.51)
  - `miniapps-acceptance-2026-12-01.md` (241 lines)
  - `remote-device-access-check.md` (55 lines, one verification record from 10-31, 0.1.16)
  - `flashphone-v1.1.6-v1.1.12.md` (97 lines, a one-off porting record for PR #670; the filename says up to v1.1.12 while the content goes to v1.1.13, and v1.1.14–16 porting is only recorded in `licenses/THIRD_PARTY_NOTICES.md:16-38`)
  - **Not stale, don't touch**: `chatgpt-signin-check.md` is usage notes for `core/src/chatgptCheck`, referenced by `core/build.gradle.kts`.
- **`docs/design/plans`**: 27 of 29 are linked from nowhere and all describe finished features; over 1,000 unticked `- [ ]` in total. Likewise `docs/design/acceptance` (3) and `specs` (17).
- **Stale references**:
  - `docs/dev/architecture.md:648`: `ModelSetupViewModel.PROBE_CANDIDATES` and `ModelSetupUi.probeBeforePick` no longer exist in code.
  - `docs/dev/architecture.md:675`: `ChatTokens.cost`, the object is now `ChatTokensCopy`.
  - `docs/dev/persona.md:111`: `RunSpec.disabledCapabilities`, which no longer exists.
  - `docs/dev/architecture.md` §3 still says "repeating the same action" stops a task (see CLEAN-8); §24 says "replay without the personal assistant" (see ARCH-10).
  - `docs/dev/voice-input.md:22` still describes the old "streaming read-aloud switch" model; `:104,113` see CLEAN-10.
  - `docs/dev/capabilities.md:79,96,107` see CLEAN-5.
- **Plugin examples stuck at "P1a accepts skills only"**: `plugins/examples/README.md:8,35,39`, `plugins/examples/com.example.feishu/README.md:5`, `A/plugin/PluginManifest.kt:8,27` (comments). The official `plugins/vexia_zovex.translate/manifest.json` already carries `tools` and `run-scripts`; the README still says "waiting for PR #160 to merge" although `companions/vexia_zovex-feishu` has long been in the repository; the example `manifest.full.json` uses `send.py`, which the current `script_not_sh` rule rejects.
- **Attribution**: `licenses/THIRD_PARTY_NOTICES.md:39` says "realtime voice runs through Volcano Engine", while OpenAI and cascade now exist too. Three code comments carry upstream version numbers: `A/calls/CallStandbyRecoveryJob.kt:17`, `CallStandbyService.kt:153`, `CallStateOps.kt:155`.
- **Risk**: none. **Confidence**: high. **Whether one-off docs and plans are deleted or archived is up to the maintainer**.

### CLEAN-19 openspec isn't archived

`openspec/changes/` holds 15 directories with no `archive/`, all brought in by the same commit `7ff1703f6` (11-25).

| Change | State | Basis |
|---|---|---|
| computer-link-port | merged | `A/mcp/McpRuntime.kt:132` `setPort` |
| feat-574-per-app-pace | merged | `493fa7967` (#673) |
| feat-774-sandbox-budget-setting | merged, now hard-coded | `6789ff59c` (#780); see CLEAN-7 |
| feat-774-sandbox-storage-settings | merged, now hard-coded | `148078c90` (#797); see CLEAN-7 |
| feat-do-each-loop | merged | `f82f3fd82`, `40f8aa832` |
| fix-314-cli-version-mismatch-errors | merged | `eea52de1e` (#707) |
| fix-323-capsule-open-stall | merged | `594856a98` (#621); two on-device assertion tasks still marked "blocked" |
| fix-361-user-ca-trust | merged | `0745d7afd`; `network_security_config.xml` already contains `src="user"` |
| fix-589-pip-sound-toggle | merged | `143e65765` |
| fix-638-locked-pause-stuck | merged | `8c07c5540` |
| fix-ja-step-reason-hidden | merged | `d34b9f702` (#771) |
| fix-keypool-auth-exhaustion | merged | `C/model/KeyPoolManager.kt`, with follow-ups like `952db7f0f` |
| fix-voicecall-feed-step-loss | merged | `adf9c5a9e` |
| fix-workspace-ref-percent-decode | merged | `55849966b` |
| feat-screen-map | partially merged, **unverified** | Tasks 1–6, 8, 9 have code and commits; Task 7 (replay with images) and Task 10 (merge gate) weren't verified item by item |

- **Fix**: archive the first 14; confirm feat-screen-map's Task 7 and Task 10 separately.
- **Confidence**: high (medium on screen-map).

### CLEAN-20 Two logging paths

- **Evidence**: the app trunk has 41 bare `Log.*` calls and 41 `VexiaZovexLog.*` calls; the bare ones concentrate in the task core: `A/task/TriggerRuntime.kt` 8, `RemoteTaskHub.kt` 4, `PhoneRuntime.kt` 4, `TaskRun.kt` 3. Those warnings never reach the diagnostics bundle.
- **Fix**: uniformly swap w and e for `VexiaZovexLog`.
- **Risk**: small. **Confidence**: high.

### CLEAN-21 Tests left in old package locations

- **Evidence**: 20 of the 22 in `app/src/test/.../ui/` and about 10 of the 33 in `androidTest/.../ui/` reference nothing from the `ui` package, testing settings, chat, skills, teach, selfcheck, and about code. For example `JevSettingsTest`, `OpenRouterSignInTest`, `WebSearchCopyTest`, `SkillPreviewTest`, `TeachEntryTest`, `LicensesTest`, `SavedTasksDeviceTest`, `ProjectDrawerUiTest`.
- **Fix**: move them back to their feature packages. Position only, optional, low priority.

### CLEAN-22 Scattered duplication

- The `"com.android.systemui"` literal is written in 8 places (`DeviceUnlockInput.kt:168`, `ScreenAccessibility.kt:302`, `AndroidDeviceAccess.kt:310`, `ScreenSpill.kt:78`, `MainSplashSkip.kt:38`, `UserAppHandoff.kt:31`, and two Navigators); collapse into one constant.
- Device info is composed three times: `A/ui/MainActivity.kt:907`, `A/about/DiagnosticsCollector.kt:76`, `A/selfcheck/AndroidSelfCheck.kt:109`.
- The same lookup is written out: `A/VexiaZovexApp.kt:363,398` and both `liveRun` and `frames` in `A/ui/MainActivity.kt` hand-write `taskState.runs.value.firstOrNull { it.conversationId == id }`, although `TaskCenterState.run(id)` exists.
- `PocketDetector.java`, `GuardLifecycle.java`, and `CompletionLockGate.java` under `A/pocket/` are the only three Java files in main code across the repository (from contributor PR #679, each about 20 lines of pure logic, not an externally copied library). Convert to Kotlin and hoist the 500 / 2000 millisecond durations into named constants.
- The private `ON_PHONE_NOTE` at `C/mcp/McpTaskTools.kt:276` and `C/remote/RemoteTasks.kt:83` are two copies of the same sentence. Merging changes the hint text MCP returns — **touches external copy**, up to the maintainer.
- Two download file-name sanitizers chained: `A/browser/BrowserDownloads.kt:203-232` (`DownloadNames`, 100-character cap), `A/cap/web/WebDownloads.kt:406-438` (80 characters, byte-truncated), `A/browser/PageDownloads.kt:42-43` (both applied, one after the other). Keep one. **Unverified**: whether `A/browser/*Downloads*` (about 500 lines) and `cap/web/WebDownloads.kt` still have mergeable duplication in cookie-carrying downloads.

### CLEAN-23 Migration and compatibility code: register only, don't delete this round

The project's first commit is 2026-10-29, about 6 weeks ago, so all of this code is very new and deleting it would break upgrades from old versions:

- `A/voice/model/LegacyVoiceMigration.kt` (371 lines) + `LegacyVoiceSnapshot.kt` (11-22)
- `A/backup/PlainData.migrate`, `A/chat/PersonalHistoryImport.kt`, `dropOldCutTitles` (12-11)
- `A/settings/ProviderPersistence.kt:88,105,154` (`migrateRoles`, `migrate`, `repairStaleContextDefaults`)
- `A/settings/WebSearchSettings.kt:68-80,131`
- `A/settings/VoiceSettings.kt:74` (`reconcileTtsChoice`, called on every provider change)
- `C/tool/LegacyNames.kt` (115 lines), `C/assembly/TaskTools.kt:300-334` (three generations of tool renames)
- `C/run/record/LegacyEvents.kt`, `C/run/trace/TraceFiles.kt:130-182`
- `C/eval/RunFacts.kt:75-89` (`LEGACY_FINISH`), `C/eval/RecordedEvidence.kt:44`
- `SpeedFlags.kt:28`'s `RETIRED` list
- `C/cap/mcp/LegacySseMcpClient.kt` (280 lines) is MCP's legacy transport protocol — a feature, not a leftover

Suggested: draw a "no direct upgrade below version X" line and delete them all together, not piecemeal.

## 5. Patch-style implementations (PATCH)

### PATCH-1 The numeric-keypad exemption recognizes one app's one panel only

- **Location**: `C/safety/gate/NumericKeypadEditing.kt:14,51-53`.
- **Evidence** (re-checked): `priceFieldNames = listOf("价格设置", "原价设置", "库存设置")` (price/stock setting labels), requiring all three labels above the keypad before exempting "confirm / delete". There's also a set of 30 / 60 / 200 / 500 coordinate magic numbers.
- **Fix**: judge structurally only (a complete ten-key pad plus a focused numeric input above and not on a payment page), dropping the label list.
- **Risk**: small to medium. Other apps' numeric keypads stop being falsely blocked too, a relaxation that **touches external behavior**. **Confidence**: high.

### PATCH-2 The main loop skips replay based on an eval-only Chinese prefix

- **Location**: `C/agent/AgentLoop.kt:516,909` (`WEB_CHANNEL_PREFIX = "用网页"` — "use the web"), the prefix coming from `C/eval/EvalTask.kt:181`.
- **Evidence** (re-checked): product code uses `task.trimStart().startsWith("用网页")` to decide not to replay. Real users saying "use the browser…" or saying it in English never match.
- **Fix**: carry the channel constraint in a `RunSpec` or eval-hook field, or let the route matcher decide itself based on "the route only has a phone approach".
- **Risk**: small. **Confidence**: high.

### PATCH-3 The scheduled execution window is hard-coded to DeepSeek

- **Location**: `C/trigger/ExecutionWindow.kt:28-39`, `C/general/ScheduleTask.kt:67-70,260,286`, `C/trigger/Triggers.kt`, `C/trigger/PlanEditor.kt`, `A/task/ui/PlanEditorDialog.kt`.
- **Evidence**: the enum value is `DeepSeekOffPeak` and the tool argument `deepseek_off_peak`, regardless of which vendor's model the task actually uses.
- **Fix**: register off-peak windows on the provider table, name the window type `off_peak`, and resolve by the task's provider; map old values on read.
- **Same cause**: task cost is implemented for DeepSeek only (`C/model/usage/DeepSeekPricing.kt`, with the field named `deepSeekCost`); 2.9 of the 12-07 analysis already named it.
- **Risk**: medium, touches tool arguments and stored plans, **touches external behavior**. **Confidence**: medium.

### PATCH-4 The Cloudflare special case pierces 7 places

- **Location**: `C/model/ModelCatalog.kt:161,326-348`, `A/settings/ProviderTypes.kt:127`, `A/settings/ui/models/ModelSetupFormOps.kt:58-70`, `A/settings/ui/models/ModelSetupUiState.kt:85,122-135,169,183`, `A/settings/ui/models/ModelsVendorForm.kt:93`, `A/settings/ui/models/ModelsCopy.kt:211`, `A/settings/ProviderPresets.kt:49`.
- **Evidence**: `isCloudflareWorkersAi`'s condition is "contains `/accounts/` and (contains `api.cloudflare.com` or contains `/ai`)", so any relay address with `/accounts/…/ai` in its path is treated as Cloudflare for model listing.
- **Fix**: presets declare their "address template parameters" (parameter name, field copy, extraction rule from pasted content) and "model listing method", with the form, validation, and display name all following the declaration. Do it with ARCH-1.
- **Risk**: medium. **Confidence**: high.

### PATCH-5 Irreversibility judgment is Chinese and English keyword lists with exceptions stacked on top

- **Location**: `C/safety/gate/IrreversibleDetector.kt:43-133,356-377`.
- **Evidence**: a dozen word tables (STRONG / EXACT_PAY / CONTACT_WORDS / APPLY_WORDS / CONTACT_ENGLISH…), overlaid with "exceptions to exceptions": `FINANCIAL_JOB` plus `JOB_ACTION_CUES` plus `JOB_PAYMENT_DETAILS` specifically for job titles like "payment product manager", `PAYMENT_ADS` specifically for "supports Huabei payment", and `ORDER_CONTEXT` / `STATUS_SUFFIXES` likewise. Only Chinese (with traditional folding) and English; the UI has 13 languages, so "send / pay" on Japanese, Korean, Russian, Spanish and other UIs isn't recognized at all.
- **Fix**: split the word tables into data per language (one block per language) and turn the exceptions into structural rules (is it clickable, is it inside a list row, is there an amount due on the same screen), no more per-word counter-example lists. At minimum fold the job-title group into the general rule "list-row or heading text isn't an action button".
- **Same cause**: PATCH-9's `ClickFallback` carries its own parallel confirmation word list.
- **Risk**: large. It governs approval and outward pacing, **touches external behavior**, needs to be done in steps. **Confidence**: medium.

### PATCH-6 The same judgment in two word lists, reaching different conclusions

- **Sensitive information**: `C/learn/memory/SensitiveFilter.kt:11-13` (simplified Chinese + English, 11 call sites: memory, skills, teaching, app knowledge) versus `C/proactive/LearnText.kt:55-87` (traditional Chinese, Japanese, Korean, Spanish, Russian, Indonesian, Arabic, Persian tables plus a 40-word `NOT_AUTH` exclusion list, used only for notifications). The same sentence "認証コード 482913" (verification code) is blocked in notifications but let through in memory and skills.
  - **Fix**: merge the tables into `SensitiveFilter` in one place, leaving only notification-specific handling in `LearnText`.
  - **Risk**: medium, memory and skills will block other languages' verification codes more often, **touches external behavior**. **Confidence**: high.
- **Memory deletion intent**: `C/learn/memory/MemoryExtractor.kt:107-108` (`FORGET = 忘|别记|删|不用记|forget` — "forget / don't remember / delete / no need to remember", plus `ONE_OFF`) versus `C/general/MemoryRequests.kt` (684 lines, covering Japanese, Korean, Russian, Spanish, and Portuguese deletion, modification, and negation phrasings). Saying "forget it" in Japanese or Korean is recognized by `MemoryEdit` but always rejected in automatic extraction.
  - **Fix**: extraction uses `MemoryRequests.requested("delete", …)`; `ONE_OFF` merges into the same table, or the model outputs a "one-off" field in the op.
  - **Risk**: small to medium, behavior changes toward consistency, **touches external behavior**. **Confidence**: high.

### PATCH-7 Memory's "did the user say it explicitly" relies on 13 languages of regexes; the Chinese place-name heuristic stacks exceptions

- **Location**: all 684 lines of `C/general/MemoryRequests.kt` (called from `C/general/MemoryTools.kt:134,196` and `C/learn/memory/MemoryExtractor.kt:70`); `C/learn/memory/UserUtterances.kt:154-174`.
- **Evidence**: one group of save / update / delete / negation / hypothetical / rhetorical-question regexes per language, full of counter-examples like "change the day" and "change" don't count, "deposit" and "inventory" don't count. The `PLACE` regex is 24 Chinese suffix characters followed by about 60 `ORDINARY_ENDINGS` and 15 `ORDINARY_STARTS` exceptions, with the comment itself listing cases it still misjudges — and it only works for Chinese.
- **Fix**: keep only the structural rule (quotations must come from the user's current utterance, already present), leave intent judgment to the model, backstopped by the existing result hints and undo; for place names, have the model quote verbatim and check substring containment, dropping the suffix tables.
- **Risk**: medium, relaxes interception, **touches external behavior**, needs the maintainer's sign-off. **Confidence**: medium.

### PATCH-8 Setup guide page text covers only Chinese, English, and traditional Chinese; recognized brands on new versions skip the generic path

- **Location**: `A/cap/phone/setup/DeveloperOptionsProfiles.kt:32-70,82-113`; `DeveloperOptionsNavigator.kt:32-37`; `WirelessPairingNavigator.kt:35-38`.
- **Evidence**: the generic approach (reading system settings' own strings by resource name) already exists, but HyperOS / MIUI's "OS version", One UI's "Software information", and ColorOS's "Version" have no resource-name fallback, so they can't be found in the other 10 UI languages. `forProfile` returns null for recognized brands with unverified major versions (going straight to manual), while unrecognized brands are tried as AOSP.
- **Fix**: each profile primarily uses resource names or control ids, with hard-coded text only as a supplement; unverified versions fall back to trying AOSP once, then manual (already covered by `MAX_IDLE_CHECKS`). Do it with ARCH-28.
- **Risk**: medium. The second half changes guide behavior on some models, **touches external behavior**, needs the maintainer's sign-off and on-device verification. **Confidence**: high.

### PATCH-9 Screen reads and taps each keep their own Chinese/English word lists

- **Location**: `A/cap/phone/a11y/ClickFallback.kt:18-35` (its own confirmation words, outward-action id words, switch words, parallel to `IrreversibleDetector`); `A/cap/phone/a11y/AndroidScreen.kt:745` (`SEARCH_WORDS`); `C/screen/uistate/BackAffordance.kt:16`; `C/screen/uistate/LimitNotice.kt:18`; splash ads see below.
- **Splash ads**: `C/cap/phone/SplashAd.kt:37-42` (the `SKIP_WORD` / `SKIP_ID` regexes used for judging) versus `A/cap/phone/a11y/SplashScan.kt:104-107` (`TEXTS`, `MORE_TEXTS`, `IDS` used for finding). Find words and judge words are separate copies that must be aligned by hand. `IDS` contains `tt_splash_skip_btn` and `ksad_splash_skip_view`, ids specific to two ad SDKs, while the project already has a generic mechanism for remembering ids per app (`SplashMemory` / `SplashButtons`).
- **Evidence**: at least five sites of this "recognize intent from UI text" kind, Chinese and English only (some with traditional Chinese). `ContextEditMenu.kt` recognizes "paste" via the system resource `android.R.string.paste`, which is the ready-made generic approach.
- **Fix**: centralize the word lists in one core place, preferring system resources, control ids, and control roles where available; merge `ClickFallback`'s outward words into `IrreversibleDetector`'s single copy; have `SplashAd` export the splash-ad find words and id patterns from one point, keeping SDK-specific ids as initial seeds for `SplashMemory`.
- **Risk**: medium. **Confidence**: medium.

### PATCH-10 Guessing capabilities from model-name substrings or hostnames

- **Voice (5 sites)**: `A/voice/Transcriber.kt:159` (`gpt-transcribe`), `A/voice/BailianProtocol.kt:40` (`qwen-audio`), `A/voice/vendors/VendorStt.kt:141` (`qwen3-asr`), `A/voice/model/VoiceVoices.kt:38` (`seed-tts-1`), `A/calls/OpenAiCallProtocol.kt:68` (sending the transcription model only when `host == "api.openai.com"`, which also leads `A/calls/VolcRealtimeClient.kt:125` to raise the connection timeout to 60 seconds for non-official addresses).
  - **Fix**: write them as fields on `SttBinding` / `TtsBinding` / `RealtimeBinding` (language field name, whether intermediate results are needed, voice-table id, transcription model, connection timeout), filled in when `VoiceVendors` registers, with protocol layers only reading fields.
- **Media models**: `C/model/VendorImages.kt:38,42`, `C/model/VendorVideos.kt:49-52,68,121,225,271`, `C/model/OpenAiVideos.kt:55`, `C/model/ArkSeedance.kt:39-45`. `startsWith("wan2.7")`, `"edit" in m`, `"i2v" in model`, `"pro" in model`, `"flash" in model`, `startsWith("T2V-01")`, while the `models` list itself is already a hard-coded official list.
  - **Fix**: give each backend a "model → capabilities" table in the same place as `models`; unrecognized models fall back to common capabilities (that fallback already exists).
- **Risk**: small to medium, no external behavior change. **Confidence**: high for voice, medium for media.

### PATCH-11 Four brand judgments don't go through the device profile entry point

- **Location** (re-checked):
  - `A/voice/SystemSpeech.kt:151-155`: passes only manufacturer and recognizes HyperOS itself with the `INCREMENTAL` regex `^OS\d+\.`, although `SystemSkin.HyperOS` already exists.
  - `A/calls/CallAudioConflicts.kt:15-18`: carries its own `Vendor{GENERIC, XIAOMI}` enum and doesn't pass `Build.PRODUCT`.
  - `A/cap/phone/setup/ShellGrantHints.kt:17`: doesn't pass `product`.
  - `A/cap/phone/shell/ShellCallAudio.kt:911` and `A/calls/TelecomMuteLease.kt:63`: the same judgment made two ways. The former is in the shell process, so reading directly is justified — add product and note it in a comment.
- **Evidence**: the last three don't pass `product`, so official emulators are judged differently from `DeviceProfiles.family`. `RepoRulesTest.kt:148-155` only checks quoted brand strings, not direct reads of `Build.MANUFACTURER|BRAND`.
- **Fix**: inside the app process use `DeviceProfiles.family` / `current.skin` uniformly; turn the call-conflict hint into a property on `VendorFamily`; add a rule test that "`Build.MANUFACTURER` / `Build.BRAND` appear only in `DeviceProfiles.kt` and diagnostics".
- **Risk**: small. **Confidence**: high.

### PATCH-12 Pairing-command string matching written in four places

- **Location**: `A/discord/DiscordChannel.kt:203-206`, `A/slack/SlackChannel.kt:204-208` (`isPairingCommand`); `C/cap/discord/DiscordApi.kt:414-419`, `C/cap/slack/SlackApi.kt:370-375` (`extractPairCode`); a dozen-plus `"!pair ${code}"` literals in UI (`A/discord/ui/DiscordSettings.kt:267-318`, `A/slack/ui/SlackSettings.kt:323-359`).
- **Same cause**: `A/telegram/TelegramChannel.kt:265` special-cases `/start`; pairing-code generation exists three times (`TelegramRuntime.kt:118`, `DiscordRuntime.kt:125`, `SlackRuntime.kt:140`), with the same alphabet but Telegram's generator and code length differing from the other two.
- **Fix**: one `ChannelPairing` with generation, command-prefix constants, `parse`, and `isPairingCommand`, shared by all four sites. Each vendor's code length and command text stay the same.
- **Risk**: small. **Confidence**: high.

### PATCH-13 State enums hand-copied as closed sets in each client, which has already drifted into a bug

- **Location**: `companions/vexia_zovex/scripts/vexia_zovex_cli.py:44-46`, `companions/vexia_zovex-feishu/src/vexia_zovex_feishu/bridge.py:15-16`, `companions/relay/web/console.js:34,86`, `companions/vexia_zovex/scripts/vexia_zovex_desk/desk.js:72,223`; the source of truth is `C/remote/RemoteTasks.kt:73-81`.
- **Evidence**: `0781855f8` — "the Feishu companion failed to recognize the queued state, deadlocking the conversation". The `api_version != 1` check is also copied in three places (`vexia_zovex_cli.py:158,329`, `vexia_zovex_feishu/api.py:111`). The CLI version number is written twice, at `vexia_zovex_cli.py:27` and `pyproject.toml:7`.
- **Fix**: clients hard-code only the "terminal" and "needs a human" sets, treating any other unknown state as in progress; add a contract test pinning the full `RemoteStatus` set (the `cliContractTest` location already exists).
- **Risk**: small, no protocol change. **Confidence**: medium-high.

### PATCH-14 MCP service catalog generation checks aren't in CI

- **Location**: `tools/check.sh:15-24` runs only `tools/mcp/tests`, not `tools/mcp/build_catalog.py --check` or `build_logos.py --check` (i18n has the equivalent `translations.py check`).
- **Evidence**: both were run by hand and currently pass with no drift; nobody is just watching them.
- **Fix**: add two lines to the `cli()` section.
- **Risk**: small. **Confidence**: high.

### PATCH-15 Notification splitting hard-coded per app

- **Location**: `C/proactive/NoticeShapes.kt:25-33` (4 QQ package names plus WeChat, `"[3条]"` — "[3 messages]" — and `"某人: "` — "someone: "); `C/proactive/ContactIdentity.kt:37-39,59` (the `"(N条新消息)"` — "(N new messages)" — and bracketed-digit regexes, plus `LEGACY_UNREAD_COUNT`).
- **Evidence**: the comments say two of the four forms "haven't been seen on a device, they're guesses", and "add one whenever we see one"; the unread count only recognizes Chinese.
- **Fix**: judge by structure rather than package name. For all non-conversation-style notifications, uniformly do "strip a trailing count from the title" and "body is `name: words` appearing multiple times under the same key"; or leave this step to the existing digest model to output sender / group.
- **Risk**: medium, changes contact-merging results, **touches external behavior**. **Confidence**: medium.

### PATCH-16 Case-specific domain sentences in the base prompt

- **Location**: `core/src/main/resources/prompts/system/principles.md`.
- **Evidence**: one line about "助力, 砍价, 拼团 invites" ("boost, bargain, group-buy invites"); "买, 下单, 购买, 付款 or 拍下 means the whole purchase" duplicates the earlier "buying includes payment" and only lists Chinese words; shopping rules like delivery addresses, verbal support promises, and post-coupon prices ride along on every task.
- **Fix**: move shopping and delivery rules into a skill or on-demand knowledge; merge the duplicated line.
- **Risk**: small to medium, changes model behavior, **touches external behavior**, must pass evals. **Confidence**: medium.

### PATCH-17 Polling despite having a state flow

- **Location**: `A/task/RunTeardown.kt:150` (`while (service.hasActiveRuns()) delay(500)`); `A/about/AutomaticUpdates.kt:56-63` (checks the download stage every second).
- **Fix**: make the former wait for `taskState.runs` to become empty; for the latter, subscribe if the downloader has a state flow (**unverified** whether it does).
- **Risk**: small. **Confidence**: medium.

### PATCH-18 Telegram albums assembled by "wait 500ms and re-fetch, up to 3 rounds"

- **Location**: `A/telegram/TelegramChannel.kt:104-110,142-171,347-350` (`ALBUM_SETTLE_MS` / `ALBUM_SETTLE_ROUNDS`).
- **Note**: the Bot API doesn't say how many photos an album has — a protocol limitation, not a casual patch; but the same problem stacks two layers, delayed re-fetching and full-page staging.
- **Fix**: unify into one rule — "albums always go to staging, released only when the next poll brings no new members" — dropping the timed re-fetch.
- **Risk**: medium, touches image-intake timing, needs on-device regression. **Confidence**: medium.

### PATCH-19 Call audio's self-healing criteria stack 5 layers: register only, don't touch this round

- **Location**: `A/cap/phone/shell/ShellCallAudio.kt:908-934`; `A/calls/CallMediaOps.kt:152,287`.
- **Evidence**: rebuild after 600ms of writing zeros (`ZERO_REBUILD_MS`, the comment noting "the old 1.5s hand-back to the system still stands as a fallback"), playback head frozen for 1s, track backlog 2s, capture at 2s / 5s only rebuilding on noise floor (max 4 times), 2s when muted by the system. The app side adds a 1.5s / 350ms watchdog and a 1s / 3.5s farewell tail.
- **Assessment**: the path is generic AOSP (DIRECT / REDIRECT backends tried in order by capability), not hard-coded per model. The problem is thresholds each doing their own thing, with old and new criteria coexisting.
- **Fix**: collapse into one "symptom → action" policy table, dropping old fallbacks covered by newer criteria. Must first confirm from on-device diagnostics which never fire.
- **Risk**: large, directly affects call reliability. **Confidence**: medium.

## 6. Suggested batches

Tasks within a batch are independent and can go to different people or agents; items marked "do together" in the same batch touch the same files and must be one task.

### Batch one: pure deletion, zero behavior risk

| Task | Items | Check section |
|---|---|---|
| 1-A Resources and baseline | CLEAN-14, CLEAN-15 | `cli`, `app` |
| 1-B Docs and private traces | CLEAN-16, CLEAN-18 (stale references, plugin examples, attribution), CLEAN-19 | `cli` |
| 1-C Fake switches | CLEAN-7 (except `persona`), ARCH-33 | `app` |
| 1-D core dead code | CLEAN-6, CLEAN-8, the core part of CLEAN-13 | `core` |
| 1-E app dead code | CLEAN-9, CLEAN-10, CLEAN-11, CLEAN-12, the app part of CLEAN-13 | `app` |
| 1-F Task budget chain | CLEAN-3 | `core`, `app` |
| 1-G Transport selection | CLEAN-4 | `core`, `app` |

1-C and 1-E both touch `FeatureFlags.kt` and files under `task/`, so order them or merge into one task.

### Batch two: two defects and the case patches for small changes

| Task | Items |
|---|---|
| 2-A Backup registration | BUG-1, ARCH-10 |
| 2-B Guard code enum | BUG-2, ARCH-11 |
| 2-C Brand entry points | PATCH-11 |
| 2-D Eval prefix | PATCH-2 |
| 2-E Channel pairing and state | PATCH-12, PATCH-13, PATCH-14 |
| 2-F Small refactors | ARCH-9, ARCH-13, ARCH-26, ARCH-29, ARCH-31, ARCH-32, CLEAN-20, CLEAN-22, PATCH-17 |

### Batch three: structural consolidation

| Task | Items |
|---|---|
| 3-A Provider table becomes the single source | ARCH-1, ARCH-2, ARCH-3, PATCH-4, PATCH-10 (media models) |
| 3-B Shared channel layer | ARCH-5, ARCH-6 |
| 3-C Dependency lookup rules | ARCH-7, ARCH-8 (step one) |
| 3-D Storage unification | ARCH-23 |
| 3-E Media adapters | ARCH-20, ARCH-22 |
| 3-F Settings page driver | ARCH-28 (PATCH-8's second half awaits the maintainer) |
| 3-G Realtime voice | ARCH-17, ARCH-18, ARCH-19, PATCH-10 (voice) |
| 3-H Main loop | ARCH-14, ARCH-16 |
| 3-I Other | ARCH-25, ARCH-30 |

### Batch four: needs the maintainer's sign-off or a separate project

- **Awaits sign-off**: ARCH-4 (legacy voice path), CLEAN-1 (proactive learning operations), CLEAN-2 (wrap-up verification), CLEAN-5 (unpair), CLEAN-7's `persona`, CLEAN-17 (media and prototypes), CLEAN-18's one-off docs and plans.
- **Touches external behavior, separate project**: PATCH-1, PATCH-3, PATCH-5, PATCH-6, PATCH-7, PATCH-8 (second half), PATCH-9, PATCH-15, PATCH-16, PATCH-18, ARCH-15, ARCH-24, ARCH-27.
- **High risk, schedule separately**: ARCH-12 (mirrored flows), ARCH-21 (account sign-in representation), ARCH-8 step two (sidecar merging).
- **Untouched this round**: PATCH-19 (call audio thresholds), CLEAN-23 (migration code), CLEAN-21 (test relocation, optional), ARCH-34.

## 7. Decisions the maintainer needs to make

1. **Wrap-up verification** (CLEAN-2): delete it, or keep it pending restoration? If keeping, write it into roadmap with the restoration conditions.
2. **Legacy voice path** (ARCH-4): is it acceptable to change old installs with failed migration to "catalog empty, prompt to retry"? That's the precondition for deleting the 27 forks.
3. **Proactive learning's management operations** (CLEAN-1): confirm that UIs like "what Vexia Zovex has learned" won't come back, then delete.
4. **"Unpair"** (CLEAN-5): there's no production entry point left — deliberately retired, or lost?
5. **The `persona` switch** (CLEAN-7): what about old installs where it was manually turned off? Treat it as on, or wire it up in developer options?
6. **Items that change interception scope**: PATCH-1 (numeric keypads relaxed), PATCH-5 (irreversibility judgment), PATCH-6 (merging sensitive words and memory intent), PATCH-7 (memory intent handed to the model). These exceed "no backend behavior changes"; whether and how far to go needs sign-off.
7. **Setup guide** (PATCH-8): for recognized brands on unverified versions, is it acceptable to try AOSP once first, then fall back to manual?
8. **`docs/design/plans`, prototypes, and one-off docs under `docs/dev`** (CLEAN-17, CLEAN-18): delete, archive, or keep?
9. **The 12 files in `docs/media`** (CLEAN-17): do any external issues or release notes reference them by raw link?
10. **Cutoff line for migration code** (CLEAN-23): pick a version number for "no direct upgrade below this", then clean up all at once after that.
11. **`CallAudioPreflight`** (CLEAN-13): keep the manual diagnostic entry point or not?
