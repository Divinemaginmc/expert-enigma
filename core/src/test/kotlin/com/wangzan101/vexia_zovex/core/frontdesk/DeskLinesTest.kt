package com.wangzan101.vexia_zovex.core.frontdesk

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DeskLinesTest {
    // 进展是任务写的原话:引号里的 App 名", "Title都是要紧的Content,留着
    @Test
    fun quotedDetailsAreKept() {
        assertEquals("Open「汽水音乐」,找「领会员」入口", stripDetails("Open「汽水音乐」,找「领会员」入口"))
        assertEquals("Opened the event 'Dinner with Sam'", stripDetails("Opened the event 'Dinner with Sam'"))
    }

    // 坐标是给机器看的,去掉;空白收成一行
    @Test
    fun coordinatesAreStrippedAndWhitespaceCollapsed() {
        assertEquals("Open了「周五晚饭」 点了", stripDetails("Open了「周五晚饭」\n 点了 [120, 340]"))
    }

    // 不截字数
    @Test
    fun longLinesAreNotCut() {
        val long = "查Beijing南到Up海虹桥 12 月 19 日的车次,".repeat(10)
        assertEquals(long.trim(), deskLine(long))
        assertNull(deskLine("  [1, 2] "))
    }
}
