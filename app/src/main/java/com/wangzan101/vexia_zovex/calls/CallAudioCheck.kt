package com.wangzan101.vexia_zovex.calls

/**
 * 双方Sound是否Works,不再要User先自己实测再勾选:第一通 AI 接打的PhoneUntil后问一次(每次安装只问一次,
 * 问过记在 [CallSettings.claimAudioCheck]),Answer「No」就关掉AutomaticAnswer,Setup checklist里多一步「Phone call audio」。
 */
internal fun CallRuntime.askAudioCheckOnce(callId: String) {
    if (settings.claimAudioCheck()) notifications.audioCheck(callId)
}

/** Notifications里的Answer:「No」关掉AutomaticAnswer(Background standby随Settings一起停),「Works」只CollapseNotifications。 */
fun CallRuntime.answerAudioCheck(ok: Boolean) {
    if (!ok) runCatching { synchronized(settings) { settings.save(settings.state.value.copy(autoAnswer = false, audioCheckFailed = true)) } }
    notifications.audioCheckAnswered(turnedOff = !ok)
}
