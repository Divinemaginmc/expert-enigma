package com.wangzan101.vexia_zovex.task

import com.wangzan101.vexia_zovex.cap.phone.shell.AudioMuteLedger
import org.junit.Rule
import com.wangzan101.vexia_zovex.ChineseUi
import com.wangzan101.vexia_zovex.DeviceTaskState
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.graphics.BitmapFactory
import android.os.PowerManager
import android.view.Display
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.wangzan101.vexia_zovex.cap.phone.a11y.DeviceSupport
import com.wangzan101.vexia_zovex.cap.phone.a11y.DeviceSupport.SETTINGS
import com.wangzan101.vexia_zovex.cap.phone.a11y.DeviceSupport.pollUntil
import com.wangzan101.vexia_zovex.cap.phone.a11y.DeviceSupport.sh
import com.wangzan101.vexia_zovex.VexiaZovexApp
import com.wangzan101.vexia_zovex.core.agent.FailKind
import com.wangzan101.vexia_zovex.core.agent.TaskState
import com.wangzan101.vexia_zovex.core.model.Capabilities
import com.wangzan101.vexia_zovex.core.model.ChatModel
import com.wangzan101.vexia_zovex.core.model.Message
import com.wangzan101.vexia_zovex.core.model.ModelReply
import com.wangzan101.vexia_zovex.core.model.Part
import com.wangzan101.vexia_zovex.core.model.StopReason
import com.wangzan101.vexia_zovex.core.model.ToolSpec
import com.wangzan101.vexia_zovex.core.trigger.TriggerDefinition
import com.wangzan101.vexia_zovex.core.trigger.TriggerWindowState
import com.wangzan101.vexia_zovex.settings.FeatureFlags
import com.wangzan101.vexia_zovex.shell.IVexiaZovexShell
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Ignore
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.atomic.AtomicInteger
import java.util.UUID
import kotlinx.coroutines.runBlocking

/**
 * 真机Test:用ScriptModel驱动 TaskService,在Virtual displayUpOpen系统Settings,检验常亮", "Mute", "被挪走Pause与锁屏Wait。
 * 需要Built-in helper在运行", "Vexia Zovex Accessibility serviceOn。
 */
@RunWith(AndroidJUnit4::class)
class TaskServiceTest {
    @get:Rule(order = Int.MIN_VALUE) val chinese = ChineseUi()

    private val context: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private lateinit var shell: IVexiaZovexShell
    /**
     * 每个任务一个ScriptModel:Model的Calls编号", "Check次数各任务分开数。共用一个时,Previous match任务没取走的Calls
     * (Check", "收尾)会被Next match任务的Wait取到,Test就跑到了任务前面。
     * 一个任务里向工厂要Model的不止任务本身:New chat起Title", "Stop后写交代也各要一次,而且和任务并发,
     * 谁先要到Speak不准。所以工厂不按「第几次被要」发Model,一律给RecentFrom的那个任务的Model(见 [model])。
     */
    private val models = List(MAX_TASKS) { ScriptedModel() }
    /** 工厂在任务Server的线程Up读它。 */
    @Volatile private var started = 0
    /** Recent一次 [start] From的那个任务的Model(还没Start时是第一个任务要用的)。 */
    private val model: ScriptedModel get() = models[maxOf(0, started - 1)]

    private fun start(goal: String) {
        started++
        TaskService.start(context, goal)
    }
    private var settingsTask = -1
    private lateinit var priorAudio: String

    @Before
    fun setUp() {
        shell = DeviceSupport.shell()
        DeviceSupport.service()
        sh("pm grant ${context.packageName} android.permission.POST_NOTIFICATIONS")
        priorAudio = shell.getAudioMode(SETTINGS)!!
        // 这里的任务都从界面发起,提议第一个Tool calling时会另问一次意图;一律答「要Actions」,不占Script
        models.forEach { it.intent = "ACT" }
        testTasks.modelFactory = { _, _ -> model }
        testTasks.lightModelFactory = { _, _ -> null }
        testTasks.visionModelFactory = { _, _ -> null }
    }

