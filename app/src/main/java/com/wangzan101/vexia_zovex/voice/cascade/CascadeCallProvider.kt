package com.wangzan101.vexia_zovex.voice.cascade

import com.wangzan101.vexia_zovex.calls.CallRealtimeProvider
import com.wangzan101.vexia_zovex.calls.CallRealtimeSession
import com.wangzan101.vexia_zovex.calls.CallVoiceProfile
import com.wangzan101.vexia_zovex.calls.VolcRealtimeCredentials
import com.wangzan101.vexia_zovex.calls.VolcRealtimeProtocol
import com.wangzan101.vexia_zovex.core.frontdesk.DeskBackground
import com.wangzan101.vexia_zovex.core.frontdesk.LlmBrain
import com.wangzan101.vexia_zovex.core.model.usage.ConversationMeter
import com.wangzan101.vexia_zovex.voice.model.VoiceModelError
import kotlinx.serialization.json.JsonObject

/**
 * A standard call behind the realtime provider seam. The phone call's prompt becomes the thinking model's
 * instructions, and its keypad and ask-the-owner tools are offered as functions; credentials come from the voice models themselves.
 */
class CascadeCallProvider(
    private val engine: CascadeEngine,
    private val use: CallUse,
    private val language: String? = null,
    /** Phone前台的尾随附注(这通Phone所属任务的Status),每次调Model前取一次;None所属任务时为 null。 */
    private val background: DeskBackground? = null,
    private val meter: ConversationMeter? = null,
    private val planner: TurnPlanner? = null,
    private val ignoreMarks: List<String> = emptyList(),
) : CallRealtimeProvider {
    override fun validate(profile: CallVoiceProfile, systemPrompt: String, enablePhoneDtmf: Boolean) {
        engine.blocker(use)?.let { throw VoiceModelError.IncompleteConfig("Standard call is not ready: $it") }
    }

    override suspend fun connect(
        profile: CallVoiceProfile,
        credentials: VolcRealtimeCredentials,
        systemPrompt: String,
        enablePhoneDtmf: Boolean,
        languageTag: String?,
    ): CallRealtimeSession {
        // 运营商Phone:拨号键 + Phone前台(只有请示主人)
        val tools = if (enablePhoneDtmf) VolcRealtimeProtocol.phoneCallTools(languageTag).map { LlmBrain.toolSpec(it as JsonObject) } else emptyList()
        return engine.open(use, systemPrompt, tools, language, background = background, meter = meter,
            planner = planner, ignoreMarks = ignoreMarks)
    }
}
