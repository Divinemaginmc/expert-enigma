package com.wangzan101.vexia_zovex.task

import com.wangzan101.vexia_zovex.core.agent.FailKind
import com.wangzan101.vexia_zovex.core.agent.TaskState
import com.wangzan101.vexia_zovex.settings.ProviderConfig
import com.wangzan101.vexia_zovex.settings.Provider
import org.junit.Assert.assertEquals
import org.junit.Test

class RetestHintTest {
    private val untested = Provider("p1", "Local", ProviderConfig.Kind.OpenAiCompat, "http://127.0.0.1:8000/v1", models = emptyList())
    private val hint = { name: String -> "retest $name" }

    /** ModelError", "Main model没TestPass:原因后面另起一行指向那家的「Test again」。 */
    @Test fun modelFailureWithUntestedMainPointsToRetest() {
        val end = RetestHint.apply(TaskState.Failed("找不到该Model。", FailKind.Model), untested, hint)
        assertEquals(TaskState.Failed("找不到该Model。\nretest Local", FailKind.Model), end)
    }

    /** Main model测过了", "or不是Model的问题:原样Back。 */
    @Test fun otherEndsStayAsTheyAre() {
        val model = TaskState.Failed("找不到该Model。", FailKind.Model)
        assertEquals(model, RetestHint.apply(model, null, hint))
        val guard = TaskState.Failed("已安全Stop。", FailKind.Guard)
        assertEquals(guard, RetestHint.apply(guard, untested, hint))
        assertEquals(TaskState.Cancelled, RetestHint.apply(TaskState.Cancelled, untested, hint))
    }
}
