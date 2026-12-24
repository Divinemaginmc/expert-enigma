package com.wangzan101.vexia_zovex.task

import com.wangzan101.vexia_zovex.DeviceTaskState
import com.wangzan101.vexia_zovex.core.model.Capabilities
import com.wangzan101.vexia_zovex.core.model.ChatModel
import com.wangzan101.vexia_zovex.core.model.Message
import com.wangzan101.vexia_zovex.core.model.ModelReply
import com.wangzan101.vexia_zovex.core.model.Part
import com.wangzan101.vexia_zovex.core.model.StopReason
import com.wangzan101.vexia_zovex.core.model.ToolSpec
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicInteger

/** 真机Test用的ScriptModel:每次 complete 先报到(第几次", "收到的历史),再等Test喂NextTool calling。 */
class ScriptedModel : ChatModel {
    class Call(val number: Int, val messages: List<Message>)

    // 窗口给足:这里测的是任务流程,不测压缩;64K 时ToolsSpeak明加Up整屏Read会越过压缩触发点,连最New的Reading the screen也被裁掉
    override val capabilities = Capabilities(toolCalls = true, vision = false, contextTokens = 128_000, reasoning = false)
    private val calls = Channel<Call>(Channel.UNLIMITED)
    private val replies = Channel<List<Part>>(Channel.UNLIMITED)
    private val n = AtomicInteger()
    /** 收到的Done前Check请求次数。 */
    val verifierRequests = AtomicInteger()
    /** Stop后写交代的请求次数;回 [stopSummary](Default空白,交代按Records直接拼),不占Script也不计次。 */
    val summaryRequests = AtomicInteger()
    @Volatile var stopSummary: String = " "
    /** Check的固定Answer;DefaultPass。 */
    @Volatile var verdict: String = PASS
    /**
     * 从界面发起的任务在提议第一个Tool calling时,会另问一次Model「User是在讨论", "要读还是要Actions」;没配Light model时问的就是这个Model。
     * Default固定Answer ACT(TestScript都是Actions任务),不占Script也不计次;要测别的判断时Change成 READ / DISCUSS,
     * 设为 null 时这一问和别的Calls一样要Test来喂。
     */
    @Volatile var intent: String? = "ACT"

    override suspend fun complete(system: String, messages: List<Message>, tools: List<ToolSpec>): ModelReply {
        // Background另问的一次(起Title", "写交代", "判意图", "Check", "判分", "任务阶段……)不占Script,见 [SideCalls]
        if (!SideCalls.isMain(system)) {
            fun text(t: String) = ModelReply(listOf(Part.Text(t)), StopReason.EndTurn, null)
            when {
                SideCalls.isRole(system, "verifier") -> { verifierRequests.incrementAndGet(); return text(verdict) }
                SideCalls.isRole(system, "stop_summary") -> { summaryRequests.incrementAndGet(); return text(stopSummary) }
                // intent 设为 null 时判意图那一问交给Test来喂
                SideCalls.isRole(system, "intent_gate") -> intent?.let { return text(it) }
                else -> return text(SideCalls.reply(system))
            }
        }
        calls.send(Call(n.incrementAndGet(), messages))
        val parts = replies.receive()
        return ModelReply(parts, if (parts.any { it is Part.ToolCall }) StopReason.ToolUse else StopReason.EndTurn, null)
    }

    /** [say] 是Model在这一步顺带Speak的话(界面UpShow在步骤Down面)。 */
    fun feed(name: String, args: String = "{}", say: String? = null) =
        replies.trySend(listOfNotNull(say?.let { Part.Text(it) }, Part.ToolCall("c${n.get()}", name, args)))

    /** Don’t sendCalls的Reply:交给User的最终Answer,任务就此Until(核对没对Up时会被退回一次)。 */
    fun answer(text: String) = replies.trySend(listOf(Part.Text(text)))

    companion object {
        const val PASS = " ""{"checks": [{"criterion": "屏幕UpShow了要的结果", "status": "met", "quote": null}], "verdict": "pass", "reason": "Script"}" ""
        const val CANNOT_VERIFY = " ""{"checks": [{"criterion": "屏幕UpShow了要的结果", "status": "unknown", "quote": null}], "verdict": "cannot_verify", "reason": "Script:看不到结果"}" ""
    }

    fun awaitCall(): Call = runBlocking {
        withTimeoutOrNull(30_000) { calls.receive() } ?: error("model not called; task state ${DeviceTaskState.state.value}")
    }
}
