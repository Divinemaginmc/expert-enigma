package com.wangzan101.vexia_zovex.selfcheck

import android.app.KeyguardManager
import android.hardware.display.DisplayManager
import android.os.Build
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.wangzan101.vexia_zovex.VexiaZovexApp
import com.wangzan101.vexia_zovex.R
import com.wangzan101.vexia_zovex.about.Diagnostics
import com.wangzan101.vexia_zovex.cap.phone.PhoneServices
import com.wangzan101.vexia_zovex.cap.phone.a11y.DeviceSupport
import com.wangzan101.vexia_zovex.core.selfcheck.Advice
import com.wangzan101.vexia_zovex.core.selfcheck.CheckStatus
import com.wangzan101.vexia_zovex.core.selfcheck.SelfCheckReport
import com.wangzan101.vexia_zovex.core.selfcheck.SelfCheckRunner
import com.wangzan101.vexia_zovex.core.selfcheck.SelfCheckState
import com.wangzan101.vexia_zovex.device.MainScreen
import com.wangzan101.vexia_zovex.settings.SystemStatusMonitor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 真机:把Compatibility self-check完整跑一遍,和Settings里点「Start」走的是同一个 [AndroidSelfCheck]。
 * 要Built-in helper在运行", "Vexia Zovex 的None障碍开着;Report打在 logcat(标签 VexiaZovexSelfCheck)。Default只要求跑完", "每项都有Conclusion;
 * 带 `-e selfcheck.strict true` 时还要求None一项Error。
 */
@RunWith(AndroidJUnit4::class)
class SelfCheckDeviceTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val strict = InstrumentationRegistry.getArguments().getString("selfcheck.strict") == "true"

    @Test
    fun wholeSelfCheckCompletes() = runBlocking<Unit> {
        // 和别的真机Test一样先占住共用的助手Connection", "促使None障碍重绑(启动Test时系统会强停 App)
        DeviceSupport.shell()
        DeviceSupport.service()
        val monitor = SystemStatusMonitor(context, PhoneServices.of(context).shellControl)
        val runner = SelfCheckRunner(AndroidSelfCheck(context) { monitor.refresh(); monitor.status.value })
        val s = withContext(Dispatchers.Default) { runner.run() }
        val report = SelfCheckReport.render(s, Diagnostics::sanitize)
        report.lines().forEach { Log.i(TAG, it) }

        assertEquals(SelfCheckState.Phase.Done, s.phase)
        assertTrue(report, s.results.all { it.status.final })
        assertTrue(report, s.elapsedMs < SelfCheckRunner.TOTAL_BUDGET_MS + 30_000)
        if (strict) assertTrue(report, s.results.none { it.status == CheckStatus.Fail })
    }

    /** 显式带 -e selfcheck.screenOff true 在None安全锁的Test机运行。只在原先亮屏时Restore亮屏。 */
    @Test fun screenOffWithoutCredentialReachesHelper() = runBlocking<Unit> {
        assumeTrue(InstrumentationRegistry.getArguments().getString("selfcheck.screenOff") == "true")
        assumeTrue(!context.getSystemService(KeyguardManager::class.java).isDeviceSecure)
        DeviceSupport.shell()
        DeviceSupport.service()
        val monitor = SystemStatusMonitor(context, PhoneServices.of(context).shellControl)
        val check = AndroidSelfCheck(context) { monitor.refresh(); monitor.status.value }
        val wasOn = MainScreen(context).on
        val stages = mutableMapOf<Int, CheckStatus>()
        var interrupted = false
        try {
            if (wasOn) DeviceSupport.sh("input keyevent KEYCODE_SLEEP")
            withContext(Dispatchers.Default) {
                check.checkScreenOff({ false }) { label, result ->
                    stages[label] = result.status
                    if (label == R.string.selfcheck_screen_off_start && result.advice == Advice.MainScreenChanged) interrupted = true
                    Log.i(TAG, "${context.getString(label)}: ${result.status} ${result.advice}")
                }
            }
            assertEquals(CheckStatus.Pass, stages[R.string.selfcheck_screen_off_no_lock])
            assertTrue(R.string.selfcheck_screen_off_lock !in stages)
            assertEquals(CheckStatus.Pass, stages[R.string.selfcheck_check_helper])
            assertEquals(CheckStatus.Pass, stages[R.string.selfcheck_check_display])
            assertEquals(CheckStatus.Pass, stages[R.string.selfcheck_check_reading])
            assertEquals(CheckStatus.Pass, stages[R.string.selfcheck_screen_off_capture])
            assertTrue("创建Virtual display不应被当作主屏亮起", !interrupted)
            assertTrue(!MainScreen(context).on)
        } finally {
            if (wasOn) DeviceSupport.sh("input keyevent KEYCODE_WAKEUP")
        }
    }

    /** 普通任务与自检走同一条建屏路径。任务还没Until时亮屏,焦点也必须回到主屏。 */
    @Test fun taskDisplayRemainsReadableWithoutHoldingFocusAfterWake() = runBlocking<Unit> {
        assumeTrue(InstrumentationRegistry.getArguments().getString("selfcheck.screenOff") == "true")
        assumeTrue(Build.VERSION.SDK_INT >= 36)
        assumeTrue(!context.getSystemService(KeyguardManager::class.java).isDeviceSecure)
        val shell = DeviceSupport.shell()
        DeviceSupport.service()
        val main = MainScreen(context)
        assumeTrue(main.on)
        val manager = context.getSystemService(DisplayManager::class.java)
        fun hasFocusDisplay() = manager.displays.any { it.name == "vexia_zovex-screen-off-focus" }
        val agent = DeviceSupport.newAgent()
        try {
            assertTrue(!hasFocusDisplay())
            DeviceSupport.sleepScreen()
            assertEquals(true, DeviceSupport.pollUntil(5000) { true.takeIf { !main.on } })
            agent.screen.openApp(DeviceSupport.SETTINGS, cold = false)
            withTimeout(5000) {
                var page = selfCheckWindowContent(agent.screen.peek(), DeviceSupport.SETTINGS)
                while (page == null || page.elements.isEmpty()) {
                    delay(100)
                    page = selfCheckWindowContent(agent.screen.peek(), DeviceSupport.SETTINGS)
                }
            }
            assertTrue(!(context.applicationContext as VexiaZovexApp).foreground.visible.value)
            assertTrue(!main.on)
            DeviceSupport.sh("input keyevent KEYCODE_WAKEUP")
            // DisplayManager RemoveShow屏后,WindowManager 还要Done焦点切Use。
            assertEquals(true, DeviceSupport.pollUntil(5000) {
                true.takeIf { main.on && !hasFocusDisplay() &&
                    DeviceSupport.mainScreenState(shell).startsWith("mTopFocusedDisplayId=0 ") }
            })
            assertTrue(agent.screen.snapshot().elements.isNotEmpty())
        } finally {
            agent.release()
            if (!main.on) DeviceSupport.sh("input keyevent KEYCODE_WAKEUP")
        }
    }

    private companion object {
        const val TAG = "VexiaZovexSelfCheck"
    }
}
