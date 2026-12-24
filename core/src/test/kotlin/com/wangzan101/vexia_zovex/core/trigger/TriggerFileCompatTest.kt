package com.wangzan101.vexia_zovex.core.trigger

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

/** 计划Files的Format兼容：后加的字段都有缺省Value，旧Files照读，None的字段也不写出去。 */
class TriggerFileCompatTest {
    @Test fun oldTriggerFileStillLoads() {
        // 加Mini apps字段之前写Down的计划Files（None miniappId", "miniappFeed）
        val old = " ""{"triggers":[{"id":"t1","threadId":"th","goal":"Take a look天气","nextAtMs":1000,"intervalMs":60000}]," "" +
            " "" "windows":[{"triggerId":"t1","dueAtMs":1000,"claimedAtMs":1000,"state":"Delivered"}]}" ""
        val snapshot = Json.decodeFromString(TriggerSnapshot.serializer(), old)
        val t = snapshot.triggers.single()
        assertEquals("Take a look天气", t.goal)
        assertNull(t.miniappId)
        assertNull(t.miniappFeed)
        // 普通计划写回去时也Don’t send这两个键，旧版 App 读得回
        val written = Json.encodeToString(TriggerSnapshot.serializer(), snapshot)
        assertFalse(written, written.contains("miniapp"))
        assertEquals(snapshot, Json.decodeFromString(TriggerSnapshot.serializer(), written))
    }

    @Test fun miniappFieldsRoundTrip() {
        val t = TriggerDefinition("t1", "th", "记价格", 1000, intervalMs = 60_000, miniappId = "ledger-1a2b", miniappFeed = "bank")
        val back = Json.decodeFromString(TriggerDefinition.serializer(), Json.encodeToString(TriggerDefinition.serializer(), t))
        assertEquals(t, back)
    }
}
