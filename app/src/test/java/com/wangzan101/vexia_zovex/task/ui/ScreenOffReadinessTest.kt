package com.wangzan101.vexia_zovex.task.ui

import com.wangzan101.vexia_zovex.core.device.CredentialKind
import com.wangzan101.vexia_zovex.settings.DeviceAccessConfig
import org.junit.Assert.assertEquals
import org.junit.Test

class ScreenOffReadinessTest {
    @Test
    fun switchOffMeansPhoneStepsWaitForTheUser() {
        assertEquals(PlanUnlockReadiness.Off, unlockReadiness(DeviceAccessConfig(enabled = false, kind = CredentialKind.Pin), deviceSecure = true))
        assertEquals(PlanUnlockReadiness.Off, unlockReadiness(DeviceAccessConfig(enabled = false), deviceSecure = false))
    }

    @Test
    fun theSwitchIsOnByDefault() {
        assertEquals(PlanUnlockReadiness.Ready, unlockReadiness(DeviceAccessConfig(kind = CredentialKind.Pin), deviceSecure = true))
    }

    @Test
    fun secureLockWithoutASavedCredentialNeedsSetupButASwipeLockDoesNot() {
        assertEquals(PlanUnlockReadiness.NeedsCredential, unlockReadiness(DeviceAccessConfig(), deviceSecure = true))
        assertEquals(PlanUnlockReadiness.Ready, unlockReadiness(DeviceAccessConfig(), deviceSecure = false))
    }

    @Test
    fun secureLockWithoutCredentialUnlockSupportIsUnsupportedWhateverTheSwitch() {
        val pin = CredentialKind.Pin
        assertEquals(PlanUnlockReadiness.Unsupported,
            unlockReadiness(DeviceAccessConfig(kind = pin), deviceSecure = true, credentialUnlock = false))
        assertEquals(PlanUnlockReadiness.Unsupported, unlockReadiness(DeviceAccessConfig(enabled = false), deviceSecure = true, credentialUnlock = false))
        // Swipe解锁", "没设锁屏的None输Credentials,照常
        assertEquals(PlanUnlockReadiness.Ready, unlockReadiness(DeviceAccessConfig(), deviceSecure = false, credentialUnlock = false))
    }

    @Test
    fun scheduledTasksLookAtTheLocalLatchOnly() {
        val pin = CredentialKind.Pin
        assertEquals(PlanUnlockReadiness.Blocked, unlockReadiness(DeviceAccessConfig(kind = pin, localBlocked = true), deviceSecure = true))
        assertEquals(PlanUnlockReadiness.Ready, unlockReadiness(DeviceAccessConfig(kind = pin, blocked = true), deviceSecure = true))
    }

    @Test
    fun virtualDisplaySkipsOnlyPhysicalUnlockReminders() {
        for (unlock in listOf(PlanUnlockReadiness.NeedsCredential, PlanUnlockReadiness.Blocked)) {
            val virtual = ScreenOffReadiness(true, PlanBatteryPolicy.Unrestricted, unlock, virtualDisplayWhileLocked = true)
            assertEquals(0, virtual.pending)
            assertEquals(1, virtual.copy(virtualDisplayWhileLocked = false).pending)
            assertEquals(2, virtual.copy(exactAlarm = false, battery = PlanBatteryPolicy.Restricted).pending)
        }
    }
}
