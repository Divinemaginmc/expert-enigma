package com.wangzan101.vexia_zovex.chat.ui

import org.junit.Assert.assertEquals
import org.junit.Test

/** 气泡里的「经 …」每一句带Source的话都写,汇报那轮(NoneUser的话)不写。 */
class ViaShownTest {
    private fun desk(goal: String, via: String? = null) =
        Exchange(goal, emptyList(), ExchangeStatus.Done("OK", null), live = false, deskReply = "OK", via = via)

    @Test
    fun writtenOnEveryTurnThatCarriesASource() {
        val list = listOf(
            desk("帮我订High铁", "Claude"),
            desk("要二等座", "Claude"),
            desk(" ", null), // 汇报那一轮NoneUser的话,不写Source
            desk("再加一张", "Claude"),
            desk("要靠窗的"),
            desk("付OK了", "Claude"),
            desk("顺便看Down天气", "Today"),
        )
        assertEquals(listOf("Claude", "Claude", null, "Claude", null, "Claude", "Today"), list.indices.map { viaShown(list, it) })
    }
}
