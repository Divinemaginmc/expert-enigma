package com.wangzan101.vexia_zovex.voice

import com.wangzan101.vexia_zovex.settings.Provider

/**
 * PhoneSpeech input的Capabilities:系统Speak有None([available])", "是不是在本机UpSpeech input(Offline)", "
 * 以及在This phoneUp试过时理不理我们([responsive];系统Speak有", "请求发过去却一个回调都不给,就记成 false)。
 */
data class SystemCapability(val available: Boolean, val onDevice: Boolean, val responsive: Boolean = true) {
    /** 真能拿来Listen写:系统有", "而且没被记成不响应。 */
    val usable get() = available && responsive
}

/** 这一次实际要用的Speech input引擎;Choose的东西不在了就给出 [Unavailable] 和原因,由界面Notes。 */
sealed interface SpeechEngineSpec {
    data class System(val onDevice: Boolean) : SpeechEngineSpec
    data class Provider(val provider: com.wangzan101.vexia_zovex.settings.Provider, val model: String, val method: TranscribeMethod) : SpeechEngineSpec
    data class Doubao(val resourceId: String) : SpeechEngineSpec
    data class FunAsr(val url: String, val language: AsrLanguage = AsrLanguage.Auto) : SpeechEngineSpec
    data class Bailian(val model: String, val region: BailianRegion, val workspace: String = " ", val language: AsrLanguage = AsrLanguage.Auto) : SpeechEngineSpec
    /** A vendor's own recognition API (upload per utterance). */
    data class Vendor(val model: String) : SpeechEngineSpec
    /** 本机离线Speech input,用Installed的Voice packs [packId]。 */
    data class OnDevice(val packId: String) : SpeechEngineSpec
    data class Unavailable(val why: Why) : SpeechEngineSpec
    /**
     * [SystemNoResponse]:PhoneSpeech input系统Speak有,但请求发过去一直None回应(已Remember,User重New选它时清掉)。
     * [SystemFailed]:PhoneSpeech input未能启动,可以Retry;不据此认定Server不存在orMicrophone被占用。
     * [VoicePackMissing]:选Medium的本机Voice packs没装(比如从备份Restore后),Download后None重New选就能用。
     * [OnDeviceUnsupported]:这台Device跑不了本机Speech input(处理器架构Not supported),or者是通话这种用不了它的场合。
     */
    enum class Why {
        Off, NoSystemNoModel, SystemGone, SystemNoResponse, SystemFailed, ProviderGone, DoubaoNotConfigured, BailianNotConfigured,
        VoicePackMissing, OnDeviceUnsupported,
    }
}

/** 把User的Choose", "PhoneCapabilities和现有Providers对起来,得出这次用哪个引擎。纯函数,不碰系统。 */
object SpeechResolver {
    /**
     * [autoPack] 是「Automatic」可以退到的InstalledVoice packs(见 [com.wangzan101.vexia_zovex.voice.ondevice.OnDeviceAuto]);
     * 只有PhoneSpeech input不能Time taken才用它,OtherChoose不看它。
     */
    fun resolve(
        choice: SpeechChoice,
        system: SystemCapability,
        providers: List<Provider>,
        autoPack: String? = null,
    ): SpeechEngineSpec = when (choice) {
        SpeechChoice.Off -> SpeechEngineSpec.Unavailable(SpeechEngineSpec.Why.Off)
        is SpeechChoice.Doubao -> if (choice.resourceId in DoubaoProtocol.resources) SpeechEngineSpec.Doubao(choice.resourceId)
            else SpeechEngineSpec.Unavailable(SpeechEngineSpec.Why.DoubaoNotConfigured)
        is SpeechChoice.FunAsr -> SpeechEngineSpec.FunAsr(choice.url, choice.language)
        // 有None存 Key 由 VoiceInput 开会话时再看(Key 不进Choose),这里只按Choose给
        is SpeechChoice.Bailian -> SpeechEngineSpec.Bailian(choice.model, choice.region, choice.workspace, choice.language)
        // 自带Speech input能用就用它(能Text as you speak);不能Time taken退到装OKVoice packs;都None就照实Speak", "指Set up,
        // 不悄悄Switch要花钱的ProvidersModel
        SpeechChoice.Auto -> when {
            system.usable -> SpeechEngineSpec.System(system.onDevice)
            autoPack != null -> SpeechEngineSpec.OnDevice(autoPack)
            system.available -> SpeechEngineSpec.Unavailable(SpeechEngineSpec.Why.SystemNoResponse)
            else -> SpeechEngineSpec.Unavailable(SpeechEngineSpec.Why.NoSystemNoModel)
        }
        SpeechChoice.System -> when {
            system.usable -> SpeechEngineSpec.System(system.onDevice)
            system.available -> SpeechEngineSpec.Unavailable(SpeechEngineSpec.Why.SystemNoResponse)
            else -> SpeechEngineSpec.Unavailable(SpeechEngineSpec.Why.SystemGone)
        }
        is SpeechChoice.Provider -> {
            val p = providers.firstOrNull { it.id == choice.providerId }
            when {
                p == null -> SpeechEngineSpec.Unavailable(SpeechEngineSpec.Why.ProviderGone)
                else -> SpeechEngineSpec.Provider(p, choice.model, choice.method)
            }
        }
    }
}
