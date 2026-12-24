package com.wangzan101.vexia_zovex.calls

import com.wangzan101.vexia_zovex.voice.model.VoiceErrorCategory

/**
 * Realtime voice半路Error以后写进通话Records的原因。「ModelUnavailable」单列(Apply内通话对同一个错误Notes的是「选定的Speech modelsUnavailable,
 * 请New codeModel」),这里同样指到Speech models,不Speak成「检查通话Configuring」。
 */
internal fun voiceStopReason(kind: VolcRealtimeException.Kind): CallText = when (kind) {
    VolcRealtimeException.Kind.AUTH -> CallMsg.VOICE_AUTH_REJECTED()
    VolcRealtimeException.Kind.RATE_LIMITED -> CallMsg.VOICE_QUOTA_REACHED()
    VolcRealtimeException.Kind.TIMEOUT, VolcRealtimeException.Kind.NETWORK -> CallMsg.VOICE_CONNECTION_UNAVAILABLE()
    VolcRealtimeException.Kind.BACKPRESSURE -> CallMsg.VOICE_BACKPRESSURE()
    VolcRealtimeException.Kind.MODEL_UNAVAILABLE -> CallMsg.VOICE_CONFIG_UNAVAILABLE_MODEL()
    else -> CallMsg.VOICE_SERVICE_STOPPED()
}

internal fun voiceStopReason(category: VoiceErrorCategory): CallText = when (category) {
    VoiceErrorCategory.AUTH_FAILED -> CallMsg.VOICE_AUTH_REJECTED()
    VoiceErrorCategory.RATE_LIMITED -> CallMsg.VOICE_QUOTA_REACHED()
    VoiceErrorCategory.TIMEOUT, VoiceErrorCategory.NETWORK -> CallMsg.VOICE_CONNECTION_UNAVAILABLE()
    VoiceErrorCategory.UNSUPPORTED -> CallMsg.VOICE_CONFIG_UNAVAILABLE_MODEL()
    else -> CallMsg.VOICE_SERVICE_STOPPED()
}

/** Call mode页「Test connection」没连Up的原因;「ModelUnavailable」同样指到Speech models,不Speak成「None法Connection」。 */
internal fun voiceTestFailure(kind: VolcRealtimeException.Kind): CallText = when (kind) {
    VolcRealtimeException.Kind.AUTH -> CallMsg.VOICE_AUTH_INVALID()
    VolcRealtimeException.Kind.RATE_LIMITED -> CallMsg.VOICE_RATE_LIMITED()
    VolcRealtimeException.Kind.TIMEOUT -> CallMsg.VOICE_TIMEOUT()
    VolcRealtimeException.Kind.MODEL_UNAVAILABLE -> CallMsg.VOICE_CONFIG_UNAVAILABLE_MODEL()
    else -> CallMsg.VOICE_CONNECT_FAILED()
}

internal fun voiceTestFailure(category: VoiceErrorCategory): CallText = when (category) {
    VoiceErrorCategory.AUTH_FAILED -> CallMsg.VOICE_AUTH_INVALID()
    VoiceErrorCategory.RATE_LIMITED -> CallMsg.VOICE_RATE_LIMITED()
    VoiceErrorCategory.TIMEOUT -> CallMsg.VOICE_TIMEOUT()
    VoiceErrorCategory.UNSUPPORTED -> CallMsg.VOICE_CONFIG_UNAVAILABLE_MODEL()
    else -> CallMsg.VOICE_CONNECT_FAILED()
}
