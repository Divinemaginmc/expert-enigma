package com.wangzan101.vexia_zovex.settings.ui.models

import com.wangzan101.vexia_zovex.R
import com.wangzan101.vexia_zovex.i18n.tr
import com.wangzan101.vexia_zovex.i18n.trPlural

/**
 * ModelSettings里密钥池的TextMedium,按 Key 数量选Speak法的几处(纯函数,便于Test)。
 * 只写一次的静态文案在界面Up直接用 stringResource。
 */
object KeyPoolCopy {
    /** 「N keys」;带数量的OtherSpeak法都Quoted它,各Language按自己的复数规则变化。 */
    fun keys(count: Int): String = trPlural(R.plurals.model_keys_count, count)

    /** ProvidersDetails里密钥区的Title:没配 Key", "一把", "多把各一种。 */
    fun sectionTitle(count: Int): String = when (count) {
        0 -> tr(R.string.model_keys_title)
        1 -> tr(R.string.model_keys_pool_one)
        else -> tr(R.string.model_keys_pool_many, keys(count))
    }

    /** 密钥区Down面的脚注:一把 Key 时劝再添,多把时Speak明轮Use规则;没配 Key 时None。 */
    fun footerNote(count: Int): String? = when {
        count > 1 -> tr(R.string.model_keys_rotate_note)
        count == 1 -> tr(R.string.model_keys_add_more_note)
        else -> null
    }

    /** Add Key 弹窗里Paste了多把 Key 时的反馈。 */
    fun detectedAdd(count: Int): String = tr(R.string.model_keys_detected_add, keys(count))

    /** Change Key 弹窗里Paste了多把 Key 时的反馈。 */
    fun detectedChange(count: Int): String = trPlural(R.plurals.model_keys_detected_change, count)

    /** 接入向导填 Key 处Paste了多把 Key 时的反馈。 */
    fun detectedSetup(count: Int): String = tr(R.string.model_keys_detected_setup, keys(count))

    /** Add Key 弹窗的确认按钮:多把时写明把数,一把时就是「Save」。 */
    fun addConfirm(count: Int, save: String): String =
        if (count > 1) trPlural(R.plurals.model_key_add_count, count) else save

    /** Providers列表里一行的副Title:池里有多把 Key 时在 [line] 后面带Up密钥池Speak明,最多一把时就是 [line]。 */
    fun providerLine(line: String, count: Int): String =
        if (count > 1) tr(R.string.model_provider_line_pool, line, keys(count)) else line

    /**
     * Providers入口的副Title:没连Providers", "池里有多把 Key", "只有Providers数三种。
     * Providers数量按CurrentLanguage的复数规则Speak,只有一家但池里有多把时不再写成「1 providers」。
     */
    fun providersSubtitle(providers: Int, keysInPool: Int): String {
        if (providers == 0) return tr(R.string.model_providers_none)
        val count = trPlural(R.plurals.models_providers_count, providers)
        return if (keysInPool > 1) tr(R.string.model_providers_keys_in_pool, count, keys(keysInPool)) else count
    }
}
