package com.wangzan101.vexia_zovex.core.agent

import com.wangzan101.vexia_zovex.core.model.TokenEstimate
import com.wangzan101.vexia_zovex.core.cap.root.RootPort
import com.wangzan101.vexia_zovex.core.cap.root.RootRun
import com.wangzan101.vexia_zovex.core.learn.knowledge.GuideCatalog
import com.wangzan101.vexia_zovex.core.learn.memory.MemoryItem
import com.wangzan101.vexia_zovex.core.learn.memory.MemoryPersistence
import com.wangzan101.vexia_zovex.core.learn.memory.MemoryStore
import com.wangzan101.vexia_zovex.core.learn.memory.UserUtterances
import com.wangzan101.vexia_zovex.core.model.ModelReply
import com.wangzan101.vexia_zovex.core.model.Part
import com.wangzan101.vexia_zovex.core.model.StopReason
import com.wangzan101.vexia_zovex.core.cap.sandbox.FakeSandbox
import com.wangzan101.vexia_zovex.core.cap.sandbox.SandboxStatus
import com.wangzan101.vexia_zovex.core.testing.PromptSurface
import com.wangzan101.vexia_zovex.core.tool.FakeScreen
import com.wangzan101.vexia_zovex.core.tool.ToolDispatcher
import com.wangzan101.vexia_zovex.core.screen.vision.JvmTestImageOps
import com.wangzan101.vexia_zovex.core.screen.vision.VisionService
import com.wangzan101.vexia_zovex.core.screen.vision.says
import com.wangzan101.vexia_zovex.core.cap.web.FakeWebPort
import kotlinx.coroutines.runBlocking
import org.junit.Test
import com.wangzan101.vexia_zovex.core.assembly.toolDispatcher
import com.wangzan101.vexia_zovex.core.learn.knowledge.KnowledgeStore

/**
 * Model能看到的AllNotes词表面:每种Capabilities组合的完整系统Notes词", "每个Tools的定义(Name", "Speak明", "参数 schema)", "
 * 内部角色的Notes词。金样在 core/src/test/resources/prompt-surface/;重构前后必须一字不差。
 * 重NewGenerate:./gradlew :core:test --tests '*PromptSurface*' -PupdateSnapshots
 */
class PromptSurfaceTest {
    private class Mem : MemoryPersistence {
        override fun load(): List<MemoryItem> = emptyList()
        override fun save(items: List<MemoryItem>) {}
    }

    /** 有Mini appsCapabilities", "但一个Mini apps都None:开局只多 miniapp_open 的入口。 */
    private object NoMiniApps : com.wangzan101.vexia_zovex.core.miniapp.MiniAppPort {
        override fun list() = emptyList<com.wangzan101.vexia_zovex.core.miniapp.IndexApp>()
        override fun card(id: String): String? = null
        override fun file(id: String, path: String): String? = null
        override fun query(id: String, action: String?, sql: String?, params: kotlinx.serialization.json.JsonObject, forModel: Boolean) =
            com.wangzan101.vexia_zovex.core.miniapp.ActionResult.Rejected("no_app", id)
        override suspend fun run(id: String, action: String, params: kotlinx.serialization.json.JsonObject, source: String, allowAsk: Boolean, page: com.wangzan101.vexia_zovex.core.miniapp.PageCaller?) =
            com.wangzan101.vexia_zovex.core.miniapp.ActionResult.Rejected("no_app", id)
        override fun undo(id: String, batch: Long, source: String) = com.wangzan101.vexia_zovex.core.miniapp.ActionResult.Rejected("no_app", id)
        override fun batchOf(id: String, table: String, row: Long): Long? = null
        override suspend fun save(req: com.wangzan101.vexia_zovex.core.miniapp.SaveRequest) = com.wangzan101.vexia_zovex.core.miniapp.SaveOutcome.Invalid(listOf("not here"))
        override fun boundTo(conversationId: String): String? = null
        override fun signals(id: String, signals: Set<String>) {}
    }

    private class Combo(val tools: () -> ToolDispatcher, val flags: SpeedFlags = SpeedFlags.OFF, val memory: MemoryStore? = null)

