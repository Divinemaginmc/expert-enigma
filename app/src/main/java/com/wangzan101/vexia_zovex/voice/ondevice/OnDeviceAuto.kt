package com.wangzan101.vexia_zovex.voice.ondevice

import com.wangzan101.vexia_zovex.i18n.AppLanguage
import com.wangzan101.vexia_zovex.voice.model.VoiceModelEnvironment
import java.util.Locale

/**
 * 「Automatic」在PhoneSpeech input用不了时挑哪个Voice packs:Recommended给这次Recognition language的那个装了就用它,
 * 否则用清单里第一个装了的(ModelNot supported这种Language时由它自己判断),都没装就是 null。
 * 只在PhoneSpeech input不能Time taken才问这里(见 [com.wangzan101.vexia_zovex.voice.SpeechResolver])。
 */
object OnDeviceAuto {

    /**
     * [speechTag] 是Recognition language(BCP-47),按它Use算成界面Language去找Recommended;没给时按 [app](Follow the system时按系统Language)。
     * [installed] 判断一个Package能不能直接用。
     */
    fun pick(
        speechTag: String?,
        app: AppLanguage,
        catalog: VoicePackCatalog,
        installed: (VoicePackEntry) -> Boolean,
    ): VoicePackEntry? {
        val language = speechTag?.takeIf { it.isNotBlank() }?.let { OnDeviceLanguage.appLanguageFor(Locale.forLanguageTag(it)) } ?: app
        val recommended = OnDeviceLanguage.recommended(catalog, language)
        if (recommended != null && installed(recommended)) return recommended
        return catalog.packs.firstOrNull(installed)
    }

    /**
     * App 里「装了」的意思:Files在(旧Versions也算,照样能用)", "这台Device跑得了它的引擎", "VoiceDirectory里登记了它。
     * 只看Directory和FilesLargeSmall,不算校验和,界面每次取卡片标签都会调。NoneVoice packs环境(Test)or清单读不了时为 null。
     */
    fun installedPack(environment: VoiceModelEnvironment, speechTag: String?): String? {
        val store = environment.voicePacks ?: return null
        val backends = environment.voicePackBackends ?: return null
        val catalog = try {
            environment.voicePackCatalog?.invoke()
        } catch (_: Exception) {
            null
        } ?: return null
        val registered = environment.catalog.state.value.models
            .filter { it.serviceId == OnDeviceCatalog.SERVICE_ID }
            .mapTo(HashSet()) { it.id }
        return pick(speechTag, AppLanguage.System, catalog) { entry ->
            entry.id in registered &&
                backends.find(entry.backend)?.abiSupported() == true &&
                store.installedAny(entry) != null
        }?.id
    }
}
