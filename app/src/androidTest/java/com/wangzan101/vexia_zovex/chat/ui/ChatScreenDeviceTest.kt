package com.wangzan101.vexia_zovex.chat.ui

import com.wangzan101.vexia_zovex.ChineseUi
import com.wangzan101.vexia_zovex.DeviceTaskState
import android.app.UiAutomation
import kotlinx.coroutines.runBlocking
import com.wangzan101.vexia_zovex.cap.sandbox.ShareExporter
import com.wangzan101.vexia_zovex.cap.sandbox.SandboxState
import com.wangzan101.vexia_zovex.cap.sandbox.SandboxDirs
import com.wangzan101.vexia_zovex.cap.sandbox.WorkspaceKey
import com.wangzan101.vexia_zovex.core.cap.sandbox.SandboxStatus
import com.wangzan101.vexia_zovex.core.model.ChatModel
import com.wangzan101.vexia_zovex.core.model.Message
import com.wangzan101.vexia_zovex.core.model.ModelReply
import com.wangzan101.vexia_zovex.core.model.Part
import com.wangzan101.vexia_zovex.core.model.StopReason
import com.wangzan101.vexia_zovex.core.model.ToolSpec
import com.wangzan101.vexia_zovex.core.model.Usage
import com.wangzan101.vexia_zovex.core.model.usage.UsagePurpose
import com.wangzan101.vexia_zovex.core.model.usage.UsageSink
import com.wangzan101.vexia_zovex.core.model.usage.UsageSource
import com.wangzan101.vexia_zovex.core.model.usage.metered
import com.wangzan101.vexia_zovex.core.agent.Turn
import com.wangzan101.vexia_zovex.chat.ConversationStore
import com.wangzan101.vexia_zovex.chat.KeptFiles
import androidx.compose.ui.test.onAllNodesWithContentDescription
import android.net.Uri
import android.content.Context
import android.graphics.Bitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.longClick
import com.wangzan101.vexia_zovex.ui.viewer.FileViewerActivity
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.wangzan101.vexia_zovex.VexiaZovexApp
import com.wangzan101.vexia_zovex.cap.phone.a11y.DeviceSupport
import com.wangzan101.vexia_zovex.cap.phone.a11y.DeviceSupport.SETTINGS
import com.wangzan101.vexia_zovex.cap.phone.a11y.DeviceSupport.pollUntil
import com.wangzan101.vexia_zovex.cap.phone.a11y.DeviceSupport.sh
import com.wangzan101.vexia_zovex.core.agent.TaskState
import com.wangzan101.vexia_zovex.settings.Prerequisites
import com.wangzan101.vexia_zovex.task.ScriptedModel
import com.wangzan101.vexia_zovex.task.TaskService
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import com.wangzan101.vexia_zovex.task.testTasks
import com.wangzan101.vexia_zovex.task.TaskEnvironment
import com.wangzan101.vexia_zovex.settings.ui.models.use
import com.wangzan101.vexia_zovex.ui.MainActivity
import com.wangzan101.vexia_zovex.ui.typeAndSend

/**
 * 真机走一遍Conversations页:ScriptModel在Virtual displayUpOpenSettings,检查步骤", "Small窗(Collapse", "Expand", "拖动", "需要You时AutomaticExpand)和结果卡片,
 * 每个阶段截一张图到 App 的外部FilesDirectory shots/(由开发机 adb pull 出来人工View)。
 * 需要Built-in helper在运行", "Vexia Zovex Accessibility serviceOn。
 */
@RunWith(AndroidJUnit4::class)
class ChatScreenDeviceTest {
    @get:Rule(order = Int.MIN_VALUE) val chinese = ChineseUi()

    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    private val context: Context = InstrumentationRegistry.getInstrumentation().targetContext
    // 从界面发起的任务在第一个动作前要另问一次意图;固定答「要Actions」,Script里每一问都是任务循环本身的一步
    private val model = ScriptedModel().apply { intent = "ACT" }
    private val vm get() = (context.applicationContext as VexiaZovexApp).chat
    private val anyway = Prerequisites.Check(emptyList())

