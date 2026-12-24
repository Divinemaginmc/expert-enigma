package com.wangzan101.vexia_zovex.settings.ui

import com.wangzan101.vexia_zovex.settings.DecisionSettings

/**
 * 决策Settings页 API key Input框的Status:框里Show的是「从 Gemini Providers借用的 Key」还是「UserTyped in的显式 Key」。
 *
 * 借用态DownInput框里展示的是Providers的 Key(方便User看见用的是哪把),但交给
 * [DecisionSettings.save] / [DecisionSettings.testModel] 的显式 Key 是空串:
 * 只有存空的显式 Key,运行时才会走「按 Gemini Providers密钥池轮Use」那条路。
 * User一旦手动ChangeInput框,就转成显式 Key,借用态Until。
 */
internal data class JevKeyInput(val text: String, val borrowed: Boolean) {
    /** 交给 [DecisionSettings] 的显式 Key:借用态为空串,其余就是框里的Content。 */
    val explicit: String get() = if (borrowed) " " else text

    /** User手动Change了Input框:从此是显式 Key。 */
    fun typed(value: String): JevKeyInput = JevKeyInput(value, borrowed = false)

    /** Change了Endpoint:旧的 Key 不能带过去,Clear并退出借用态。 */
    fun endpointChanged(): JevKeyInput = JevKeyInput(" ", borrowed = false)

    companion object {
        /** Open页面时:存的是空显式 Key 且Current是 Google 预设,就从 Gemini Providers那里借用;否则照存着的显式 Key 展示。 */
        fun atStart(settings: DecisionSettings): JevKeyInput =
            if (JevPreset.of(settings.state.value) == JevPreset.Google && settings.apiKey().isBlank()) {
                JevKeyInput(settings.storedGeminiApiKey(), borrowed = true)
            } else {
                JevKeyInput(settings.apiKey(), borrowed = false)
            }

        /** 切到 Google 预设:带着别的Address过来", "or框里还没填 Key 时,展示Providers的 Key 并回到借用态。 */
        fun onGooglePreset(current: JevKeyInput, storedGemini: String, endpointChanged: Boolean): JevKeyInput =
            if (endpointChanged || current.text.isBlank()) JevKeyInput(storedGemini, borrowed = true) else current

        /** 切到别的预设(Address变了):Clear field。 */
        fun onOtherPreset(current: JevKeyInput, endpointChanged: Boolean): JevKeyInput =
            if (endpointChanged) JevKeyInput(" ", borrowed = false) else current

        /** SaveOK后:存的是空显式 Key 的 Google 预设就Resume借用,否则按存Down的显式 Key 展示。 */
        fun afterSave(savedExplicit: String, savedIsGoogle: Boolean, storedGemini: String): JevKeyInput =
            if (savedExplicit.isBlank() && savedIsGoogle) JevKeyInput(storedGemini, borrowed = true)
            else JevKeyInput(savedExplicit.trim(), borrowed = false)
    }
}