    @After
    fun tearDown() {
        TaskService.cancel(context)
        pollUntil(10_000) { DeviceTaskState.state.value.takeIf { !it.running() } }
        pollUntil(10_000) { DeviceTaskState.busy.value.takeIf { !it } }
        // TestMedium途Error时Settings可能还留在主屏:只Until这个Test自己挪过去的任务
        if (settingsTask >= 0 && shell.topTaskId(Display.DEFAULT_DISPLAY) == settingsTask) sh("am force-stop $SETTINGS")
        testTasks.modelFactory = TaskEnvironment.defaultModelFactory
        testTasks.lightModelFactory = TaskEnvironment.defaultLightModelFactory
        testTasks.visionModelFactory = TaskEnvironment.defaultVisionModelFactory
    }

    private fun TaskState.running() = this !is TaskState.Succeeded && this !is TaskState.Failed && this !is TaskState.Cancelled

    /** 开任务并让它在Virtual displayUpOpenSettings,BackVirtual display编号;此时Model正等着第二步。 */
    private fun startWithSettingsOpen(): Int {
        start("Test任务")
        assertEquals(1, model.awaitCall().number)
        model.feed("phone_launch_app", " ""{"package":"$SETTINGS"}" "")
        assertEquals(2, model.awaitCall().number)
        val displayId = testTasks.agentDisplayId.value
        assertTrue(displayId > 0)
        settingsTask = shell.topTaskId(displayId)
        assertTrue(settingsTask >= 0)
        return displayId
    }

    /** 交出一个Don’t send可核对Value的Answer,等任务Until:字面核对None要对的,不另请Check,结局是办成。[appOpened] 只为Calls处读起来清楚。 */
    private fun finishAndAwait(@Suppress("UNUSED_PARAMETER") appOpened: Boolean = true) {
        model.answer("done")
        val end = pollUntil(15_000) { DeviceTaskState.state.value.takeIf { !it.running() } }
        assertTrue("${end ?: "still ${DeviceTaskState.state.value}"}", end is TaskState.Succeeded && end.answer == "done" && !end.doubtful)
        // Status先一步变成Until,Turn sound back on等收尾做完后 busy 才变回 false
        pollUntil(10_000) { DeviceTaskState.busy.value.takeIf { !it } }
    }

    private fun awaitState(predicate: (TaskState) -> Boolean): TaskState =
        pollUntil(10_000) { DeviceTaskState.state.value.takeIf(predicate) } ?: error("state never matched: ${DeviceTaskState.state.value}")

    private fun vexia_zovexScreenLock(): String? =
        sh("dumpsys power").lines().map { it.trim() }.firstOrNull { "'Vexia Zovex:task'" in it }

    /**
     * 产品路径UpAnswer不另请Check(任务以 reviewFinalAnswer = false 运行):Model给的Answer原样交出,结局是办成", "未经Check;
     * Main model和Light model都收不到Check请求。Check本身的规则由核心的单元Test管。
     */
    @Test
    fun answerHandedOverWithoutReview() {
        val lightChecks = AtomicInteger()
        testTasks.lightModelFactory = { _, _ ->
            object : ChatModel {
                override val capabilities = Capabilities(toolCalls = false, vision = false, contextTokens = 8_000, reasoning = false)
                override suspend fun complete(system: String, messages: List<Message>, tools: List<ToolSpec>): ModelReply {
                    // 配了Light model时,判意图", "起Title先问它;别的只可能是Check,数Down来
                    if (SideCalls.isRole(system, "intent_gate") || SideCalls.isRole(system, "conversation_title"))
                        return ModelReply(listOf(Part.Text(SideCalls.reply(system))), StopReason.EndTurn, null)
                    if (SideCalls.isRole(system, "verifier")) lightChecks.incrementAndGet()
                    return ModelReply(listOf(Part.Text(ScriptedModel.CANNOT_VERIFY)), StopReason.EndTurn, null)
                }
            }
        }
        model.verdict = ScriptedModel.CANNOT_VERIFY
        start("Test任务")
        assertEquals(1, model.awaitCall().number)
        model.feed("phone_observe")
        assertEquals(2, model.awaitCall().number)
        model.answer("电量是 9731 毫安时")
        val end = pollUntil(15_000) { DeviceTaskState.state.value.takeIf { !it.running() } }
        assertTrue("$end", end is TaskState.Succeeded && end.answer == "电量是 9731 毫安时" && !end.reviewed && end.unconfirmed.isEmpty())
        assertEquals(0, lightChecks.get())
        assertEquals(0, model.verifierRequests.get())
        pollUntil(10_000) { DeviceTaskState.busy.value.takeIf { !it } }
    }

