package com.wangzan101.vexia_zovex.settings.ui.models

import com.wangzan101.vexia_zovex.core.agent.ContextLimits
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.wangzan101.vexia_zovex.ChineseUi
import com.wangzan101.vexia_zovex.R
import com.wangzan101.vexia_zovex.core.model.Capabilities
import com.wangzan101.vexia_zovex.core.model.ListedModel
import com.wangzan101.vexia_zovex.core.model.ModelRole
import com.wangzan101.vexia_zovex.core.model.OpenAiServiceTier
import com.wangzan101.vexia_zovex.i18n.tr
import com.wangzan101.vexia_zovex.settings.AesGcmKeyCipher
import com.wangzan101.vexia_zovex.settings.BaseUrlUpdate
import com.wangzan101.vexia_zovex.settings.ModelContextSettings
import com.wangzan101.vexia_zovex.settings.Provider
import com.wangzan101.vexia_zovex.settings.ProviderConfig
import com.wangzan101.vexia_zovex.settings.ProviderPresets
import com.wangzan101.vexia_zovex.settings.ProviderStore
import com.wangzan101.vexia_zovex.settings.RoleChoice
import com.wangzan101.vexia_zovex.settings.RoleChoices
import com.wangzan101.vexia_zovex.settings.TtsProtocol
import com.wangzan101.vexia_zovex.settings.VoiceChoice
import com.wangzan101.vexia_zovex.settings.VoiceSettings
import com.wangzan101.vexia_zovex.settings.connect
import com.wangzan101.vexia_zovex.settings.modelFor
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import com.wangzan101.vexia_zovex.settings.ui.UsageCopy
import com.wangzan101.vexia_zovex.setup.ui.WelcomeCopy
import com.wangzan101.vexia_zovex.setup.ui.WelcomeScreen
import com.wangzan101.vexia_zovex.ui.appString
import com.wangzan101.vexia_zovex.ui.awaitOne
import com.wangzan101.vexia_zovex.voice.ui.VoiceModelContent

/** 欢迎页", "Set up a model一页(Up手和Settings共用)", "选Roles页", "ProvidersDetails", "AllModel和「用作」面板(只用假Data,Offline)。 */
@RunWith(AndroidJUnit4::class)
class ModelSetupScreenTest {
    @get:Rule(order = Int.MIN_VALUE) val chinese = ChineseUi()

    @get:Rule val compose = createComposeRule()
    @get:Rule val tmp = TemporaryFolder()
    private val calls = mutableListOf<String>()
    private val caps = Capabilities(toolCalls = true, vision = false, contextTokens = 64_000, reasoning = false)

    private val actions = ModelSetupActions(
        selectPreset = { calls += "preset $it" }, testAndSave = { calls += "test" }, openForm = { calls += "open form" },
        saveUntested = { calls += "save untested" },
        openProvider = { calls += "provider $it" }, pickRole = { calls += "role $it" }, next = { calls += "next" },
        openUsage = { calls += "usage" }, openDecision = { calls += "decision" }, openSignIn = { calls += "signin $it" },
        openAdvanced = { calls += "advanced" }, openWebSearch = { calls += "web search" },
        openDirectory = { calls += "directory $it" },
        directory = VendorDirectoryActions(pick = { calls += "vendor ${it.id}" }, signIn = { calls += "accounts" }, local = {}, custom = {}),
    )

    private val form = AddForm.of(ProviderPresets.all.first()).copy(apiKey = "sk")
    private val deepseek = Provider("p1", "DeepSeek", ProviderConfig.Kind.OpenAiCompat, "https://api.deepseek.com",
        listOf(ListedModel("deepseek-chat"), ListedModel("deepseek-coder", toolCalls = false)))
    private val qwen = Provider("p2", "通义千问", ProviderConfig.Kind.OpenAiCompat, "https://dashscope.aliyuncs.com/compatible-mode/v1",
        listOf("qwen-max", "qwen-plus", "qwen-turbo", "qwen-vl-max", "qwen-long").map { ListedModel(it) })
    private val main = ProviderConfig("c1", deepseek.kind, deepseek.baseUrl, "deepseek-chat", caps, deepseek.name, deepseek.id)
    private val vision = ProviderConfig("c2", qwen.kind, qwen.baseUrl, "qwen-vl-max", caps, qwen.name, qwen.id)

    private fun connected(roles: RoleChoices = RoleChoices(main = "c1")) = ModelSetupUi(
        form, providers = listOf(deepseek, qwen), configs = listOf(main, vision), roles = roles, keyed = setOf(deepseek.id, qwen.id),
    )

    private fun show(ui: ModelSetupUi, onboarding: Boolean = true) =
        compose.setContent { VexiaZovexTheme { ModelSetupContent(ui, onboarding = onboarding, actions = actions, onBack = {}) } }

    @Test fun welcomeStarts() {
        compose.setContent { VexiaZovexTheme { WelcomeScreen { calls += "start" } } }
        compose.onNodeWithText(WelcomeCopy.TITLE).assertIsDisplayed()
        compose.onNodeWithTag("welcome-start").performClick()
        assertEquals(listOf("start"), calls)
    }

