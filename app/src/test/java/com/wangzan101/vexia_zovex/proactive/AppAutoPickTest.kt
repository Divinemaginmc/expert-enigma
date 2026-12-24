package com.wangzan101.vexia_zovex.proactive

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppAutoPickTest {
    // Open时:从没Change过", "名单空着才Automatic选,先选UpDefault短信 App;Change过的", "已经选了的不动
    @Test fun enablingPreselectsTheDefaultSmsAppOnlyForAnUntouchedList() {
        assertEquals(setOf("com.sms"), AppAutoPick.onEnable(edited = false, current = emptySet(), defaultSms = "com.sms"))
        assertEquals(emptySet<String>(), AppAutoPick.onEnable(edited = false, current = emptySet(), defaultSms = null))
        assertNull(AppAutoPick.onEnable(edited = true, current = emptySet(), defaultSms = "com.sms"))
        assertNull(AppAutoPick.onEnable(edited = false, current = setOf("com.a"), defaultSms = "com.sms"))
    }

    // Messages按安卓的Notifications类别or会话样式认,任何 App 都一样
    @Test fun messagesAreRecognisedByCategoryOrMessagingStyle() {
        assertTrue(AppAutoPick.isMessage("msg", null))
        assertTrue(AppAutoPick.isMessage(null, "android.app.Notification\$MessagingStyle"))
        assertFalse(AppAutoPick.isMessage("email", "android.app.Notification\$BigTextStyle"))
        assertFalse(AppAutoPick.isMessage(null, null))
    }

    // Automatic选着时只加发Messages的", "还没选的 App;Vexia Zovex 自己不加;UserChange过(不再Automatic)就不加
    @Test fun onlyMessagingAppsAreAddedWhileAuto() {
        assertTrue(AppAutoPick.adds(auto = true, pkg = "com.chat", allowed = emptySet(), message = true))
        assertFalse(AppAutoPick.adds(auto = true, pkg = "com.shop", allowed = emptySet(), message = false))
        assertFalse(AppAutoPick.adds(auto = false, pkg = "com.chat", allowed = emptySet(), message = true))
        assertFalse(AppAutoPick.adds(auto = true, pkg = "com.chat", allowed = setOf("com.chat"), message = true))
        assertFalse(AppAutoPick.adds(auto = true, pkg = "com.wangzan101.vexia_zovex", allowed = emptySet(), message = true))
    }
}