    /** 不Open app 的任务不建Virtual display:Reading the screen是空屏并Notes先 phone_launch_app,写Something went wrong no_app_open,None画面。 */
    @Test
    fun noDisplayUntilLaunchApp() {
        start("YouOK")
        assertEquals(1, model.awaitCall().number)
        model.feed("phone_observe")
        val second = model.awaitCall()
        assertTrue(second.messages.last().toString(), "Start with phone_launch_app" in second.messages.last().toString())
        model.feed("phone_tap", " ""{"x":500,"y":500}" "")
        val third = model.awaitCall()
        assertTrue(third.messages.last().toString(), "no_app_open" in third.messages.last().toString())
        assertEquals(-1, testTasks.agentDisplayId.value)
        assertEquals(null, DeviceTaskState.frames.value)
        assertEquals(null, DeviceTaskState.runs.value.single().phoneFrames.value)
        finishAndAwait(appOpened = false)
        assertEquals(-1, testTasks.agentDisplayId.value)

        // 第一次 phone_launch_app 才建屏,而且只建一块。第二个任务有它自己的ScriptModel,Calls从 1 数起
        start("Test任务")
        assertEquals(1, model.awaitCall().number)
        assertEquals(-1, testTasks.agentDisplayId.value)
        model.feed("phone_launch_app", " ""{"package":"$SETTINGS"}" "")
        assertEquals(2, model.awaitCall().number)
        val first = testTasks.agentDisplayId.value
        assertTrue(first > 0)
        settingsTask = shell.topTaskId(first)
        model.feed("phone_launch_app", " ""{"package":"$SETTINGS"}" "")
        assertEquals(3, model.awaitCall().number)
        assertEquals(first, testTasks.agentDisplayId.value)
        assertNotNull(pollUntil(5_000) { DeviceTaskState.frames.value })
        val run = DeviceTaskState.runs.value.single()
        assertNotNull(pollUntil(5_000) { run.phoneFrames.value })
        finishAndAwait()
        assertEquals(-1, testTasks.agentDisplayId.value)
        assertEquals(null, run.phoneFrames.value)
    }

    @Test
    fun openingSameAppPauses() {
        val displayId = startWithSettingsOpen()
        // Mute在旁路协程里跟着Open的 App 做,稍等
        assertEquals(AudioMuteLedger.MUTED_MODE, pollUntil(5_000) { shell.getAudioMode(SETTINGS)?.takeIf { it == AudioMuteLedger.MUTED_MODE } } ?: shell.getAudioMode(SETTINGS))

        // 模拟User在主屏Open了同一个 App:任务被挪到主屏
        assertTrue(shell.moveTask(settingsTask, Display.DEFAULT_DISPLAY))
        // Model还在「Reasoning」(没走到 gate)时就应立即ShowPause
        assertEquals(TaskState.Held(TaskGate.paused(TaskGate.MOVED_AWAY)), awaitState { it is TaskState.Held })
        model.feed("phone_back")
        assertEquals(TaskState.Held(TaskGate.paused(TaskGate.MOVED_AWAY)), awaitState { it is TaskState.Held })
        // Pause期间不Automatic挪回
        Thread.sleep(1_500)
        assertEquals(settingsTask, shell.topTaskId(Display.DEFAULT_DISPLAY))

        TaskService.resume(context)
        assertEquals(3, model.awaitCall().number)
        assertEquals(settingsTask, pollUntil(5_000) { shell.topTaskId(displayId).takeIf { it == settingsTask } })
        assertTrue(shell.topTaskId(Display.DEFAULT_DISPLAY) != settingsTask)

        finishAndAwait()
        assertEquals(priorAudio, shell.getAudioMode(SETTINGS))
    }

