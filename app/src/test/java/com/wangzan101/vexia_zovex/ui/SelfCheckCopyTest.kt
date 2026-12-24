package com.wangzan101.vexia_zovex.ui

import com.wangzan101.vexia_zovex.about.Diagnostics
import com.wangzan101.vexia_zovex.core.selfcheck.Advice
import com.wangzan101.vexia_zovex.core.selfcheck.CheckResult
import com.wangzan101.vexia_zovex.core.selfcheck.CheckStatus
import com.wangzan101.vexia_zovex.core.selfcheck.DeviceFacts
import com.wangzan101.vexia_zovex.core.selfcheck.SelfCheck
import com.wangzan101.vexia_zovex.core.selfcheck.SelfCheckReport
import com.wangzan101.vexia_zovex.core.selfcheck.SelfCheckState
import com.wangzan101.vexia_zovex.i18n.EnglishTexts
import com.wangzan101.vexia_zovex.selfcheck.ui.SelfCheckCopy
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class SelfCheckCopyTest {
    @get:Rule val texts = EnglishTexts()

    private val jargon = listOf("shell", "Binder", "uid", "adb", "SDK", "ABI")

    /** Report走「Copy diagnostics」同一套脱敏:IP", "Port", "邮箱", "像Credentials的Value都不出现。 */
    @Test
    fun reportIsSanitizedLikeDiagnostics() {
        val facts = DeviceFacts("Acme", "Phone 7", "14", 34, listOf("arm64-v8a"), 8L shl 30, 1080, 2400, true, "0.1.21", "abc1234")
        val state = SelfCheckState(
            SelfCheckState.Phase.Done,
            SelfCheck.entries.map { CheckResult(it, CheckStatus.Pass, "ok") }.toMutableList().also {
                it[SelfCheck.HELPER.ordinal] = CheckResult(SelfCheck.HELPER, CheckStatus.Fail, "connect 192.168.1.20:37011 failed, token=abcdef123456 me@example.com", Advice.Error)
            },
            facts, 30_000,
        )
        val text = SelfCheckReport.render(state, Diagnostics::sanitize)
        assertFalse(text.contains("192.168"))
        assertFalse(text.contains("me@example.com"))
        assertFalse(text.contains("abcdef123456"))
        assertTrue(text.contains("3 helper: FAIL — connect <ip> failed"))
    }

    /** Press key被系统Refuse(#1107):第 7 项那一句Speak清原因(缺注入Press key的Permissions),再附Developer options里Change哪个开关;不写行话。 */
    @Test
    fun keyInjectDeniedSaysWhyAndWhereToFixIt() {
        val line = SelfCheckCopy.line(CheckResult(SelfCheck.ACTIONS, CheckStatus.Fail, "back failed", Advice.KeyInjectDenied))
        assertTrue(line, line.contains("None注入Press key的Permissions"))
        // 单元Test里读不到机型,走通用Speak法
        assertTrue(line, line.contains("Developer options"))
        jargon.forEach { assertFalse("「$it」 in: $line", line.contains(it, ignoreCase = true)) }
    }
}
