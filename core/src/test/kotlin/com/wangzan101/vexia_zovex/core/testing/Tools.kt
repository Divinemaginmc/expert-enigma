package com.wangzan101.vexia_zovex.core.testing

import com.wangzan101.vexia_zovex.core.assembly.knownTools
import com.wangzan101.vexia_zovex.core.assembly.recordedTools
import com.wangzan101.vexia_zovex.core.cap.sandbox.SANDBOX
import com.wangzan101.vexia_zovex.core.cap.web.WEB
import com.wangzan101.vexia_zovex.core.tool.ToolIndex
import com.wangzan101.vexia_zovex.core.tool.Verb

/** Test用:Vexia Zovex AllTools的声明。 */
internal val TOOLS: ToolIndex get() = knownTools()

/** Test用:读Run records的Tools声明(Rename chat前的旧名也认得)。 */
internal val RECORDED_TOOLS: ToolIndex get() = recordedTools()

/** Test用:按Tools名查它做的动作。 */
internal fun verb(name: String): Verb? = TOOLS.verb(name)

/** Test用:能放进 do_steps 的Tools名,按定义里的顺序。 */
internal val BATCHABLE: List<String> get() = TOOLS.names.filter { TOOLS[it]!!.batchable }

/** Test用:Web", "Sandbox一组的Tools名。 */
internal val WEB_TOOLS: Set<String> get() = TOOLS.names.filter { TOOLS[it]!!.capability == WEB }.toSet()
internal val SANDBOX_TOOLS: Set<String> get() = TOOLS.names.filter { TOOLS[it]!!.capability == SANDBOX }.toSet()

internal const val WEB_SCRIPT_TOOL = "web_script"
internal const val INTERACT_TOOL = "web_interact"

/** Test用:Don’t sendCalls的Reply,就是交给User的最终Answer。 */
internal fun answerReply(text: String) =
    com.wangzan101.vexia_zovex.core.model.ModelReply(listOf(com.wangzan101.vexia_zovex.core.model.Part.Text(text)), com.wangzan101.vexia_zovex.core.model.StopReason.EndTurn, null)

/** Test用:任务Done,交出的Answer是 [answer],None核对出问题(核实过,orNone可核对的;Source另测)。 */
internal fun assertAnswered(answer: String, end: com.wangzan101.vexia_zovex.core.agent.TaskState) {
    val s = end as? com.wangzan101.vexia_zovex.core.agent.TaskState.Succeeded ?: throw AssertionError("not succeeded: $end")
    org.junit.Assert.assertEquals(answer, s.answer)
    org.junit.Assert.assertTrue("$end", !s.doubtful && s.unconfirmed.isEmpty())
}