    /**
     * 第一次Up手", "No providers yet:Directory直接摊在页面Up,点一家进它的填 Key 页;选不了的Main model卡不放;
     * 「Next」要等选OKMain model,「Not now」一直能点,同样往后走。
     */
    @Test fun firstVisitShowsDirectoryAndNextIsDisabled() {
        show(ModelSetupUi(form))
        compose.onNodeWithTag("setup-next").assertIsNotEnabled()
        compose.onNodeWithTag("role-main").assertDoesNotExist()
        compose.onNodeWithTag("setup-later").assertIsEnabled().performClick()
        assertEquals(listOf("next"), calls)
        calls.clear()
        compose.onNodeWithTag("setup-test").assertDoesNotExist()
        compose.onNodeWithTag("vendor-kimi").performScrollTo().performClick()
        compose.onNodeWithTag("vendor-signin").performScrollTo().performClick()
        assertEquals(listOf("vendor kimi", "accounts"), calls)
    }

    @Test fun connectedProvidersAreListedAndNextEnables() {
        show(connected())
        compose.onNodeWithTag("context-main").assertDoesNotExist()
        // Providers一组不再有SmallTitle(b8d40cd4),直接看每家一行
        compose.onNodeWithTag("provider-DeepSeek").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Connected · 2 个Model · Main model", "Light modelIn use").performScrollTo().assertIsDisplayed()
        // 轻量卡「Use main model」Down面也写着主Model name,所以只在Main model卡里找
        compose.onNodeWithTag("role-main").performScrollTo().assertTextContains("deepseek-chat", substring = true)
        // 表单Collapse,留一个入口
        compose.onNodeWithTag("setup-test").assertDoesNotExist()
        compose.onNodeWithText(ModelsCopy.ADD_PROVIDER).performScrollTo().performClick()
        compose.onNodeWithTag("provider-通义千问").performScrollTo().performClick()
        compose.onNodeWithTag("role-vision").performScrollTo().performClick()
        compose.onNodeWithTag("setup-next").assertIsEnabled().performClick()
        assertEquals(listOf("directory Chat", "provider p2", "role Vision", "next"), calls)
    }

    /** Model页只列Main model和Vision model,Web search和「Advanced settings」各一行;Light model在Advanced settings里。 */
    @Test fun settingsPageShowsMainAndVisionWithoutBottomButton() {
        show(connected(RoleChoices(main = "c1", vision = RoleChoice.Off, light = RoleChoice.SameAsMain)), onboarding = false)
        compose.onNodeWithText(ModelsCopy.TITLE).assertIsDisplayed()
        compose.onNodeWithText(ModelsCopy.LEAD).assertDoesNotExist()
        // Change动当场Worked,LeftUp角Back就行
        compose.onNodeWithTag("setup-next").assertDoesNotExist()
        PAGE_ROLES.forEach { compose.onNodeWithText(ModelsCopy.roleLabel(it)).assertIsDisplayed() }
        compose.onNodeWithText(ModelsCopy.OFF).assertIsDisplayed()
        compose.onNodeWithText(ModelsCopy.OFF_NOTE).assertIsDisplayed()
        compose.onNodeWithTag("role-light").assertDoesNotExist()
        compose.onNodeWithTag("models-decision").assertDoesNotExist()
        compose.onNodeWithTag("models-web-search").performScrollTo().performClick()
        compose.onNodeWithTag("models-advanced").performScrollTo().performClick()
        assertEquals(listOf("web search", "advanced"), calls)
    }

    /** Advanced settings页:Light model", "Decision model的入口都在。 */
    @Test fun advancedPageHoldsLightModelAndDecision() {
        val ui = connected(RoleChoices(main = "c1", vision = RoleChoice.Off, light = RoleChoice.SameAsMain))
        compose.setContent { VexiaZovexTheme { androidx.compose.foundation.layout.Column { AdvancedModelsContent(ui, actions) } } }
        compose.onNodeWithText(ModelsCopy.SAME_AS_MAIN).assertIsDisplayed()
        compose.onNodeWithTag("role-light").performClick()
        compose.onNodeWithTag("models-decision").performClick()
        assertEquals(listOf("role Light", "decision"), calls)
    }

    @Test fun settingsShowsSelectedTtsModelInTheSameRoleCardStyle() {
        val provider = deepseek
        val ui = connected().copy(providers = listOf(provider, qwen))
        compose.setContent {
            VexiaZovexTheme {
                ModelSetupContent(
                    ui, onboarding = false, actions = ModelSetupActions(openVoice = { calls += "voice" }),
                    voiceChoice = VoiceChoice(provider.id, "tts-a", TtsProtocol.OpenAiSpeech), onBack = {},
                )
            }
        }
        // Model name和Providers在同一行副Title里(「tts-a · DeepSeek」)
        compose.onNodeWithTag("role-voice").performScrollTo()
            .assertTextContains("tts-a", substring = true).assertTextContains("DeepSeek", substring = true).performClick()
        assertEquals(listOf("voice"), calls)
    }

