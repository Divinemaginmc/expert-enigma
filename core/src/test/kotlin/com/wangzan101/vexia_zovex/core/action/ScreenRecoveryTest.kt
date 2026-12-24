package com.wangzan101.vexia_zovex.core.action

import com.wangzan101.vexia_zovex.core.assembly.toolDispatcher
import com.wangzan101.vexia_zovex.core.safety.gate.ScreenRecoveryRequired
import com.wangzan101.vexia_zovex.core.safety.gate.TargetAppRestoreFailed
import com.wangzan101.vexia_zovex.core.safety.guard.OperationGuards
import com.wangzan101.vexia_zovex.core.model.Part
import com.wangzan101.vexia_zovex.core.run.record.RunSink
import com.wangzan101.vexia_zovex.core.tool.FakeScreen
import com.wangzan101.vexia_zovex.core.screen.uistate.ActionResult
import com.wangzan101.vexia_zovex.core.screen.uistate.ScreenPort
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 锁屏周期后准备OK但还没执行的动作不再执行:Model收到一条Speak明结果,先重Reading the screen再决定Next。 */
class ScreenRecoveryTest {
    @Test fun lockedMidRunDoesNotExecutePendingTap() = runTest {
        val content = tapBlockedBy(ScreenRecoveryRequired())
        assertEquals(JsonPrimitive("screen_changed_during_lock"), content["error"])
    }

    @Test fun targetRestoreFailureLeavesPendingTapUnexecuted() = runTest {
        val content = tapBlockedBy(TargetAppRestoreFailed("com.chat", "Could not reopen com.chat."))
        assertEquals(JsonPrimitive("target_app_restore_failed"), content["error"])
        assertEquals(JsonPrimitive("com.chat"), content["package"])
        assertEquals(JsonPrimitive(true), content["recoverable"])
        assertEquals(JsonPrimitive(false), content["counts_as_failure"])
    }

    private suspend fun tapBlockedBy(failure: Exception): JsonObject {
        var taps = 0
        val screen = object : ScreenPort by FakeScreen() {
            override suspend fun tapXY(x: Int, y: Int): ActionResult {
                taps++
                return ActionResult.Ok(changed = true)
            }
        }
        val tools = toolDispatcher(screen)
        val executor = ActionExecutor(tools, OperationGuards(), null,
            gate = { throw failure }, recorder = ActionRecorder(RunSink.NONE), autonomous = true)
        val result = executor.run(Part.ToolCall("tap", "phone_tap", " ""{"x":10,"y":20}" ""), Origin.Model(1))
        assertTrue(result is ActionOutcome.Ran)
        val content = (result as ActionOutcome.Ran).content
        assertEquals(JsonPrimitive(false), content["executed"])
        assertEquals(0, taps)
        return content
    }
}
