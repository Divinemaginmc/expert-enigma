package com.wangzan101.vexia_zovex.core.run

import java.util.Locale

/**
 * 渠道里主人发来的整句Instructions。只认整句完全一致的几种写法(去掉首尾空白", "不分LargeSmall写),
 * 句子里带这些字的普通Messages照常当New任务,免得「StopPlay音乐」这类任务被当成Instructions。
 * 单独的「Cancel」不算:它常是在Answer Vexia Zovex 的选项。
 */
object ChannelCommands {
    private val STOP = setOf("Stop", "Stop任务", "Cancel task", "AllStop", "/Stop", "stop", "/stop", "/cancel")

    fun isStop(text: String): Boolean = text.trim().lowercase(Locale.ROOT) in STOP

    /** Vexia Zovex 在渠道里等Approve(拨号", "ResetClear)时,只有回「1」算Approve;别的Reply", "不回都算Decline。 */
    fun isApproval(text: String): Boolean = text.trim() in APPROVE

    private val APPROVE = setOf("1", "１", "١", "۱")
}
