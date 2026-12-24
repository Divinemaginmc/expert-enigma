package com.wangzan101.vexia_zovex.core.model

import com.wangzan101.vexia_zovex.core.agent.AgentLoop

/**
 * 插话打断流式Reply之后发给Model的历史(见 AgentLoop.keepInterrupted):User的话,
 * 被打断的那段只有Text的Reply(句子可能断在半截,Don’t send思考和Calls),接着插话和运行时Status两条UserMessages。
 * 各Providers的适配器都要把它原样转成合法的请求。
 */
internal object InterruptedHistory {
    const val ASK = "Detailed介绍一Down光合作用"
    const val PARTIAL = "光合作用是绿色植物利用光能,把二氧化碳和水"
    val STEER = "${AgentLoop.STEER_MARKER}\nBrief点"
    const val RUNTIME = "Current place: no screen or page read yet"

    val messages = listOf(
        Message(Role.User, listOf(Part.Text(ASK)), Author.User),
        Message(Role.Assistant, listOf(Part.Text(PARTIAL)), Author.Vexia Zovex),
        Message(Role.User, listOf(Part.Text(STEER)), Author.User),
        Message(Role.User, listOf(Part.Text(RUNTIME)), Author.Vexia Zovex),
    )
}
