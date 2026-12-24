package com.wangzan101.vexia_zovex.core.device.shell

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AccessibilityRepairTest {
    private val stuck = A11yObservation(enabled = true, connected = false)
    private val on = A11yObservation(enabled = true, connected = true)
    private val off = A11yObservation(enabled = false, connected = false)

    /** 假的环境:[comesBack] 为 true 时,重启后过 [connectAfterMs] Server连Up。 */
    private inner class Rig(
        initial: A11yObservation = stuck,
        helperStatus: BuiltinShellStatus = BuiltinShellStatus.Running,
        var consent: RecoveryConsent = RecoveryConsent(),
        var comesBack: Boolean = true,
        val connectAfterMs: Long = 500,
        val result: PermissionResult = PermissionResult.Done,
        var direct: Boolean = false,
        unlocked: Boolean = true,
        val userOff: AccessibilityRepair.UserOffStore = AccessibilityRepair.UserOffStore.InMemory(),
    ) {
        val userUnlocked = MutableStateFlow(unlocked)
        val service = MutableStateFlow(initial)
        val helper = MutableStateFlow(helperStatus)
        val restarts = mutableListOf<Long>()
        lateinit var scope: TestScope

        val repair = AccessibilityRepair(
            restart = { gap ->
                restarts += scope.currentTime
                if (comesBack && result == PermissionResult.Done) {
                    scope.launch { kotlinx.coroutines.delay(gap + connectAfterMs); service.value = on }
                }
                result
            },
            consent = { consent },
            direct = { direct },
            userOff = userOff,
            now = { scope.currentTime },
        )

        fun start(s: TestScope) {
            scope = s
            s.backgroundScope.launch { repair.watch(service, helper, userUnlocked) }
            s.runCurrent()
        }
    }

    @Test
    fun serviceTheUserSwitchesOffWhileVexiaZovexRunsIsNotWrittenBack() = runTest {
        // 三种到达顺序:一次到", "先出列表后断开", "先断开后出列表(在WaitTime里)
        val orders = listOf(
            listOf(off),
            listOf(A11yObservation(enabled = false, connected = true), off),
            listOf(stuck, off),
        )
        for (steps in orders) {
            val rig = Rig(initial = on).also { it.start(this) }
            steps.forEach { rig.service.value = it; advanceTimeBy(1_000) }
            advanceTimeBy(AccessibilityRepair.WORST_CASE_MS * 2)
            assertEquals("$steps", emptyList<Long>(), rig.restarts)
            assertTrue("$steps", rig.userOff.value)
        }
    }

    @Test
    fun switchedOffStaysOffAcrossRestartsUntilTheUserTurnsItBackOn() = runTest {
        // 关掉之后 Vexia Zovex 被杀再起来:看到的是不在列表里,但记着是User关的,不写回
        val rig = Rig(initial = off, userOff = AccessibilityRepair.UserOffStore.InMemory(true)).also { it.start(this) }
        advanceTimeBy(AccessibilityRepair.WORST_CASE_MS * 2)
        assertEquals(emptyList<Long>(), rig.restarts)
        // User自己Open了(只是还没绑定):清掉Records,照常修
        rig.service.value = stuck
        advanceTimeBy(10_000)
        assertFalse(rig.userOff.value)
        assertEquals(1, rig.restarts.size)
        assertEquals(on, rig.service.value)
    }

    @Test
    fun removedBeforeVexiaZovexStartedIsStillRepaired() = runTest {
        // 强行Stop:进程先被杀,没看到它出列表;Down次启动时不在列表里,照旧当被拿掉来修
        val rig = Rig(initial = off).also { it.start(this) }
        advanceTimeBy(10_000)
        assertEquals(listOf(AccessibilityRepair.GRACE_MS), rig.restarts)
        assertFalse(rig.userOff.value)
    }

    @Test
    fun waitsForTheFirstUnlockThenRepairs() = runTest {
        // 开机后还没解锁过:Server本来就绑不Up,不动系统里的None障碍列表
        val rig = Rig(unlocked = false).also { it.start(this) }
        advanceTimeBy(AccessibilityRepair.WORST_CASE_MS * 2)
        assertEquals(emptyList<Long>(), rig.restarts)
        assertNull(rig.repair.last.value)
        assertEquals(RepairPhase.Idle, rig.repair.phase.value)
        // 解锁了还是没连Up:照常先等一会儿再修
        val unlockedAt = currentTime
        rig.userUnlocked.value = true
        advanceTimeBy(10_000)
        assertEquals(listOf(unlockedAt + AccessibilityRepair.GRACE_MS), rig.restarts)
        assertEquals(on, rig.service.value)
        assertEquals(true, rig.repair.last.value?.restarted)
    }

    @Test
    fun repairsStuckServiceWhileHelperRuns() = runTest {
        val rig = Rig().also { it.start(this) }
        advanceTimeBy(AccessibilityRepair.GRACE_MS - 1)
        assertEquals(emptyList<Long>(), rig.restarts)
        advanceTimeBy(10_000)
        assertEquals(listOf(AccessibilityRepair.GRACE_MS), rig.restarts)
        val last = rig.repair.last.value!!
        assertTrue(last.restarted)
        assertEquals(1, last.attempts)
    }

    @Test
    fun noRepairWhenItConnectsDuringGrace() = runTest {
        val rig = Rig().also { it.start(this) }
        advanceTimeBy(1_000)
        rig.service.value = on
        advanceTimeBy(60_000)
        assertEquals(emptyList<Long>(), rig.restarts)
        assertNull(rig.repair.last.value)
    }

    @Test
    fun turnsItBackOnWhenRemovedFromTheSystemList() = runTest {
        // 强行Stop时系统会把 Vexia Zovex 从None障碍列表里拿掉:一样Turn on for me
        val rig = Rig(initial = off).also { it.start(this) }
        advanceTimeBy(60_000)
        assertEquals(1, rig.restarts.size)
        assertTrue(rig.repair.last.value!!.restarted)
    }

    @Test
    fun noRepairWhenDeclinedInVexiaZovex() = runTest {
        val rig = Rig(consent = RecoveryConsent(declined = setOf(RecoveryCapability.Accessibility))).also { it.start(this) }
        advanceTimeBy(60_000)
        assertEquals(emptyList<Long>(), rig.restarts)
    }

    @Test
    fun repairsWithoutHelperWhenAppCanWriteSettingsItself() = runTest {
        // Wireless debugging is off", "助手不在,但 App 自己有修Change系统Settings的Grant:照样修
        val rig = Rig(initial = off, helperStatus = BuiltinShellStatus.NotPaired, direct = true).also { it.start(this) }
        advanceTimeBy(60_000)
        assertEquals(1, rig.restarts.size)
        assertTrue(rig.repair.last.value!!.restarted)
    }

    @Test
    fun waitsForHelperThenRepairs() = runTest {
        val rig = Rig(helperStatus = BuiltinShellStatus.Connecting).also { it.start(this) }
        advanceTimeBy(60_000)
        assertEquals(emptyList<Long>(), rig.restarts)
        rig.helper.value = BuiltinShellStatus.Running
        advanceTimeBy(AccessibilityRepair.GRACE_MS + 1)
        assertEquals(1, rig.restarts.size)
    }

    /** 写系统Settings被拒:Discard时Remember系统给的原因,给Settings页", "自检和Diagnostics。 */
    @Test
    fun givingUpKeepsTheSystemReason() = runTest {
        val rig = Rig(result = PermissionResult.Failed("settings put: SecurityException")).also { it.start(this) }
        advanceTimeBy(120_000)
        val last = rig.repair.last.value!!
        assertFalse(last.restarted)
        assertEquals("settings put: SecurityException", last.error)
    }

    @Test
    fun givesUpAfterLimitWithBackoff() = runTest {
        val rig = Rig(comesBack = false).also { it.start(this) }
        advanceTimeBy(120_000)
        assertEquals(AccessibilityRepair.MAX_ATTEMPTS, rig.restarts.size)
        // 第二次在第一次等Connection超时", "再退避之后
        val gap = rig.restarts[1] - rig.restarts[0]
        assertTrue("gap $gap", gap >= AccessibilityRepair.CONNECT_TIMEOUT_MS + AccessibilityRepair.BACKOFF_MS)
        assertFalse(rig.repair.last.value!!.restarted)
        // 命令都OK", "只是没连Up:None系统给的原因
        assertNull(rig.repair.last.value!!.error)
        // 用尽之后Status再变(助手掉线又回来)也不再试
        rig.helper.value = BuiltinShellStatus.Connecting
        runCurrent()
        rig.helper.value = BuiltinShellStatus.Running
        advanceTimeBy(120_000)
        assertEquals(AccessibilityRepair.MAX_ATTEMPTS, rig.restarts.size)
    }

    @Test
    fun newIncidentAfterItCameBackCountsAgain() = runTest {
        val rig = Rig(comesBack = false).also { it.start(this) }
        advanceTimeBy(120_000)
        assertEquals(2, rig.restarts.size)
        // User手动关掉再Open后连Up了;之后又卡住:重New计数
        rig.service.value = on
        runCurrent()
        rig.comesBack = true
        rig.service.value = stuck
        advanceTimeBy(60_000)
        assertEquals(3, rig.restarts.size)
        assertTrue(rig.repair.last.value!!.restarted)
    }

    @Test
    fun failedCommandCountsAsAttempt() = runTest {
        val rig = Rig(result = PermissionResult.Failed("boom")).also { it.start(this) }
        advanceTimeBy(120_000)
        assertEquals(AccessibilityRepair.MAX_ATTEMPTS, rig.restarts.size)
        assertFalse(rig.repair.last.value!!.restarted)
    }

    @Test
    fun stopsRetryingWhenDeclinedInVexiaZovexBetweenAttempts() = runTest {
        val rig = Rig(comesBack = false).also { it.start(this) }
        advanceTimeBy(AccessibilityRepair.GRACE_MS + 1)
        assertEquals(1, rig.restarts.size)
        rig.consent = RecoveryConsent(declined = setOf(RecoveryCapability.Accessibility))
        advanceTimeBy(120_000)
        assertEquals(1, rig.restarts.size)
    }

    @Test
    fun slowConnectWithinTimeoutIsSuccess() = runTest {
        val rig = Rig(connectAfterMs = AccessibilityRepair.CONNECT_TIMEOUT_MS - 2_000).also { it.start(this) }
        advanceTimeBy(60_000)
        assertEquals(1, rig.restarts.size)
        assertTrue(rig.repair.last.value!!.restarted)
    }

    @Test
    fun phaseFollowsTheRepair() = runTest {
        val rig = Rig(connectAfterMs = 2_000).also { it.start(this) }
        assertEquals(RepairPhase.Pending, rig.repair.phase.value)
        advanceTimeBy(AccessibilityRepair.GRACE_MS + 1)
        assertEquals(RepairPhase.Repairing, rig.repair.phase.value)
        advanceTimeBy(10_000)
        assertEquals(RepairPhase.Idle, rig.repair.phase.value)
        // 被拿掉了也要修;只有在 Vexia Zovex 里关掉了替我Open才一直是 Idle
        assertEquals(RepairPhase.Pending, Rig(initial = off).also { it.start(this) }.repair.phase.value)
        val declined = RecoveryConsent(declined = setOf(RecoveryCapability.Accessibility))
        assertEquals(RepairPhase.Idle, Rig(initial = off, consent = declined).also { it.start(this) }.repair.phase.value)
    }

    @Test
    fun phaseIdleAfterGivingUp() = runTest {
        val rig = Rig(comesBack = false).also { it.start(this) }
        advanceTimeBy(AccessibilityRepair.WORST_CASE_MS)
        assertEquals(RepairPhase.Idle, rig.repair.phase.value)
        assertEquals(AccessibilityRepair.MAX_ATTEMPTS, rig.restarts.size)
    }

    @Test
    fun awaitKeepsTheShortWaitWhenNothingIsBeingRepaired() = runTest {
        val service = MutableStateFlow<String?>(null)
        val phase = MutableStateFlow(RepairPhase.Idle)
        val wait = async { AccessibilityRepair.awaitService(service, phase, baseMs = 5_000) }
        advanceTimeBy(5_001)
        assertTrue(wait.isCompleted)
        assertNull(wait.await())
        // 一From就连着:马Up拿到
        assertEquals("svc", AccessibilityRepair.awaitService(MutableStateFlow<String?>("svc"), phase, baseMs = 5_000))
    }

    @Test
    fun awaitWaitsThroughARepairThatSucceeds() = runTest {
        val service = MutableStateFlow<String?>(null)
        val phase = MutableStateFlow(RepairPhase.Repairing)
        val wait = async { AccessibilityRepair.awaitService(service, phase, baseMs = 5_000) }
        advanceTimeBy(12_000)
        assertFalse(wait.isCompleted)
        service.value = "svc"
        phase.value = RepairPhase.Idle
        runCurrent()
        assertEquals("svc", wait.await())
    }

    @Test
    fun awaitStopsWhenTheRepairGivesUp() = runTest {
        val service = MutableStateFlow<String?>(null)
        val phase = MutableStateFlow(RepairPhase.Pending)
        val wait = async { AccessibilityRepair.awaitService(service, phase, baseMs = 5_000) }
        advanceTimeBy(9_000)
        assertFalse(wait.isCompleted)
        phase.value = RepairPhase.Idle
        runCurrent()
        assertTrue(wait.isCompleted)
        assertNull(wait.await())
    }

    @Test
    fun awaitIsCapped() = runTest {
        val service = MutableStateFlow<String?>(null)
        val phase = MutableStateFlow(RepairPhase.Repairing)
        val wait = async { AccessibilityRepair.awaitService(service, phase, baseMs = 5_000, capMs = 25_000) }
        advanceTimeBy(25_001)
        assertTrue(wait.isCompleted)
        assertNull(wait.await())
    }

    @Test
    fun awaitWithTheRealRepairEndToEnd() = runTest {
        val rig = Rig(connectAfterMs = 3_000).also { it.start(this) }
        // Server实例:连Up前是 null
        val instance = MutableStateFlow<String?>(null)
        backgroundScope.launch { rig.service.collect { instance.value = if (it.connected) "svc" else null } }
        val wait = async { AccessibilityRepair.awaitService(instance, rig.repair.phase, baseMs = 5_000) }
        advanceTimeBy(AccessibilityRepair.WORST_CASE_MS)
        assertEquals("svc", wait.await())
    }
}