    /**
     * 只看 dumpsys power,不Change任何全局Settings:临时关掉「插 USB 常亮」去等真实熄屏超时,
     * 在Up次UserActions已久时会让主屏立刻熄灭并Up锁(实测踩过),None人Value守时不可接受。
     * 锁被系统禁用(例如Background限制)时 dumpsys 会标 DISABLED,这里一并排除。
     */
    @Test
    fun keepsScreenOnDuringTask() {
        startWithSettingsOpen()
        val line = vexia_zovexScreenLock()
        assertNotNull("Vexia Zovex holds no screen wake lock while running", line)
        // 有的系统在类型前加锁对象编号(mLock:<id>),只认类型字样
        // 只保持亮屏", "Allow系统调暗,不锁在全亮
        assertTrue(line!!, "SCREEN_DIM_WAKE_LOCK" in line)
        assertFalse(line, "DISABLED" in line)
        val summary = sh("dumpsys power").lines().map { it.trim() }.first { it.startsWith("mWakeLockSummary=") }
        // 摘要是位掩码(0x..),AOSP 的 WAKE_LOCK_SCREEN_DIM = 1 shl 2;部分Versions打印成Text
        val bits = Regex("0x([0-9a-fA-F]+)").find(summary)?.groupValues?.get(1)?.toInt(16)
        assertTrue(summary, if (bits != null) bits and (1 shl 2) != 0 else "SCREEN_DIM" in summary)

        finishAndAwait()
        val released = pollUntil(3_000) { if (vexia_zovexScreenLock() == null) true else null }
        assertTrue("screen wake lock still held after the task: ${vexia_zovexScreenLock()}", released == true)
    }

    /** 第一步之前的准备(开Model", "读知识", "选路线)也算在跑:Model还没开出来时屏幕锁就已拿Up。 */
    @Test
    fun keepsScreenOnWhilePreparing() {
        val opening = java.util.concurrent.CountDownLatch(1)
        testTasks.modelFactory = { _, _ -> opening.await(); model }
        start("Test任务")
        val held = pollUntil(5_000) { vexia_zovexScreenLock() }
        opening.countDown()
        assertNotNull("Vexia Zovex holds no screen wake lock while preparing", held)
        assertEquals(1, model.awaitCall().number)
        finishAndAwait()
    }