    private val bundled = KnowledgeStore(KnowledgeStore.loadBundled())
    private val LAYERS = linkedMapOf("chat" to emptyList(), "phone" to listOf("phone"), "web" to listOf("web"), "all" to listOf("phone", "web", "sandbox"))
    private val combos: Map<String, Combo> = linkedMapOf(
        "phone" to Combo({ toolDispatcher(FakeScreen()) }),
        "phone-inline-batch" to Combo({ toolDispatcher(FakeScreen(), inlineScreen = true) }, SpeedFlags(inlineScreen = true, batchSteps = true)),
        "phone-web" to Combo({ toolDispatcher(FakeScreen(), web = FakeWebPort()) }),
        "phone-sandbox-offline" to Combo({ toolDispatcher(FakeScreen(), sandbox = FakeSandbox(), workspace = { "w" }) }),
        "phone-web-sandbox-online" to Combo({
            toolDispatcher(FakeScreen(), web = FakeWebPort(), sandbox = FakeSandbox(SandboxStatus.Ready(network = true)), workspace = { "w" })
        }),
        "phone-sandbox-preparing" to Combo({ toolDispatcher(FakeScreen(), sandbox = FakeSandbox(SandboxStatus.NotInstalled), workspace = { "w" }) }),
        // 已 root 的PhoneUpUserOpen了 Root command
        "phone-root" to Combo({ toolDispatcher(FakeScreen(), root = object : RootPort {
            override suspend fun run(command: String, timeoutMs: Long): RootRun = RootRun.Unavailable
        }) }),
        "everything" to MemoryStore(Mem(), clock = { 1L }, ids = { "m" }).let { mem ->
            Combo({
                toolDispatcher(
                    FakeScreen(), visionEnabled = true, skills = GuideCatalog.loadBundled(), vision = VisionService(says(), JvmTestImageOps),
                    web = FakeWebPort(), inlineScreen = true, deepLinks = true,
                    memory = mem, utterances = UserUtterances(), sandbox = FakeSandbox(SandboxStatus.Ready(network = false)), workspace = { "w" },
                    personalSkills = com.wangzan101.vexia_zovex.core.learn.skills.InMemoryPersonalSkills(),
                    // 子任务和之前几轮的Records:之前有记过运行的一轮时才有 history_read
                    runSpec = com.wangzan101.vexia_zovex.core.run.RunSpec(com.wangzan101.vexia_zovex.core.run.RunId("t"), "t", "thread",
                        priorTurns = listOf(Turn("之前", "OK", "succeeded", runId = "r1"))),
                    childHost = com.wangzan101.vexia_zovex.core.run.ChildRunHost { spec, _ ->
                        com.wangzan101.vexia_zovex.core.run.ChildResult(spec.id, com.wangzan101.vexia_zovex.core.run.ChildPhase.Completed, " ") },
                    runRecords = NoRecords,
                    miniapps = NoMiniApps,
                )
            }, SpeedFlags(inlineScreen = true, batchSteps = true, deepLinks = true), mem)
        },
    )

    /** [open] 时Up一轮用过三组:开局都Expand(本任务提供了的);否则都收着,只有入口。 */
    private fun offered(c: Combo, open: Boolean = true): FakeRequestCapture = runBlocking {
        val m = FakeRequestCapture()
        AgentLoop(m, c.tools(), SystemPrompt.identity(), flags = c.flags, memory = c.memory)
            .run("t", if (open) listOf(Turn("之前", "OK", "succeeded", groups = listOf("phone", "web", "sandbox"))) else emptyList())
        m
    }

    /** 每种组合各组都Expand时的系统Notes词(收着时的Look见 layeredSurfaces)。 */
    @Test fun systemPromptPerCombination() {
        for ((name, c) in combos) {
            val m = offered(c)
            PromptSurface.check("system/$name", PromptSurface.system(m.system!!, m.tools))
        }
    }

    @Test fun toolDefinitions() {
        // 同名Tools按本任务有几块屏可能有几种定义(多一个 surface 参数),入口Tools收着时另有短Speak明:每种都列出
        val all = combos.values.flatMap { offered(it).tools + offered(it, open = false).tools }
            .distinctBy { it.name + it.description + it.parametersJsonSchema }.sortedBy { it.name }
        PromptSurface.check("tools", PromptSurface.tools(all))
    }

