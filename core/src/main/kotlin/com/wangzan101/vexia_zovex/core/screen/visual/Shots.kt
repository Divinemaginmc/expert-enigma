package com.wangzan101.vexia_zovex.core.screen.visual

import com.wangzan101.vexia_zovex.core.prompt.Feedback
import com.wangzan101.vexia_zovex.core.tool.RECALL_KEEP
import com.wangzan101.vexia_zovex.core.tool.ToolExecution
import com.wangzan101.vexia_zovex.core.tool.refExpired
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** Recent [RECALL_KEEP] 次Reading the screen,供 view_past_screens 回看;受保护页面", "Pay页不留图。 */
internal class Recall(val id: Int, val step: Int, val app: String?, val png: ByteArray?, val elementsText: String)

/**
 * 几块屏共用的画面编号与回看:screenshotId 在一个任务里统一往Up数,view_past_screens 不管是哪块屏的都找得到。
 * [step] 是本次Calls所在的轮次(循环的「第 N 步」),回看Records里的 step。
 */
internal class Shots {
    var step = 0
    var lastId = 0
        private set
    val recalls = ArrayDeque<Recall>()

    fun next(): Int = ++lastId

    fun remember(r: Recall) {
        recalls.addLast(r)
        while (recalls.size > RECALL_KEEP) recalls.removeFirst()
    }

    /**
     * 把画面的 screenshotId 当成了 snapshotId(看着图Actions时常这样):画面编号只用来回看,不能拿来点。
     * Reading the screen编号从来不是纯数字,纯数字且不超过已发过的画面编号的就是这种错;照实指出该用哪个。
     */
    fun idAsSnapshot(o: JsonObject): ToolExecution? {
        val p = o["snapshotId"] as? JsonPrimitive ?: return null
        val n = p.content.trim().toIntOrNull() ?: return null
        if (n < 1 || n > lastId) return null
        return refExpired(Feedback.format("screenshot_id_as_snapshot", "id" to n), "screenshot_id")
    }
}
