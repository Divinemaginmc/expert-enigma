package com.wangzan101.vexia_zovex

import org.junit.Assert.assertEquals
import org.junit.Test

class VexiaZovexRestartTest {
    /** Turn off Vexia Zovex 时 的每一格任务都收掉（主界面和各个Mini apps另起的那一格），某一格收不掉也接着收后面的。 */
    @Test fun closeClosesEveryTaskEvenIfOneFails() {
        val closed = mutableListOf<String>()
        closeAllTasks(listOf("main", "miniapp:app-5922", "miniapp:app-129e")) { task ->
            if (task == "miniapp:app-5922") error("gone already")
            closed += task
        }
        assertEquals(listOf("main", "miniapp:app-129e"), closed)
    }
}