    @Test fun liveMigratedCatalogShowsVoiceGroupWithoutViewModelCatalog() {
        // Settings页的 vm Don’t sendVoice控制器(sttCatalog 为空),只靠页面收集的Directory判断是否迁移
        val snapshot = com.wangzan101.vexia_zovex.voice.model.VoiceCatalogSnapshot(
            services = listOf(com.wangzan101.vexia_zovex.voice.model.SttSelectionController.SYSTEM_STT_SERVICE),
            models = listOf(com.wangzan101.vexia_zovex.voice.model.SttSelectionController.SYSTEM_STT_MODEL),
            legacyMigrationComplete = true,
        )
        compose.setContent {
            VexiaZovexTheme {
                ModelSetupContent(
                    connected(), onboarding = false,
                    actions = ModelSetupActions(
                        openSpeech = {}, openVoice = {}, openCallMode = {}, openVoiceCatalog = {},
                    ),
                    liveVoiceCatalog = snapshot,
                    onBack = {},
                )
            }
        }
        compose.onNodeWithTag("role-voice").assertDoesNotExist()
        compose.onNodeWithTag("voice-hub-call-mode").performScrollTo().assertExists()
    }

    @Test fun migratedCatalogShowsOneVoiceGroupWithThreeUses() {
        val snapshot = com.wangzan101.vexia_zovex.voice.model.VoiceCatalogSnapshot(
            services = listOf(com.wangzan101.vexia_zovex.voice.model.SttSelectionController.SYSTEM_STT_SERVICE),
            models = listOf(com.wangzan101.vexia_zovex.voice.model.SttSelectionController.SYSTEM_STT_MODEL),
            legacyMigrationComplete = true,
        )
        val ui = connected().copy(sttCatalog = snapshot)
        compose.setContent {
            VexiaZovexTheme {
                ModelSetupContent(
                    ui, onboarding = false,
                    actions = ModelSetupActions(
                        openSpeech = { calls += "stt" }, openVoice = { calls += "tts" },
                        openCallMode = { calls += "callMode" }, openVoiceCatalog = { calls += "services" },
                    ),
                    onBack = {},
                )
            }
        }
        compose.onNodeWithTag("role-voice").assertDoesNotExist()
        compose.onNodeWithTag("voice-hub-stt").performScrollTo().performClick()
        compose.onNodeWithTag("voice-hub-tts").performScrollTo().performClick()
        compose.onNodeWithTag("voice-hub-call-mode").performScrollTo().performClick()
        // VoiceAccount在「Providers」里管,Model页不再单列「Voice services」
        compose.onNodeWithTag("voice-hub-services").assertDoesNotExist()
        assertEquals(listOf("stt", "tts", "callMode"), calls)
    }

