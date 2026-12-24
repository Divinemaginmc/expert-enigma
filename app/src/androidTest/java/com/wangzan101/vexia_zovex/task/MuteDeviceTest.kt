package com.wangzan101.vexia_zovex.task

import android.content.Context
import android.content.Intent
import android.provider.AlarmClock
import android.view.Display
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.wangzan101.vexia_zovex.DeviceTaskState
import com.wangzan101.vexia_zovex.cap.phone.a11y.DeviceSupport
import com.wangzan101.vexia_zovex.cap.phone.a11y.DeviceSupport.SETTINGS
import com.wangzan101.vexia_zovex.cap.phone.a11y.DeviceSupport.pollUntil
import com.wangzan101.vexia_zovex.cap.phone.a11y.DeviceSupport.sh
import com.wangzan101.vexia_zovex.cap.phone.shell.AudioMuteLedger
import com.wangzan101.vexia_zovex.settings.FeatureFlags
import com.wangzan101.vexia_zovex.shell.IVexiaZovexShell
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 真机Test:任务Mute不把User手Up的 App 锁成没声(#1049),User在主屏Up点东西时任务开的 App 照样Mute", "留在 Vexia Zovex 屏Up(#1050)。
 * 需要Built-in helper在运行", "Vexia Zovex Accessibility serviceOn", "Phone亮屏解锁。
 */
@RunWith(AndroidJUnit4::class)
class MuteDeviceTest {
    private val context: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private lateinit var shell: IVexiaZovexShell
    private val model = ScriptedModel()
    private lateinit var clock: String

    @Before
    fun setUp() {
        shell = DeviceSupport.shell()
        DeviceSupport.service()
        clock = context.packageManager.resolveActivity(Intent(AlarmClock.ACTION_SHOW_ALARMS), 0)?.activityInfo?.packageName
            ?: error("no clock app handles ACTION_SHOW_ALARMS")
        DeviceSupport.resetScreens(SETTINGS, clock)
        shell.setAudioMode(clock, "allow")
        testTasks.modelFactory = { _, _ -> model }
        testTasks.lightModelFactory = { _, _ -> null }
        testTasks.visionModelFactory = { _, _ -> null }
    }

    @After
    fun tearDown() {
        DeviceTaskState.runs.value.forEach { it.cancel() }
        pollUntil(15_000) { DeviceTaskState.busy.value.takeIf { !it } }
        testTasks.modelFactory = TaskEnvironment.defaultModelFactory
        testTasks.lightModelFactory = TaskEnvironment.defaultLightModelFactory
        testTasks.visionModelFactory = TaskEnvironment.defaultVisionModelFactory
        shell.setAudioMode(clock, "allow")
        DeviceSupport.resetScreens(SETTINGS, clock)
    }

    private fun mode() = shell.getAudioMode(clock)
    private fun muted() = mode() == AudioMuteLedger.MUTED_MODE

    private fun startAndOpenClock(): Int {
        TaskService.start(context, "在时钟里看闹钟")
        assertEquals(1, model.awaitCall().number)
        model.feed("phone_launch_app", " ""{"package":"$clock"}" "")
        assertEquals(2, model.awaitCall().number)
        return pollUntil(10_000) { DeviceTaskState.runs.value.firstOrNull()?.displayId?.value?.takeIf { it >= 0 } } ?: -1
    }

    /** #1049:任务静Up的 App 被挪到User主屏(任务随之停着),不等任务收尾就把Sound还回去。 */
    @Test
    fun mutedAppMovedToMainGetsSoundBackWhileTaskIsPaused() {
        val display = startAndOpenClock()
        assertTrue("agent display $display", display > 0)
        assertNotNull("clock not muted on Vexia Zovex's display", pollUntil(5_000) { true.takeIf { muted() } })
        val task = shell.topTaskId(display)
        assertTrue(shell.moveTask(task, Display.DEFAULT_DISPLAY))
        assertNotNull("clock still muted on the main screen: ${mode()}", pollUntil(5_000) { true.takeIf { !muted() } })
    }

    /** #1050:User正在主屏Up的 App 里点来点去时任务开 App,开出来的仍算任务的:留在 Vexia Zovex 屏Up", "静Up。 */
    @Test
    fun userTappingOnMainDoesNotTakeTheAppTheTaskOpens() {
        TaskService.start(context, "在时钟里看闹钟")
        assertEquals(1, model.awaitCall().number)
        sh("am start -W -n $SETTINGS/.Settings --display 0")
        // User在主屏的Settings里点了一Down(None障碍收到Settings的Tap),紧接着任务开时钟
        sh("input -d 0 tap 540 1200")
        model.feed("phone_launch_app", " ""{"package":"$clock"}" "")
        assertEquals(2, model.awaitCall().number)
        val display = DeviceTaskState.runs.value.first().displayId.value
        assertTrue("agent display $display", display > 0)
        assertEquals(display, shell.displayOfPackage(clock))
        assertNotNull("clock opened by the task was not muted: ${mode()}", pollUntil(5_000) { true.takeIf { muted() } })
    }

    /** #1049:两个任务先后静同一个 App,先收尾的不写回", "后收尾的写回Mute前的原Value,不会锁成MuteValue。 */
    @Test
    fun twoRunsMutingTheSameAppLeaveItWithSound() = runBlocking {
        val recovery = TaskRecovery.of(context)
        recovery.beginRun(shell, "mute-test-a")
        recovery.beginRun(shell, "mute-test-b")
        try {
            val a = recovery.audioMute(shell, "mute-test-a")
            val b = recovery.audioMute(shell, "mute-test-b")
            assertTrue(a.mute(clock))
            assertTrue(b.mute(clock))
            assertTrue(a.restoreAll())
            recovery.endRun("mute-test-a")
            assertTrue("released early while the other run still holds it", muted())
            assertTrue(b.restoreAll())
            assertNotEquals(AudioMuteLedger.MUTED_MODE, mode())
        } finally {
            recovery.endRun("mute-test-a")
            recovery.endRun("mute-test-b")
        }
    }
}
