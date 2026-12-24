package com.wangzan101.vexia_zovex.task

import org.junit.Rule
import com.wangzan101.vexia_zovex.R
import com.wangzan101.vexia_zovex.i18n.EnglishTexts
import com.wangzan101.vexia_zovex.i18n.tr
import com.wangzan101.vexia_zovex.core.agent.TaskState
import com.wangzan101.vexia_zovex.core.run.Attendance
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class TaskGateTest {
    @get:Rule val texts = EnglishTexts()

    private val locked = MutableStateFlow(false)
    private val shellUp = MutableStateFlow(true)
    private var moveBackCalls = 0
    private var moveBackResult = true
    private val gate = TaskGate(locked, shellUp) { moveBackCalls++; moveBackResult }
    private val reported = mutableListOf<TaskState?>()

    @Test
    fun passesImmediatelyWhenNothingBlocks() = runTest {
        gate.pass { reported += it }
        assertEquals(listOf<TaskState?>(null), reported)
    }

    @Test
    fun nonInteractiveWaitsForUnlockThenResumesByItself() = runTest {
        locked.value = LockState.Reading(interactive = false, keyguardLocked = false, deviceLocked = false).locked
        var passed = false
        launch { gate.pass { reported += it }; passed = true }
        runCurrent()
        assertFalse(passed)
        assertEquals(TaskState.Held(TaskGate.LOCKED), reported.last())

        locked.value = LockState.Reading(interactive = true, keyguardLocked = true, deviceLocked = true).locked // 亮屏但还在锁屏界面
        runCurrent()
        assertFalse(passed)
        locked.value = LockState.Reading(interactive = true, keyguardLocked = false, deviceLocked = false).locked
        runCurrent()
        assertTrue(passed)
        assertEquals(null, reported.last())
    }

    @Test
    fun gateRefreshesSystemLockStateBeforeAllowingWrite() = runTest {
        var systemLocked = true
        var unlocks = 0
        val refreshed = TaskGate(locked, shellUp,
            refreshLocked = { locked.value = systemLocked }, // 熄屏已发生，广播对应的Status流还没Update
            unattendedUnlock = {
                unlocks++
                systemLocked = false
                locked.value = false
                "unlocked"
            }) { true }

        refreshed.pass { reported += it }

        assertEquals(1, unlocks)
        assertEquals(listOf<TaskState?>(TaskState.Held(TaskGate.LOCKED), null), reported)
    }

    @Test
    fun unattendedTaskUnlocksThenContinues() = runTest {
        locked.value = true
        var unlocks = 0
        val unattended = TaskGate(locked, shellUp, unattendedUnlock = {
            unlocks++
            locked.value = false
            "unlocked"
        }) { true }

        unattended.pass { reported += it }

        assertEquals(1, unlocks)
        assertEquals(listOf<TaskState?>(TaskState.Held(TaskGate.LOCKED), null), reported)
    }

    @Test
    fun unattendedTaskFailsWhenUnlockIsUnavailable() = runTest {
        locked.value = true
        val unattended = TaskGate(locked, shellUp, unattendedUnlock = { "unsupported_keyguard" }) { true }

        val result = withTimeoutOrNull(1_000) { runCatching { unattended.pass { reported += it } } }

        val error = result?.exceptionOrNull()
        assertTrue(error is UnattendedLockException)
        assertEquals("unsupported_keyguard", (error as UnattendedLockException).status)
        assertTrue(error.message.orEmpty().endsWith("[unsupported_keyguard]"))
        assertEquals(TaskState.Held(TaskGate.LOCKED), reported.last())
    }

    @Test
    fun virtualDisplayWhileLockedSkipsTheLockGate() = runTest {
        locked.value = true
        var unlocks = 0
        val gate = TaskGate(locked, shellUp,
            unattendedUnlock = { unlocks++; "unlocked" },
            allowVirtualDisplayWhileLocked = { true }) { true }

        gate.pass { reported += it }

        assertEquals(0, unlocks)
        assertEquals(listOf<TaskState?>(null), reported)
    }

    @Test
    fun channelUnlockFailureUsesItsOwnGuidanceAndDoesNotRetry() = runTest {
        locked.value = true
        var unlocks = 0
        val channel = TaskGate(locked, shellUp,
            unattendedUnlock = { unlocks++; "disabled" },
            unlockFailureMessage = { _ -> tr(R.string.device_local_unlock_failed) }) { true }

        val result = withTimeoutOrNull(1_000) { runCatching { channel.pass { reported += it } } }

        val error = result?.exceptionOrNull()
        assertTrue(error is UnattendedLockException)
        assertEquals("${tr(R.string.device_local_unlock_failed)} [disabled]", error?.message)
        assertEquals(1, unlocks)
        assertTrue(locked.value)
        assertEquals(listOf(TaskState.Held(TaskGate.LOCKED)), reported)
    }

    /** 已From", "本地Grant的任务解锁Error:不再杀任务", "不再重复注入Credentials,停在锁屏等User手动解锁。 */
    @Test
    fun midRunFailedUnlockWaitsForManualUnlockWithoutRetryingCredential() = runTest {
        var attempts = 0
        var failure: String? = null
        val recovering = TaskGate(locked, shellUp,
            unattendedUnlock = { attempts++; "attempt_blocked" },
            recoverUnlockFailure = { true },
            onRecoveryFailure = { failure = it }) { true }
        assertFalse(recovering.pass { reported += it })
        locked.value = true
        var resumed = false
        var needsFreshScreen: Boolean? = null
        launch { needsFreshScreen = recovering.pass { reported += it }; resumed = true }
        runCurrent()
        assertEquals(1, attempts)
        assertEquals("attempt_blocked", failure)
        assertFalse(resumed)
        assertEquals(TaskState.Held(TaskGate.LOCKED), reported.last())
        locked.value = false
        runCurrent()
        assertTrue(resumed)
        assertEquals(true, needsFreshScreen)
        assertEquals(1, attempts)
    }

    /** 已From", "本地Grant的任务Automatic解锁OK:关卡告诉Calls方锁屏周期发生过,准备OK动作要重Reading the screen再做。 */
    @Test
    fun midRunSuccessfulAutoUnlockAlsoRequiresFreshScreen() = runTest {
        val recovering = TaskGate(locked, shellUp,
            unattendedUnlock = { locked.value = false; "unlocked" },
            recoverUnlockFailure = { true }) { true }
        assertFalse(recovering.pass { reported += it })
        locked.value = true
        assertTrue(recovering.pass { reported += it })
        assertFalse(locked.value)
    }

    /** 解锁助手Medium途Error:按内部错误处理,转成WaitUser解锁,不向外抛错丢进度。 */
    @Test
    fun midRunUnlockExceptionWaitsForUserInsteadOfLosingProgress() = runTest {
        var reportedStatus: String? = null
        val recovering = TaskGate(locked, shellUp,
            unattendedUnlock = { error("helper disconnected") }, recoverUnlockFailure = { true },
            onRecoveryFailure = { reportedStatus = it }) { true }
        assertFalse(recovering.pass { reported += it })
        locked.value = true
        var resumed = false
        launch { recovering.pass { reported += it }; resumed = true }
        runCurrent()
        assertEquals("internal_error", reportedStatus)
        assertFalse(resumed)
        locked.value = false
        runCurrent()
        assertTrue(resumed)
    }

    /** Not started yet过的任务解锁Error照旧Error收尾:None进度可保。 */
    @Test
    fun initialFailureStillEndsUnattendedRun() = runTest {
        locked.value = true
        val recovering = TaskGate(locked, shellUp,
            unattendedUnlock = { "unsupported_keyguard" }, recoverUnlockFailure = { true }) { true }
        val outcome = runCatching { recovering.pass { reported += it } }
        assertTrue(outcome.exceptionOrNull() is UnattendedLockException)
    }

    /** None解锁Grant的任务(User在场)解锁助手Error:照旧Error收尾,不装作能Restore。 */
    @Test
    fun unauthorizedRunStillFailsWhenUnlockErrors() = runTest {
        locked.value = true
        val recovering = TaskGate(locked, shellUp,
            unattendedUnlock = { error("helper disconnected") }, recoverUnlockFailure = { false }) { true }
        val outcome = runCatching { recovering.pass { reported += it } }
        assertTrue(outcome.exceptionOrNull() is UnattendedLockException)
        assertEquals("internal_error", (outcome.exceptionOrNull() as UnattendedLockException).status)
    }

    /** User在场的任务Medium途锁屏", "手动解锁回来:关卡同样报锁屏周期,准备OK动作先重Reading the screen。 */
    @Test
    fun attendedRunResumedFromManualUnlockRequiresFreshScreen() = runTest {
        assertFalse(gate.pass { reported += it })
        locked.value = true
        var passed = false
        var needsFreshScreen: Boolean? = null
        launch { needsFreshScreen = gate.pass { reported += it }; passed = true }
        runCurrent()
        assertFalse(passed)
        assertEquals(TaskState.Held(TaskGate.LOCKED), reported.last())
        locked.value = false
        runCurrent()
        assertTrue(passed)
        assertEquals(true, needsFreshScreen)
    }

    @Test
    fun unattendedTaskTrustsRefreshedSystemStateOverAttemptOutcome() = runTest {
        locked.value = true
        // 流程因Permissions等原因Back时，User可能刚OK已经手动解锁；实际系统Status才是依据。
        val unattended = TaskGate(locked, shellUp, unattendedUnlock = {
            locked.value = false
            "disabled"
        }) { true }

        unattended.pass { reported += it }

        assertEquals(listOf<TaskState?>(TaskState.Held(TaskGate.LOCKED), null), reported)
    }

    @Test
    fun movedAwayPausesUntilUserContinuesThenMovesBack() = runTest {
        gate.resume() // Pause之前的「Resume」不算数
        gate.onTaskMovedAway()
        var passed = false
        launch { gate.pass { reported += it }; passed = true }
        runCurrent()
        assertFalse(passed)
        assertEquals(TaskState.Held(TaskGate.paused(TaskGate.MOVED_AWAY)), reported.last())
        assertEquals(0, moveBackCalls)

        gate.resume()
        runCurrent()
        assertTrue(passed)
        assertEquals(1, moveBackCalls)

        // 挪回来之后不再Pause
        reported.clear()
        gate.pass { reported += it }
        assertEquals(listOf<TaskState?>(null), reported)
    }

    /** User在借出的页面Up动手:不论哪种屏都Stop,点「Resume」当场放行;之前的「Resume」不算,也不挪任何东西。 */
    @Test
    fun userOnPagePausesAnyStepUntilContinue() = runTest {
        gate.onUserOnPage()
        assertTrue(gate.userOnPagePending)
        var passed = false
        launch { gate.pass({ false }) { reported += it }; passed = true }
        runCurrent()
        assertFalse(passed)
        assertEquals(TaskState.Held(TaskGate.paused(TaskGate.USER_ON_PAGE)), reported.last())
        gate.resume()
        runCurrent()
        assertTrue(passed)
        assertFalse(gate.userOnPagePending)
        assertEquals(0, moveBackCalls)
        // 还没走到关卡就点了Resume:不再停
        gate.onUserOnPage()
        gate.resume()
        reported.clear()
        gate.pass { reported += it }
        assertEquals(listOf<TaskState?>(null), reported)
    }

    @Test
    fun failedMoveBackStaysPaused() = runTest {
        moveBackResult = false
        gate.onTaskMovedAway()
        var passed = false
        launch { gate.pass { reported += it }; passed = true }
        runCurrent()
        gate.resume()
        runCurrent()
        assertFalse(passed)
        assertEquals(TaskState.Held(TaskGate.paused(TaskGate.MOVE_BACK_FAILED)), reported.last())

        moveBackResult = true
        gate.resume()
        runCurrent()
        assertTrue(passed)
    }

    @Test
    fun helperLossPausesUntilBackAndUserContinues() = runTest {
        shellUp.value = false
        var passed = false
        launch { gate.pass { reported += it }; passed = true }
        runCurrent()
        assertEquals(TaskState.Held(TaskGate.paused(TaskGate.SHELL_DOWN)), reported.last())

        gate.resume() // 助手还没Restore:ResumeNone效
        runCurrent()
        assertFalse(passed)

        shellUp.value = true
        runCurrent()
        assertFalse(passed) // Restore了也要等User点Resume
        gate.resume()
        runCurrent()
        assertTrue(passed)
    }

    /** None人在场的运行被挪到主屏:等「Resume」只等到Up限,没人点就带着原因收尾,不停在Pause里。 */
    @Test
    fun unattendedMovedAwayGivesUpAtTheBoundWhenNobodyContinues() = runTest {
        var moveBacks = 0
        val unattended = TaskGate(locked, shellUp, resumeTimeoutMs = 60_000L) { moveBacks++; true }
        unattended.onTaskMovedAway()
        val outcome = withTimeoutOrNull(61_000) { runCatching { unattended.pass { reported += it } } }
        assertEquals(60_000L, testScheduler.currentTime)
        val error = outcome?.exceptionOrNull()
        assertTrue("到点应抛 UnattendedPauseException,实际: $error", error is UnattendedPauseException)
        assertEquals(tr(R.string.gate_moved_away_gave_up, 1), error?.message)
        assertEquals(TaskState.Held(TaskGate.paused(TaskGate.MOVED_AWAY)), reported.last())
        assertEquals(0, moveBacks)
    }

    @Test
    fun unattendedMovedAwayResumesWhenUserContinuesInTime() = runTest {
        var moveBacks = 0
        val unattended = TaskGate(locked, shellUp, resumeTimeoutMs = 60_000L) { moveBacks++; true }
        unattended.onTaskMovedAway()
        var passed = false
        launch { unattended.pass { reported += it }; passed = true }
        runCurrent()
        assertEquals(TaskState.Held(TaskGate.paused(TaskGate.MOVED_AWAY)), reported.last())
        advanceTimeBy(59_999)
        runCurrent()
        assertFalse("差一毫秒不该收尾", passed)
        unattended.resume()
        runCurrent()
        assertTrue(passed)
        assertEquals(1, moveBacks)
        assertEquals(null, reported.last())
    }

    /** User在场的运行不受影响:过了None人在场的Up限那么久,仍在等「Resume」。 */
    @Test
    fun attendedMovedAwayKeepsWaitingPastTheUnattendedBound() = runTest {
        gate.onTaskMovedAway()
        var passed = false
        launch { gate.pass { reported += it }; passed = true }
        runCurrent()
        advanceTimeBy(TaskGate.UNATTENDED_RESUME_TIMEOUT_MS * 3)
        runCurrent()
        assertFalse(passed)
        gate.resume()
        runCurrent()
        assertTrue(passed)
        assertEquals(1, moveBackCalls)
    }

    /** 点了Resume却没能挪回去:再等「Resume」同样只等到Up限。 */
    @Test
    fun unattendedFailedMoveBackAlsoGivesUpAtTheBound() = runTest {
        val unattended = TaskGate(locked, shellUp, resumeTimeoutMs = 60_000L) { false }
        unattended.onTaskMovedAway()
        unattended.resume()
        val outcome = withTimeoutOrNull(61_000) { runCatching { unattended.pass { reported += it } } }
        assertEquals(60_000L, testScheduler.currentTime)
        assertTrue(outcome?.exceptionOrNull() is UnattendedPauseException)
        assertEquals(TaskState.Held(TaskGate.paused(TaskGate.MOVE_BACK_FAILED)), reported.last())
    }

    @Test
    fun resumeTimeoutOnlyForUnattendedRuns() {
        assertEquals(TaskGate.UNATTENDED_RESUME_TIMEOUT_MS, TaskGate.resumeTimeoutFor(Attendance.Unattended))
        assertNull(TaskGate.resumeTimeoutFor(Attendance.Present))
        assertNull(TaskGate.resumeTimeoutFor(Attendance.Reachable))
        assertEquals(10, TaskGate.UNATTENDED_RESUME_TIMEOUT_MS / 60_000)
    }

    @Test
    fun movedAwayMeansOnMainAndNotOnAgentDisplay() {
        assertTrue(DeviceStateWatcher.isMovedAway(agentTop = 5, mainTop = 7, taskId = 7))
        assertFalse(DeviceStateWatcher.isMovedAway(agentTop = 7, mainTop = 3, taskId = 7))
        // Agent 自己关掉了 App:不在任何屏最Up面,不算被拿走
        assertFalse(DeviceStateWatcher.isMovedAway(agentTop = -1, mainTop = 3, taskId = 7))
        assertFalse(DeviceStateWatcher.isMovedAway(agentTop = -1, mainTop = -1, taskId = -1))
    }

    @Test
    fun continueTappedRightAsPauseIsShownIsNotLost() = runTest {
        gate.onTaskMovedAway()
        var passed = false
        // Notifications一Show「Paused」User就点了Resume:Tap发生在 setWaiting 回调期间
        launch {
            gate.pass { reported += it; if (it is TaskState.Held && moveBackCalls == 0) gate.resume() }
            passed = true
        }
        runCurrent()
        assertTrue(passed)
        assertEquals(1, moveBackCalls)
    }

    @Test
    fun exposesPendingMoveForImmediateNotice() {
        assertFalse(gate.movedAwayPending)
        gate.onTaskMovedAway()
        assertTrue(gate.movedAwayPending)
    }

    @Test
    fun continueTappedAfterMoveDetectedButBeforeGateCounts() = runTest {
        // 发现被挪走后Notifications立即ShowPause;User在 Agent 走到 gate 之前就点了Resume
        gate.onTaskMovedAway()
        gate.resume()
        gate.pass { reported += it }
        assertEquals(1, moveBackCalls)
        assertEquals(null, reported.last())
    }

    /** Web/sandbox steps do not need the shell, virtual display move-back, or phone screen unlock. */
    @Test
    fun shellMovedAwayAndLockedOnlyCheckedForPhoneSteps() = runTest {
        shellUp.value = false
        gate.onTaskMovedAway()
        locked.value = true
        gate.pass({ false }) { reported += it }
        assertEquals(listOf<TaskState?>(null), reported)

        var passed = false
        launch { gate.pass({ true }) { reported += it }; passed = true }
        runCurrent()
        assertFalse(passed)
        assertEquals(TaskState.Held(TaskGate.paused(TaskGate.SHELL_DOWN)), reported.last())
        coroutineContext.cancelChildren()
    }

    /** 锁屏时Web", "Sandbox步骤照常走,不去解锁;轮到Phone步骤才按解锁Strategy办(None人Value守的先试解锁,解不开就Error收尾,不盲目Actions)。 */
    @Test
    fun lockedScreenBlocksOnlyPhoneStepsAndOnlyThoseTryToUnlock() = runTest {
        var unlocks = 0
        val unattended = TaskGate(locked, shellUp, unattendedUnlock = { unlocks++; "credential_required" }) { true }
        locked.value = true
        assertFalse(unattended.pass({ false }) { reported += it })
        assertEquals(0, unlocks)
        assertEquals(listOf<TaskState?>(null), reported)
        val failure = runCatching { unattended.pass({ true }) { reported += it } }.exceptionOrNull()
        assertEquals(1, unlocks)
        assertTrue(failure is UnattendedLockException)
        assertEquals("credential_required", (failure as UnattendedLockException).status)
    }
}
