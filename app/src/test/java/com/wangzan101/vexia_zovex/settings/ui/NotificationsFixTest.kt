package com.wangzan101.vexia_zovex.settings.ui

import com.wangzan101.vexia_zovex.settings.AccessibilityState
import com.wangzan101.vexia_zovex.core.device.shell.BuiltinShellStatus
import com.wangzan101.vexia_zovex.settings.SystemStatus
import org.junit.Assert.assertEquals
import org.junit.Test

/** Settings首页「Notifications」一行None自己的页,点了按Status交给系统里对的地方。 */
class NotificationsFixTest {
    private val ok = SystemStatus(34, BuiltinShellStatus.Running, AccessibilityState.On, notificationsAllowed = true)

    @Test fun offAsksForPermission() =
        assertEquals(Fix.AllowNotifications, notificationsFix(ok.copy(notificationsAllowed = false, attentionLowered = true)))

    @Test fun loweredChannelOpensThatChannel() {
        assertEquals(Fix.OpenAttentionChannel, notificationsFix(ok.copy(attentionLowered = true, resultLowered = true)))
        assertEquals(Fix.OpenResultChannel, notificationsFix(ok.copy(resultLowered = true)))
    }

    @Test fun normalOpensSystemNotificationSettings() = assertEquals(Fix.AllowNotifications, notificationsFix(ok))
}
