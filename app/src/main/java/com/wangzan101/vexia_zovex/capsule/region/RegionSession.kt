package com.wangzan101.vexia_zovex.capsule.region

import kotlinx.coroutines.Job

/**
 * 正在进行的一次框选:跑着它的协程和铺在屏Up的冻结帧窗口。冻结帧直接开在浮层宿主Up,不归胶囊的几个窗口管,
 * 所以胶囊Collapse", "拆掉(锁屏", "熄屏", "Full screen App", "Vexia Zovex 到前台", "关胶囊", "ServerUse了)时要由 [end] 一起关掉:
 * Cancel协程走框选自己的收尾(Restore藏起的浮层", "复位截屏Mark),再关掉冻结帧。
 */
internal class RegionSession {
    private var job: Job? = null
    private var close: (() -> Unit)? = null

    /** 框选From:Remember跑着它的协程。 */
    fun begin(job: Job) {
        this.job = job
        close = null
    }

    /** 冻结帧窗口开出来了:Remember怎么关它。 */
    fun attach(close: () -> Unit) {
        this.close = close
    }

    /** 这次框选自己Until了(Done", "Cancelor被 [end] Cancel)。 */
    fun finished(job: Job) {
        if (this.job !== job) return
        this.job = null
        close = null
    }

    /** 胶囊Collapseor拆掉:Cancel还在进行的框选,关掉冻结帧。None框选时什么都不做。 */
    fun end() {
        val j = job
        val c = close
        job = null
        close = null
        j?.cancel()
        c?.invoke()
    }
}
