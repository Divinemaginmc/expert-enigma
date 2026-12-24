package com.wangzan101.vexia_zovex.takeover

import com.wangzan101.vexia_zovex.cap.phone.shell.AudioMuteLedger
import org.junit.Rule
import com.wangzan101.vexia_zovex.ChineseUi
import com.wangzan101.vexia_zovex.DeviceTaskState
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.graphics.Rect
import android.view.Display
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.wangzan101.vexia_zovex.cap.phone.a11y.DeviceSupport
import com.wangzan101.vexia_zovex.cap.phone.a11y.DeviceSupport.SETTINGS
import com.wangzan101.vexia_zovex.cap.phone.a11y.DeviceSupport.pollUntil
import com.wangzan101.vexia_zovex.cap.phone.a11y.DeviceSupport.sh
import com.wangzan101.vexia_zovex.core.agent.AgentLoop
import com.wangzan101.vexia_zovex.core.agent.TaskState
import com.wangzan101.vexia_zovex.core.model.Author
import com.wangzan101.vexia_zovex.core.model.Message
import com.wangzan101.vexia_zovex.core.model.Part
import com.wangzan101.vexia_zovex.core.model.Role
import com.wangzan101.vexia_zovex.shell.IVexiaZovexShell
import com.wangzan101.vexia_zovex.task.ScriptedModel
import com.wangzan101.vexia_zovex.task.TaskService
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import com.wangzan101.vexia_zovex.task.testTasks
import com.wangzan101.vexia_zovex.task.TaskEnvironment

/**
 * 真机Test:ScriptModel在Virtual display的Settings子页面Up请求接管;「I’ll handle it」把Settings挪到主屏并Turn sound back on,
 * 「Done」挪回Virtual display", "重NewMute,Agent Down一轮先 observe。
 * 会短暂占用主屏(专用Test机),Until时把Settings从主屏关掉。需要Built-in helper在运行", "Vexia Zovex Accessibility serviceOn。
 */
@RunWith(AndroidJUnit4::class)
class TakeoverTest {
    @get:Rule(order = Int.MIN_VALUE) val chinese = ChineseUi()

    private val context: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private lateinit var shell: IVexiaZovexShell
    private val model = ScriptedModel()
    private var settingsTask = -1
    private lateinit var priorAudio: String

    @Before
    fun setUp() {
        shell = DeviceSupport.shell()
        DeviceSupport.service()
        sh("pm grant ${context.packageName} android.permission.POST_NOTIFICATIONS")
        DeviceSupport.resetScreens()
        priorAudio = shell.getAudioMode(SETTINGS)!!
        testTasks.modelFactory = { _, _ -> model }
        testTasks.lightModelFactory = { _, _ -> null }
        testTasks.visionModelFactory = { _, _ -> null }
    }

    @After
    fun tearDown() {
        TaskService.cancel(context)
        pollUntil(10_000) { DeviceTaskState.state.value.takeIf { !it.running() } }
        // Cancel时 App 留在主屏(不从User眼前抽走);Test机Up由Test自己关掉
        if (settingsTask >= 0 && shell.topTaskId(Display.DEFAULT_DISPLAY) == settingsTask) sh("am force-stop $SETTINGS")
        testTasks.modelFactory = TaskEnvironment.defaultModelFactory
        testTasks.lightModelFactory = TaskEnvironment.defaultLightModelFactory
        testTasks.visionModelFactory = TaskEnvironment.defaultVisionModelFactory
    }

    private fun TaskState.running() = this !is TaskState.Succeeded && this !is TaskState.Failed && this !is TaskState.Cancelled

    private fun awaitState(predicate: (TaskState) -> Boolean): TaskState =
        pollUntil(10_000) { DeviceTaskState.state.value.takeIf(predicate) } ?: error("state never matched: ${DeviceTaskState.state.value}")

    /**
     * 本 App Notifications多了时系统会Automatic加一条组摘要(NoneTitle和按钮),它可能沿用同一个频道,要Skipped;
     * 之前「排在别的Test后面就拿到空Title」就是拿到了这条摘要。
     */
    private fun attentionRecord() = context.getSystemService(NotificationManager::class.java).activeNotifications
        .firstOrNull { it.notification.channelId == TaskService.CHANNEL_ATTENTION && it.notification.flags and Notification.FLAG_GROUP_SUMMARY == 0 }

    private fun attention(): Notification? = attentionRecord()?.notification

    private fun attentionActions(): List<String>? = attention()?.actions?.map { it.title.toString() }