    /**
     * Stop:界面当场是Stopped,随后补Up一段交代当作这一轮的Answer(结局照旧是Cancel)。交代请Light model写,不给Tools;
     * Light modelError时UseMain model,Main model也写不出就按Records直接拼。
     */
    @Test
    fun stopLeavesASummaryAsTheAnswer() {
        val asked = AtomicInteger()
        val gate = java.util.concurrent.CountDownLatch(1)
        testTasks.lightModelFactory = { _, _ ->
            object : ChatModel {
                override val capabilities = Capabilities(toolCalls = false, vision = false, contextTokens = 8_000, reasoning = false)
                override suspend fun complete(system: String, messages: List<Message>, tools: List<ToolSpec>): ModelReply {
                    // 开局判意图的那一问答「要Actions」,别的轻量Calls只有写交代这一次
                    if (SideCalls.isRole(system, "intent_gate")) return ModelReply(listOf(Part.Text("ACT")), StopReason.EndTurn, null)
                    if (!SideCalls.isRole(system, "stop_summary")) throw IllegalStateException("not for this test")
                    assertTrue(tools.isEmpty())
                    asked.incrementAndGet()
                    // 交代先别写完:看得到「正在Edit」
                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { gate.await(10, java.util.concurrent.TimeUnit.SECONDS) }
                    return ModelReply(listOf(Part.Text("Stop前Open了Settings,还没看任何页面。")), StopReason.EndTurn, null)
                }
            }
        }
        startWithSettingsOpen()
        val conversation = DeviceTaskState.conversationId.value!!
        TaskService.cancel(context)
        assertEquals(TaskState.Cancelled, awaitState { !it.running() })
        val runId = pollUntil(5_000) { DeviceTaskState.endedRunIds.value[conversation] }!!
        assertTrue(runId in pollUntil(5_000) { DeviceTaskState.summarizing.value.takeIf { runId in it } }.orEmpty())
        val store = com.wangzan101.vexia_zovex.chat.ConversationStore.shared(context)
        // 先Remember「Cancelled」,Stop不等交代
        val placeholder = pollUntil(5_000) { store.turns(conversation).lastOrNull { it.runId == runId } }!!
        assertEquals("cancelled" to "Cancelled", placeholder.status to placeholder.outcome)
        gate.countDown()
        val turn = pollUntil(15_000) { store.turns(conversation).lastOrNull { it.runId == runId && it.outcome != "Cancelled" } }!!
        assertEquals("Stop前Open了Settings,还没看任何页面。", turn.outcome)
        assertEquals("cancelled", turn.status)
        assertEquals(1, asked.get())
        assertNotNull(pollUntil(5_000) { DeviceTaskState.summarizing.value.takeIf { runId !in it } })
        pollUntil(10_000) { DeviceTaskState.busy.value.takeIf { !it } }

        // Light modelError", "Main model交白卷:按Records直接拼
        testTasks.lightModelFactory = { _, _ ->
            object : ChatModel {
                override val capabilities = Capabilities(toolCalls = false, vision = false, contextTokens = 8_000, reasoning = false)
                override suspend fun complete(system: String, messages: List<Message>, tools: List<ToolSpec>): ModelReply =
                    if (SideCalls.isRole(system, "intent_gate")) ModelReply(listOf(Part.Text("ACT")), StopReason.EndTurn, null) else throw IllegalStateException("down")
            }
        }
        startWithSettingsOpen()
        val second = DeviceTaskState.conversationId.value!!
        val secondRun = pollUntil(5_000) { DeviceTaskState.run(second)?.runId?.value }!!
        TaskService.cancel(context)
        assertEquals(TaskState.Cancelled, awaitState { !it.running() })
        val plain = pollUntil(20_000) { store.turns(second).lastOrNull { it.runId == secondRun && it.outcome != "Cancelled" } }!!
        assertTrue(plain.outcome, plain.outcome.startsWith("已经Stop,Stop前做了这些:"))
        assertEquals(1, model.summaryRequests.get())
    }

    // 绝不能在None人Value守时启用:它会发 KEYCODE_SLEEP 让Phone熄屏Up锁,只有人能InputPassword解锁。
    // 只在User本人在场", "准备OK解锁时手动去掉 @Ignore 运行。
    @Ignore("needs user to unlock: pressing power locks the phone and only a person can unlock it")
    @Test
    fun lockPausesAndUnlockResumes() {
        startWithSettingsOpen()
        DeviceSupport.sleepScreen()
        model.feed("phone_back")
        assertEquals(TaskState.Held(TaskGate.LOCKED), awaitState { it == TaskState.Held(TaskGate.LOCKED) })
        // 由人解锁;解锁后应AutomaticResume,不需要点Resume
        val resumed = pollUntil(120_000) { DeviceTaskState.state.value.takeIf { it is TaskState.Running } }
        assertNotNull(resumed)
        assertEquals(3, model.awaitCall().number)
        finishAndAwait()
    }