    @Before
    fun setUp() {
        DeviceSupport.shell()
        DeviceSupport.service()
        sh("pm grant ${context.packageName} android.permission.POST_NOTIFICATIONS")
        testTasks.modelFactory = { _, _ -> model }
        testTasks.lightModelFactory = { _, _ -> null }
        testTasks.visionModelFactory = { _, _ -> null }
        File(context.getExternalFilesDir(null), "shots").mkdirs()
        // 界面Status是整个进程共用的:等Previous matchTest的任务All收尾,再Use成New chat,免得接Up它的UntilStatus
        DeviceTaskState.runs.value.forEach { it.cancel() }
        pollUntil(20_000) { DeviceTaskState.busy.value.takeIf { !it } }
        // Conversations页还挂着Previous matchConversations的UntilStatus时 newConversation 会被当成「忙」而不执行:等它回到空闲,并确认真Use成了空Conversations
        assertNotNull("composer never went idle", pollUntil(20_000) { true.takeIf { !vm.busy() } })
        compose.runOnUiThread { vm.newConversation() }
        compose.waitForIdle()
        assertTrue("not a fresh conversation: ${vm.ui.value.exchanges}", vm.ui.value.exchanges.isEmpty())
    }

    @After
    fun tearDown() {
        DeviceTaskState.runs.value.forEach { it.cancel() }
        TaskService.cancel(context)
        pollUntil(10_000) { DeviceTaskState.state.value.takeIf { !it.active() } }
        pollUntil(20_000) { DeviceTaskState.busy.value.takeIf { !it } }
        testTasks.modelFactory = TaskEnvironment.defaultModelFactory
        testTasks.lightModelFactory = TaskEnvironment.defaultLightModelFactory
        testTasks.visionModelFactory = TaskEnvironment.defaultVisionModelFactory
    }

    private fun TaskState.active() = this !is TaskState.Succeeded && this !is TaskState.Failed && this !is TaskState.Cancelled && this != TaskState.Idle

