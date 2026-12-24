package com.wangzan101.vexia_zovex.core.tool

/**
 * Tools在自己的 execute 里等UserAnswer一句话(自身Actions的同一次Approve)。
 * None可问的人(None人Value守", "超时", "渠道None法Answer)时Back null;Calls方必须按Refuse处理,绝不AutomaticApprove。
 */
internal interface AskPort {
    suspend fun awaitAnswer(prompt: String, options: List<String>?): String?
}