    /**
     * 点Notifications按钮:按钮应Open不Show界面的 [TakeoverActivity](这样Notifications栏会Collapse),由它转给任务Server。
     * Test进程自己 send 按钮的 PendingIntent 会被Background启动 Activity 的限制拦Down(从Notifications栏Tap不Restricted),
     * 所以这里检查按钮的目标后,用同样的 Intent 直接启动它。
     */
    private fun tapAttentionAction(title: String, action: String) {
        val a = attention()?.actions?.firstOrNull { it.title.toString() == title } ?: error("no action $title: ${attentionActions()}")
        assertTrue(a.actionIntent.isActivity)
        context.startActivity(Intent(context, TakeoverActivity::class.java).setAction(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    private fun attentionTitle(): String? = attention()?.extras?.getCharSequence("android.title")?.toString()

    @Test
    fun handOverMovesToMainAndBack() {
        TaskService.start(context, "Test接管")
        model.awaitCall()
        model.feed("phone_launch_app", " ""{"package":"$SETTINGS"}" "")
        val launched = model.awaitCall()
        val displayId = testTasks.agentDisplayId.value
        assertTrue("no agent display; launch said: " + launched.messages.lastOrNull { it.role == Role.Tool }?.parts, displayId > 0)
        val appTask = shell.topTaskId(displayId)
        assertTrue(appTask >= 0)
        assertEquals(AudioMuteLedger.MUTED_MODE, pollUntil(5_000) { shell.getAudioMode(SETTINGS)?.takeIf { it == AudioMuteLedger.MUTED_MODE } })
        // OpenSettings的子页面后在Up面请求接管。有的系统把子页面开在另一个任务里(App 的Sign in", "Pay页也常这样),
        // 接管挪的应是Virtual display最Up面", "User要处理的那个任务
        sh("am start --display $displayId -a android.settings.DISPLAY_SETTINGS")
        settingsTask = pollUntil(3_000) { shell.topTaskId(displayId).takeIf { it != appTask } } ?: appTask
        android.util.Log.i("TakeoverTest", "app task $appTask, sub-page task $settingsTask")

        model.feed("hand_to_user", " ""{"reason":"captcha","message":"请Done页面Up的Verify"}" "")
        assertEquals(TaskState.WaitingTakeover("captcha", "请Done页面Up的Verify"), awaitState { it is TaskState.WaitingTakeover })
        assertEquals("Needs you：CAPTCHA", pollUntil(5_000) { attentionTitle() })
        assertEquals(listOf("I’ll handle it", "Skipped", "Cancel task"), pollUntil(5_000) { attentionActions() })

        // 「I’ll handle it」:Settings到了主屏最Up面,能出声;这次挪动是有意的,不算被User拿走
        tapAttentionAction("I’ll handle it", TaskService.ACTION_TAKE_OVER)
        assertEquals(settingsTask, pollUntil(5_000) { shell.topTaskId(Display.DEFAULT_DISPLAY).takeIf { it == settingsTask } })
        assertEquals(priorAudio, pollUntil(5_000) { shell.getAudioMode(SETTINGS)?.takeIf { it == priorAudio } })
        assertEquals(listOf("Done", "I did it myself", "Cancel task"),
            pollUntil(5_000) { attentionActions()?.takeIf { it.size == 3 } })
        Thread.sleep(1_500) // 让「被挪走」的轮询至少跑两轮
        assertTrue(DeviceTaskState.state.value.toString(), DeviceTaskState.state.value is TaskState.WaitingTakeover)
        assertEquals(Takeover.Stage.HandedOver, DeviceTaskState.takeoverStage.value)

        // 「Done」(界面Up的按钮走同一个入口):回到Virtual display", "重NewMute,Agent 收到先核实的Notes
        TaskService.handBack(context)
        val history = model.awaitCall().messages
        assertEquals(settingsTask, pollUntil(5_000) { shell.topTaskId(displayId).takeIf { it == settingsTask } })
        assertTrue(shell.topTaskId(Display.DEFAULT_DISPLAY) != settingsTask)
        assertEquals(AudioMuteLedger.MUTED_MODE, shell.getAudioMode(SETTINGS))
        // 交回结果就是 hand_to_user 的Tools结果:complete,并要求先核实
        val last = history.last()
        assertEquals(Role.Tool, last.role)
        val text = last.parts.filterIsInstance<Part.ToolResult>().single().content
        assertTrue(text, "\"outcome\":\"complete\" " in text && AgentLoop.HANDBACK_NOTE in text)
        assertEquals(true, pollUntil(3_000) { if (attentionActions() == null) true else null })

        model.feed("phone_observe")
        val afterObserve = model.awaitCall().messages
        val result = afterObserve.last { it.role == Role.Tool }.parts.filterIsInstance<Part.ToolResult>().single()
        assertTrue(result.content, "\"currentApp\":\"$SETTINGS\" " in result.content)

        // AnswerQuoted刚读到的一个元素名。产品路径UpAnswer不另请Check(见 TaskServiceTest.answerHandedOverWithoutReview),结局是原样交出的Done
        val quote = Regex("\"name\":\"([^\"\\\\]{2,40})\" ").findAll(result.content).map { it.groupValues[1].substringBefore(',') }
            .firstOrNull { n -> n.count { it.isLetter() } >= 2 && n.none { it.isDigit() } } ?: error("no element name on screen: ${result.content}")
        val answer = "done,Settings里有「$quote」"
        model.answer(answer)
        val end = pollUntil(15_000) { DeviceTaskState.state.value.takeIf { !it.running() } }
        assertTrue("$end", end is TaskState.Succeeded && end.answer == answer)
        // Status先一步变成Until,Turn sound back on在收尾里做,等 busy 变回 false 再看
        pollUntil(10_000) { DeviceTaskState.busy.value.takeIf { !it } }
        assertEquals(priorAudio, shell.getAudioMode(SETTINGS))
    }

    /** OpenSettings并请求接管,等到Notifications出现;Back Agent 的Virtual display编号。 */
    private fun requestTakeover(): Int {
        TaskService.start(context, "Test接管")
        model.awaitCall()
        model.feed("phone_launch_app", " ""{"package":"$SETTINGS"}" "")
        val launched = model.awaitCall()
        val displayId = testTasks.agentDisplayId.value
        assertTrue("no agent display; launch said: " + launched.messages.lastOrNull { it.role == Role.Tool }?.parts, displayId > 0)
        settingsTask = shell.topTaskId(displayId)
        assertTrue(settingsTask >= 0)
        model.feed("hand_to_user", " ""{"reason":"login","message":"请在Settings里看一Down"}" "")
        awaitState { it is TaskState.WaitingTakeover }
        pollUntil(5_000) { attentionActions() } ?: error("no takeover notification")
        return displayId
    }

    // Tools结果后面可能接着 Vexia Zovex 自己补的Context(这一步的画面", "App 知识);不能有User的话
    private fun lastToolResult(history: List<Message>): String {
        val i = history.indexOfLast { it.role == Role.Tool }
        assertTrue("no tool result: " + history.map { "${it.role}/${it.author}:" + it.parts.joinToString("|") { p -> p.toString().take(120) } }, i >= 0)
        assertTrue(history.drop(i + 1).toString(), history.drop(i + 1).all { it.author == Author.Vexia Zovex })
        return history[i].parts.filterIsInstance<Part.ToolResult>().single().content
    }

    private fun mainWindows(): String = DeviceSupport.service().windowsOn(Display.DEFAULT_DISPLAY).joinToString {
        "${it.root?.packageName}@${Rect().also(it::getBoundsInScreen).toShortString()}"
    }

    @Test
    fun skipButtonPresent() {
        requestTakeover()
        assertEquals(listOf("I’ll handle it", "Skipped", "Cancel task"), attentionActions())
        tapAttentionAction("Skipped", TaskService.ACTION_SKIP)
        val text = lastToolResult(model.awaitCall().messages)
        assertTrue(text, "\"outcome\":\"skipped\" " in text && "\"reason\":\"takeover_skipped\" " in text)
        // 没接手过,App 一直在Virtual displayUp
        assertTrue(shell.topTaskId(Display.DEFAULT_DISPLAY) != settingsTask)
    }

    @Test
    fun handBackReportsInputCount() {
        requestTakeover()
        tapAttentionAction("I’ll handle it", TaskService.ACTION_TAKE_OVER)
        assertEquals(settingsTask, pollUntil(5_000) { shell.topTaskId(Display.DEFAULT_DISPLAY).takeIf { it == settingsTask } })
        assertEquals(Takeover.Stage.HandedOver, pollUntil(5_000) { DeviceTaskState.takeoverStage.value.takeIf { it == Takeover.Stage.HandedOver } })

        // User在主屏Up点该 App 两次:进一个条目,Back,再进一次
        repeat(2) { i ->
            val target = pollUntil(5_000) { DeviceSupport.userTappable(Display.DEFAULT_DISPLAY, SETTINGS) } ?: error("tap $i: nothing clickable in settings on the main screen; windows: " + mainWindows() + "; clickables: " + DeviceSupport.describeClickables(Display.DEFAULT_DISPLAY, SETTINGS))
            assertTrue("tap landed on Vexia Zovex's own window", DeviceSupport.tapAsUser(Display.DEFAULT_DISPLAY, target.centerX(), target.centerY()))
            Thread.sleep(1_000)
            if (i == 0) {
                sh("input -d ${Display.DEFAULT_DISPLAY} keyevent KEYCODE_BACK")
                Thread.sleep(1_000)
            }
        }

        TaskService.handBack(context)
        val text = lastToolResult(model.awaitCall().messages)
        assertTrue(text, "\"outcome\":\"complete\" " in text)
        val count = Regex("\"inputCount\":(\\d+)").find(text)?.groupValues?.get(1)?.toInt() ?: error("no inputCount: $text")
        assertTrue(text, count >= 2)
        assertTrue(text, "\"stoppedAt\":" in text)
    }
}
