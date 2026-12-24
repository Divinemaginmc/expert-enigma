package com.wangzan101.vexia_zovex.core.screen.map

/** 屏图的存取口。读写Error等于「None图」，Calls方只计数", "不影响任务（design D8）。 */
interface ScreenMapStore {
    fun load(app: String): ScreenGraph?
    fun save(app: String, graph: ScreenGraph)
    fun apps(): List<String>
}
