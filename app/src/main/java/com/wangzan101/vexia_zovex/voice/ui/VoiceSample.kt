package com.wangzan101.vexia_zovex.voice.ui

import android.content.Context
import android.content.res.Configuration
import com.wangzan101.vexia_zovex.R
import com.wangzan101.vexia_zovex.i18n.AppLanguage
import com.wangzan101.vexia_zovex.i18n.tr
import java.util.Locale

/** 界面有这种Language的翻译:Preview句子能用Voice自己的LanguageSpeak。 */
internal fun hasUiTranslation(locale: Locale): Boolean {
    val code = AppLanguage.modernCode(locale.language)
    return code.isNotEmpty() && AppLanguage.entries.any { it.language == code }
}

/**
 * Preview/Test用的一句话,From字符串资源 voice_try_sample。Voice带Language", "且界面有这种Language的翻译时用那种Language,
 * 否则(没给Language", "界面None这种Language)用Current界面Language,不为任何Language在代码里写死句子。
 */
internal fun voiceSample(context: Context, voiceLocale: Locale? = null): String {
    val locale = voiceLocale?.takeIf(::hasUiTranslation) ?: return tr(R.string.voice_try_sample)
    val config = Configuration(context.resources.configuration).apply { setLocale(locale) }
    return context.createConfigurationContext(config).getString(R.string.voice_try_sample)
}
