package com.wangzan101.vexia_zovex.media

import android.content.Context
import com.wangzan101.vexia_zovex.core.model.TtsCapabilities
import com.wangzan101.vexia_zovex.core.model.TtsModel
import com.wangzan101.vexia_zovex.core.model.TtsRequest
import com.wangzan101.vexia_zovex.settings.VoiceChoice
import com.wangzan101.vexia_zovex.settings.VoiceSettings
import com.wangzan101.vexia_zovex.voice.splitForSpeech
import com.wangzan101.vexia_zovex.voice.model.TtsSelectionController
import com.wangzan101.vexia_zovex.voice.model.settingsProtocol

/** Check the current master switch before resolving a provider or synthesizing speech. */
internal suspend fun readAloud(
    text: String,
    settings: VoiceSettings,
    model: (VoiceChoice, TtsCapabilities) -> TtsModel?,
    play: suspend (TtsModel, List<TtsRequest>, Boolean) -> Unit,
) {
    val state = settings.state.value
    if (!state.enabled) return
    val choice = state.choice ?: return
    if (text.isBlank()) return
    val caps = settings.capabilities() ?: return
    val tts = model(choice, caps) ?: return
    play(tts, speechRequests(text, choice.voice, choice.speed), streamable(choice.speed))
}

/**
 * 迁移后的Read aloud入口:Model从Directory解析", "经同一控制器/注册表创建,Voice", "Speed留在 [settings]。
 * 不限字数:整条Answer按句子分段,一段一段读完。Model能流式", "Speed是 1.0 时边合成边读,不能时Play器退回整段合成。
 * 未选Model", "Turn off总开关or文本为空时静默Skipped;解析Error抛给Calls方Show。
 */
internal suspend fun readAloudMigrated(
    text: String,
    settings: VoiceSettings,
    context: Context,
    tts: TtsSelectionController,
    play: suspend (TtsModel, List<TtsRequest>, Boolean) -> Unit,
) {
    val state = settings.state.value
    if (!state.enabled) return
    val ref = tts.current() ?: return
    val protocol = tts.requireModel(ref).model.tts?.protocol?.settingsProtocol() ?: return
    val caps = settings.capabilities(protocol)
    if (text.isBlank()) return
    val model = tts.createSpeaker(context, ref, caps)
    play(model, speechRequests(text, state.voice, state.speed), streamable(state.speed))
}

/** 流式只在原速时用(边合成边读的API typeDon’t sendSpeed);Model本身能不能流式由Play器判断。 */
internal fun streamable(speed: Float): Boolean = speed == 1f

/**
 * 每段都在Providers单次请求的长度以内,所以Answer多长都能读完;第一段短,开口Fast。
 * 所有Model都分段:不能流式的Model由Play器在播这一段时先合成Down一段。
 */
private fun speechRequests(text: String, voice: String, speed: Float): List<TtsRequest> =
    splitForSpeech(text).map { segment -> TtsRequest(segment, voice.ifBlank { null }, speed, "wav") }
