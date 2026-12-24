package com.wangzan101.vexia_zovex.ui

import android.graphics.Bitmap
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.wangzan101.vexia_zovex.ChineseUi
import com.wangzan101.vexia_zovex.chat.ConversationStore
import com.wangzan101.vexia_zovex.core.agent.TaskState
import com.wangzan101.vexia_zovex.core.agent.Turn
import com.wangzan101.vexia_zovex.settings.Prerequisites
import com.wangzan101.vexia_zovex.settings.RecommendedTaskStore
import com.wangzan101.vexia_zovex.takeover.Takeover
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID
import com.wangzan101.vexia_zovex.chat.ui.ChatScreen
import com.wangzan101.vexia_zovex.chat.ui.ChatViewModel
import com.wangzan101.vexia_zovex.chat.ui.TaskActions
import com.wangzan101.vexia_zovex.chat.ui.draft
import com.wangzan101.vexia_zovex.settings.ui.models.use
import com.wangzan101.vexia_zovex.chat.ui.AttachCopy
import com.wangzan101.vexia_zovex.task.ui.RecommendedTasksScreen

@RunWith(AndroidJUnit4::class)
class SavedTasksDeviceTest {
    @get:Rule(order = Int.MIN_VALUE) val chinese = ChineseUi()
    @get:Rule val compose = createComposeRule()
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val directory = File(context.cacheDir, "saved-tasks-test-${UUID.randomUUID()}").apply { mkdirs() }
    private val taskFile = File(directory, "tasks.json")
    private val tasks = RecommendedTaskStore(taskFile).also { it.ensureLoaded { emptyList() } }
    private val conversations = ConversationStore(File(directory, "chats"))
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val started = mutableListOf<String>()
    private val actions = object : TaskActions {
        override fun start(goal: String, conversationId: String) { started += goal }
        override fun cancelIn(conversationId: String) {}
        override fun resumeIn(conversationId: String) {}
        override fun takeOverIn(conversationId: String) {}
        override fun handBackIn(conversationId: String) {}
        override fun finishedMyselfIn(conversationId: String) {}
        override fun skipIn(conversationId: String) {}
        override fun answerIn(conversationId: String, text: String) {}
        override fun approveIn(conversationId: String, key: Int) {}
        override fun declineIn(conversationId: String, key: Int) {}
    }

    @After fun cleanUp() { scope.cancel(); directory.deleteRecursively() }

    /** 同一用例里Chat屏与Saved tasks页来回切:Compose Test规则只Allow setContent 一次,所以只挂一个宿主", "Use页靠Status。 */
    private var page by mutableStateOf<(@Composable () -> Unit)?>(null)
    private var hosted = false

    private fun host(content: @Composable () -> Unit) {
        compose.runOnUiThread { page = content }
        if (!hosted) {
            hosted = true
            compose.setContent { page?.invoke() }
        }
        compose.waitForIdle()
    }

    /** Conversations里用Saved tasks:Input栏「＋」→「Saved tasks」→ 点那一条(空Conversations页轮Use的是 App 点子,不是Saved tasks)。 */
    private fun pickInChat(title: String) {
        compose.onNodeWithContentDescription(AttachCopy.ADD).performClick()
        compose.onNodeWithTag("plus-reuse").performScrollTo().performClick()
        compose.onNodeWithText(title).performScrollTo().performClick()
    }

    private fun show(): ChatViewModel {
        val vm = ChatViewModel(scope, MutableStateFlow(TaskState.Idle), MutableStateFlow(Takeover.Stage.None),
            // 和Apply里一样:DeviceSupportedAttachments时Input栏有「＋」,Saved tasks在它的面板里
            actions, conversations, sandboxReady = MutableStateFlow(true),
            io = Dispatchers.Main.immediate)
        compose.runOnUiThread { vm.openConversation("history") }
        host {
            ChatScreen(vm, Prerequisites.Check(emptyList()), MutableStateFlow<Bitmap?>(null), MutableStateFlow(false),
                reduceMotion = true, onOpenDrawer = {}, openSettings = {}, recommendations = tasks)
        }
        return vm
    }

    /** Saved tasks页点一条交给它开New chat的Notes词;管理类用例直接组合这个屏。 */
    private val used = mutableListOf<String>()
    private fun showSavedTasks() = host { RecommendedTasksScreen(tasks, onBack = {}, onUse = { used += it }) }

