package com.wangzan101.vexia_zovex.voice.ondevice

import com.wangzan101.vexia_zovex.i18n.AppLanguage
import java.util.Locale

/** VoiceRecognition language标签和离线ModelLanguage代码之间的对应,以及按界面LanguageRecommendedVoice packs。 */
object OnDeviceLanguage {

    /** 一些Model(Whisper)还用旧代码:希伯来语 iw", "爪哇语 jw。 */
    private val modelAliases = mapOf("he" to "iw", "jv" to "jw")

    /** Language标签里的Language部分(去掉Text体系", "地区),旧代码Use成现行代码:`en-CN` → `zh`,`in-ID` → `id`。 */
    fun languagePart(speechTag: String?): String? {
        if (speechTag.isNullOrBlank()) return null
        return Locale.forLanguageTag(speechTag).language.takeIf { it.isNotEmpty() }?.let(AppLanguage::modernCode)
    }

    /** 给Model用的Language代码;ModelNot supported这种Languageor没给Language时Back null,表示让Model自己判断。 */
    fun pick(speechTag: String?, languages: List<String>): String? {
        val code = languagePart(speechTag) ?: return null
        if (code in languages) return code
        return modelAliases[code]?.takeIf { it in languages }
    }

    /** 按界面LanguageRecommended的Voice packs;Follow the system时按 [system] Use算成Supported的某种界面Language(Not supported的落英文)。 */
    fun recommended(catalog: VoicePackCatalog, app: AppLanguage, system: Locale = Locale.getDefault()): VoicePackEntry? {
        val tag = (if (app == AppLanguage.System) appLanguageFor(system) else app).tag ?: return null
        return catalog.packs.firstOrNull { tag in it.recommendedFor }
    }

    /**
     * [system] 对应的界面Language,和 [AppLanguage.resolved] Follow the system时的结果一致,但不需要 Context", "不依赖 ICU:
     * Chinese没写Text体系时,台湾", "香港", "澳门按繁体,其余按简体。
     */
    internal fun appLanguageFor(system: Locale): AppLanguage =
        AppLanguage.fromTag(system.toLanguageTag()) { tag ->
            if (Locale.forLanguageTag(tag).country in setOf("TW", "HK", "MO")) "Hant" else "Hans"
        }
}
