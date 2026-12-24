package com.wangzan101.vexia_zovex.chat.ui

import com.wangzan101.vexia_zovex.ChineseUi
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.wangzan101.vexia_zovex.chat.ConversationStore
import com.wangzan101.vexia_zovex.core.agent.TaskState
import com.wangzan101.vexia_zovex.core.agent.Turn
import com.wangzan101.vexia_zovex.settings.Prerequisites
import com.wangzan101.vexia_zovex.takeover.Takeover
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID

/**
 * SidebarSearch:InputTitle里的词", "正文里的词都能列出Conversations;Clear后回到入口和原来的列表;点结果Open那个Conversations。
 * None真机的任务环境。
 */
@RunWith(AndroidJUnit4::class)
class ChatSearchTest {
    @get:Rule(order = Int.MIN_VALUE) val chinese = ChineseUi()

    @get:Rule val compose = createComposeRule()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val store = ConversationStore(File(context.cacheDir, "chat-search-test-" + UUID.randomUUID()))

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

    private fun vm() = ChatViewModel(
        CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
        MutableStateFlow(TaskState.Idle), MutableStateFlow(Takeover.Stage.None), actions, store,
        io = Dispatchers.Main.immediate,
    )

    private fun show(vm: ChatViewModel) {
        compose.setContent {
            ChatWithDrawer(
                vm, Prerequisites.Check(emptyList()), reduceMotion = true,
                conversations = { store.list() }, conversationChanges = store.changes, conversationTitle = store::title,
                search = store.search,
                onSettings = {}, reopen = true,
            ) { open ->
                ChatScreen(vm, Prerequisites.Check(emptyList()), MutableStateFlow(null), MutableStateFlow(false), reduceMotion = true,
                    onOpenDrawer = open, openSettings = {})
            }
        }
        compose.waitForIdle()
    }

    private fun awaitRow(title: String) {
        compose.waitUntil(5_000) {
            compose.onAllNodes(hasTestTag("conversation-row") and hasText(title)).fetchSemanticsNodes().isNotEmpty()
        }
    }

    @Test fun searchesTitleAndBodyClearsAndOpensTheResult() {
        store.append("a", Turn("订票", "CAPTCHA一直过不去", "failed"))
        store.append("b", Turn("查天气", "Tomorrow晴", "succeeded"))
        val vm = vm()
        show(vm)

        // Title命Medium
        compose.onNodeWithTag("drawer-search").performClick().performTextInput("订票")
        awaitRow("订票")
        compose.onNodeWithText("Search results").assertExists()

        // 正文命Medium:Title是「订票」,搜的是Answer里的词
        compose.onNodeWithTag("drawer-search").performTextReplacement("CAPTCHA")
        awaitRow("订票")
        compose.onNode(hasTestTag("conversation-row") and hasText("订票"))
            .assert(hasText("CAPTCHA", substring = true))

        // 什么都None
        compose.onNodeWithTag("drawer-search").performTextReplacement("None这个词")
        compose.waitUntil(5_000) {
            compose.onAllNodesWithText("No matches「None这个词」").fetchSemanticsNodes().isNotEmpty()
        }

        // Clear:列表回到平常的Conversations,Clear按钮消失;还在Search里(Right边仍是「Cancel」,New chat按钮等退出Search才回来)
        compose.onNodeWithTag("drawer-search-clear").performClick()
        compose.onNodeWithTag("drawer-search-clear").assertDoesNotExist()
        compose.onNodeWithText("Search results").assertDoesNotExist()
        compose.onNodeWithTag("drawer-search-cancel").assertExists()

        // 再搜另一个Conversations,点结果Open它
        compose.onNodeWithTag("drawer-search").performTextReplacement("天气")
        awaitRow("查天气")
        compose.onNode(hasTestTag("conversation-row") and hasText("查天气")).performClick()
        compose.waitUntil(5_000) { vm.ui.value.conversationId == "b" }
    }
}
