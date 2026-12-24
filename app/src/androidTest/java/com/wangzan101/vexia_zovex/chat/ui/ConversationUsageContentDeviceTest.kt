package com.wangzan101.vexia_zovex.chat.ui

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.wangzan101.vexia_zovex.ChineseUi
import com.wangzan101.vexia_zovex.core.model.Capabilities
import com.wangzan101.vexia_zovex.core.model.ListedModel
import com.wangzan101.vexia_zovex.core.model.ModelRole
import com.wangzan101.vexia_zovex.settings.AesGcmKeyCipher
import com.wangzan101.vexia_zovex.settings.ModelChoice
import com.wangzan101.vexia_zovex.settings.Provider
import com.wangzan101.vexia_zovex.settings.ProviderConfig
import com.wangzan101.vexia_zovex.settings.ProviderStore
import com.wangzan101.vexia_zovex.settings.connect
import com.wangzan101.vexia_zovex.settings.ensureConfig
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexTheme
import java.util.concurrent.atomic.AtomicBoolean
import javax.crypto.KeyGenerator
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith

/**
 * 用量面板正文:选了Main model时Showthe current model和它Providers的余额,「View token usage」点掉既关面板又发跳转;
 * 本Conversations单独指定了Main model时Show的是这个Conversations自己的Model。
 */
@RunWith(AndroidJUnit4::class)
class ConversationUsageContentDeviceTest {
    @get:Rule(order = Int.MIN_VALUE) val chinese = ChineseUi()
    @get:Rule val compose = createComposeRule()
    @get:Rule val tmp = TemporaryFolder()

    private val caps = Capabilities(toolCalls = true, vision = false, contextTokens = 64_000, reasoning = false)
    private val dismissed = AtomicBoolean(false)
    private val opened = AtomicBoolean(false)

    private fun store(): ProviderStore {
        val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        return ProviderStore(tmp.root, AesGcmKeyCipher { key })
    }

    /** 连Up一家只挂一个Model的Providers;Back (Providers, ModelConfiguring id)。 */
    private fun ProviderStore.oneModel(name: String, host: String, model: String): Pair<Provider, String> {
        val p = connect(name, ProviderConfig.Kind.OpenAiCompat, "https://$host.test/v1", "key", listOf(ListedModel(model)))
        return p to ensureConfig(p.id, model, caps)!!
    }

    private fun show(store: ProviderStore?) {
        compose.setContent {
            VexiaZovexTheme(dark = false) {
                ConversationUsageContent(null, onDismiss = { dismissed.set(true) }, onOpenUsage = { opened.set(true) }, store = store)
            }
        }
    }

    @Test
    fun selectedMainModelShowsItsProviderAllowanceAndTheLinkJumpsToUsage() {
        val s = store()
        val provider = s.connect("TestProviders", ProviderConfig.Kind.OpenAiCompat, "https://example.test/v1", "key-1",
            listOf(ListedModel("m-x")))
        assertTrue(s.use(ModelRole.Main, provider.id, "m-x", caps))
        show(s)
        compose.onNodeWithText("the current model").assertIsDisplayed()
        compose.onNodeWithText("TestProviders").assertIsDisplayed()
        // 临时Directory里的ProvidersAddress接不Up余额查询:如实标「Allowance lookup unavailable for this connection」,不猜一个数
        compose.onNodeWithText("Allowance lookup unavailable for this connection").assertIsDisplayed()
        compose.onNodeWithTag("conversation-usage-open-detail").assertIsDisplayed().performClick()
        assertTrue(dismissed.get())
        assertTrue(opened.get())
    }

    @Test
    fun conversationOverrideShowsTheConversationsOwnModelNotTheGlobalOne() {
        val s = store()
        val global = s.oneModel("全局Providers", "global", "m-x").first
        assertTrue(s.use(ModelRole.Main, global.id, "m-x", caps))
        val ownConfig = s.oneModel("本ConversationsProviders", "own", "m-y").second
        val override = mutableStateOf<ModelChoice?>(null)
        compose.setContent {
            VexiaZovexTheme(dark = false) {
                ConversationUsageContent(null, onDismiss = {}, onOpenUsage = {}, store = s, mainOverride = override.value)
            }
        }

        // Follow global:Show全局Main model和它的Providers
        compose.onNodeWithText("m-x").assertIsDisplayed()
        compose.onNodeWithText("全局Providers").assertIsDisplayed()
        // 本Conversations在Main model入口里单独指定了 m-y:面板跟着Use成它和它的Providers,全局那家不再出现
        compose.runOnIdle { override.value = ModelChoice.Model(ownConfig) }
        compose.onNodeWithText("m-y").assertIsDisplayed()
        compose.onNodeWithText("本ConversationsProviders").assertIsDisplayed()
        compose.onNodeWithText("m-x").assertDoesNotExist()
        compose.onNodeWithText("全局Providers").assertDoesNotExist()
    }

    @Test
    fun withoutAMainModelTheSectionHidesButTheUsageLinkStays() {
        show(store())
        compose.onNodeWithText("the current model").assertDoesNotExist()
        compose.onNodeWithTag("conversation-usage-open-detail").assertIsDisplayed()
    }
}
