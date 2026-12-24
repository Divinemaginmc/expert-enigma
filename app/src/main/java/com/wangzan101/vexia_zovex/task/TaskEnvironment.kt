package com.wangzan101.vexia_zovex.task

import android.content.Context
import com.wangzan101.vexia_zovex.core.model.decision.DecisionModel
import com.wangzan101.vexia_zovex.core.model.ChatModel
import com.wangzan101.vexia_zovex.core.model.ModelRole
import com.wangzan101.vexia_zovex.core.model.ModelSession
import com.wangzan101.vexia_zovex.settings.DecisionSettings
import com.wangzan101.vexia_zovex.settings.ModelChoice
import com.wangzan101.vexia_zovex.settings.ProviderStore
import com.wangzan101.vexia_zovex.settings.lightFallbackChain
import com.wangzan101.vexia_zovex.settings.modelFor
import com.wangzan101.vexia_zovex.settings.visionFallbackChain
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine

/**
 * 任务从 App 拿的:Model从哪来", "评测钩子", "ShowMedium的任务此刻有None屏幕画面。整个进程一份,由 App 给出;
 * TestUse掉里面的Model source与钩子。
 */
class TaskEnvironment {
    /** ShowMedium的任务的Virtual display编号;None任务", "or还没建过屏(用到System command", "事件Toolsor第一次Open app 时才建)时为 -1。 */
    val agentDisplayId = MutableStateFlow(-1)
    /** ShowMedium的任务已经在Virtual displayUpOpen过 App(屏建OK了不算:只跑System command时屏是空的)。 */
    val agentAppShown = MutableStateFlow(false)
    /** ShowMedium的任务正In useBuilt-in browser(画Medium画要ShowWeb画面)。 */
    val webScreenOpen = MutableStateFlow(false)
    /** 画Medium画有画面可看:Virtual displayUpOpen过 App,orIn useBuilt-in browser。只建了空屏的任务不算。 */
    val previewOpen: Flow<Boolean> = combine(agentAppShown, webScreenOpen) { app, web -> app || web }

    // 三个工厂的 ModelSession 是这次Calls属于的Conversations(ModelSession.of(Conversations id)):同一段Conversations里建的Model都给同一个,
    // Providers要会话号的就照它路由", "复用缓存

    /** Main modelFromSettings里的ModelConfiguring;Test可Use成ScriptModel。 */
    @Volatile var modelFactory: (Context, ModelSession) -> ChatModel? = defaultModelFactory
    /** Light model(列OKStandard等);为空时由Main model兼任。TestUseMain model时一并Use掉,免得调到Settings里的真Model。 */
    @Volatile var lightModelFactory: (Context, ModelSession) -> ChatModel? = defaultLightModelFactory
    /** 视觉Model(Check时看Screenshot);Settings里NoneCan see images的Model时为空。 */
    @Volatile var visionModelFactory: (Context, ModelSession) -> ChatModel? = defaultVisionModelFactory
    /** 视觉Model备援链 */
    @Volatile var visionFallbackFactory: (Context, ModelSession) -> List<ChatModel> = defaultVisionFallbackFactory
    /** Light model备援链 */
    @Volatile var lightFallbackFactory: (Context, ModelSession) -> List<ChatModel> = defaultLightFallbackFactory
    /** 独立的决策API type,不占主/视觉/轻量Roles。Test可注入;替UseMain model时不隐式Calls真实决策Server。 */
    @Volatile var decisionModelFactory: (Context) -> DecisionModel? = defaultDecisionModelFactory

    fun decisionModel(context: Context): DecisionModel? =
        if (modelFactory !== defaultModelFactory && decisionModelFactory === defaultDecisionModelFactory) null
        else decisionModelFactory(context)

    /**
     * 任务From唯一的ModelFast照。DefaultSource按Conversations覆盖解析；替UseMain model的Test/评测完全不触真实 ProviderStore，
     * 只Use显式注入的其余工厂，避免Default工厂偷偷回调Settings里的Providers。
     */
    fun modelSnapshot(
        context: Context,
        session: ModelSession,
        mainOverride: ModelChoice? = null,
        mainEffort: String? = null,
    ): TaskModelSnapshot {
        if (modelFactory !== defaultModelFactory) {
            return TaskModelSnapshot(
                main = modelFactory(context, session),
                light = if (lightModelFactory !== defaultLightModelFactory) lightModelFactory(context, session) else null,
                vision = if (visionModelFactory !== defaultVisionModelFactory) visionModelFactory(context, session) else null,
                lightFallbacks = if (lightFallbackFactory !== defaultLightFallbackFactory) lightFallbackFactory(context, session).toList() else emptyList(),
                visionFallbacks = if (visionFallbackFactory !== defaultVisionFallbackFactory) visionFallbackFactory(context, session).toList() else emptyList(),
                routeLightSeparately = true,
                conversationChoice = mainOverride,
            )
        }
        val captured = TaskModelSnapshot.capture(ProviderStore.get(context), session, mainOverride, mainEffort)
        return captured.copy(
            light = if (lightModelFactory !== defaultLightModelFactory) lightModelFactory(context, session) else captured.light,
            vision = if (visionModelFactory !== defaultVisionModelFactory) visionModelFactory(context, session) else captured.vision,
            lightFallbacks = if (lightFallbackFactory !== defaultLightFallbackFactory) lightFallbackFactory(context, session).toList() else captured.lightFallbacks,
            visionFallbacks = if (visionFallbackFactory !== defaultVisionFallbackFactory) visionFallbackFactory(context, session).toList() else captured.visionFallbacks,
        )
    }

    /** 评测跑器用的钩子;产品里全是DefaultValue。 */
    val evalHooks = EvalHooks()

    /** 给出进程里那一份的 Application。 */
    interface Owner {
        val tasks: TaskEnvironment
    }

    companion object {
        val defaultModelFactory: (Context, ModelSession) -> ChatModel? = { c, s -> ProviderStore.get(c).modelFor(ModelRole.Main, s) }
        val defaultLightModelFactory: (Context, ModelSession) -> ChatModel? = { c, s -> ProviderStore.get(c).modelFor(ModelRole.Light, s) }
        val defaultVisionModelFactory: (Context, ModelSession) -> ChatModel? = { c, s -> ProviderStore.get(c).modelFor(ModelRole.Vision, s) }
        val defaultVisionFallbackFactory: (Context, ModelSession) -> List<ChatModel> = { c, s -> ProviderStore.get(c).visionFallbackChain(s) }
        val defaultLightFallbackFactory: (Context, ModelSession) -> List<ChatModel> = { c, s -> ProviderStore.get(c).lightFallbackChain(s) }
        val defaultDecisionModelFactory: (Context) -> DecisionModel? = { c -> DecisionSettings.get(c).createModel() }

        fun of(context: Context): TaskEnvironment = (context.applicationContext as Owner).tasks
    }
}
