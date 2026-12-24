package com.wangzan101.vexia_zovex.cap.phone.skydive

import android.content.Intent
import com.wangzan101.vexia_zovex.core.screen.uistate.ActionResult
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SkydiveSearchFocusTest {
    /** 唤起Virtual display桌面带单顶与清顶复用Mark;进Search时附带Search标志和递增编号。 */
    @Test fun homeStartCommandSetsReuseFlagsAndSearchExtras() {
        val expectedFlags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        assertEquals(expectedFlags, SkydiveStage.HOME_LAUNCH_FLAGS)
        val hex = "0x${expectedFlags.toString(16)}"

        val plain = SkydiveStage.homeStartCommand(7, "com.wangzan101.vexia_zovex/.skydive.SkydiveHomeActivity", search = false)
        assertEquals("am start --display 7 -n com.wangzan101.vexia_zovex/.skydive.SkydiveHomeActivity -f $hex", plain)

        val search = SkydiveStage.homeStartCommand(7, "com.wangzan101.vexia_zovex/.skydive.SkydiveHomeActivity", search = true, searchId = 3)
        assertEquals(
            "am start --display 7 -n com.wangzan101.vexia_zovex/.skydive.SkydiveHomeActivity -f $hex --ez ${SkydiveStage.EXTRA_SEARCH} true --ei ${SkydiveStage.EXTRA_SEARCH_ID} 3",
            search,
        )
    }

    /** 聚焦就绪在时限内到达BackOK(含启动命令Back前已回调的Fast路径),Done后不残留SuspendWait者。 */
    @Test fun searchFocusSucceedsWhenMatchingCallbackArrives() = runTest {
        val gate = SearchFocusGate(timeoutMs = 1_200L)

        // Fast路径:唤起尚未Back前桌面页已回报同编号就绪
        val fast = SkydiveStage.launchHome(search = true, gate = gate) { _, token ->
            assertTrue(gate.notifyReady(token))
            true
        }
        assertTrue(fast is ActionResult.Ok)
        assertFalse(gate.hasPending)

        // 异步路径:唤起后片刻桌面页回报就绪
        var launchedToken = 0
        val pending = async {
            SkydiveStage.launchHome(search = true, gate = gate) { _, token ->
                launchedToken = token
                true
            }
        }
        runCurrent()
        assertTrue(gate.hasPending)
        assertTrue(launchedToken > 0)
        assertTrue(gate.notifyReady(launchedToken))
        assertTrue(pending.await() is ActionResult.Ok)
        assertFalse(gate.hasPending)
    }

    /** Search框聚焦超时必须Back明确Error(不静默报OK),ClearWait者,且旧请求的迟到回调不能顶替Down一次就绪。 */
    @Test fun searchFocusTimeoutFailsCleanlyAndIgnoresStaleCallback() = runTest {
        val gate = SearchFocusGate(timeoutMs = 1_200L)
        var firstToken = 0

        val first = async {
            SkydiveStage.launchHome(search = true, gate = gate) { _, token ->
                firstToken = token
                true
            }
        }
        runCurrent()
        assertTrue(gate.hasPending)
        advanceTimeBy(1_200L)
        runCurrent()

        val firstResult = first.await()
        assertEquals(ActionResult.Failed(SkydiveStage.SEARCH_FOCUS_TIMEOUT), firstResult)
        assertFalse(gate.hasPending)

        var secondToken = 0
        val second = async {
            SkydiveStage.launchHome(search = true, gate = gate) { _, token ->
                secondToken = token
                true
            }
        }
        runCurrent()
        assertTrue(secondToken > firstToken)

        // Up一次超时后的旧回调迟到:必须Ignore,不能让第二次误以为已聚焦
        assertFalse(gate.notifyReady(firstToken))
        assertTrue(gate.hasPending)
        assertFalse(second.isCompleted)

        // 只有第二次对应编号的回调才算就绪
        assertTrue(gate.notifyReady(secondToken))
        assertTrue(second.await() is ActionResult.Ok)
        assertFalse(gate.hasPending)
    }

    /** 唤起命令Error", "协程Cancelor舞台Turn off时都应及时ClearWait者并明确Error。 */
    @Test fun searchFocusCleansUpOnLaunchFailureCancellationAndClose() = runTest {
        val gate = SearchFocusGate(timeoutMs = 1_200L)

        // 非Search模式不占用Wait者
        assertTrue(SkydiveStage.launchHome(search = false, gate = gate) { _, _ -> true } is ActionResult.Ok)
        assertEquals(ActionResult.Failed("inject_failed"), SkydiveStage.launchHome(search = false, gate = gate) { _, _ -> false })
        assertFalse(gate.hasPending)

        // Search模式唤起Error
        assertEquals(ActionResult.Failed("inject_failed"), SkydiveStage.launchHome(search = true, gate = gate) { _, _ -> false })
        assertFalse(gate.hasPending)

        // 协程Cancel时ClearSuspendWait者
        val cancelled = async {
            SkydiveStage.launchHome(search = true, gate = gate) { _, _ -> true }
        }
        runCurrent()
        assertTrue(gate.hasPending)
        cancelled.cancel()
        runCurrent()
        assertFalse(gate.hasPending)

        // 舞台Turn off时立刻UntilSuspendWait者并RefuseLaterWait
        val closing = async {
            SkydiveStage.launchHome(search = true, gate = gate) { _, _ -> true }
        }
        runCurrent()
        assertTrue(gate.hasPending)
        gate.close()
        assertEquals(ActionResult.Failed(SkydiveStage.SEARCH_FOCUS_CANCELLED), closing.await())
        assertFalse(gate.hasPending)

        var startedAfterClose = false
        val afterClose = SkydiveStage.launchHome(search = true, gate = gate) { _, _ ->
            startedAfterClose = true
            true
        }
        assertEquals(ActionResult.Failed(SkydiveStage.SEARCH_FOCUS_CANCELLED), afterClose)
        assertFalse(startedAfterClose)
    }
}
