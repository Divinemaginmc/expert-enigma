package com.wangzan101.vexia_zovex.core.learn.replay

import com.wangzan101.vexia_zovex.core.action.ActionExecutor
import com.wangzan101.vexia_zovex.core.action.ActionRecorder
import com.wangzan101.vexia_zovex.core.safety.gate.ConfirmationGate
import com.wangzan101.vexia_zovex.core.safety.guard.OperationGuards
import com.wangzan101.vexia_zovex.core.run.record.RunSink
import com.wangzan101.vexia_zovex.core.screen.map.ScreenGraph
import com.wangzan101.vexia_zovex.core.screen.map.ScreenNode
import com.wangzan101.vexia_zovex.core.screen.map.Transition
import com.wangzan101.vexia_zovex.core.screen.map.TransitionEffect
import com.wangzan101.vexia_zovex.core.screen.uistate.ScreenPort
import com.wangzan101.vexia_zovex.core.assembly.toolDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReplayerScreenMapTest {
    private val graph = ScreenGraph("com.notes", mapOf(
        "home" to ScreenNode("home", "com.notes", anchors = mapOf("备忘录" to 1, "All笔记" to 1)),
        "editor" to ScreenNode("editor", "com.notes", anchors = mapOf("New笔记" to 1, "Done" to 1)),
        "settings" to ScreenNode("settings", "com.notes", anchors = mapOf("Settings" to 1),
            transitions = mapOf("s-h" to Transition("tap", "Back", TransitionEffect.NAVIGATED, "home", 1))),
    ))

    private fun replayer(s: ScreenPort, sink: RunSink = Events(), gate: suspend () -> Unit = {}) =
        toolDispatcher(s).also { it.captureTargets = true }.let { d ->
            Replayer(d, ActionExecutor(d, OperationGuards(), ConfirmationGate(), gate, ActionRecorder(sink)), gate = gate, sink = sink, graph = graph)
        }

    @Test fun completesWhenLandingOnExpectedScreen() = runTest {
        val s = Notes.screen()
        val out = replayer(s).run(RouteChoice(Notes.route(), listOf("Today天气不错")))
        assertEquals(ReplayOutcome.Completed(3), out)
    }

    @Test fun divergesWhenLandingOnWrongScreenAfterRetry() = runTest {
        val s = Notes.screen()
        // 点了「New」却去了Settings页（changed=true，但落错屏）
        s.pages["settings"] = listOf(ui("@e1", "text", "Settings", listOf(0, 0, 999, 60), clickable = false))
        s.links["home" to "New"] = "settings"
        val out = replayer(s).run(RouteChoice(Notes.route(), listOf("x")))
        assertTrue(out is ReplayOutcome.Diverged)
        val d = out as ReplayOutcome.Diverged
        assertEquals(1, d.done) // 第 2 步（点「New」）对不Up
        assertTrue(d.executed) // 这一步真的执行过
        assertNotNull(d.screenMap)
        assertTrue(d.screenMap!!.contains("Settings"))
        assertTrue(d.screenMap!!.contains("从这屏可走")) // Hand back文案含「落在哪屏 + 从这走」
    }
}
