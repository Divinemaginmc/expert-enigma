package com.wangzan101.vexia_zovex.task

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StaleAttentionTest {
    // 任务等User时发的「需要You」Notifications带着按钮(Reply", "Approve", "I’ll handle it等):任务没了就是要撤的那种
    @Test fun attentionNotificationWithButtonsIsStale() {
        assertTrue(TaskService.staleAttention(TaskService.CHANNEL_ATTENTION, hasActions = true))
    }

    // 同一频道Up的回锁提醒None按钮,要留到User处理;别的频道的Notifications(带按钮的进度Notifications", "结果Notifications)不碰
    @Test fun guardAndOtherChannelsStay() {
        assertFalse(TaskService.staleAttention(TaskService.CHANNEL_ATTENTION, hasActions = false))
        assertFalse(TaskService.staleAttention(TaskService.CHANNEL_PROGRESS, hasActions = true))
        assertFalse(TaskService.staleAttention(TaskService.CHANNEL_RESULT, hasActions = true))
        assertFalse(TaskService.staleAttention(null, hasActions = true))
    }
}
