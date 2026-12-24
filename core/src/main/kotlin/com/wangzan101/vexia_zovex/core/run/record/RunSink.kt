package com.wangzan101.vexia_zovex.core.run.record

/** Run records的接收方。实现方自己吞掉写盘错误:RecordsError不能影响任务。 */
interface RunSink {
    fun event(e: RunEvent)

    /** [png] 是第 [mediaId] 张存Down的画面。 */
    fun media(mediaId: Int, png: ByteArray) {}

    companion object {
        val NONE: RunSink = object : RunSink {
            override fun event(e: RunEvent) {}
        }
    }
}
