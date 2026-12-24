package com.wangzan101.vexia_zovex.task

import android.app.NotificationManager
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import com.wangzan101.vexia_zovex.VexiaZovexApp
import com.wangzan101.vexia_zovex.channel.ownerTargets
import com.wangzan101.vexia_zovex.chat.ConversationStore
import com.wangzan101.vexia_zovex.core.trigger.TriggerDefinition
import com.wangzan101.vexia_zovex.core.trigger.TriggerWindowState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.util.UUID

/** 在None已有计划orMessages绑定的Test机Up,分别开关Notifications后传 -e reminderNotifications on/off。 */
class ReminderDeliveryDeviceTest {
    @Test fun oneShotOnlyRetiresAfterPosting() {
        val mode = InstrumentationRegistry.getArguments().getString("reminderNotifications")
        assumeTrue(mode == "on" || mode == "off")
        val app = ApplicationProvider.getApplicationContext<VexiaZovexApp>()
        assumeTrue(TriggerRuntime.list(app).isEmpty() && app.channels.ownerTargets(emptyMap()).isEmpty())
        val enabled = mode == "on"
        val conversations = ConversationStore.shared(app)
        val id = UUID.randomUUID().toString()
        val due = System.currentTimeMillis() - 1
        val plan = TriggerDefinition(id, id, "test", due, reminderText = "test reminder")
        val notifications = app.getSystemService(NotificationManager::class.java)
        val notificationId = "$id:$due".hashCode()
        try {
            assertEquals(!enabled, TriggerRuntime.schedule(app, plan).reminderNotificationsBlocked)
            TriggerRuntime.fire(app)
            TriggerRuntime.fire(app)
            val snapshot = TriggerRuntime.snapshot(app)
            val turn = conversations.turns(id).single()
            assertEquals(if (enabled) "succeeded" else "failed", turn.status)
            assertTrue(turn.outcome.contains("test reminder"))
            assertEquals(enabled, snapshot.triggers.none { it.id == id })
            if (!enabled) assertEquals(TriggerWindowState.Failed, snapshot.windows.single { it.triggerId == id }.state)
        } finally {
            notifications.cancel(notificationId)
            TriggerRuntime.remove(app, id)
            conversations.delete(id)
        }
    }
}
