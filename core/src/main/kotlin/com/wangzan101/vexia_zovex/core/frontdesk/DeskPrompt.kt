package com.wangzan101.vexia_zovex.core.frontdesk

import com.wangzan101.vexia_zovex.core.prompt.PersonaPrompt
import com.wangzan101.vexia_zovex.core.prompt.Prompts

/**
 * 前台用的Persona,和Background任务同一套:[assistant] 是助理的Nickname(Default Vexia Zovex),[layer] 是拼OKPersona层
 * ([PersonaPrompt.layer],没选Personaor全Default时为 null)。
 */
data class DeskPersona(val assistant: String = PersonaPrompt.DEFAULT_NICKNAME, val layer: String? = null)

/**
 * 前台的系统Notes词:和User本人Talk一份,在Phone里替主人Talk一份。
 * 口语场景(Voice call", "Phone)在最前面加 [LlmBrain.SPOKEN_STYLE];
 * Phone版把本次任务简报和通话规则原样填进去,里面即使带 {{…}} 也按原文保留。
 */
object DeskPrompt {
    /**
     * 和User本人Talk的前台Notes词;[spoken] 为真时要求按Read aloud的方式写Reply。分层和Background一样:
     * 角色Speak明(Nickname进第一句)→ Change了Nickname时的Speak明(`persona/renamed.md`)→ Persona层 → 任务Tools索引。
     * 同一套Persona逐字节一样;DefaultPersona时NoneMedium间两层。
     *
     * [toolIndex] 是任务那边能用的Tools清单,由Calls方从装配层现Generate后传进来
     * ([com.wangzan101.vexia_zovex.core.assembly.DeskToolIndex]):前台这边按规矩不认识Capabilities,索引每次一样,
     * Notes词缓存不受影响。传空串(or不传)就Don’t send这一段。
     *
     * [via] 是User此刻经哪个别的 AI 在Speak(外部入口,如 Claude):角色Speak明后面多一段(`roles/front_desk_via.md`),
     * Speak明User看不到卡片和进度条", "回话要Speak全;在 Vexia Zovex 里Speak时为 null。
     *
     * 写成Text时([spoken] 为假)多一段 `roles/front_desk_text.md`:一轮只留Last开口那一步的话(见 ReplyContext.nextRound),
     * 前台得知道看到Tools结果后再开口就要Speak全。Read aloud时Speak出口的都已经Listen到了,None这一段。
     */
    fun user(spoken: Boolean, persona: DeskPersona = DeskPersona(), toolIndex: String = " ", via: String? = null): String {
        // Nickname落在Persona围栏之外,这里自己再清洗一遍,不指望Calls方洗过
        val name = PersonaPrompt.nickname(persona.assistant)
        val body = listOfNotNull(
            Prompts.fill(Prompts.role("front_desk"), mapOf("assistant" to name)),
            if (spoken) null else Prompts.role("front_desk_text").trimEnd(),
            via?.let { Prompts.fill(Prompts.role("front_desk_via"), mapOf("client" to client(it))) },
            if (name == PersonaPrompt.DEFAULT_NICKNAME) null else Prompts.fill(Prompts.read("persona/renamed.md"), mapOf("assistant" to name)),
            persona.layer,
            toolIndex.ifBlank { null },
        ).joinToString("\n\n")
        return if (spoken) LlmBrain.SPOKEN_STYLE + "\n\n" + body else body
    }

    /** 别的 AI 的Name进Notes词前和Nickname一样清洗;洗完什么都不剩时叫它 another assistant(不能落成Default的 Vexia Zovex)。 */
    private fun client(raw: String): String =
        if (raw.any(Char::isLetterOrDigit)) PersonaPrompt.nickname(raw) else "another assistant"

    /** Phone里的前台Notes词:[brief] 是这通Phone的任务简报,[policy] 是通话规则,都逐字填入。 */
    fun phone(brief: String, policy: String): String =
        LlmBrain.SPOKEN_STYLE + "\n\n" +
            Prompts.fill(Prompts.role("front_desk_phone"), mapOf("brief" to brief, "policy" to policy))
}
