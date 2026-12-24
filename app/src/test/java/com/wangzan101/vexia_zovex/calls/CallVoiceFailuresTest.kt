package com.wangzan101.vexia_zovex.calls

import com.wangzan101.vexia_zovex.voice.model.VoiceErrorCategory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

/**
 * 「ModelUnavailable」这一类Error(Apply内通话对它Notes「The selected voice model is unavailable — choose another model」)在 AI calls的两个读点Up的落点:
 * 通话Records里的原因和Call mode页「Test connection」的结果都要指到Speech models,不落进「检查通话Configuring」「None法Connection」的笼统Notes。
 */
class CallVoiceFailuresTest {
    @Test fun modelUnavailablePointsAtTheVoiceModel() {
        assertEquals(CallMsg.VOICE_CONFIG_UNAVAILABLE_MODEL(), voiceStopReason(VolcRealtimeException.Kind.MODEL_UNAVAILABLE))
        assertEquals(CallMsg.VOICE_CONFIG_UNAVAILABLE_MODEL(), voiceStopReason(VoiceErrorCategory.UNSUPPORTED))
        assertEquals(CallMsg.VOICE_CONFIG_UNAVAILABLE_MODEL(), voiceTestFailure(VolcRealtimeException.Kind.MODEL_UNAVAILABLE))
        assertEquals(CallMsg.VOICE_CONFIG_UNAVAILABLE_MODEL(), voiceTestFailure(VoiceErrorCategory.UNSUPPORTED))
    }

    @Test fun onlyModelUnavailablePointsAtTheVoiceModel() {
        (VolcRealtimeException.Kind.entries - VolcRealtimeException.Kind.MODEL_UNAVAILABLE).forEach {
            assertNotEquals(CallMsg.VOICE_CONFIG_UNAVAILABLE_MODEL(), voiceStopReason(it))
            assertNotEquals(CallMsg.VOICE_CONFIG_UNAVAILABLE_MODEL(), voiceTestFailure(it))
        }
        (VoiceErrorCategory.entries - VoiceErrorCategory.UNSUPPORTED).forEach {
            assertNotEquals(CallMsg.VOICE_CONFIG_UNAVAILABLE_MODEL(), voiceStopReason(it))
            assertNotEquals(CallMsg.VOICE_CONFIG_UNAVAILABLE_MODEL(), voiceTestFailure(it))
        }
    }

    @Test fun otherFailuresKeepTheirReasons() {
        assertEquals(CallMsg.VOICE_AUTH_REJECTED(), voiceStopReason(VolcRealtimeException.Kind.AUTH))
        assertEquals(CallMsg.VOICE_QUOTA_REACHED(), voiceStopReason(VolcRealtimeException.Kind.RATE_LIMITED))
        assertEquals(CallMsg.VOICE_CONNECTION_UNAVAILABLE(), voiceStopReason(VolcRealtimeException.Kind.TIMEOUT))
        assertEquals(CallMsg.VOICE_BACKPRESSURE(), voiceStopReason(VolcRealtimeException.Kind.BACKPRESSURE))
        assertEquals(CallMsg.VOICE_SERVICE_STOPPED(), voiceStopReason(VolcRealtimeException.Kind.PROVIDER))
        assertEquals(CallMsg.VOICE_AUTH_REJECTED(), voiceStopReason(VoiceErrorCategory.AUTH_FAILED))
        assertEquals(CallMsg.VOICE_CONNECTION_UNAVAILABLE(), voiceStopReason(VoiceErrorCategory.NETWORK))
        assertEquals(CallMsg.VOICE_SERVICE_STOPPED(), voiceStopReason(VoiceErrorCategory.PROTOCOL_ERROR))

        assertEquals(CallMsg.VOICE_AUTH_INVALID(), voiceTestFailure(VolcRealtimeException.Kind.AUTH))
        assertEquals(CallMsg.VOICE_RATE_LIMITED(), voiceTestFailure(VoiceErrorCategory.RATE_LIMITED))
        assertEquals(CallMsg.VOICE_TIMEOUT(), voiceTestFailure(VolcRealtimeException.Kind.TIMEOUT))
        assertEquals(CallMsg.VOICE_CONNECT_FAILED(), voiceTestFailure(VolcRealtimeException.Kind.PROVIDER))
        assertEquals(CallMsg.VOICE_CONNECT_FAILED(), voiceTestFailure(VoiceErrorCategory.NETWORK))
    }
}
