package com.wangzan101.vexia_zovex.cap.phone.setup

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 任务要用Phone", "Built-in helper却没在运行时举一Down手:Conversations页在那轮问答Down面放一行「Set up」。
 * Web", "Files类任务不会碰到这里。由 [com.wangzan101.vexia_zovex.cap.phone.PhoneServices] 建一份,任务与Conversations页共用。
 */
class PhoneSetupPrompt(context: Context) {
    /** 发现Phone没就绪的那次运行:它所在的Conversations,和(Run records开得出来时)它的编号;Conversations页据此把Notes挂在那轮Down面。 */
    data class Need(val conversationId: String?, val runId: String?)

    private val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private val _needed = MutableStateFlow<Need?>(null)
    val needed: StateFlow<Need?> = _needed.asStateFlow()

    fun request(conversationId: String?, runId: String?) {
        _needed.value = Need(conversationId, runId)
    }

    fun clear() {
        _needed.value = null
    }

    /** 首次Open时Automatic进Steer;看过(Doneor点了「稍后」)就不再Automatic进。 */
    fun guideSeen(): Boolean = prefs.getBoolean(SEEN, false)

    fun markGuideSeen() {
        prefs.edit().putBoolean(SEEN, true).apply()
    }

    private companion object {
        const val PREFS = "phone_setup"
        const val SEEN = "guide_seen"
    }
}
