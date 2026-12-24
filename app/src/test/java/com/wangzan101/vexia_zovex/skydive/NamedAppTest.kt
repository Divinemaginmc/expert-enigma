package com.wangzan101.vexia_zovex.skydive

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NamedAppTest {
    private val apps = listOf("com.tencent.mm" to "WeChat", "com.tencent.mm" to "WeChat", "com.tencent.weread" to "WeChat读书", "com.android.settings" to "Settings", "x" to "X", "com.android.vending" to "Play 商店")

    /** 提到的都列出来,按话里的先后;长Name里的短Name不另算;一个字的Name不算。 */
    @Test fun listsMentionedApps() {
        assertEquals(listOf("WeChat"), mentionedApps("OpenWeChat给张三发个Messages", apps))
        assertEquals(listOf("WeChat"), mentionedApps("Open wechat and check messages", apps))
        assertEquals(listOf("WeChat读书"), mentionedApps("在WeChat读书里找三体", apps))
        assertEquals(listOf("WeChat读书", "WeChat"), mentionedApps("把WeChat读书里这段发到WeChat", apps))
        assertEquals(listOf("Play 商店"), mentionedApps("open play 商店 and search", apps))
        assertTrue(mentionedApps("帮我点个外卖", apps).isEmpty())
        assertTrue(mentionedApps("x marks the spot", apps).isEmpty())
    }

    /** 只附Name,原话一字不动;没提到就不加。 */
    @Test fun hintKeepsTheUsersWords() {
        assertEquals("往Down滑", withAppHint("往Down滑", emptyList()))
        val said = withAppHint("别OpenWeChat", listOf("WeChat"))
        assertTrue(said.startsWith("别OpenWeChat\n") && "If the request needs" in said)
    }
}
