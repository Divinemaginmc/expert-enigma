package com.wangzan101.vexia_zovex.frontdesk

import com.wangzan101.vexia_zovex.VexiaZovexApp
import com.wangzan101.vexia_zovex.chat.ConversationTitler
import com.wangzan101.vexia_zovex.core.assembly.DeskToolIndex
import com.wangzan101.vexia_zovex.core.frontdesk.DeskBrain
import com.wangzan101.vexia_zovex.core.frontdesk.DeskPrompt
import com.wangzan101.vexia_zovex.core.frontdesk.DeskToolSet
import com.wangzan101.vexia_zovex.core.frontdesk.DeskTools
import com.wangzan101.vexia_zovex.core.frontdesk.LlmBrain
import com.wangzan101.vexia_zovex.core.model.ModelSession
import com.wangzan101.vexia_zovex.diag.VexiaZovexLog
import com.wangzan101.vexia_zovex.i18n.AppLanguage
import com.wangzan101.vexia_zovex.settings.ModelChoice
import kotlinx.coroutines.withContext

/**
 * 按此刻Settings里的ModelNew造一个Conversations [conversationId] 的Text前台(Chat页和外部入口用同一个);没配Model时为 null。
 * 每一轮(回话", "汇报)都New造一个,所以Settings里Use了Model,Down一句就用New的。
 * [via] 是User此刻经哪个别的 AI 在Speak(外部入口);在 Vexia Zovex 里Speak时为 null。
 */
fun textDeskBrain(app: VexiaZovexApp, conversationId: String, mainOverride: ModelChoice?, via: String? = null): DeskBrain? {
    val session = ModelSession.of(conversationId)
    val model = deskModel(app, session, mainOverride, app.conversations.runReasoningEffort(conversationId)) ?: return null
    return LlmBrain(
        model,
        DeskPrompt.user(spoken = false, persona = deskPersona(app), toolIndex = DeskToolIndex.text, via = via),
        DeskTools.specs(DeskToolSet.User).map(LlmBrain::toolSpec),
        background = app.desks.background(conversationId),
        log = { VexiaZovexLog.w("VexiaZovexDesk", it) },
        // 「嘴Up答应了却没开工」的检查用Light model,没配时用前台自己的
        judge = app.tasks.modelSnapshot(app, session, mainOverride).oneShotLight ?: model,
    )
}

/** 前台接的New chat不经任务那边起Title,按第一句话起一次;Light model在前,Main model兜底,用量记在这条ConversationsUp。 */
suspend fun titleDeskConversation(app: VexiaZovexApp, conversationId: String, first: String) {
    val conversations = app.conversations
    withContext(conversations.meter(conversationId)) {
        ConversationTitler.ensure(conversations, conversationId, first, {
            val models = app.tasks.modelSnapshot(session = ModelSession.of(conversationId), context = app,
                mainOverride = conversations.settings(conversationId).main)
            listOfNotNull(models.oneShotLight, models.oneShotMain)
        }, language = AppLanguage.resolved(app).tag)
    }
}
