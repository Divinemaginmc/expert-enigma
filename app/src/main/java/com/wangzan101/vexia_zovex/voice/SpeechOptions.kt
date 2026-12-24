package com.wangzan101.vexia_zovex.voice

import com.wangzan101.vexia_zovex.R
import com.wangzan101.vexia_zovex.core.model.ModelError
import com.wangzan101.vexia_zovex.i18n.tr
import com.wangzan101.vexia_zovex.settings.Provider

/**
 * Settings › Model 里「Speech to text」用到的纯逻辑:Choose页怎么给Providers分组", "Roles卡片Right边写什么。
 * 不碰界面和网络,所以能直接单测。
 */
object SpeechOptions {
    /**
     * Choose页里的一组:[models] 只放像Speech models的。每组Down面都另有一个Typed in入口(界面负责):
     * Providers的Model list常常不全,Speech models尤其容易漏掉,也可能根本不提供列表。
     */
    data class Group(val provider: Provider, val models: List<String>)

    /** 能做转写的Providers各一组;ModelBy provider给的列表原样列出,不按Name猜Roles。 */
    fun groups(providers: List<Provider>): List<Group> =
        providers.filter(Transcriber::supports).map { provider ->
            Group(provider, provider.models.orEmpty().map { it.id })
        }

    /** 卡片Right边两行:[title] 是选了什么,[sub] 是补充(可能None),[subOk] 为真时补充用「Ready」的绿色。 */
    data class Summary(val title: String, val sub: String?, val subOk: Boolean)

    fun summary(choice: SpeechChoice, system: SystemCapability, providers: List<Provider>): Summary {
        val unset = Summary(tr(R.string.settings_not_set), null, false)
        // 系统Speak有", "试过却不响应
        val silent = Summary(tr(R.string.speech_system), tr(R.string.speech_system_silent), false)
        return when (choice) {
            SpeechChoice.Off -> Summary(tr(R.string.models_off), null, false)
            is SpeechChoice.Doubao -> Summary(tr(R.string.speech_doubao_model), tr(R.string.speech_doubao_provider), false)
            is SpeechChoice.FunAsr -> Summary(tr(R.string.speech_funasr_model), FunAsrProtocol.hostOf(choice.url), false)
            is SpeechChoice.Bailian -> Summary(
                choice.model,
                tr(R.string.speech_bailian_provider) + " · " + tr(if (choice.region == BailianRegion.Singapore) R.string.speech_bailian_singapore else R.string.speech_bailian_beijing),
                false,
            )
            SpeechChoice.Auto -> when {
                system.usable -> systemSummary(system)
                system.available -> silent
                else -> unset
            }
            SpeechChoice.System -> when {
                // 明确选了Phone", "Now却用不了:照实Speak,不悄悄Use别的
                system.usable -> systemSummary(system)
                system.available -> silent
                else -> Summary(tr(R.string.speech_system), tr(R.string.speech_system_gone), false)
            }
            is SpeechChoice.Provider -> {
                val p = providers.firstOrNull { it.id == choice.providerId } ?: return unset
                Summary(choice.model, p.name, false)
            }
        }
    }

    /** 边Speak边转的Server在Settings页里试连没通时的Speak法;Don’t sendServer端原话。 */
    fun probeFailure(e: Throwable): String = when {
        e is ModelError.Auth || e is LiveAsrError && e.auth -> tr(R.string.speech_live_auth)
        e is LiveAsrError -> tr(R.string.speech_live_refused, e.code)
        e is ModelError.RateLimited -> tr(R.string.speech_live_refused, "429")
        e is ModelError.Server -> tr(R.string.speech_live_refused, e.status.toString())
        else -> tr(R.string.speech_live_unreachable)
    }

    private fun systemSummary(system: SystemCapability) = Summary(
        tr(R.string.speech_system),
        tr(if (system.onDevice) R.string.speech_system_offline else R.string.speech_system_online),
        subOk = system.onDevice,
    )
}
