package com.wangzan101.vexia_zovex.settings

import com.wangzan101.vexia_zovex.core.agent.GroupPool
import com.wangzan101.vexia_zovex.core.model.Author
import com.wangzan101.vexia_zovex.core.model.Capabilities
import com.wangzan101.vexia_zovex.core.model.ChatModel
import com.wangzan101.vexia_zovex.core.model.GroupMember
import com.wangzan101.vexia_zovex.core.model.ListedModel
import com.wangzan101.vexia_zovex.core.model.Message
import com.wangzan101.vexia_zovex.core.model.ModelError
import com.wangzan101.vexia_zovex.core.model.ModelGroup
import com.wangzan101.vexia_zovex.core.model.ModelReply
import com.wangzan101.vexia_zovex.core.model.ModelRole
import com.wangzan101.vexia_zovex.core.model.ModelSession
import com.wangzan101.vexia_zovex.core.model.Part
import com.wangzan101.vexia_zovex.core.model.Role
import com.wangzan101.vexia_zovex.core.model.StopReason
import com.wangzan101.vexia_zovex.core.model.ToolSpec
import com.wangzan101.vexia_zovex.core.model.Usage
import com.wangzan101.vexia_zovex.core.model.usage.UsagePurpose
import com.wangzan101.vexia_zovex.core.model.usage.UsageSource
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import javax.crypto.KeyGenerator

/**
 * Model groups的全链路验收（不依赖Device）:ProviderStore 建两个Providers和组 → 主Members鉴权Error → 第二Members接管 →
 * 用量按Members记 → 坏Members进入冷却 → 同一ConversationsResume用接管后的Members。
 * 真机Up的同样流程仍要跑一次（见 MODEL-GROUP-PLAN.md §18）。
 */
class ModelGroupAcceptanceTest {
    @get:Rule val tmp = TemporaryFolder()
    private val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()

    private val seen = mutableListOf<Pair<UsageSource, Usage?>>()
    private val calls = mutableMapOf<String, Int>()

    private fun store() = ProviderStore(tmp.root, AesGcmKeyCipher { key }, usage = { src, u -> seen += src to u }, userAgent = "Vexia Zovex/test") { cfg, _, _, _ ->
        ScriptedModel(cfg.model, cfg.capabilities) {
            val n = (calls[cfg.model] ?: 0) + 1
            calls[cfg.model] = n
            if (cfg.model == "m1") throw ModelError.Auth()
            ModelReply(listOf(Part.Text("from $n")), StopReason.EndTurn, Usage(10, 5))
        }
    }

    private fun ProviderStore.twoProviderGroup(vision: Boolean = false): Pair<Provider, Provider> {
        val a = connect("A", ProviderConfig.Kind.OpenAiCompat, "https://a.test/v1", "ka", listOf(ListedModel("m1")))
        val b = connect("B", ProviderConfig.Kind.OpenAiCompat, "https://b.test/v1", "kb", listOf(ListedModel("m2")))
        val capabilities = Capabilities(toolCalls = true, vision = vision, contextTokens = 100_000, reasoning = false)
        val a1 = ensureConfig(a.id, "m1", capabilities)!!
        val b1 = ensureConfig(b.id, "m2", capabilities)!!
        assertTrue(saveGroup(ModelGroup("g", "主力兜底", members = listOf(GroupMember(a1, 0), GroupMember(b1, 1)))))
        assertTrue(choose(ModelRole.Main, RoleChoice.Group("g")))
        return a to b
    }

    @Test
    fun screenshotSkipsPrimaryAfterVisionIsDisabled() = runTest {
        val s = store()
        val (a, _) = s.twoProviderGroup(vision = true)
        assertTrue(s.setModelVision(a.id, "m1", false))

        val pool = s.primaryModelFor(ModelRole.Main) as GroupPool
        val screenshot = Message(Role.User, listOf(Part.Image("aGk=", screenshotId = 1)), Author.User)
        pool.complete("s", listOf(screenshot), emptyList())
        assertEquals(mapOf("m2" to 1), calls)
    }

    @Test
    fun failedPrimaryFailsOverThenSticksAndCoolsDown() = runTest {
        val s = store()
        val (a, b) = s.twoProviderGroup()

        val pool = s.primaryModelFor(ModelRole.Main, ModelSession.of("conv")) as GroupPool
        val first = pool.complete("s", listOf(userMessage("hi")), emptyList())
        assertEquals(listOf(Part.Text("from 1")), first.parts)

        // m1 抛鉴权错误也被记了一笔(只有次数),m2 Works记 token
        assertEquals(
            listOf(
                UsageSource(a.id, "A", "m1", UsagePurpose.Main) to null,
                UsageSource(b.id, "B", "m2", UsagePurpose.Main) to Usage(10, 5),
            ),
            seen,
        )
        assertEquals(1, calls["m1"])
        assertEquals(1, calls["m2"])

        // 同一个池再来一次:m1 在冷却,直接走 m2;粘性也会把 m2 放在最前
        val second = pool.complete("s", listOf(userMessage("again")), emptyList())
        assertEquals(listOf(Part.Text("from 2")), second.parts)
        assertEquals(1, calls["m1"])
        assertEquals(2, calls["m2"])

        // New任务(New池)同一Conversations也Skipped冷却Medium的 m1
        val fresh = s.primaryModelFor(ModelRole.Main, ModelSession.of("conv")) as GroupPool
        fresh.complete("s", listOf(userMessage("third")), emptyList())
        assertEquals(1, calls["m1"])
        assertEquals(3, calls["m2"])
        assertEquals("B · m2", fresh.ordered(com.wangzan101.vexia_zovex.core.model.ModelNeed()).first().label)
    }

    private class ScriptedModel(
        override val name: String,
        override val capabilities: Capabilities,
        private val reply: () -> ModelReply,
    ) : ChatModel {
        override suspend fun complete(system: String, messages: List<Message>, tools: List<ToolSpec>): ModelReply = reply()
    }
}

/** Test里的UserMessages短写法;Author 必须写明,这里统一用 User。 */
private fun userMessage(text: String): Message =
    Message(Role.User, listOf(Part.Text(text)), Author.User)