    /**
     * 分层之后各情形Down第一次请求的全貌(系统Notes词 + 每个Tools的定义全文),组合同 everything", "按产品路径不给确认Tools:
     * chat 只Chat(都收着)", "phone / web Up一轮用过那一组(开局Expand)", "all 三组都Expand。LargeSmall另写进 layers/sizes。
     */
    @Test fun layeredSurfaces() {
        val c = combos.getValue("everything")
        val sizes = StringBuilder()
        for ((name, groups) in LAYERS) {
            val m = FakeRequestCapture()
            val prior = if (groups.isEmpty()) emptyList() else listOf(Turn("之前", "OK", "succeeded", groups = groups))
            runBlocking { AgentLoop(m, c.tools(), SystemPrompt.identity(), flags = c.flags, memory = c.memory, confirmations = null).run("t", prior) }
            PromptSurface.check("layers/$name", PromptSurface.layer(m.system!!, m.tools))
            val system = m.system!!.toByteArray().size
            val tools = m.tools.sumOf { (it.name + it.description + it.parametersJsonSchema).toByteArray().size }
            val tokens = TokenEstimate.of(listOf(com.wangzan101.vexia_zovex.core.model.Message(com.wangzan101.vexia_zovex.core.model.Role.User,
                listOf(Part.Text(m.system!! + m.tools.joinToString(" ") { it.name + it.description + it.parametersJsonSchema })), com.wangzan101.vexia_zovex.core.model.Author.Vexia Zovex)))
            sizes.appendLine("$name: system $system bytes, ${m.tools.size} tools $tools bytes, total ${system + tools} bytes, ~$tokens tokens")
        }
        print(sizes)
        PromptSurface.check("layers/sizes", sizes.toString())
    }

    @Test fun rolePrompts() {
        PromptSurface.check("roles", PromptSurface.roles())
    }

    /** Persona层:固定头尾和正文的全文,审Change动时直接看差在哪。NonePersona时其余金样不受影响。 */
    @Test fun personaLayer() {
        PromptSurface.check("persona/layer", com.wangzan101.vexia_zovex.core.prompt.PersonaPrompt.layer("TestPersona", "先给Conclusion,再Expand;少用感叹号。")!!)
    }

    /** Change了Nickname之后Model多看到", "看到不一样的那几段:身份那一段", "「Vexia Zovex 是 App 的Name」的Speak明", "Persona层的固定头。 */
    @Test fun personaRenamed() {
        val identity = SystemPrompt.identity("辉夜").substringBefore("\n\nPrinciples:")
        val layer = com.wangzan101.vexia_zovex.core.prompt.PersonaPrompt.layer("TestPersona", "先给Conclusion。", assistant = "辉夜")!!.substringBefore("\n\nWhat the persona may change")
        PromptSurface.check("persona/renamed", identity + "\n\n---\n\n" + layer)
    }

    /** 带选项的Persona层:固定头尾 + 选项的句子 + User写的。 */
    @Test fun personaLayerWithOptions() {
        val style = com.wangzan101.vexia_zovex.core.prompt.PersonaStyle(
            base = com.wangzan101.vexia_zovex.core.prompt.PersonaStyle.Base.Crisp,
            emoji = com.wangzan101.vexia_zovex.core.prompt.PersonaStyle.Level.Less,
            length = com.wangzan101.vexia_zovex.core.prompt.PersonaStyle.Level.Less,
            progress = com.wangzan101.vexia_zovex.core.prompt.PersonaStyle.Level.Less,
        )
        PromptSurface.check("persona/layer-options", com.wangzan101.vexia_zovex.core.prompt.PersonaPrompt.layer("TestPersona", "先给Conclusion,再Expand;少用感叹号。", style)!!)
    }

    @Test fun feedbackFromTools() {
        PromptSurface.check("feedback-tools", runBlocking { PromptSurfaceFeedback.tools() })
    }

    @Test fun feedbackFromLoop() {
        PromptSurface.check("feedback-loop", PromptSurfaceFeedback.loop())
    }

    private object NoRecords : com.wangzan101.vexia_zovex.core.run.record.RunRecords {
        override suspend fun summary(runId: String): com.wangzan101.vexia_zovex.core.run.record.RunSummary? = null
        override suspend fun events(runId: String) = emptyList<com.wangzan101.vexia_zovex.core.run.record.RunEvent>()
    }

    /** 只回一个 finish:Remember开工那次请求的系统Notes词和Tools。 */
    private class FakeRequestCapture : com.wangzan101.vexia_zovex.core.model.ChatModel {
        override val capabilities = com.wangzan101.vexia_zovex.core.model.Capabilities(toolCalls = true, vision = false, contextTokens = 128_000, reasoning = false)
        var system: String? = null
        var tools: List<com.wangzan101.vexia_zovex.core.model.ToolSpec> = emptyList()
        override suspend fun complete(system: String, messages: List<com.wangzan101.vexia_zovex.core.model.Message>, tools: List<com.wangzan101.vexia_zovex.core.model.ToolSpec>): ModelReply {
            if (this.system == null) { this.system = system; this.tools = tools }
            return com.wangzan101.vexia_zovex.core.testing.answerReply("ok")
        }
    }
}
