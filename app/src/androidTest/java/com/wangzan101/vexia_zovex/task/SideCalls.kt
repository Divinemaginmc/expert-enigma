package com.wangzan101.vexia_zovex.task

import com.wangzan101.vexia_zovex.core.prompt.Prompts

/**
 * Test用Model分辨「任务主流程的一步」和「Background另问的一次」(起Title", "写Stop交代", "判意图", "Check", "结局判分", "任务阶段……)。
 *
 * 不拿整段Notes词逐字比:旁路的Notes词会在前面or后面接UpLanguageInstructions", "把例子Use成别的Language,逐字比一变就认不出,
 * 认不出的那一问会吃掉Script里给主流程的一步,后面整串错位。这里按结构认:
 * - 主流程的系统Notes词都从身份Speak明开头([com.wangzan101.vexia_zovex.core.agent.SystemPrompt.identity]),
 *   Nickname可以Change,所以取Nickname后面那段;
 * - 某个旁路请求按它角色Notes词的第一句认(LanguageInstructions", "例子都不在第一句)。
 * New加一种旁路请求时None在这里登记:它不是主流程,[reply] 给它一个拿不到结果的Answer,Calls方照常退回DefaultHow-tos。
 */
object SideCalls {
    private val MAIN_MARK by lazy { Prompts.system("identity").substringAfter("{{assistant}}").lineSequence().first().trim() }

    /** 任务主流程的一步(Script要喂的那种)。 */
    fun isMain(system: String): Boolean = MAIN_MARK in system

    /** 是不是角色 [role](prompts/roles/[role].md)的那一问。 */
    fun isRole(system: String, role: String): Boolean = head(role) in system

    /** 旁路请求的固定Answer:各自能解析的最SmallReply;别的给空 JSON,Calls方按「没拿到结果」处理。 */
    fun reply(system: String): String = when {
        isRole(system, "task_stages") -> "[]"
        isRole(system, "conversation_title") -> "TestConversations"
        isRole(system, "intent_gate") -> "ACT"
        isRole(system, "verifier") -> ScriptedModel.PASS
        else -> "{}"
    }

    private fun head(role: String) = Prompts.role(role).lineSequence().first { it.isNotBlank() }.trim()
}
