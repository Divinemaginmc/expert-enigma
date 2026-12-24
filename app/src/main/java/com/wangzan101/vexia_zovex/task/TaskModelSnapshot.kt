package com.wangzan101.vexia_zovex.task

import com.wangzan101.vexia_zovex.core.agent.RetryingChatModel
import com.wangzan101.vexia_zovex.core.model.ChatModel
import com.wangzan101.vexia_zovex.core.model.ModelRole
import com.wangzan101.vexia_zovex.core.model.ModelSession
import com.wangzan101.vexia_zovex.settings.ModelChoice
import com.wangzan101.vexia_zovex.settings.Provider
import com.wangzan101.vexia_zovex.settings.ProviderStore
import com.wangzan101.vexia_zovex.settings.effectiveRoles
import com.wangzan101.vexia_zovex.settings.lightFallbackChain
import com.wangzan101.vexia_zovex.settings.mainFallbackChain
import com.wangzan101.vexia_zovex.settings.mainProviderId
import com.wangzan101.vexia_zovex.settings.primaryModelFor
import com.wangzan101.vexia_zovex.settings.untestedMainProvider
import com.wangzan101.vexia_zovex.settings.usableMainChoice
import com.wangzan101.vexia_zovex.settings.visionFallbackChain

/** 一次任务不可变的Model路由；任务From后SettingsorConversations覆盖再变也不会Change这份实例。 */
data class TaskModelSnapshot(
    val main: ChatModel?,
    val light: ChatModel?,
    val vision: ChatModel?,
    val mainFallbacks: List<ChatModel> = emptyList(),
    val lightFallbacks: List<ChatModel> = emptyList(),
    val visionFallbacks: List<ChatModel> = emptyList(),
    val retestProvider: Provider? = null,
    val routeLightSeparately: Boolean = true,
    val conversationChoice: ModelChoice? = null,
) {
    /**
     * 任务主循环之外的一次性Calls(起Title", "收尾交代", "结局判定", "Memory提取……)用的Model:自带这个Roles的备援链和Retry,
     * 和 [com.wangzan101.vexia_zovex.settings.modelFor] 同一套。主循环自己管备援,用 [main] / [light] 本身。
     */
    val oneShotMain: ChatModel? get() = main?.let { RetryingChatModel(listOf(it) + mainFallbacks) }
    val oneShotLight: ChatModel? get() = light?.let { RetryingChatModel(listOf(it) + lightFallbacks) }

    companion object {
        /** 在同一个 ProviderStore 锁内解析一次完整路由，避免Settings写入拼出半New半旧的Fast照。 */
        fun capture(
            store: ProviderStore,
            session: ModelSession,
            mainOverride: ModelChoice? = null,
            mainEffort: String? = null,
        ): TaskModelSnapshot =
            synchronized(store) {
                val choices = store.effectiveRoles(mainOverride, mainEffort)
                val mainFallbacks = store.mainFallbackChain(session, mainOverride, mainEffort)
                TaskModelSnapshot(
                    main = store.primaryModelFor(ModelRole.Main, session, mainOverride, mainEffort),
                    light = store.primaryModelFor(ModelRole.Light, session, mainOverride, mainEffort),
                    vision = store.primaryModelFor(ModelRole.Vision, session, mainOverride, mainEffort),
                    mainFallbacks = mainFallbacks.toList(),
                    lightFallbacks = store.lightFallbackChain(session, mainOverride, mainEffort).toList(),
                    visionFallbacks = store.visionFallbackChain(session, mainOverride, mainEffort).toList(),
                    retestProvider = store.untestedMainProvider(mainOverride),
                    routeLightSeparately = !choices.sameModel(ModelRole.Main, ModelRole.Light),
                    conversationChoice = store.usableMainChoice(mainOverride),
                )
            }
    }
}