    @Test
    fun scheduledTaskFailsAndNotifiesWhenUnlockIsNotAllowed() {
        val access = (context.applicationContext as VexiaZovexApp).deviceAccess
        val wasEnabled = access.settings.config.value.enabled
        val power = context.getSystemService(PowerManager::class.java)
        val notifications = context.getSystemService(NotificationManager::class.java)
        val before = notifications.activeNotifications.map { it.key }.toSet()
        val conversation = "test-scheduled-unlock-${System.nanoTime()}"
        access.settings.setEnabled(false)
        try {
            TaskService.startTrigger(context, "TestScheduled task", conversation, conversation, null)
            assertEquals(1, model.awaitCall().number)
            DeviceSupport.sleepScreen()
            assertNotNull("screen did not turn off", pollUntil(5_000) { true.takeIf { !power.isInteractive } })

            model.feed("phone_launch_app", " ""{"package":"$SETTINGS"}" "")
            val end = awaitState { it is TaskState.Failed } as TaskState.Failed
            val expected = context.getString(com.wangzan101.vexia_zovex.R.string.device_local_unlock_failed) + " [disabled]"
            assertEquals(expected, end.reason)
            assertEquals(FailKind.Environment, end.kind)

            val posted = pollUntil(5_000) {
                notifications.activeNotifications.firstOrNull {
                    it.key !in before && it.notification.channelId == TaskService.CHANNEL_RESULT &&
                        it.notification.extras.getCharSequence(Notification.EXTRA_TEXT) == expected
                }
            }
            assertNotNull("missing scheduled-task failure notification", posted)
        } finally {
            access.settings.setEnabled(wasEnabled)
            sh("input keyevent KEYCODE_WAKEUP")
        }
    }

    @Test
    fun scheduledPartialOutcomeKeepsOneShotPlan() {
        val id = "test-partial-trigger-${System.nanoTime()}"
        val plan = TriggerDefinition(id, "thread-$id", "执行部分结果Test", System.currentTimeMillis() + 86_400_000)
        val judge = object : ChatModel {
            override val capabilities = Capabilities(toolCalls = false, vision = false, contextTokens = 8_000, reasoning = false)
            override suspend fun complete(system: String, messages: List<Message>, tools: List<ToolSpec>): ModelReply =
                ModelReply(listOf(Part.Text(" ""{"outcome":"partial","reason":"只Done一部分"}" "")), StopReason.EndTurn, null)
        }
        started++
        testTasks.lightModelFactory = { _, _ -> judge }
        try {
            TriggerRuntime.schedule(context, plan)
            TriggerRuntime.runNow(context, id)
            assertEquals(1, model.awaitCall().number)
            model.answer("Done一部分")

            val key = pollUntil(5_000) {
                TriggerRuntime.snapshot(context).windows.firstOrNull { it.triggerId == id }?.key
            } ?: error("trigger window was not created")
            val failed = pollUntil(20_000) {
                TriggerRuntime.snapshot(context).windows.firstOrNull { it.key == key }?.state
                    ?.takeIf { it == TriggerWindowState.Failed }
            }
            assertEquals(TriggerWindowState.Failed, failed)
            assertNotNull(TriggerRuntime.list(context).singleOrNull { it.id == id })
        } finally {
            TriggerRuntime.remove(context, id)
            testTasks.lightModelFactory = TaskEnvironment.defaultLightModelFactory
        }
    }

    @Test
    fun uiTaskStillWaitsForManualUnlock() {
        val power = context.getSystemService(PowerManager::class.java)
        try {
            start("Test普通任务")
            assertEquals(1, model.awaitCall().number)
            DeviceSupport.sleepScreen()
            assertNotNull("screen did not turn off", pollUntil(5_000) { true.takeIf { !power.isInteractive } })

            model.feed("phone_launch_app", " ""{"package":"$SETTINGS"}" "")
            assertEquals(TaskState.Held(TaskGate.LOCKED), awaitState { it == TaskState.Held(TaskGate.LOCKED) })
            Thread.sleep(1_500)
            assertEquals("ordinary task attempted unattended unlock", TaskState.Held(TaskGate.LOCKED), DeviceTaskState.state.value)
        } finally {
            sh("input keyevent KEYCODE_WAKEUP")
        }
    }

    private companion object {
        const val MAX_TASKS = 4
    }
}
