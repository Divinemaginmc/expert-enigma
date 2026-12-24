package com.wangzan101.vexia_zovex.core.cap.channel

import com.wangzan101.vexia_zovex.core.capability.Capability
import com.wangzan101.vexia_zovex.core.capability.CapabilityKey
import com.wangzan101.vexia_zovex.core.capability.CapabilityStatus
import com.wangzan101.vexia_zovex.core.capability.PromptEnv
import com.wangzan101.vexia_zovex.core.prompt.Prompts
import com.wangzan101.vexia_zovex.core.tool.AgentTool
import com.wangzan101.vexia_zovex.core.tool.Args
import com.wangzan101.vexia_zovex.core.tool.Risk
import com.wangzan101.vexia_zovex.core.tool.ToolContext
import com.wangzan101.vexia_zovex.core.tool.ToolDef
import com.wangzan101.vexia_zovex.core.tool.ToolExecution
import com.wangzan101.vexia_zovex.core.tool.Verb
import com.wangzan101.vexia_zovex.core.tool.str
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * 把Task results投递到机主绑定的Messaging channels(WeChat", "Telegram", "Discord", "Slack)的出口;
 * 绑定校验", "去重与真实Send都在 app 一侧,core 只认这个API type。
 */
interface ChannelOwnerPort {
    /** 机主已绑定", "Now能收Messages的渠道 id;第一个是不指定渠道时的Default目标。 */
    fun channels(): List<String>

    /** [channel] 为空时发到Default渠道;指定了没绑定的渠道照实回报Unavailable。 */
    suspend fun send(text: String, channel: String? = null): ChannelOwnerResult
}

/**
 * 一次推送的结局。[Uncertain] 是「交给渠道了但没拿到确证」,与Error一样如实告诉Model,都不许AutomaticResend;
 * [message] 是给Model看的实话(Error原因", "Unavailable缘由),原样进结果。
 */
data class ChannelOwnerResult(val status: Status, val message: String? = null) {
    enum class Status { Delivered, Uncertain, Failed, Unavailable }
}

/**
 * 机主渠道推送Capabilities:机主绑了渠道", "app 一侧有投递出口时给Model channel_send_owner;发不发由Model按User的话决定。
 * Port为空时不出Tools", "不出段落(装配层据此决定装不装,见 TaskTools 里Package它的匿名 Provider)。
 */
internal class ChannelOwnerCapability(private val port: ChannelOwnerPort?) : Capability {
    override val id: String = CHANNEL_OWNER

    override fun status(): CapabilityStatus =
        if (port != null) CapabilityStatus.Available else CapabilityStatus.Unavailable("owner push channel not bound")

    override fun tools(): List<AgentTool> = if (port == null) emptyList() else channelOwnerAgentTools

    override fun sections(env: PromptEnv): List<String> {
        if (port == null || !env.isOpen(id) || SEND_OWNER !in env.offered) return emptyList()
        val bound = port.channels()
        val where = if (bound.isEmpty()) "No channel is bound right now; a send will report unavailable. "
            else "Bound channels: ${bound.joinToString()} (default: ${bound.first()}). "
        return listOf(SECTION_HEAD + where + SECTION_TAIL)
    }

    override fun onTaskStart(ctx: ToolContext) {
        port?.let { ctx[KEY] = it }
    }

    companion object {
        const val CHANNEL_OWNER = "channel_owner"
        const val SEND_OWNER = "channel_send_owner"
        /** 一次推送正文的Up限(字)。各渠道的单条长度由渠道自己切分。 */
        const val TEXT_MAX = 4000
        val KEY = CapabilityKey<ChannelOwnerPort>(CHANNEL_OWNER)

        /** 行为守则:Tools被供给时随系统Notes词给出。 */
        private const val SECTION_HEAD = "Owner channel push: the owner's messaging chat (WeChat, Telegram, Discord or Slack) can receive this task's result. " +
            "Use it only when the user asked to get the result or be told there, in any wording or turn. "
        private const val SECTION_TAIL =
            "Call channel_send_owner once, when the task is done, with only the final result and any honest uncertainty; " +
            "pass channel only when the user named one. " +
            "A delivered status means the channel accepted the text, not that the owner has read it. " +
            "If delivery fails or is uncertain, report exactly that and never resend on your own. " +
            "Never use a messaging app or a browser chat as a substitute for this tool."
    }
}

/** 这一Capabilities的AllTools;NoneStatus,Port在任务开局经 [ChannelOwnerCapability.KEY] 进ToolsContext。 */
internal val channelOwnerAgentTools: List<AgentTool> = listOf(ChannelSendOwner())

private class ChannelSendOwner : AgentTool {
    override val capability = ChannelOwnerCapability.CHANNEL_OWNER
    override val verb = Verb.ChannelSendOwner
    override val risk = Risk.Write
    override val offScreen = true
    override val logged = true
    override val def = ToolDef(
        ChannelOwnerCapability.SEND_OWNER,
        Prompts.tool(ChannelOwnerCapability.SEND_OWNER),
        mapOf(
            "text" to str("Final result text to deliver to the owner's bound chat."),
            "channel" to str("Which bound channel to use; omit for the default.", listOf("wechat", "telegram", "discord", "slack")),
        ),
        listOf("text"),
    )

    /** Capabilities没进装配(None出口)时Tools不在,双重确认。 */
    override fun available(ctx: ToolContext) = ctx[ChannelOwnerCapability.KEY] != null

    override suspend fun execute(a: Args, ctx: ToolContext): ToolExecution {
        val port = ctx[ChannelOwnerCapability.KEY]
            ?: return ToolExecution(buildJsonObject {
                put("ok", false)
                put("error", "channel_owner_unavailable")
                put("status", ChannelOwnerResult.Status.Unavailable.name.lowercase())
            })
        val text = a.str("text", min = 1, max = ChannelOwnerCapability.TEXT_MAX)!!
        val result = port.send(text, a.str("channel"))
        return ToolExecution(buildJsonObject {
            put("ok", result.status == ChannelOwnerResult.Status.Delivered)
            put("status", result.status.name.lowercase())
            result.message?.let { put("text", it) }
        })
    }
}
