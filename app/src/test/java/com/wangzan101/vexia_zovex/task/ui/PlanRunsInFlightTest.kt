package com.wangzan101.vexia_zovex.task.ui

import com.wangzan101.vexia_zovex.core.trigger.ExecutionWindow
import com.wangzan101.vexia_zovex.core.trigger.TriggerDefinition
import com.wangzan101.vexia_zovex.core.trigger.TriggerSnapshot
import com.wangzan101.vexia_zovex.core.trigger.TriggerWindow
import com.wangzan101.vexia_zovex.core.trigger.TriggerWindowState
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

/**
 * 计划页开着时，有计划的Recent一次还在跑（列表写「Running」）就要隔一会儿重读，跑完（比如Mini apps关着时立刻Error）才会Use成结果；
 * 都跑完了就None重读。
 */
class PlanRunsInFlightTest {
    private fun w(id: String, due: Long, state: TriggerWindowState) = TriggerWindow(triggerId = id, dueAtMs = due, claimedAtMs = due, state = state)
    private fun snap(vararg windows: TriggerWindow) = TriggerSnapshot(emptyList(), windows.toList())
    private fun planRunsInFlight(snapshot: TriggerSnapshot) = PlanRunsInFlight().check(snapshot, 0L)

    @Test fun enabledPlanNeedsARefreshWhenItBecomesDue() {
        val plan = TriggerDefinition(id = "p1", threadId = "t1", goal = "test", nextAtMs = 2_000L)
        val snapshot = TriggerSnapshot(listOf(plan), emptyList())
        val runs = PlanRunsInFlight()
        assertFalse(runs.check(snapshot, 1_999L))
        assertTrue(runs.check(snapshot, 2_000L))
        assertTrue(runs.check(snapshot, 2_001L))
    }

    @Test fun disabledOverduePlanNeedsNoRefresh() {
        val plan = TriggerDefinition(id = "p1", threadId = "t1", goal = "test", nextAtMs = 2_000L, enabled = false)
        assertFalse(PlanRunsInFlight().check(TriggerSnapshot(listOf(plan), emptyList()), 2_001L))
    }

    @Test fun duePlanOutsideExecutionWindowWaitsUntilWindowOpens() {
        fun at(text: String) = Instant.parse(text).toEpochMilli()
        val plan = TriggerDefinition(
            id = "p1",
            threadId = "t1",
            goal = "test",
            nextAtMs = at("2026-11-06T08:00:00Z"),
            executionWindowZone = "UTC",
            executionWindows = listOf(ExecutionWindow(9 * 60, 10 * 60)),
        )
        val snapshot = TriggerSnapshot(listOf(plan), emptyList())
        val runs = PlanRunsInFlight()
        assertFalse(runs.check(snapshot, at("2026-11-06T08:00:00Z")))
        assertFalse(runs.check(snapshot, at("2026-11-06T08:59:59Z")))
        assertTrue(runs.check(snapshot, at("2026-11-06T09:00:00Z")))
        assertTrue(runs.check(snapshot, at("2026-11-06T09:30:00Z")))
        assertFalse(runs.check(snapshot, at("2026-11-06T10:00:00Z")))
    }

    @Test fun latestWindowStillRunningNeedsARefresh() {
        assertTrue(planRunsInFlight(snap(w("p1", 1, TriggerWindowState.Delivered), w("p1", 2, TriggerWindowState.Claimed))))
        assertTrue(planRunsInFlight(snap(w("p1", 2, TriggerWindowState.Dispatched))))
        assertTrue(planRunsInFlight(snap(w("p1", 2, TriggerWindowState.ActionDispatched), w("p2", 2, TriggerWindowState.Failed))))
    }

    @Test fun finishedLatestWindowsNeedNoRefresh() {
        assertFalse(planRunsInFlight(snap()))
        assertFalse(planRunsInFlight(snap(w("p1", 1, TriggerWindowState.Claimed), w("p1", 2, TriggerWindowState.Failed))))
        assertFalse(planRunsInFlight(snap(w("p1", 2, TriggerWindowState.Skipped), w("p2", 3, TriggerWindowState.Delivered))))
    }

    // 任务Server在结果存Down后先停了,这一次先记成「Result needs checking」(Unknown),判完结局才Change成送达orError:
    // 列表写着「Result needs checking」时也要接着重读,不然要退出再进才看得到结果(真机验收 E5)
    @Test fun resultStillBeingConfirmedNeedsARefresh() {
        assertTrue(planRunsInFlight(snap(w("p1", 1, TriggerWindowState.Delivered), w("p1", 2, TriggerWindowState.Unknown))))
    }

    // 「Result needs checking」有的永远定不Down来（派发Forward程重启", "派发Error）：页面开着也不能一直每 2 秒重读。
    // 从头一次看到它Unknown算起过了Up限就当它定Down了；之后又冒出来的New一次照样重读
    @Test fun aResultThatNeverGetsConfirmedStopsTheRefreshAfterAWhile() {
        val runs = PlanRunsInFlight(pendingMaxMs = 60_000L)
        val stale = snap(w("p1", 1, TriggerWindowState.Unknown))
        assertTrue(runs.check(stale, 1_000L))
        assertTrue(runs.check(stale, 60_999L))
        assertFalse(runs.check(stale, 61_000L))
        assertFalse(runs.check(stale, 600_000L))
        // 另一个计划刚跑完Unknown：重New算
        assertTrue(runs.check(snap(w("p1", 1, TriggerWindowState.Unknown), w("p2", 5, TriggerWindowState.Unknown)), 600_000L))
        // 还在跑的不受这个Up限管
        assertTrue(runs.check(snap(w("p1", 1, TriggerWindowState.Unknown), w("p3", 9, TriggerWindowState.Dispatched)), 10_000_000L))
    }
}
