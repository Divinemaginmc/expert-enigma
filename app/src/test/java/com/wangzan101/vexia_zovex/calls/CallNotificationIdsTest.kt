package com.wangzan101.vexia_zovex.calls

import org.junit.Assert.assertEquals
import org.junit.Test

class CallNotificationIdsTest {
    /** 同一编号的Notifications后发的顶掉先发的:通话里同时在的几条Notifications各用各的编号。 */
    @Test fun standbyAndOwnerAskUseTheirOwnIds() {
        val ids = mapOf(
            "CallStandbyService" to CallStandbyService.NOTIFICATION_ID,
            "OwnerAskNotifier" to OwnerAskNotifier.NOTIFICATION_ID,
        )
        assertEquals(ids.toString(), ids.size, ids.values.toSet().size)
    }
}
