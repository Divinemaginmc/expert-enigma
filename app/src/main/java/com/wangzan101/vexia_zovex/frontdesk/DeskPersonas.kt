package com.wangzan101.vexia_zovex.frontdesk

import com.wangzan101.vexia_zovex.VexiaZovexApp
import com.wangzan101.vexia_zovex.core.frontdesk.DeskPersona
import com.wangzan101.vexia_zovex.core.prompt.PersonaPrompt
import com.wangzan101.vexia_zovex.settings.FeatureFlags

/**
 * 前台此刻用的Persona,和Background任务取法一样(见 RunPrepStages):Settings里选的In use的那一套,对所有Conversations一样;
 * Persona功能关着", "or没选时是Default的Nickname", "NonePersona层。Chat每一轮", "通话每次接通时取一次。
 */
fun deskPersona(app: VexiaZovexApp): DeskPersona {
    val persona = if (FeatureFlags.get(app).persona()) app.personas.active() else null
    val assistant = PersonaPrompt.nickname(persona?.nickname)
    return DeskPersona(assistant, persona?.let { PersonaPrompt.layer(it.name, it.prompt, it.style, assistant) })
}