    @Test fun saveHistoryEditAndReuseWithoutSendingOrLosingDraft() {
        val prompt = "OpenBrowser，SearchJapanese五十音学习资料，Edit三个适合初学者的练习方法。"
        val original = Turn("> [Quoting your earlier reply]\n> 先学五十音，再练习单词。\n\n$prompt", "已EditOK学习资料。", "succeeded")
        conversations.append("history", original)
        val historyBefore = conversations.turns("history")
        show()
        compose.onNodeWithText("已EditOK学习资料。").performTouchInput { longClick() }
        compose.onNodeWithTag("message-menu-save-task").assertDoesNotExist()
        InstrumentationRegistry.getInstrumentation().uiAutomation.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK)
        compose.waitUntil(5_000) { compose.onAllNodesWithTag("message-menu").fetchSemanticsNodes().isEmpty() }
        compose.onNodeWithText(prompt).performTouchInput { longClick() }
        compose.onNodeWithTag("message-menu-save-task").performClick()
        compose.onNodeWithTag("saved-task-prompt").assert(hasText(prompt))
        compose.onNodeWithTag("saved-task-title").performTextReplacement("Japanese入门资料")
        snapshot("save")
        compose.onNodeWithTag("recommendations-save").performClick()
        compose.waitUntil(5_000) { tasks.tasks.value.size == 1 }
        assertEquals(historyBefore, conversations.turns("history"))

