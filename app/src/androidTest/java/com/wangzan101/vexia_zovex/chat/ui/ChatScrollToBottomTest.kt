package com.wangzan101.vexia_zovex.chat.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.wangzan101.vexia_zovex.ChineseUi
import com.wangzan101.vexia_zovex.chat.ConversationStore
import com.wangzan101.vexia_zovex.core.agent.TaskState
import com.wangzan101.vexia_zovex.core.agent.Turn
import com.wangzan101.vexia_zovex.settings.Prerequisites
import com.wangzan101.vexia_zovex.settings.RecommendedTaskStore
import com.wangzan101.vexia_zovex.takeover.Takeover
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID

/**
 * Chat页Up滑Leave末尾时在Input栏Up方浮出「Scroll to bottom」玻璃圆按钮；
 * Tap后平滑滚回末尾（含Last一条超过一屏的情况）并Hide按钮；RightDown角有Small窗时避开它。
 */
@RunWith(AndroidJUnit4::class)
class ChatScrollToBottomTest {
    @get:Rule(order = Int.MIN_VALUE) val chinese = ChineseUi()

    @get:Rule val compose = createComposeRule()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val store = ConversationStore(File(context.cacheDir, "chat-scroll-test-" + UUID.randomUUID()))
    private val recommendations = RecommendedTaskStore(File(context.cacheDir, "recommendations-" + UUID.randomUUID())).also {
        it.ensureLoaded { emptyList() }
    }

    private val actions = object : TaskActions {
        override fun start(goal: String, conversationId: String) {}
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

    private fun vm(
        shownTask: MutableStateFlow<Pair<String, TaskState>?> = MutableStateFlow(null),
        activeConversations: MutableStateFlow<List<String>> = MutableStateFlow(emptyList()),
        screenOpen: MutableStateFlow<Boolean> = MutableStateFlow(false),
    ) = ChatViewModel(
        CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
        MutableStateFlow(TaskState.Idle),
        MutableStateFlow(Takeover.Stage.None),
        actions,
        store,
        screenOpen = screenOpen,
        shownTask = shownTask,
        activeConversations = activeConversations,
        io = Dispatchers.Main.immediate,
    )

    private fun show(vm: ChatViewModel, reduceMotion: Boolean = false) {
        compose.setContent {
            VexiaZovexTheme {
                ChatScreen(
                    vm,
                    Prerequisites.Check(emptyList()),
                    MutableStateFlow(null),
                    MutableStateFlow(false),
                    reduceMotion = reduceMotion,
                    onOpenDrawer = {},
                    openSettings = {},
                    recommendations = recommendations,
                )
            }
        }
        compose.waitForIdle()
    }

    private fun waitButtonVisible() {
        compose.waitUntil(5_000) {
            compose.onAllNodesWithTag("scroll-to-bottom").fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun waitButtonGone() {
        compose.waitUntil(5_000) {
            compose.onAllNodesWithTag("scroll-to-bottom").fetchSemanticsNodes().isEmpty()
        }
    }

    @Test
    fun shortConversationDoesNotShowScrollToBottomButton() {
        store.append("short", Turn("YouOK", "YouOK，有什么可以帮You的？", "succeeded"))
        val vm = vm()
        compose.runOnUiThread { vm.openConversation("short") }
        show(vm)

        compose.onNodeWithText("YouOK，有什么可以帮You的？").assertIsDisplayed()
        compose.onNodeWithTag("scroll-to-bottom").assertDoesNotExist()
    }

    @Test
    fun scrollingUpShowsButtonAndTappingReturnsToLatestMessage() {
        for (i in 1..20) {
            store.append("long", Turn("第 $i 轮提问", "这是第 $i 轮的AnswerContent，用于撑起足够长的Conversation history列表。", "succeeded"))
        }
        val vm = vm()
        compose.runOnUiThread { vm.openConversation("long") }
        show(vm)

        compose.onNodeWithText("第 20 轮的AnswerContent", substring = true).assertIsDisplayed()
        compose.onNodeWithTag("scroll-to-bottom").assertDoesNotExist()

        repeat(3) {
            compose.onNodeWithTag("chat-list").performTouchInput { swipeDown() }
        }
        waitButtonVisible()
        compose.onNodeWithContentDescription("Scroll to bottom").assertIsDisplayed().performClick()

        waitButtonGone()
        compose.waitUntil(5_000) {
            compose.onAllNodesWithText("第 20 轮的AnswerContent", substring = true).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("第 20 轮的AnswerContent", substring = true).assertIsDisplayed()
    }

    @Test
    fun veryLongFinalAnswerScrollsAllTheWayToItsEnd() {
        for (i in 1..5) {
            store.append("tall", Turn("前置问题 $i", "前置Answer $i", "succeeded"))
        }
        val lines = (1..45).joinToString("\n\n") { "第 $it 段长正文：补充足够多行Text让Last一条Answer超过整屏High度。" }
        val finalAnswer = "$lines\n\nLast一行结尾Mark-TAIL_END"
        store.append("tall", Turn("Expand长Answer", finalAnswer, "succeeded"))

        val vm = vm()
        compose.runOnUiThread { vm.openConversation("tall") }
        show(vm)

        repeat(4) {
            compose.onNodeWithTag("chat-list").performTouchInput { swipeDown() }
        }
        waitButtonVisible()
        compose.onNodeWithTag("scroll-to-bottom").performClick()

        waitButtonGone()
        compose.waitUntil(5_000) {
            compose.onAllNodesWithText("TAIL_END", substring = true).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("TAIL_END", substring = true).assertIsDisplayed()
    }

    @Test
    fun activePipShiftsButtonAwayFromBottomEndCorner() {
        for (i in 1..15) {
            store.append("pip", Turn("历史步骤 $i", "历史结果 $i", "succeeded"))
        }
        val shownTask = MutableStateFlow<Pair<String, TaskState>?>(null)
        val active = MutableStateFlow<List<String>>(emptyList())
        val screenOpen = MutableStateFlow(false)
        val vm = vm(shownTask, active, screenOpen)
        compose.runOnUiThread {
            vm.openConversation("pip")
            vm.send("Running的任务", Prerequisites.Check(emptyList()))
        }
        // 和Server一样:任务登记进任务列表,带着它所在的Conversations报Status
        compose.runOnUiThread {
            active.value = listOf("pip")
            shownTask.value = "pip" to TaskState.Running(step = 1, note = "正在ActionsPhone")
        }
        screenOpen.value = true
        show(vm, reduceMotion = true)

        repeat(3) {
            compose.onNodeWithTag("chat-list").performTouchInput { swipeDown() }
        }
        waitButtonVisible()

        val buttonBounds = compose.onNodeWithTag("scroll-to-bottom").getBoundsInRoot()
        val pipNodes = compose.onAllNodesWithTag("pip-window").fetchSemanticsNodes()
        assertTrue("expected pip-window to be displayed", pipNodes.isNotEmpty())
        val pipBounds = compose.onNodeWithTag("pip-window").getBoundsInRoot()
        assertTrue(
            "expected scroll-to-bottom ($buttonBounds) to stay left of bottom-end pip ($pipBounds)",
            buttonBounds.right <= pipBounds.left || buttonBounds.bottom <= pipBounds.top,
        )
    }
}