    private fun shot(name: String) {
        compose.waitForIdle()
        Thread.sleep(400)
        compose.waitForIdle()
        // Default的 UiAutomation 会压制OtherAccessibility service,Vexia Zovex 的Server会被断开
        val bmp = InstrumentationRegistry.getInstrumentation()
            .getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES).takeScreenshot()
        File(context.getExternalFilesDir(null), "shots/$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    /** dumpsys 里此刻在前台的那个 Activity 那一行。 */
    private fun topResumed(dump: String): String? =
        dump.lineSequence().firstOrNull { it.contains("topResumedActivity") || it.contains("mResumedActivity") }

    /** 前台那个 Activity 是不是本 App 的 [cls](dumpsys 里写成「Package名/.相对类名」)。 */
    private fun onTop(cls: Class<*>): Boolean {
        val line = topResumed(sh("dumpsys activity activities")) ?: return false
        val short = "${context.packageName}/" + cls.name.removePrefix(context.packageName)
        return line.contains("$short ") || line.contains("${context.packageName}/${cls.name} ")
    }

    /**
     * 开一条前台派活开出的子Conversations并切过去:Chat走前台后,顶层Conversations里打的字先交给前台(真Model)再派活;
     * 这里测的是任务本身在Conversations页里怎么画(步骤", "Small窗", "结果", "用量", "并行),要在子Conversations里Type,字直接交给任务", "由ScriptModel回。
     * 子ConversationsMark用另一个 store 写:它的前台Conversations从没存Down来过,子Conversations照常进Conversations列表(和重启后前台Conversations没存Down的情形一样)。
     */
    private fun openTaskConversation(): String {
        val id = ConversationStore.shared(context).newConversation()
        ConversationStore(context).setDeskParent(id, "desk-test-parent-$id")
        compose.runOnUiThread { vm.openConversation(id) }
        compose.waitUntil(5_000) { vm.ui.value.conversationId == id }
        compose.waitForIdle()
        return id
    }

    private fun awaitState(predicate: (TaskState) -> Boolean): TaskState =
        pollUntil(15_000) { DeviceTaskState.state.value.takeIf(predicate) } ?: error("state never matched: ${DeviceTaskState.state.value}")

    @Test
    fun titleShowsLiveAndCompletedConversationUsage() {
        val counted = object : ChatModel by model {
            override val name = "fixture"
            override suspend fun complete(system: String, messages: List<Message>, tools: List<ToolSpec>): ModelReply {
                if (tools.isEmpty()) return ModelReply(listOf(Part.Text("OK")), StopReason.EndTurn, Usage(0, 0))
                return model.complete(system, messages, tools).copy(usage = Usage(1_000, 120, 800))
            }
        }.metered(UsageSource("fixture", "Fixture", "fixture", UsagePurpose.Main), UsageSink { _, _ -> })
        testTasks.modelFactory = { _, _ -> counted }

        fun open() = compose.onNodeWithTag("chat-usage-title").performClick()
        fun waitFor(text: String) = compose.waitUntil(10_000) {
            compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
        }
        fun close() = compose.onNodeWithTag("close-conversation-usage").performClick()
        // The user's configured start page can be Personal or onboarding. Open this chat via its normal entry point.
        // 测的是任务的用量:在前台派出的子Conversations里发,字直接交给任务(见 openTaskConversation)
        val id = ConversationStore.shared(context).newConversation()
        ConversationStore(context).setDeskParent(id, "desk-test-parent-$id")
        compose.runOnUiThread {
            val intent = android.content.Intent(compose.activity.intent).putExtra(MainActivity.EXTRA_OPEN_CONVERSATION, id)
            InstrumentationRegistry.getInstrumentation().callActivityOnNewIntent(compose.activity, intent)
        }
        compose.waitUntil(5_000) { compose.onAllNodesWithTag("chat-usage-title").fetchSemanticsNodes().isNotEmpty() }
        compose.runOnUiThread { assertTrue(vm.send("YouOK", anyway)) }
        model.awaitCall()
        open()
        waitFor("Latest main model request")
        compose.onNodeWithText("System prompt and tool definitions").assertExists()
        model.answer("YouOK。")
        waitFor("本Conversations共 1.1K Token")
        compose.onNodeWithText("80%").assertExists()
        close()
        compose.waitUntil(15_000) { !vm.busy() }
        compose.onNodeWithText("80%").assertDoesNotExist()
        compose.runOnUiThread { assertTrue(vm.send("再问一次", anyway)) }
        model.awaitCall()
        model.answer("OK。")
        compose.waitUntil(15_000) { !vm.busy() }
        open()
        waitFor("本Conversations共 2.2K Token")
        compose.onNodeWithText("80%").assertExists()
        close()
        compose.runOnUiThread { vm.newConversation() }
        open()
        waitFor("本Conversations共 0 Token")
        compose.onNodeWithText("No context breakdown recorded yet.").assertExists()
    }

    @Test
    fun runsTaskWithStepsPipAndResult() {
        shot("01-idle")

        openTaskConversation()
        compose.typeAndSend("OpenSettingsTake a look电池")
        if (vm.ui.value.blocked != null) {
            // This phone没配Model等:被拦Down的Notes也截一张,再绕过检查用ScriptModel跑
            shot("02-blocked")
            // 绕过检查直接交给界面Status,Input框里的字界面不会替它清掉;任务From后Input框不可Edit,所以先清
            compose.onNode(hasSetTextAction()).performTextClearance()
            compose.runOnUiThread { vm.dismissBlocked(); assertTrue(vm.send("OpenSettingsTake a look电池", anyway)) }
        }

        assertEquals(1, model.awaitCall().number)
        model.feed("phone_launch_app", " ""{"package":"$SETTINGS","reason":"先Open系统Settings"}" "")
        assertEquals(2, model.awaitCall().number)
        model.feed("phone_observe", " ""{"reason":"Take a lookSettings首页有什么"}" "")
        assertEquals(3, model.awaitCall().number)
        assertNotNull(pollUntil(5_000) { DeviceTaskState.frames.value })
        // 在跑时是一张任务卡片(和前台派出的事同一种):此刻这一步写在第二行,Expand列出做过的事,Read写看了哪里
        compose.waitUntil(5_000) { compose.onAllNodesWithText("看了Settings").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("s0").assertExists()
        // 能Hold to talk的机器UpInput栏ShowVoice版灰字,否则是Type版;两种都表示「此刻可以补充」
        compose.onNode(hasText(ChatCopy.placeholder(ComposerMode.Busy, hasHistory = true)) or
            hasText(ChatCopy.voicePlaceholder(ComposerMode.Busy), substring = true)).assertExists()
        assertTrue(vm.ui.value.pip.visible)
        shot("03-running-collapsed")

        compose.onNodeWithContentDescription("Vexia Zovex 的Virtual display").performClick()
        compose.waitForIdle()
        assertTrue(vm.ui.value.pip.expanded)
        shot("04-running-expanded")
        compose.onNodeWithContentDescription("Collapse").performClick()
        compose.waitForIdle()

        // Small窗平时在RightDown角(Input栏Up方):往LeftUp甩,应吸到LeftUp角
        val d = context.resources.displayMetrics.density
        val pip = compose.onNodeWithContentDescription("Vexia Zovex 的Virtual display").fetchSemanticsNode().boundsInWindow
        val x = pip.center.x
        val y = pip.center.y
        sh("input swipe ${x.toInt()} ${y.toInt()} ${(x - 250 * d).toInt()} ${(y - 300 * d).toInt()} 120")
        compose.waitForIdle()
        val moved = compose.onNodeWithContentDescription("Vexia Zovex 的Virtual display").fetchSemanticsNode().boundsInWindow
        assertTrue("pip did not move up-left: $pip -> $moved", moved.center.x < x && moved.center.y < y)
        shot("05-dragged")

        model.feed("hand_to_user", " ""{"reason":"captcha","message":"Settings里弹出了Verify(Script演示),Needs you。"}" "")
        awaitState { it is TaskState.WaitingTakeover }
        compose.waitForIdle()
        assertTrue(vm.ui.value.pip.expanded)
        // Needs you的事在卡片里:接管那一块带着这件事的Name
        compose.onNodeWithText("要You接管", substring = true).assertExists()
        shot("06-takeover")

        // Expand的Small窗和遮罩盖住了Conversations里的卡片:先Collapse再点卡片Up的按钮
        compose.onNodeWithContentDescription("Collapse").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Cancel task").performClick()
        awaitState { it == TaskState.Cancelled }
        // Stop后卡片收成一行「Name · Cancelled」,补Up的交代(ScriptModel不写,按Records直接拼)在Down面的灰块里
        compose.onNodeWithText("Cancelled", substring = true).assertExists()
        compose.waitUntil(15_000) { compose.onAllNodesWithText("已经Stop,Stop前做了这些:", substring = true).fetchSemanticsNodes().isNotEmpty() }
        shot("06b-stopped-summary")

        // 紧接着开New任务:Server可能还在收尾Previous match,界面要等它收完再交过去
        compose.runOnUiThread { assertTrue(vm.send("Settings里电池是多少", anyway)) }
        model.awaitCall() // ScriptModel的Calls编号接着Previous match任务往Down数
        model.feed("phone_launch_app", " ""{"package":"$SETTINGS"}" "", say = "OpenSettings")
        model.awaitCall()
        model.answer("Script演示:电池信息在「Settings › 电池」里。")
        awaitState { it is TaskState.Succeeded }
        compose.waitForIdle()
        assertTrue(compose.onAllNodesWithContentDescription("Source", substring = true).fetchSemanticsNodes().isNotEmpty())
        // Cancel的那一件和办成的这一件各收成一行,各带一个「See how it went」
        assertEquals(2, compose.onAllNodesWithText("See how it went", substring = true).fetchSemanticsNodes().size)
        shot("07-done")

        // Sidebar:点「Menu」Open(Sidebar关着时Back交回系统,不再当作OpenMenu);Sidebar只留主线:Search", "Project", "Recent的Conversations", "Settings
        compose.onNodeWithContentDescription("Menu").performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("drawer").assertIsDisplayed()
        compose.onNodeWithTag("drawer-search").assertIsDisplayed()
        compose.onNodeWithText("Project").assertIsDisplayed()
        compose.onNodeWithText("Recent").assertIsDisplayed()
        compose.onNodeWithText("Settings").assertIsDisplayed()
        shot("08-drawer")
    }

    @Test
    fun sentTurnIsVisibleAtTheTailOfALongConversation() {
        val store = ConversationStore(context)
        val id = store.newConversation()
        repeat(30) { i ->
            store.append(id, Turn("旧问题 $i", "旧Answer $i\n" + "这是一段用于撑满长会话视口的历史Content。\n".repeat(8), "succeeded"), emptyList())
        }
        compose.runOnUiThread { vm.openConversation(id) }
        compose.waitUntil(5_000) { vm.ui.value.conversationId == id && vm.ui.value.exchanges.size == 30 }
        compose.waitForIdle()

        val message = "刚Send的New一轮必须直接Show"
        compose.runOnUiThread { assertTrue(vm.send(message, anyway)) }
        compose.waitUntil(5_000) { vm.ui.value.exchanges.size == 31 }
        // 不能只 assertExists:回归的正是New行已存在", "却被旧布局行数留在视口外。
        compose.onNodeWithText(message).assertIsDisplayed()
    }

    /** Attachments按钮只在Sandbox不是「此DeviceNot supported」时出现(Not installed", "安装Medium", "坏了都还能装", "能修)。 */
    @Test
    fun attachButtonHiddenOnlyWhenSandboxUnsupported() {
        val unsupported = SandboxState.get(context).status.value is SandboxStatus.Unsupported
        compose.waitForIdle()
        val nodes = compose.onAllNodesWithContentDescription("Add attachment").fetchSemanticsNodes()
        assertEquals("sandbox unsupported=$unsupported", !unsupported, nodes.isNotEmpty())
    }

    /** Files卡片ShowName和LargeSmall;点开文本Files进 App 里的View页(不再交给系统选 App),看得到FilesContent,Back回到Conversations。 */
    @Test
    fun fileCardOpens() {
        val ws = SandboxDirs(context).workspace(WorkspaceKey.Conversation("card-device-test")).apply { mkdirs() }
        val f = File(ws, "card.txt").apply { writeText("hello") }
        val name = "vexia_zovex-card-${System.currentTimeMillis()}.txt"
        val card = runBlocking { com.wangzan101.vexia_zovex.cap.sandbox.AndroidFdSys.gate.openRead(ws, f.name).use { ShareExporter(context).export(it, name) } }
        val store = ConversationStore(context)
        val id = store.newConversation()
        store.append(id, Turn("Export", "OK了", "succeeded"), listOf(card))
        try {
            compose.runOnUiThread { vm.openConversation(id) }
            compose.onNodeWithText(card.name).assertExists()
            compose.onNodeWithText(card.name).performClick()
            val shown = pollUntil(5_000) { true.takeIf { onTop(FileViewerActivity::class.java) } }
            assertNotNull("file viewer did not open: ${topResumed(sh("dumpsys activity activities"))}", shown)
            // View页是另一个 Activity,但和Conversations页在同一个进程里,它的界面这里也查得到:Name在顶栏,Content按原样Show
            compose.waitUntil(5_000) { compose.onAllNodesWithTag("viewer.text").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText("hello", substring = true, useUnmergedTree = true).assertIsDisplayed()
            shot("file-viewer")
            sh("input keyevent KEYCODE_BACK")
            val back = pollUntil(5_000) { true.takeIf { onTop(MainActivity::class.java) } }
            assertNotNull("back did not return to the chat page", back)
        } finally {
            context.contentResolver.delete(Uri.parse(card.uri), null, null)
            ws.deleteRecursively()
        }
    }

    @Test
    fun branchFileCardOpensAfterDeletingTheOriginalChat() {
        val app = context.applicationContext as VexiaZovexApp
        val store = app.conversations
        val source = store.newConversation()
        val workspace = SandboxDirs(context).workspace(WorkspaceKey.Conversation(source)).apply { mkdirs() }
        val text = "分支里的文档正文"
        val file = File(workspace, "report.txt").apply { writeText(text) }
        var branch: String? = null
        try {
            val card = runBlocking {
                com.wangzan101.vexia_zovex.cap.sandbox.AndroidFdSys.gate.openRead(workspace, file.name).use {
                    KeptFiles.keep(context, source, it, file.name)
                }
            }
            store.append(source, Turn("GenerateReport", "已GenerateReport", "succeeded"), listOf(card))
            store.setTitle(source, "原ReportConversations")
            compose.runOnUiThread { vm.openConversation(source) }
            compose.onNodeWithText("已GenerateReport").performTouchInput { longClick() }
            compose.onNodeWithTag("message-menu-branch").performClick()
            compose.waitUntil(10_000) { vm.ui.value.conversationId?.let { it != source } == true }
            branch = requireNotNull(vm.ui.value.conversationId)

            compose.onNodeWithContentDescription("Menu").performClick()
            compose.onNode(hasTestTag("conversation-row") and hasText("原ReportConversations")).performTouchInput { longClick() }
            compose.onNodeWithTag("drawer-menu-delete").performClick()
            compose.onNodeWithTag("confirm-delete-conversation").performClick()
            compose.waitUntil(10_000) { !store.exists(source) }
            compose.onNode(hasTestTag("conversation-row") and hasText("原ReportConversations · 分支")).performClick()
            compose.onNodeWithText(card.name).performClick()
            compose.waitUntil(5_000) { compose.onAllNodesWithTag("viewer.text").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText(text, substring = true, useUnmergedTree = true).assertIsDisplayed()
        } finally {
            if (onTop(FileViewerActivity::class.java)) sh("input keyevent KEYCODE_BACK")
            runBlocking {
                if (store.exists(source)) app.conversationDeleter.delete(source)
                branch?.let { app.conversationDeleter.delete(it) }
            }
        }
    }

    /** 两个Conversations各跑一个任务,MenuUp有Small圆点,Sidebar「Running」里点另一个Conversations切过去。 */
    @Test
    fun otherTaskChipSwitches() {
        val models = listOf(ScriptedModel().apply { intent = "ACT" }, ScriptedModel().apply { intent = "ACT" })
        // Model工厂不只任务开工时取:New chat起Title也在Background另取一次,先后不定。按次数轮Use会让第一个任务拿到第二个Model;
        // Change成第一个任务真的问过Model之前都给第一个,之后都给第二个(起Title的那一问哪个Model都固定Answer)
        val firstStarted = AtomicBoolean(false)
        testTasks.modelFactory = { _, _ -> if (firstStarted.get()) models[1] else models[0] }
        try {
            val first = openTaskConversation()
            compose.runOnUiThread { assertTrue(vm.send("第一个任务", anyway)) }
            assertEquals(1, models[0].awaitCall().number)
            firstStarted.set(true)
            val second = openTaskConversation()
            compose.runOnUiThread { assertTrue(vm.send("第二个任务", anyway)) }
            assertEquals(1, models[1].awaitCall().number)
            assertTrue(first != second)

            compose.onNodeWithContentDescription("Menu").performClick()
            compose.waitForIdle()
            // 「Running」既是分段Title,也是另一个Conversations那一行Down面的Small字:按Location分开认——Title在Up,Down面是那一行(Title和Small字合在一个可点的节点里)
            val inDrawer = hasAnyAncestor(hasTestTag("drawer"))
            val other = compose.onNode(hasText("第一个任务") and hasText("Running") and inDrawer)
            other.assertIsDisplayed()
            val header = compose.onNode(hasText("Running") and !hasText("第一个任务") and inDrawer)
            header.assertIsDisplayed()
            val headerTop = header.fetchSemanticsNode().boundsInWindow.top
            val otherTop = other.fetchSemanticsNode().boundsInWindow.top
            assertTrue("running entry not under the Running header: $headerTop vs $otherTop", otherTop > headerTop)
            other.performClick()
            compose.waitForIdle()
            assertEquals(first, vm.ui.value.conversationId)
            assertEquals("第一个任务", vm.ui.value.exchanges.last().goal)
            shot("parallel-drawer")

            models.forEach { it.answer("done") }
            assertNotNull(pollUntil(20_000) { DeviceTaskState.busy.value.takeIf { !it } })
        } finally {
            DeviceTaskState.runs.value.forEach { it.cancel() }
            pollUntil(15_000) { DeviceTaskState.busy.value.takeIf { !it } }
        }
    }
}