        showSavedTasks()
        snapshot("list")
        compose.onNodeWithTag("recommendations-edit-mode").performClick()
        compose.onNodeWithText("Japanese入门资料").performClick()
        val edited = "$prompt\n附UpSource链接。"
        compose.onNodeWithTag("saved-task-prompt").performTextReplacement(edited)
        compose.onNodeWithTag("recommendations-save").performClick()
        compose.waitUntil(5_000) { tasks.tasks.value.single().prompt == edited }
        val reopened = RecommendedTaskStore(taskFile).also { it.ensureLoaded { emptyList() } }
        assertEquals(tasks.tasks.value, reopened.tasks.value)
        assertTrue(started.isEmpty())
    }

    /** 平时点一条就交出它的Notes词(开New chat用),带空要填的先填OK再交;不Send,也不Change动这条任务。 */
    @Test fun tappingTaskHandsPromptToNewChat() {
        tasks.add("EditDownloadFiles", "Check downloadsDirectory，按Files类型Edit一份清单。")
        tasks.add("比价", "在淘宝和京东比一Down{{商品}}的价格", fillIn = true)
        showSavedTasks()
        compose.onNodeWithText("EditDownloadFiles").performClick()
        assertEquals(listOf("Check downloadsDirectory，按Files类型Edit一份清单。"), used)
        compose.onNodeWithText("比价").performClick()
        compose.onNodeWithTag("task-fill-0").performTextReplacement("耳机")
        compose.onNodeWithTag("task-fill-apply").performClick()
        assertEquals("在淘宝和京东比一Down耳机的价格", used.last())
        assertTrue(started.isEmpty())
    }

    /** Settings里平时只有Name和Arrow;点「Edit」才出现减号,点减号确认后删掉。 */
    @Test fun settingsListDeletesOnlyInEditMode() {
        tasks.add("EditDownloadFiles", "Check downloadsDirectory，按Files类型Edit一份清单。")
        host { RecommendedTasksScreen(tasks, onBack = {}) }
        compose.onNodeWithText("EditDownloadFiles").assertExists()
        compose.onNodeWithTag("recommendations-minus").assertDoesNotExist()
        compose.onNodeWithContentDescription("Delete").assertDoesNotExist()
        compose.onNodeWithTag("recommendations-edit-mode").performClick()
        compose.onNodeWithTag("recommendations-minus").performClick()
        compose.onNodeWithTag("recommendations-delete").performClick()
        compose.waitUntil(5_000) { tasks.tasks.value.isEmpty() }
        compose.onNodeWithTag("recommendations-edit-mode").assertDoesNotExist()
        assertTrue(started.isEmpty())
    }

    @Test fun manuallyCreateValidateCancelAndDelete() {
        showSavedTasks()
        compose.onNodeWithText("Add task").performClick()
        compose.onNodeWithTag("recommendations-save").performClick()
        compose.waitUntil(5_000) { compose.onAllNodesWithText("Enter a title").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Enter a title").assertExists()
        compose.onNodeWithTag("saved-task-title").performTextReplacement("EditDownloadFiles")
        compose.onNodeWithTag("saved-task-prompt").performTextReplacement("Check downloadsDirectory，按Files类型Edit一份清单。")
        compose.onNodeWithTag("recommendations-save").performClick()
        compose.waitUntil(5_000) { tasks.tasks.value.size == 1 }
        compose.onNodeWithTag("recommendations-edit-mode").performClick()
        compose.onNodeWithText("EditDownloadFiles").performClick()
        compose.onNodeWithTag("saved-task-title").performTextReplacement("Cancel的修Change")
        compose.onNodeWithText("Cancel").performClick()
        compose.onNodeWithText("EditDownloadFiles").assertExists()
        compose.onNodeWithTag("recommendations-minus").performClick()
        compose.onNodeWithTag("recommendations-delete").performClick()
        compose.waitUntil(5_000) { tasks.tasks.value.isEmpty() }
        compose.onNodeWithText("No saved tasks").assertExists()
        val reopened = RecommendedTaskStore(taskFile).also { it.ensureLoaded { listOf("不要Restore" to "DefaultContent") } }
        assertTrue(reopened.tasks.value.isEmpty())
        assertTrue(started.isEmpty())
    }


    @OptIn(ExperimentalTestApi::class)
    @Test fun insertFieldsAndReuseForPurchasingLearningAndRepairs() {
        showSavedTasks()
        compose.onNodeWithText("Add task").performClick()
        compose.onNodeWithTag("saved-task-title").performTextReplacement("EditCommunication需求")
        compose.onNodeWithTag("saved-task-prompt").performTextReplacement("ViewTest联系人")
        compose.onNodeWithTag("saved-task-prompt").performTextInputSelection(androidx.compose.ui.text.TextRange(2, 7))
        for ((name, suffix) in listOf("联系人" to "在", "Time范围" to "的Messages，Edit", "关注Content" to "。")) {
            compose.onNodeWithTag("task-field-add").performScrollTo().performClick()
            compose.onNodeWithTag("task-field-insert").assertIsNotEnabled()
            compose.onNodeWithTag("task-field-name").performTextReplacement(name)
            compose.onNodeWithTag("task-field-insert").performClick()
            compose.onNodeWithTag("saved-task-prompt").performTextInput(suffix)
        }
        val template = "View{{联系人}}在{{Time范围}}的Messages，Edit{{关注Content}}。"
        // Edit框里填空只ShowName,不露花括号;存Down来的仍是带花括号的模板(Down面核对)
        compose.onNodeWithTag("saved-task-prompt").assert(hasText("View联系人在Time范围的Messages，Edit关注Content。"))
        snapshot("template-editor")
        compose.onNodeWithTag("recommendations-save").performClick()
        compose.waitUntil(5_000) { tasks.tasks.value.size == 1 }
        assertTrue(tasks.tasks.value.single().fillIn)
        show()
        pickInChat("EditCommunication需求")
        compose.onNodeWithTag("task-fill-apply").assertIsNotEnabled()
        compose.onNodeWithText("Cancel").performClick()
        compose.onNodeWithTag("composer-field").assertTextEquals(" ")

        var previous = " "
        val scenarios = listOf(
            listOf("Test采购", "近三天", "尺寸", "数量和交期"),
            listOf("Japanese学习群", "Today", "五十音Memory方法"),
            listOf("维修师傅", "This week", "故障现象", "Address和Up门Time"),
        )
        for ((index, values) in scenarios.withIndex()) {
            pickInChat("EditCommunication需求")
            compose.onNodeWithTag("task-fill-0").assert(hasText(" "))
            compose.onNodeWithTag("task-fill-apply").assertIsNotEnabled()
            values.forEachIndexed { i, value -> compose.onNodeWithTag("task-fill-$i").performTextReplacement(value) }
            if (index == 0) snapshot("template-form")
            compose.onNodeWithTag("task-fill-apply").performClick()
            if (previous.isNotEmpty()) {
                compose.onNodeWithTag("composer-field").assertTextEquals(previous)
                compose.onNodeWithTag("confirm-replace-draft").performClick()
            }
            previous = "View${values[0]}在${values[1]}的Messages，Edit${values[2]}。"
            compose.onNodeWithTag("composer-field").assertTextEquals(previous)
            if (index == 0) snapshot("template-filled")
        }
        assertEquals(template, tasks.tasks.value.single().prompt)
        val reopened = RecommendedTaskStore(taskFile).also { it.ensureLoaded { emptyList() } }
        assertEquals(tasks.tasks.value, reopened.tasks.value)
        assertFalse(taskFile.readText().contains("Test采购"))
        assertTrue(started.isEmpty())
    }

    @Test fun homeTemplatesProtectDraftAndLegacyBracesStayLiteral() {
        tasks.add("普通Text", "原样保留{{Content}}")
        tasks.add("学习方法", "Search{{主题}}，Edit{{主题}}的练习方法。", fillIn = true)
        show()
        pickInChat("普通Text")
        compose.onNodeWithTag("composer-field").assertTextEquals("原样保留{{Content}}")
        compose.onNodeWithTag("task-fill-apply").assertDoesNotExist()
        pickInChat("学习方法")
        compose.onNodeWithTag("task-fill-1").assertDoesNotExist()
        compose.onNodeWithTag("task-fill-0").performTextReplacement("Japanese五十音")
        compose.onNodeWithTag("task-fill-apply").performClick()
        compose.onNodeWithText("Cancel").performClick()
        compose.onNodeWithTag("composer-field").assertTextEquals("原样保留{{Content}}")
        pickInChat("学习方法")
        compose.onNodeWithTag("task-fill-0").performTextReplacement("Japanese五十音")
        compose.onNodeWithTag("task-fill-apply").performClick()
        compose.onNodeWithTag("confirm-replace-draft").performClick()
        compose.onNodeWithTag("composer-field").assertTextEquals("SearchJapanese五十音，EditJapanese五十音的练习方法。")
        assertTrue(started.isEmpty())
    }

    private fun snapshot(name: String) {
        compose.waitForIdle()
        // Window-manager dialog animations are outside Compose idling. Capture the settled window.
        android.os.SystemClock.sleep(800)
        val bitmap = InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()
        File(context.getExternalFilesDir(null), "saved-task-$name-${bitmap.width}.png").outputStream().use {
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
        }
        bitmap.recycle()
    }
}
