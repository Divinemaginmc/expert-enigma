package com.wangzan101.vexia_zovex.frontdesk

import android.content.Context
import com.wangzan101.vexia_zovex.core.model.ChatModel
import com.wangzan101.vexia_zovex.core.agent.RetryingChatModel
import com.wangzan101.vexia_zovex.core.model.ModelRole
import com.wangzan101.vexia_zovex.core.model.ModelSession
import com.wangzan101.vexia_zovex.settings.ModelChoice
import com.wangzan101.vexia_zovex.settings.ProviderStore
import com.wangzan101.vexia_zovex.settings.effectiveRoles
import com.wangzan101.vexia_zovex.settings.fallbackChain
import com.wangzan101.vexia_zovex.settings.primaryModelFor
import com.wangzan101.vexia_zovex.settings.modelForRoleConfig
import com.wangzan101.vexia_zovex.voice.model.ThinkModel
import com.wangzan101.vexia_zovex.voice.model.VoiceModelEnvironment
import com.wangzan101.vexia_zovex.voice.model.VoiceSelections

/**
 * 前台(Chat和通话)用的思考Model:按「Call mode」里选的自定/轻/Main model及其备援链构建。
 * 选了Light model但没配时退回Main model(并按开关带UpMain model备援链)。Main model都没配or自定Model未配时Back null。
 * 一律Package一层 [RetryingChatModel]:一时的故障先在同一个ModelUpRetry,再Use备援,和任务主循环同一套规则;只有一个Model也Retry。
 */
fun deskModel(
    context: Context,
    session: ModelSession = ModelSession.fresh(),
    mainOverride: ModelChoice? = null,
    mainEffort: String? = null,
    /** 把每个RolesLast的思考档位过一遍(AI calls用 [phoneEffortCap]);自定Model", "Main model", "Light model都Worked。 */
    effortCap: ((String?) -> String?)? = null,
): ChatModel? {
    val selections = VoiceModelEnvironment.get(context).catalog.state.value.selections
    val store = ProviderStore.get(context)
    return resolveDeskModel(store, selections, session, mainOverride, mainEffort, effortCap)
}

/**
 * AI calls的思考档位:Other party在线Up等着,一句ReplyThinkOK几秒就冷场了。比 low 慢的档位(含没设档位", "走ProvidersDefault的)
 * 都按 low 请求,已经是 none / minimal / low 的不动;Model不认 low 时照旧Don’t send档位。
 */
val phoneEffortCap: (String?) -> String? = { effort -> if (effort in FAST_EFFORTS) effort else "low" }

private val FAST_EFFORTS = setOf("none", "minimal", "low")

internal fun resolveDeskModel(
    store: ProviderStore,
    selections: VoiceSelections,
    session: ModelSession = ModelSession.fresh(),
    mainOverride: ModelChoice? = null,
    mainEffort: String? = null,
    effortCap: ((String?) -> String?)? = null,
): ChatModel? {
    val models = resolveDeskModelList(store, selections, session, mainOverride, mainEffort, effortCap)
    return if (models.isEmpty()) null else RetryingChatModel(models)
}

internal fun resolveDeskModelList(
    store: ProviderStore,
    selections: VoiceSelections,
    session: ModelSession = ModelSession.fresh(),
    mainOverride: ModelChoice? = null,
    mainEffort: String? = null,
    effortCap: ((String?) -> String?)? = null,
): List<ChatModel> {
    val useChain = selections.thinkUseFallbackChain
    // 自定Model照旧按全局Main model的档位建(不跟Conversations自己选的档位);有档位Up限时按Up限压
    val ownEffort = store.effectiveRoles(effortCap = effortCap).reasoningEffort(ModelRole.Main)
    return when (selections.think) {
        ThinkModel.Own -> {
            // 旧Directory的主选可能已经被删,和失效备援一样Skipped。
            val backups = if (useChain) selections.thinkOwnFallbacks else emptyList()
            val ids = listOfNotNull(selections.thinkOwnConfigId) + backups
            ids.distinct().mapNotNull { store.modelForRoleConfig(ModelRole.Main, it, session, ownEffort) }
        }
        ThinkModel.Main -> {
            val primary = store.primaryModelFor(ModelRole.Main, session, mainOverride, mainEffort, effortCap) ?: return emptyList()
            if (!useChain) return listOf(primary)
            listOf(primary) + store.fallbackChain(ModelRole.Main, session, mainOverride, mainEffort, effortCap)
        }
        ThinkModel.Light -> {
            val light = store.primaryModelFor(ModelRole.Light, session, mainOverride, mainEffort, effortCap)
            if (light != null) {
                if (!useChain) return listOf(light)
                listOf(light) + store.fallbackChain(ModelRole.Light, session, mainOverride, mainEffort, effortCap)
            } else {
                val main = store.primaryModelFor(ModelRole.Main, session, mainOverride, mainEffort, effortCap) ?: return emptyList()
                if (!useChain) return listOf(main)
                listOf(main) + store.fallbackChain(ModelRole.Main, session, mainOverride, mainEffort, effortCap)
            }
        }
    }
}
