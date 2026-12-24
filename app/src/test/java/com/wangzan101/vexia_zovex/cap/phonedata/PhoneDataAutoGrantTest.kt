package com.wangzan101.vexia_zovex.cap.phonedata

import com.wangzan101.vexia_zovex.core.device.shell.BuiltinShellStatus
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class PhoneDataAutoGrantTest {
    /** Built-in helper每连Up一次补一次;没连", "Connecting都不补。 */
    @Test
    fun grantsEachTimeHelperBecomesRunning() = runBlocking {
        var grants = 0
        val flow = flowOf(
            BuiltinShellStatus.NotPaired, BuiltinShellStatus.Connecting, BuiltinShellStatus.Running,
            BuiltinShellStatus.Running, BuiltinShellStatus.Connecting, BuiltinShellStatus.Running,
        )
        PhoneDataAutoGrant.watch(flow) { grants++ }
        assertEquals(2, grants)
    }

    /** 补GrantError也不影响后面再补。 */
    @Test
    fun survivesFailures() = runBlocking {
        var calls = 0
        PhoneDataAutoGrant.watch(
            flowOf(BuiltinShellStatus.Running, BuiltinShellStatus.Connecting, BuiltinShellStatus.Running),
        ) { calls++; error("shell gone") }
        assertEquals(2, calls)
    }
}
