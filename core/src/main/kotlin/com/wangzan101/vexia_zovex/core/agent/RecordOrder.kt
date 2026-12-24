package com.wangzan101.vexia_zovex.core.agent

import com.wangzan101.vexia_zovex.core.run.record.RunEvent
import com.wangzan101.vexia_zovex.core.run.record.RunSink

/**
 * Run records按因果先后写:一次Calls里读到", "记进证据账本的观察([observed])先存着,跟在这次Calls的Tools结果后面写出;
 * NoneTools结果的Read(Hand back时读的一屏", "批做完后看的一眼)在Down一条别的事件之前写出。ModelReply与Tools结果之间不插别的。
 */
internal class RecordOrder(private val sink: RunSink) : RunSink {
    private val pending = mutableListOf<RunEvent.Observed>()

    fun observed(e: RunEvent.Observed) {
        synchronized(pending) { pending += e }
    }

    override fun event(e: RunEvent) {
        if (e !is RunEvent.ModelReply && e !is RunEvent.ToolResult) flush()
        sink.event(e)
        if (e is RunEvent.ToolResult) flush()
    }

    override fun media(mediaId: Int, png: ByteArray) = sink.media(mediaId, png)

    private fun flush() {
        val out = synchronized(pending) { pending.toList().also { pending.clear() } }
        out.forEach(sink::event)
    }
}
