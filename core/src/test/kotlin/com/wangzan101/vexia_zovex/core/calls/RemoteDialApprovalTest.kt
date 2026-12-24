package com.wangzan101.vexia_zovex.core.calls

import com.wangzan101.vexia_zovex.core.agent.AgentLoop
import com.wangzan101.vexia_zovex.core.agent.FakeModel
import com.wangzan101.vexia_zovex.core.agent.TaskState
import com.wangzan101.vexia_zovex.core.assembly.toolDispatcher
import com.wangzan101.vexia_zovex.core.model.ModelReply
import com.wangzan101.vexia_zovex.core.model.Part
import com.wangzan101.vexia_zovex.core.model.Role
import com.wangzan101.vexia_zovex.core.model.StopReason
import com.wangzan101.vexia_zovex.core.run.Attendance
import com.wangzan101.vexia_zovex.core.run.Delivery
import com.wangzan101.vexia_zovex.core.run.DeliveryState
import com.wangzan101.vexia_zovex.core.run.Interaction
import com.wangzan101.vexia_zovex.core.run.RunId
import com.wangzan101.vexia_zovex.core.run.RunInbox
import com.wangzan101.vexia_zovex.core.run.RunOrigin
import com.wangzan101.vexia_zovex.core.run.RunProvenance
import com.wangzan101.vexia_zovex.core.run.RunSpec
import com.wangzan101.vexia_zovex.core.safety.gate.ConfirmationGate
import com.wangzan101.vexia_zovex.core.screen.vision.LocScreen
import com.wangzan101.vexia_zovex.core.testing.answerReply
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 不在Phone旁的机主任务:拨号在机主的渠道里问(回「1」Approve);Scheduled task问不到人就不拨;Answer", "Hang up不问。 */
@OptIn(ExperimentalCoroutinesApi::class)
class RemoteDialApprovalTest {
    private class Calls : PhoneCallPort {
        val done = mutableListOf<String>()
        override suspend fun state() = JsonObject(emptyMap())
        override suspend fun dial(number: String, simId: String?, task: PhoneCallTask?, ownerConversationId: String?): JsonObject { done += "dial $number"; return JsonObject(emptyMap()) }
        override suspend fun answer(callId: String): JsonObject { done += "answer $callId"; return JsonObject(emptyMap()) }
        override suspend fun hangup(callId: String): JsonObject { done += "hangup $callId"; return JsonObject(emptyMap()) }
        override suspend fun takeover() = JsonObject(emptyMap())
    }

    /** 机主绑定的渠道:RememberSend去的提问。 */
    private class Chat : Interaction {
        val asks = mutableListOf<Delivery.Ask>()
        override val remote = true
        override suspend fun publish(ask: Delivery.Ask): DeliveryState { asks += ask; return DeliveryState.Delivered }
        override fun resolved(askId: String) = Unit
    }

    private var seq = 0
    private fun call(name: String, args: String) = ModelReply(listOf(Part.ToolCall("c${++seq}", name, args)), StopReason.ToolUse, null)
    private fun dial() = call("phone_call_dial", " ""{"number":"10086"}" "")
    private fun FakeModel.result(i: Int): JsonObject =
        Json.parseToJsonElement(requests[i].last { it.role == Role.Tool }.parts.filterIsInstance<Part.ToolResult>().first().content).jsonObject

    private fun loop(m: FakeModel, calls: Calls, interaction: Interaction? = null) = if (interaction == null)
        AgentLoop(m, toolDispatcher(LocScreen(), phoneCalls = calls), "BASE", confirmations = ConfirmationGate())
    else AgentLoop(m, toolDispatcher(LocScreen(), phoneCalls = calls), "BASE", confirmations = ConfirmationGate(), interaction = interaction)

    private fun spec(origin: RunOrigin, attendance: Attendance) = RunSpec(RunId("r"), "打Phone", "th", provenance = RunProvenance(origin, attendance))

    @Test fun ownerChannelTaskAsksInTheChatAndDialsAfterOne() = runTest {
        val calls = Calls()
        val chat = Chat()
        val l = loop(FakeModel(dial(), call("phone_call_hangup", " ""{"call_id":"x"}" ""), answerReply("OK了")), calls, chat)
        val run = async { l.run(spec(RunOrigin.Channel, Attendance.Reachable), RunInbox()) }
        runCurrent()
        assertTrue(l.state.value is TaskState.WaitingConfirmation)
        assertTrue(chat.asks.single().text, "10086" in chat.asks.single().text)
        l.answerConfirmation(true)
        run.await()
        // Hang up不问
        assertEquals(listOf("dial 10086", "hangup x"), calls.done)
    }

    @Test fun scheduledTaskAsksTheBoundChatOrHoldsTheCall() = runTest {
        // 绑了渠道:问那里,Decline就不拨
        val chat = Chat()
        val asked = Calls()
        val l = loop(FakeModel(dial(), answerReply("OK了")), asked, chat)
        val run = async { l.run(spec(RunOrigin.Trigger, Attendance.Unattended), RunInbox()) }
        runCurrent()
        assertEquals(1, chat.asks.size)
        l.answerConfirmation(false)
        run.await()
        assertEquals(emptyList<String>(), asked.done)
        // None渠道可问:这一步不做,告诉Model在等机主
        val held = Calls()
        val m = FakeModel(dial(), answerReply("OK了"))
        loop(m, held).run(spec(RunOrigin.Trigger, Attendance.Unattended), RunInbox())
        assertEquals(emptyList<String>(), held.done)
        assertEquals("approval_unavailable", m.result(1)["error"]!!.jsonPrimitive.content)
    }
}
