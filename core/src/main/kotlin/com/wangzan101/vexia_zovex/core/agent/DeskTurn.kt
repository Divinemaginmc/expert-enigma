package com.wangzan101.vexia_zovex.core.agent

/**
 * 前台写进会话的轮次(Chat", "通话走前台时):前台自己回的话,不是Background任务跑出的结果。
 * - [STATUS]:UserSpeak了一句,前台回了一句(可能顺手派了单,派出的任务记在 [Turn.deskTasks]);
 * - [REPORT_STATUS]:Background任务有了变化,前台Speak的一句汇报(NoneUser的话)。
 * 两种都是Works的回话,不是「没办完」;交给Model时Speak成前台回的话(见 [Conversation.context])。
 */
object DeskTurn {
    const val STATUS = "desk"
    const val REPORT_STATUS = "desk_report"

    /** Chat页前台那一轮的 [Turn.runId] 前缀:只用来认这一轮(界面Up的和存Down的对Up),None对应的Run records。 */
    const val RUN_PREFIX = "desk:"

    fun isDesk(t: Turn): Boolean = t.status == STATUS || t.status == REPORT_STATUS

    /** 前台这一轮没回出来", "也没派成时Remember的原因([Turn.note]);Works回了话的为 null。 */
    fun failure(t: Turn): String? = t.note?.takeIf { t.status == STATUS }
}
