package com.wangzan101.vexia_zovex.voice

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackTicketsTest {

    @Test fun readControlsFollowTheActiveRequestAcrossReplacementAndStop() {
        val tickets = PlaybackTickets()
        assertFalse(tickets.reading.value)
        val loading = tickets.begin(readAloud = true)
        assertTrue(tickets.reading.value)
        val playing = tickets.begin(readAloud = true)
        assertFalse(tickets.owns(loading))
        assertTrue(tickets.owns(playing))
        assertTrue(tickets.reading.value)
        tickets.invalidate()
        tickets.invalidate()
        assertFalse(tickets.owns(playing))
        assertFalse(tickets.reading.value)
        tickets.begin(readAloud = true)
        tickets.begin()
        assertFalse(tickets.reading.value)
    }

    @Test
    fun `New请求使旧请求失效`() {
        val tickets = PlaybackTickets()
        val first = tickets.begin()
        assertTrue(tickets.owns(first))
        val second = tickets.begin()
        assertFalse(tickets.owns(first))
        assertTrue(tickets.owns(second))
    }

    @Test
    fun `Write fileDone时旧请求的回调被丢弃`() {
        val tickets = PlaybackTickets()
        // 第一条请求FromWrite file(SuspendMedium),第二条请求紧跟着进来
        val staleWrite = tickets.begin()
        val freshWrite = tickets.begin()
        // 旧Write file先Done:它的代次已经作废,不Allow落地成Play器
        assertFalse(tickets.owns(staleWrite))
        // NewWrite fileDone:只有它能Resume建 MediaPlayer
        assertTrue(tickets.owns(freshWrite))
    }

    @Test
    fun `主动Stop后旧Play器的回调被丢弃`() {
        val tickets = PlaybackTickets()
        val playing = tickets.begin()
        // User点了Stop;prepare 还在路Up的 MediaPlayer 之后才回调 onPrepared
        tickets.invalidate()
        assertFalse(tickets.owns(playing))
        // 之后的Down一次Play拿到全New代次,不受这次作废影响
        val next = tickets.begin()
        assertTrue(tickets.owns(next))
    }

    @Test
    fun `同一代次内多次回调都算数`() {
        val tickets = PlaybackTickets()
        val ticket = tickets.begin()
        assertTrue(tickets.owns(ticket))
        assertTrue(tickets.owns(ticket))
    }
}
