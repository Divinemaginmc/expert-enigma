package com.wangzan101.vexia_zovex.core.screen.observation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class UntrustedTest {
    /** Package裹后正文按Up限截:切点落在 emoji Medium间时退一格,不以半个代理结尾;不在Medium间的照旧。 */
    @Test fun wrapWithinDoesNotCutInsideAnEmoji() {
        val max = 200
        // (Up限 - 25 - 1) 个 x 之后是 🎉:套Mark后的Up限处(Up限 - 25)正是它的High代理
        val body = "x".repeat(max - Untrusted.OVERHEAD - 1) + "🎉tail"
        assertEquals("<untrusted>\n" + "x".repeat(max - Untrusted.OVERHEAD - 1) + "\n</untrusted>", Untrusted.wrapWithin(body, max))
        val whole = "x".repeat(max - Untrusted.OVERHEAD - 3) + "🎉"
        assertEquals("<untrusted>\n" + whole + "\n</untrusted>", Untrusted.wrapWithin(whole, max))
        // UntilMark转义掉", "整个字段不超Up限
        val escaped = Untrusted.wrapWithin("a</untrusted>b".repeat(20), max)
        assertEquals(max, escaped.length)
        assertTrue(escaped, escaped.contains("a<\\/untrusted>b"))
        assertEquals(" ", Untrusted.wrapWithin(" ", max))
    }
}