    @Test fun voiceSettingsShowsSavedChoiceWithoutModelList() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val prefsName = "voice-inline-${tmp.root.name}"
        val prefs = context.getSharedPreferences(prefsName, android.content.Context.MODE_PRIVATE)
        val settings = VoiceSettings(prefs)
        val store = navStore()
        val p = store.connect("Mixed", deepseek.kind, "https://mixed.test/v1", null,
            listOf(ListedModel("speech-a"), ListedModel("speech-b"), ListedModel("chat-only")))
        val choice = VoiceChoice(p.id, "speech-a", TtsProtocol.OpenAiSpeech, "voice-a", speed = 1.25f)
        settings.setChoice(choice)
        var backs = 0
        try {
            compose.setContent { VexiaZovexTheme { VoiceModelContent(store, settings) { backs++ } } }
            compose.onNodeWithText("voice-a").performScrollTo().assertIsDisplayed()
            assertEquals(0, backs)
            compose.onNodeWithContentDescription("Back").performClick()
            assertEquals(1, backs)
        } finally {
            context.deleteSharedPreferences(prefsName)
        }
    }

    @Test fun settingsPageOpensTokenUsageButOnboardingDoesNotShowIt() {
        // 一个Test只能 setContent 一次:同一份Content切UseUp手 / Settings
        var onboarding by mutableStateOf(false)
        compose.setContent { VexiaZovexTheme { ModelSetupContent(connected(), onboarding = onboarding, actions = actions, onBack = {}) } }
        compose.onNodeWithText(UsageCopy.TITLE).performScrollTo().performClick()
        assertEquals(listOf("usage"), calls)
        onboarding = true
        compose.waitForIdle()
        compose.onNodeWithText(UsageCopy.TITLE).assertDoesNotExist()
    }

    @Test fun decisionModelIsNotAnOnboardingRequirement() {
        show(connected(), onboarding = true)
        compose.onNodeWithTag("models-decision").assertDoesNotExist()
        compose.onNodeWithTag("setup-next").assertIsEnabled()
    }

    private fun navStore() = ProviderStore(tmp.root, AesGcmKeyCipher { error("No key in this fixture") },
        modelLister = { _, _, _, _ -> error("Navigation must not query the fixture provider") },
        modelFactory = { _, _, _, _ -> error("Navigation must not run inference") },
    )

    /** Choose页的「Add provider」OpenDirectory(筛OK「Chat」),点一家进填 Key 页;一路Back落回这个Choose页。 */
    private fun openFormAndGoBack(pickerTitle: String) {
        compose.awaitOne(ModelsCopy.ADD_PROVIDER).performScrollTo().performClick()
        compose.onNodeWithTag("vendor-kimi").performScrollTo().performClick()
        compose.onNodeWithTag("setup-test").performScrollTo().assertIsDisplayed()
        compose.onNodeWithContentDescription("Back").performClick()
        compose.onNodeWithTag("vendor-kimi").assertExists()
        compose.onNodeWithContentDescription("Back").performClick()
        compose.awaitOne(pickerTitle).assertIsDisplayed()
        compose.onNodeWithTag("vendor-kimi").assertDoesNotExist()
    }

    @Test fun addProviderReturnsToEachRole() {
        val store = navStore()
        val id = "local-model"
        val p = store.connect("Local", deepseek.kind, "https://local.test/v1", null, listOf(ListedModel(id)))
        assertTrue(store.use(ModelRole.Main, p.id, id, caps))
        compose.setContent { VexiaZovexTheme { ModelSetupScreen(store, onboarding = false, onBack = {}, onDone = {}) } }
        for (role in ModelRole.entries) {
            // Light model在「Advanced settings」里选
            val viaAdvanced = role !in PAGE_ROLES
            if (viaAdvanced) compose.onNodeWithTag("models-advanced").performScrollTo().performClick()
            compose.onNodeWithTag("role-${role.name.lowercase()}").performScrollTo().performClick()
            openFormAndGoBack(ModelsCopy.roleName(role))
            compose.onNodeWithContentDescription("Back").performClick()
            if (viaAdvanced) compose.onNodeWithContentDescription("Back").performClick()
        }
    }

    @Test fun addingProviderFromFallbackReturnsToItsRoleAndSlot() {
        val store = navStore()
        val id = "local-model"
        val p = store.connect("Local", deepseek.kind, "https://local.test/v1", null, listOf(ListedModel(id)))
        for (role in ModelRole.entries) assertTrue(store.use(role, p.id, id, caps))
        compose.setContent { VexiaZovexTheme { ModelSetupScreen(store, onboarding = false, onBack = {}, onDone = {}) } }
        compose.onNodeWithTag("models-advanced").performScrollTo().performClick()
        for (role in ModelRole.entries) {
            // Failover链在「Advanced settings」里的「Backup models」子页
            compose.onNodeWithTag("models-fallbacks").performScrollTo().performClick()
            compose.onNodeWithText("${ModelsCopy.roleName(role)} Failover链").performScrollTo().performClick()
            compose.onNodeWithTag("role-fallback-${role.name.lowercase()}-0").performScrollTo().performClick()
            openFormAndGoBack(ModelsCopy.fallbackLabel(role, 0))
            compose.onNodeWithContentDescription("Back").performClick()
            compose.awaitOne("Backup models").assertIsDisplayed()
            compose.onNodeWithContentDescription("Back").performClick()
        }
    }

    @Test fun contextFormValidatesPreviewsAndSavesTheModelUsedForNewTasks() {
        val store = ProviderStore(tmp.root, AesGcmKeyCipher { error("Fixture has no API key") })
        val provider = store.connect("Test", deepseek.kind, "https://example.test/v1", null, listOf(ListedModel("m")))
        store.use(ModelRole.Main, provider.id, "m", caps.copy(contextTokens = 32_000))
        compose.setContent { VexiaZovexTheme { ModelSetupScreen(store, onboarding = false, onBack = {}, onDone = {}) } }
        compose.onNodeWithTag("models-advanced").performScrollTo().performClick()
        val open = compose.onNodeWithTag("context-main")
        val window = compose.onNodeWithTag("context-window")
        val trigger = compose.onNodeWithTag("context-trigger")
        val readTimeout = compose.onNodeWithTag("context-read-timeout")
        val save = compose.onNodeWithTag("context-save")
        val preview = compose.onNodeWithTag("context-effective")
        compose.onNodeWithTag("context-light").assertDoesNotExist()
        open.performScrollTo().performClick()
        preview.assertTextContains("18000", substring = true)
        for (invalid in listOf("0", "-1", "1e6", "2147483648")) {
            window.performTextReplacement(invalid)
            save.assertIsNotEnabled()
        }
        window.performTextReplacement("1000000")
        // 触发点", "可填范围按和页面同一条规则算(窗口扣掉ReplyUp限的预留,见 ContextLimits),预留Change了TestNone跟着Change数
        val limits = ContextLimits.of(1_000_000)
        preview.assertTextContains(limits.trigger.toString(), substring = true)
        for (invalid in listOf((limits.minTrigger - 1).toString(), (limits.usable + 1).toString(), "+600000")) {
            trigger.performTextReplacement(invalid)
            save.assertIsNotEnabled()
        }
        trigger.performTextReplacement("600000")
        for (invalid in listOf("0", "-1", "1e6", "2147484", "2147483648")) {
            readTimeout.performTextReplacement(invalid)
            save.assertIsNotEnabled()
        }
        readTimeout.performTextReplacement("600")
        save.assertIsEnabled().performClick()
        compose.runOnIdle {
            assertEquals(1_000_000, store.modelFor(ModelRole.Main)!!.capabilities.contextTokens)
            assertEquals(600_000, store.modelFor(ModelRole.Light)!!.capabilities.compactionTriggerTokens)
        }
        open.performScrollTo().performClick()
        trigger.assertTextContains("600000")
        readTimeout.assertTextContains("600")
        compose.onNodeWithText("Reset").performScrollTo().performClick()
        preview.assertTextContains("18000", substring = true)
        compose.onNodeWithText("Cancel").performClick()
        assertEquals(ModelContextSettings(1_000_000, 600_000, 600), store.provider(provider.id)!!.contextSettings["m"])
        open.performScrollTo().performClick()
        compose.onNodeWithText("Reset").performScrollTo().performClick()
        save.performClick()
        compose.runOnIdle { assertEquals(null, store.provider(provider.id)!!.contextSettings["m"]) }
    }

    @Test fun visionPickerOffersSameAsMainAndOffAndListsEveryModel() {
        val picked = mutableListOf<String>()
        compose.setContent {
            VexiaZovexTheme {
                RolePickerContent(
                    connected(RoleChoices(main = "c1", vision = RoleChoice.Off)), ModelRole.Vision,
                    RolePickerActions(pick = { p, m -> picked += "$p $m" }, choose = { picked += "$it" }),
                    onBack = {},
                )
            }
        }
        compose.onNodeWithText(ModelsCopy.VISION_SAME_NOTE).assertIsDisplayed()
        compose.onNodeWithText(ModelsCopy.SAME_AS_MAIN).performClick()
        compose.onNodeWithText(ModelsCopy.OFF).performClick()
        compose.onNodeWithText("DeepSeek").assertIsDisplayed()
        // 不按Capabilities置灰
        compose.onNodeWithText("deepseek-coder").assertIsEnabled().performClick()
        compose.onNodeWithText("qwen-long").performScrollTo().performClick()
        assertEquals(listOf("${RoleChoice.SameAsMain}", "${RoleChoice.Off}", "p1 deepseek-coder", "p2 qwen-long"), picked)
    }

    @Test fun chatPickerShowsAllModelsRegardlessOfTtsMarks() {
        val mixed = deepseek.copy(
            models = deepseek.models.orEmpty() + ListedModel("speech-mixed"),
            ttsModels = setOf("speech-mixed"),
        )
        val speechOnly = deepseek.copy(
            id = "speech-only",
            name = "Local Voice",
            models = listOf(ListedModel("fishaudio/drama-3-int4")),
            ttsModels = setOf("fishaudio/drama-3-int4"),
        )
        val ui = connected().copy(providers = listOf(mixed, speechOnly))
        compose.setContent {
            VexiaZovexTheme {
                RolePickerContent(ui, ModelRole.Main, RolePickerActions(), onBack = {})
            }
        }
        compose.onNodeWithText("DeepSeek").assertIsDisplayed()
        compose.onNodeWithText("deepseek-chat").assertIsDisplayed()
        // 不再按 ttsModels HideModelorProviders
        compose.onNodeWithText("speech-mixed").assertIsDisplayed()
        compose.onNodeWithText("Local Voice").assertIsDisplayed()
        compose.onNodeWithText("fishaudio/drama-3-int4").assertIsDisplayed()
    }

    @Test fun lightPickerOffersOnlySameAsMain() {
        compose.setContent { VexiaZovexTheme { RolePickerContent(connected(), ModelRole.Light, RolePickerActions(), onBack = {}) } }
        compose.onNodeWithText(ModelsCopy.LIGHT_SAME_NOTE).assertIsDisplayed()
        compose.onNodeWithText(ModelsCopy.OFF).assertDoesNotExist()
        compose.onNodeWithText(ModelsCopy.roleHint(ModelRole.Light)).assertIsDisplayed()
    }

    @Test fun pickerFiltersWhenThereAreManyModels() {
        val many = qwen.copy(models = (1..9).map { ListedModel("qwen-$it") })
        val ui = ModelSetupUi(form, providers = listOf(deepseek, many), configs = listOf(main), roles = RoleChoices(main = "c1"))
        compose.setContent { VexiaZovexTheme { RolePickerContent(ui, ModelRole.Main, RolePickerActions(), onBack = {}) } }
        compose.onNodeWithTag("model-filter").performTextInput("qwen-9")
        // 筛选框里也有这几个字,只看不是Input框的那一行
        compose.onNode(hasText("qwen-9") and !hasSetTextAction()).assertIsDisplayed()
        compose.onNodeWithText("qwen-1").assertDoesNotExist()
        compose.onNodeWithText("DeepSeek").assertDoesNotExist()
    }

    @Test fun providerDetailPreviewsInUseModelsFirstAndLinksToAll() {
        val got = mutableListOf<String>()
        compose.setContent {
            VexiaZovexTheme {
                ProviderDetailContent(
                    connected(RoleChoices(main = "c1", vision = RoleChoice.Model("c2")))
                        .copy(providerKeyMap = mapOf(qwen.id to listOf("sk-qwen-0123456789"))),
                    qwen, ProviderDetailActions(showAll = { got += "all" }), onBack = {},
                )
            }
        }
        compose.onNodeWithText(ModelsCopy.CONNECTED).assertIsDisplayed()
        // Key 在「API key」卡里按条列出,Default遮住Medium间
        compose.onNodeWithText("sk-qwen-…6789").performScrollTo().assertIsDisplayed()
        // In use的排最前,只放 3 个;Key 卡和用量卡在Up面,Model要先滚到
        compose.onNodeWithTag("model-qwen-vl-max").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText(ModelsCopy.roleName(ModelRole.Vision)).performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("model-qwen-max").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("model-qwen-plus").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("model-qwen-turbo").assertDoesNotExist()
        compose.onNodeWithText(ModelsCopy.viewAll(5)).performScrollTo().performClick()
        assertEquals(listOf("all"), got)
        // Delete前Speak清会影响哪个Roles
        compose.onNodeWithText(ModelsCopy.DELETE).performScrollTo().performClick()
        compose.awaitOne(ModelsCopy.deleteBody(listOf(ModelRole.Vision)), inDialog = true).assertIsDisplayed()
    }

    @Test fun providerRetestConfirmsOneNamedModelBeforeCallingIt() {
        val provider = deepseek.copy(models = emptyList())
        val second = main.copy(id = "c3", model = "deepseek-other")
        val ui = connected(RoleChoices(main = main.id, light = RoleChoice.Model(second.id))).copy(
            providers = listOf(provider, qwen), configs = listOf(main, second),
        )
        val tested = mutableListOf<String>()
        compose.setContent {
            VexiaZovexTheme {
                ProviderDetailContent(ui, provider, ProviderDetailActions(retestModel = { tested += it }), onBack = {})
            }
        }
        val model = main.model
        val action = compose.onNodeWithTag("provider-retest-$model").performScrollTo()
        action.performClick()
        compose.awaitOne(appString(R.string.models_retest_confirm_title), inDialog = true).assertIsDisplayed()
        compose.onNode(hasText(model, substring = true) and hasAnyAncestor(isDialog())).assertIsDisplayed()
        assertTrue(tested.isEmpty())
        compose.awaitOne(ModelSetupCopy.CANCEL, inDialog = true).performClick()
        assertTrue(tested.isEmpty())
        action.performClick()
        compose.onNodeWithTag("provider-confirm-retest").performClick()
        assertEquals(listOf(model), tested)
    }

    @Test fun tappingAModelOpensUseAsSheetAndAssigns() {
        val used = mutableListOf<String>()
        compose.setContent {
            VexiaZovexTheme {
                ProviderDetailContent(connected(), deepseek, ProviderDetailActions(use = { role, m, done -> used.add("$role $m"); done() }), onBack = {})
            }
        }
        compose.onNodeWithTag("model-deepseek-coder").performClick()
        compose.awaitOne(ModelsCopy.useAsSubtitle("DeepSeek")).assertIsDisplayed()
        compose.awaitOne(ModelsCopy.roleName(ModelRole.Vision)).performClick()
        compose.waitForIdle()
        assertEquals(listOf("Vision deepseek-coder"), used)
    }

    /** No model list的Providers:Typed in的Model name也能从「用作」选UpConversationsRoles(Directory里None它,不算「不能Conversations」)。 */
    @Test fun useAsSheetOffersChatRolesForATypedModelOnAProviderWithoutAList() {
        val noList = deepseek.copy(models = emptyList())
        val used = mutableListOf<String>()
        compose.setContent {
            VexiaZovexTheme {
                ProviderDetailContent(
                    ModelSetupUi(form, providers = listOf(noList)), noList,
                    ProviderDetailActions(use = { role, m, done -> used.add("$role $m"); done() }), onBack = {},
                )
            }
        }
        compose.onNodeWithTag("manual-model").performScrollTo().performTextInput("deepseek-v4.1-flash")
        compose.onNodeWithTag("manual-model-use").performClick()
        compose.awaitOne(ModelsCopy.useAsSubtitle("DeepSeek")).assertIsDisplayed()
        compose.onNodeWithTag("use-as-not-chat-capable").assertDoesNotExist()
        compose.awaitOne(ModelsCopy.roleName(ModelRole.Main)).assertIsDisplayed()
        compose.awaitOne(ModelsCopy.roleName(ModelRole.Vision)).assertIsDisplayed()
        compose.awaitOne(ModelsCopy.roleName(ModelRole.Light)).performClick()
        compose.waitForIdle()
        assertEquals(listOf("Light deepseek-v4.1-flash"), used)
    }

    @Test fun useAsSheetMarksTheCurrentRole() {
        compose.setContent { VexiaZovexTheme { ProviderDetailContent(connected(), deepseek, ProviderDetailActions(), onBack = {}) } }
        compose.onNodeWithTag("model-deepseek-chat").performClick()
        compose.awaitOne(ModelsCopy.IN_USE).assertIsDisplayed()
        compose.awaitOne(ModelSetupCopy.CANCEL).performClick()
        compose.waitForIdle()
        compose.onNodeWithText(ModelsCopy.IN_USE).assertDoesNotExist()
    }

    @Test fun openAiModelSheetSavesTheSelectedSpeedForThatModel() {
        val model = "gpt-test"
        var provider by mutableStateOf(Provider(
            "openai", "OpenAI", ProviderConfig.Kind.OpenAiResponses, "https://api.openai.com/v1",
            models = listOf(ListedModel(model)),
        ))
        compose.setContent {
            VexiaZovexTheme {
                ProviderDetailContent(
                    ModelSetupUi(form, providers = listOf(provider)), provider,
                    ProviderDetailActions(setServiceTier = { modelId, tier ->
                        if (modelId != model || tier == null) false else {
                            provider = provider.copy(serviceTiers = mapOf(modelId to tier))
                            true
                        }
                    }),
                    onBack = {},
                )
            }
        }
        compose.onNodeWithTag("model-$model").performScrollTo().performClick()
        compose.onNodeWithTag("model-response-speed").performScrollTo().performClick()
        compose.awaitOne("Ultrafast", inDialog = true).performClick()
        compose.runOnIdle { assertEquals(OpenAiServiceTier.Ultrafast, provider.serviceTiers[model]) }
        compose.onNodeWithTag("model-response-speed").assertTextContains("Ultrafast")
    }

    @Test fun allModelsSearchesAndRefreshes() {
        val got = mutableListOf<String>()
        compose.setContent {
            VexiaZovexTheme {
                AllModelsContent(
                    connected(RoleChoices(main = "c1", vision = RoleChoice.Model("c2"))), qwen,
                    ProviderDetailActions(refresh = { got += "refresh" }), onBack = {},
                )
            }
        }
        compose.onNodeWithText(ModelsCopy.allModelsTitle("通义千问")).assertIsDisplayed()
        compose.onNodeWithTag("model-qwen-long").assertIsDisplayed()
        compose.onNodeWithTag("all-models-filter").performTextInput("plus")
        compose.onNodeWithTag("model-qwen-plus").assertIsDisplayed()
        compose.onNodeWithTag("model-qwen-long").assertDoesNotExist()
        compose.onNodeWithContentDescription(ModelsCopy.REFRESH).performClick()
        assertEquals(listOf("refresh"), got)
    }

    @Test fun allModelsShowsRefreshInProgress() {
        val running = connected().copy(listing = mapOf(qwen.id to ListState.Running))
        compose.setContent { VexiaZovexTheme { AllModelsContent(running, qwen, ProviderDetailActions(), onBack = {}) } }
        compose.onNodeWithText(ModelsCopy.LISTING).assertIsDisplayed()
        compose.onNodeWithContentDescription(ModelsCopy.REFRESH).assertIsNotEnabled()
    }

    // ---------- Sign in with an account ----------

    private val grok = Provider("p3", "xAI / Grok", ProviderConfig.Kind.Xai, "https://api.x.ai/v1", listOf(ListedModel("grok-4"), ListedModel("grok-4-fast")))

    /** Directory底部「Sign in with an account」的Small面板:三家各一行,没Sign in的OpenSign inSpeak明,Signed in的OpenDetails。 */
    @Test fun accountsSheetListsSignInsAndOpensTheSignedInProvider() {
        val ui = ModelSetupUi(form, providers = listOf(grok), xaiAccount = SubscriptionAccount("me@example.com", signedIn = true))
        compose.setContent {
            VexiaZovexTheme { AccountsSheet(ui, onOpen = { calls += "signin $it" }, openProvider = { calls += "provider $it" }, dismiss = {}) }
        }
        compose.onNodeWithTag("signin-xai-signed-in", useUnmergedTree = true).assertExists()
        compose.onNodeWithTag("signin-openrouter-signed-in", useUnmergedTree = true).assertDoesNotExist()
        compose.onNodeWithTag("signin-chatgpt").performClick()
        compose.onNodeWithTag("signin-openrouter").performClick()
        compose.onNodeWithTag("signin-xai").performClick()
        assertEquals(listOf("signin ChatGpt", "signin OpenRouter", "provider p3"), calls)
    }

    /** Providers页把「Add provider」Directory直接摊在Added的ProvidersDown面;Directory里标「Added」的一家点了OpenDetails,不再开一个空的填 Key 页。 */
    @Test fun addedVendorInDirectoryOpensItsDetail() {
        val store = navStore()
        store.connect("DeepSeek", deepseek.kind, deepseek.baseUrl, null, listOf(ListedModel("deepseek-chat")))
        compose.setContent { VexiaZovexTheme { ModelSetupScreen(store, onboarding = false, onBack = {}, onDone = {}) } }
        compose.onNodeWithText(ModelsCopy.PROVIDERS).performScrollTo().performClick()
        compose.onNodeWithTag("provider-DeepSeek").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("vendor-add").assertDoesNotExist()
        compose.onNodeWithTag("vendor-deepseek").performScrollTo().performClick()
        compose.onNodeWithTag("provider-base-url").performScrollTo().assertExists()
        compose.onNodeWithTag("setup-test").assertDoesNotExist()
    }

    @Test fun xaiSheetWarnsFirstThenShowsTheCode() {
        val started = mutableListOf<String>()
        val actions = SignInSheetActions(start = { started += "start $it" }, cancel = { started += "cancel $it" }, useApiKey = { started += "key $it" })
        var ui by mutableStateOf(ModelSetupUi(form))
        compose.setContent { VexiaZovexTheme { SignInSheetBody(ui, SignInKind.Xai, actions) } }
        compose.onNodeWithText(ModelsCopy.signInTitle(SignInKind.Xai)).assertIsDisplayed()
        compose.onNodeWithTag("signin-risk").assertIsDisplayed()
        compose.onNodeWithTag("signin-start").performClick()
        compose.onNodeWithTag("signin-use-key").performClick()
        ui = ui.copy(accountSignIn = AccountSignInUi(AccountProvider.Xai, running = true, userCode = "KQ7M-P2XD", openUrl = "https://accounts.x.ai/device",
            expiresAtMs = System.currentTimeMillis() + 600_000))
        compose.onNodeWithTag("signin-code").assertTextContains("KQ7M-P2XD")
        compose.onNodeWithText(ModelsCopy.XAI_CODE_COPY_REOPEN).assertIsDisplayed()
        compose.onNodeWithTag("signin-cancel").performClick()
        assertEquals(listOf("start Xai", "key Xai", "cancel Xai"), started)
    }

    @Test fun openRouterSheetShowsFailureAndCanRetry() {
        val started = mutableListOf<String>()
        val ui = ModelSetupUi(form, accountSignIn = AccountSignInUi(AccountProvider.OpenRouter, failure = "Sign-in was cancelled."))
        compose.setContent { VexiaZovexTheme { SignInSheetBody(ui, SignInKind.OpenRouter, SignInSheetActions(start = { started += "$it" })) } }
        compose.onNodeWithText(ModelsCopy.signInStart(SignInKind.OpenRouter)).assertIsDisplayed()
        compose.onNodeWithTag("signin-risk").assertDoesNotExist()
        compose.onNodeWithTag("signin-failed").assertTextContains("Sign-in was cancelled.")
        compose.onNodeWithTag("signin-start").performClick()
        assertEquals(listOf("OpenRouter"), started)
    }

    @Test fun signedInXaiDetailShowsAccountSetMainAndThe403Note() {
        val got = mutableListOf<String>()
        val ui = ModelSetupUi(form, providers = listOf(deepseek, grok), configs = listOf(main), roles = RoleChoices(main = "c1"),
            xaiAccount = SubscriptionAccount("me@example.com", signedIn = true))
        compose.setContent {
            VexiaZovexTheme {
                ProviderDetailContent(ui, grok, ProviderDetailActions(useAsMain = { got += "main" }, signOut = { got += "out" }), onBack = {})
            }
        }
        compose.onNodeWithText("me@example.com").assertIsDisplayed()
        compose.onNodeWithTag("account-403-note").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText(ModelsCopy.SET_MAIN).performScrollTo().performClick()
        compose.onNodeWithText(ModelsCopy.CHATGPT_SIGN_OUT).performScrollTo().performClick()
        assertEquals(listOf("main", "out"), got)
    }

    @Test fun providerDetailEditsBaseUrlInPlaceAndShowsErrors() {
        var provider by mutableStateOf(
            Provider("p-lan", "Ollama", ProviderConfig.Kind.OpenAiCompat, "http://192.168.1.10:11434/v1"),
        )
        var outcome = BaseUrlUpdate.Updated
        val submitted = mutableListOf<String>()
        val ui = ModelSetupUi(form, providers = listOf(provider))
        compose.setContent {
            VexiaZovexTheme {
                ProviderDetailContent(
                    ui.copy(providers = listOf(provider)),
                    provider,
                    ProviderDetailActions(
                        updateBaseUrl = { raw ->
                            submitted += raw
                            if (outcome == BaseUrlUpdate.Updated) {
                                provider = provider.copy(baseUrl = Provider.cleanBaseUrl(raw) ?: raw)
                            }
                            outcome
                        },
                    ),
                    onBack = {},
                )
            }
        }
        compose.onNodeWithTag("provider-base-url").assertIsDisplayed().performClick()
        compose.onNodeWithTag("provider-url-input").assertIsDisplayed()

        compose.onNodeWithTag("provider-url-input").performTextReplacement("http://")
        compose.onNodeWithTag("provider-url-save").assertIsNotEnabled()
        compose.onNode(hasText(appString(R.string.provider_url_invalid)) and hasAnyAncestor(isDialog())).assertIsDisplayed()

        outcome = BaseUrlUpdate.Duplicate
        compose.onNodeWithTag("provider-url-input").performTextReplacement("http://192.168.1.20:11434/v1")
        compose.onNodeWithTag("provider-url-save").assertIsEnabled().performClick()
        compose.onNode(hasText(appString(R.string.provider_url_duplicate)) and hasAnyAncestor(isDialog())).assertIsDisplayed()
        compose.onNodeWithTag("provider-url-input").assertIsDisplayed()

        outcome = BaseUrlUpdate.Updated
        compose.onNodeWithTag("provider-url-input").performTextReplacement("http://machine.local:11434/v1")
        compose.onNodeWithTag("provider-url-save").assertIsEnabled().performClick()
        compose.onNodeWithTag("provider-url-input").assertDoesNotExist()
        assertEquals(listOf("http://192.168.1.20:11434/v1", "http://machine.local:11434/v1"), submitted)
        compose.onNodeWithText(ModelsCopy.shortUrl("http://machine.local:11434/v1")).assertIsDisplayed()
    }
}
