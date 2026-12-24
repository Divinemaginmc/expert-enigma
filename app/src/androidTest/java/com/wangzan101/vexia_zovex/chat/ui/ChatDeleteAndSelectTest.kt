package com.wangzan101.vexia_zovex.chat.ui

import com.wangzan101.vexia_zovex.ChineseUi
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.click
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.wangzan101.vexia_zovex.chat.ConversationStore
import com.wangzan101.vexia_zovex.chat.DeleteImpact
import com.wangzan101.vexia_zovex.core.agent.QuoteMessage
import com.wangzan101.vexia_zovex.core.agent.TaskState
import com.wangzan101.vexia_zovex.core.agent.Turn
import com.wangzan101.vexia_zovex.settings.Prerequisites
import com.wangzan101.vexia_zovex.settings.RecommendedTaskStore
import com.wangzan101.vexia_zovex.takeover.Takeover
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID

/**
 * SidebarLong-pressing一条Conversations在原地弹出Menu(Pin", "Rename chat", "Delete,点外面Collapse):Delete先确认", "删掉", "列表当场Update;Rename chat后列表Use成NewName;Pin后排到最Up面带图钉。
 * 还有Conversations页里Long-pressingAnswer", "User的话弹出Copy / Quoted / Select text:Select text后能选Medium,Quoted随Down一句话Send去。None真机的任务环境。
 */
@RunWith(AndroidJUnit4::class)
class ChatDeleteAndSelectTest {
    @get:Rule(order = Int.MIN_VALUE) val chinese = ChineseUi()

    @get:Rule val compose = createComposeRule()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val store = ConversationStore(File(context.cacheDir, "chat-delete-test-" + UUID.randomUUID()))
    private val recommendations = RecommendedTaskStore(File(context.cacheDir, "recommendations-" + UUID.randomUUID())).also {
        it.ensureLoaded { emptyList() }
    }
    private val removed = mutableListOf<String>()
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

    private fun vm(impact: DeleteImpact = DeleteImpact(runningTask = false, schedules = 0), attachments: Boolean = false) = ChatViewModel(
        CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
        MutableStateFlow(TaskState.Idle), MutableStateFlow(Takeover.Stage.None), actions, store,
        deletionImpact = { impact },
        removeConversation = { removed += it; store.delete(it) },
        branchTitle = { it + " · branch" },
        sandboxReady = MutableStateFlow(attachments),
        io = Dispatchers.Main.immediate,
    )

    private fun show(vm: ChatViewModel, drawerOpen: Boolean) {
        compose.setContent {
            ChatWithDrawer(
                vm, Prerequisites.Check(emptyList()), reduceMotion = true,
                conversations = { store.list() }, conversationChanges = store.changes, conversationTitle = store::title,
                onSettings = {}, reopen = drawerOpen,
            ) { open ->
                ChatScreen(vm, Prerequisites.Check(emptyList()), MutableStateFlow(null), MutableStateFlow(false), reduceMotion = true,
                    onOpenDrawer = open, openSettings = {}, recommendations = recommendations)
            }
        }
        compose.waitForIdle()
    }

    @Test fun pendingReminderShowsOnlyItsReceiptUntilDeliveryIsConfirmed() {
        val id = "reminder:plan:100"
        store.append("a", Turn("提醒", "Scheduled task result needs checking\n喝水", "unverified", runId = id))
        val vm = vm()
        compose.runOnUiThread { vm.openConversation("a") }
        show(vm, drawerOpen = false)
        compose.onNodeWithText("Scheduled task result needs checking", substring = true).assertExists()
        compose.onAllNodesWithText("Done", substring = true).assertCountEquals(0)
        compose.onAllNodesWithText("办完了", substring = true).assertCountEquals(0)
        compose.onAllNodesWithText("See how it went", substring = true).assertCountEquals(0)

        store.updateTurn("a", id) { it.copy(status = "succeeded", outcome = "喝水") }
        compose.waitUntil(5_000) {
            compose.onAllNodesWithText("Scheduled task result needs checking", substring = true).fetchSemanticsNodes().isEmpty()
        }
        compose.onNodeWithText("喝水").assertExists()
    }

    @Test fun typingNewDraftKeepsFocusAndBothDraftsCanBeReopenedFromTheDrawer() {
        val vm = vm()
        show(vm, drawerOpen = false)
        compose.onNodeWithTag("composer-field").performClick().performTextInput("第一份草稿")
        compose.onNodeWithTag("composer-field").assertIsFocused()
        compose.onNode(hasContentDescription("New chat") and hasAnyAncestor(hasTestTag("drawer")).not()).performClick()
        compose.onNodeWithTag("composer-field").assert(hasText(" "))
        compose.onNodeWithTag("composer-field").performTextReplacement("第二份草稿")
        compose.onNodeWithContentDescription("Menu").performClick()
        compose.onNode(hasTestTag("conversation-row") and hasText("第一份草稿")).performClick()
        compose.onNodeWithTag("composer-field").assertTextContains("第一份草稿")
        compose.onNodeWithContentDescription("Menu").performClick()
        compose.onNode(hasTestTag("conversation-row") and hasText("第二份草稿")).performClick()
        compose.onNodeWithTag("composer-field").assertTextContains("第二份草稿")
        assertTrue(started.isEmpty())
    }

    @Test fun conversationSwitchRestoresTextAttachmentAndQuoteTogether() {
        store.append("a", Turn("天气", "晴", "succeeded"))
        store.append("b", Turn("订票", "OK了", "succeeded"))
        val vm = vm(attachments = true)
        compose.runOnUiThread { vm.openConversation("a") }
        show(vm, drawerOpen = false)
        compose.onNodeWithTag("composer-field").performTextReplacement("Down周的安排")
        compose.runOnUiThread {
            vm.quote(QuoteMessage.From.Vexia Zovex, "晴")
            vm.attach(listOf("content://test/plan.pdf"))
        }
        compose.waitForIdle()
        compose.onNodeWithText("plan.pdf").assertExists()
        compose.onNodeWithContentDescription("Menu").performClick()
        compose.onNode(hasScrollAction() and hasAnyAncestor(hasTestTag("drawer"))).performScrollToNode(hasText("订票"))
        compose.onNode(hasTestTag("conversation-row") and hasText("订票")).performClick()
        compose.onNodeWithTag("composer-field").assert(hasText(" "))
        compose.onNodeWithText("plan.pdf").assertDoesNotExist()
        compose.onNodeWithTag("composer-field").performTextReplacement("Weekends的车票")
        compose.onNodeWithContentDescription("Menu").performClick()
        compose.onNode(hasTestTag("conversation-row") and hasText("天气")).performClick()
        compose.onNodeWithTag("composer-field").assertTextContains("Down周的安排")
        compose.onNodeWithText("plan.pdf").assertExists()
        compose.onNodeWithContentDescription("Remove quote").assertExists()
        compose.onNodeWithContentDescription(AttachCopy.ADD).assertExists()
        assertTrue(started.isEmpty())
    }

    @Test fun savedStateRestoresConversationTextsIntoARecreatedModel() {
        val restoration = androidx.compose.ui.test.junit4.StateRestorationTester(compose)
        var current: ChatViewModel? = null
        restoration.setContent {
            val model = androidx.compose.runtime.remember { vm() }
            current = model
            ChatScreen(model, Prerequisites.Check(emptyList()), MutableStateFlow(null), MutableStateFlow(false),
                reduceMotion = true, onOpenDrawer = {}, openSettings = {}, recommendations = recommendations)
        }
        compose.runOnIdle { current!!.openConversation("a") }
        compose.onNodeWithTag("composer-field").performTextReplacement("A preserved")
        compose.runOnIdle { current!!.openConversation("b") }
        compose.onNodeWithTag("composer-field").performTextReplacement("B preserved")
        restoration.emulateSavedInstanceStateRestore()
        compose.onNodeWithTag("composer-field").assertTextContains("B preserved")
        compose.runOnIdle { current!!.openConversation("a") }
        compose.onNodeWithTag("composer-field").assertTextContains("A preserved")
    }

    @Test fun longPressARowAsksThenDeletes() {
        store.append("a", Turn("查天气", "晴", "succeeded"))
        store.setTitle("a", "天气")
        store.append("b", Turn("订票", "OK了", "succeeded"))
        val vm = vm(DeleteImpact(runningTask = true, schedules = 2))
        show(vm, drawerOpen = true)

        compose.onNodeWithText("天气").performTouchInput { longClick() }
        compose.onNodeWithTag("drawer-menu-delete").performClick()
        compose.onNodeWithText("Delete this chat?").assertExists()
        val body = compose.onNodeWithTag("delete-conversation-body").fetchSemanticsNode().config
            .getOrNull(androidx.compose.ui.semantics.SemanticsProperties.Text)?.joinToString { it.text }.orEmpty()
        assertTrue(body, "天气" in body && "Stop" in body && "2" in body && "保留" in body)

        // Cancel:什么都不删
        compose.onNodeWithText("Cancel").performClick()
        compose.waitForIdle()
        assertTrue(removed.isEmpty())

        compose.onNodeWithText("天气").performTouchInput { longClick() }
        compose.onNodeWithTag("drawer-menu-delete").performClick()
        compose.onNodeWithTag("confirm-delete-conversation").performClick()
        compose.waitForIdle()
        compose.waitUntil(5_000) { removed.isNotEmpty() }
        assertEquals(listOf("a"), removed)
        assertEquals(0, compose.onAllNodesWithText("天气").fetchSemanticsNodes().size)
        compose.onNodeWithText("订票").assertExists()
    }

    /** Select批量Delete:顶部「Select」进入,勾选 / Select all,底部写着已选几条;确认弹窗写明删几个", "停几个任务;删完列表当场只剩没选的。 */
    @Test fun selectModeDeletesSeveralChatsAtOnce() {
        listOf("a" to "天气", "b" to "订票", "c" to "周报").forEach { (id, title) ->
            store.append(id, Turn("SpeakSpeak $title", "OK", "succeeded"))
            store.setTitle(id, title)
        }
        val vm = vm(DeleteImpact(runningTask = true, schedules = 2))
        show(vm, drawerOpen = true)

        // Up游已将Select入口移到会话的Long-pressingMenu,并Default选Medium该会话。
        compose.onNodeWithText("天气").performTouchInput { longClick() }
        compose.onNodeWithTag("drawer-menu-select").performClick()
        compose.onNodeWithText("已选 1 条").assertExists()
        compose.onNode(hasTestTag("conversation-row") and hasText("天气")).performClick()
        compose.waitForIdle()
        // 每行Left边出现勾选框;点一行是勾选,不再是Open chat
        compose.onAllNodesWithTag("conversation-check", useUnmergedTree = true).assertCountEquals(3)
        compose.onNodeWithText("已选 0 条").assertExists()
        compose.onNodeWithTag("drawer-delete-selected").assertIsNotEnabled()

        // Select all / Clear selection
        compose.onNodeWithTag("drawer-select-all").performClick()
        compose.onNodeWithText("已选 3 条").assertExists()
        compose.onNodeWithTag("drawer-select-all").performClick()
        compose.onNodeWithText("已选 0 条").assertExists()

        // 勾两条
        compose.onNode(hasTestTag("conversation-row") and hasText("天气")).performClick()
        compose.onNode(hasTestTag("conversation-row") and hasText("周报")).performClick()
        compose.onNodeWithText("已选 2 条").assertExists()

        compose.onNodeWithTag("drawer-delete-selected").performClick()
        compose.onNodeWithText("Delete selected chats?").assertExists()
        val body = compose.onNodeWithTag("delete-many-conversation-body").fetchSemanticsNode().config
            .getOrNull(androidx.compose.ui.semantics.SemanticsProperties.Text)?.joinToString { it.text }.orEmpty()
        assertTrue(body, "2" in body && "Stop" in body && "4" in body && "保留" in body)

        // Cancel:什么都不删,还在Select里
        compose.onNodeWithTag("dismiss-delete-many-conversation").performClick()
        compose.waitForIdle()
        assertTrue(removed.isEmpty())
        compose.onNodeWithText("已选 2 条").assertExists()

        compose.onNodeWithTag("drawer-delete-selected").performClick()
        compose.onNodeWithTag("confirm-delete-many-conversation").performClick()
        compose.waitUntil(5_000) { removed.size == 2 }
        assertEquals(setOf("a", "c"), removed.toSet())
        compose.waitForIdle()
        assertEquals(0, compose.onAllNodesWithText("天气").fetchSemanticsNodes().size)
        assertEquals(0, compose.onAllNodesWithText("周报").fetchSemanticsNodes().size)
        compose.onNode(hasScrollAction() and hasAnyAncestor(hasTestTag("drawer"))).performScrollToNode(hasText("订票"))
        compose.onNodeWithText("订票").assertExists()
        // 删完Automatic退出Select
        compose.onNodeWithTag("drawer-select-bar").assertDoesNotExist()
        compose.onNodeWithTag("drawer-select-cancel").assertDoesNotExist()
        compose.onNode(hasTestTag("conversation-row") and hasText("订票")).performClick()
        compose.waitUntil(5_000) { vm.ui.value.conversationId == "b" }
    }

    /** Long-pressing在原地弹出Menu:抬起的那一行(还是那个Title)和三项Pin", "Rename chat", "Delete;只是OpenMenu什么都不Change。 */
    @Test fun longPressShowsTheThreeActions() {
        store.append("a", Turn("查天气", "晴", "succeeded"))
        store.setTitle("a", "天气")
        show(vm(), drawerOpen = true)

        compose.onNodeWithText("天气").performTouchInput { longClick() }
        compose.onNodeWithTag("drawer-menu").assertExists()
        compose.onNodeWithTag("drawer-menu-pin").assert(hasText("Pin"))
        compose.onNodeWithTag("drawer-menu-rename").assert(hasText("Rename chat"))
        compose.onNodeWithTag("drawer-menu-delete").assert(hasText("Delete"))
        compose.onNodeWithText("Unpin").assertDoesNotExist()
        // Menu开着时后面的Content不给None障碍读,只剩抬起的那一行
        assertEquals(1, compose.onAllNodesWithText("天气").fetchSemanticsNodes().size)
        assertEquals("天气", store.title("a"))
        assertEquals(null, store.pinnedAt("a"))
    }

    /** 点Menu外面CollapseMenu,什么都不Change;Sidebar里那一行还在。 */
    @Test fun tappingOutsideClosesTheMenu() {
        store.append("a", Turn("查天气", "晴", "succeeded"))
        store.setTitle("a", "天气")
        show(vm(), drawerOpen = true)

        compose.onNodeWithText("天气").performTouchInput { longClick() }
        compose.onNodeWithTag("drawer-menu-pin").assertExists()
        // RightDown角:Menu靠Left接在那一行Down面,碰不到
        compose.onNodeWithTag("drawer-menu").performTouchInput { click(percentOffset(0.95f, 0.95f)) }
        compose.waitForIdle()
        compose.onNodeWithTag("drawer-menu").assertDoesNotExist()
        compose.onNodeWithTag("drawer-menu-pin").assertDoesNotExist()
        compose.onNodeWithText("天气").assertExists()
        assertTrue(removed.isEmpty())
        assertEquals("天气", store.title("a"))
        assertEquals(null, store.pinnedAt("a"))
    }

    /** Rename chat:Input框里是Now的Title,Use成New的Save;列表当场UseName,存Down的也是New的。 */
    @Test fun renameUpdatesTheRow() {
        store.append("a", Turn("查天气", "晴", "succeeded"))
        store.setTitle("a", "天气")
        show(vm(), drawerOpen = true)

        compose.onNodeWithText("天气").performTouchInput { longClick() }
        compose.onNodeWithTag("drawer-menu-rename").performClick()
        compose.onNodeWithTag("rename-conversation-field").assert(hasText("天气"))
        compose.onNodeWithTag("rename-conversation-field").performTextReplacement("   ")
        compose.onNodeWithTag("confirm-rename-conversation").assertIsNotEnabled()
        compose.onNodeWithTag("rename-conversation-field").performTextReplacement("Up海出行")
        compose.onNodeWithTag("confirm-rename-conversation").performClick()
        compose.waitForIdle()
        compose.waitUntil(5_000) { compose.onAllNodesWithText("Up海出行").fetchSemanticsNodes().isNotEmpty() }
        assertEquals(0, compose.onAllNodesWithText("天气").fetchSemanticsNodes().size)
        assertEquals("Up海出行", store.title("a"))
        // 之后才到的起OKTitle不盖掉
        assertTrue(!store.setTitle("a", "天气"))
    }

    /** Pin:排到「Pin」一段最Up面", "带图钉;再Unpin回到「Recent」。 */
    @Test fun pinMovesTheRowToTheTop() {
        store.append("a", Turn("查天气", "晴", "succeeded"))
        store.setTitle("a", "天气")
        store.append("b", Turn("订票", "OK了", "succeeded"))
        show(vm(), drawerOpen = true)
        compose.onAllNodesWithTag("conversation-pin", useUnmergedTree = true).assertCountEquals(0)

        compose.onNodeWithText("天气").performTouchInput { longClick() }
        compose.onNodeWithTag("drawer-menu-pin").assert(hasText("Pin")).performClick()
        compose.waitForIdle()
        compose.waitUntil(5_000) { compose.onAllNodesWithTag("conversation-pin", useUnmergedTree = true).fetchSemanticsNodes().size == 1 }
        compose.onNodeWithText("Pin").assertExists()
        compose.onAllNodesWithTag("conversation-row")[0].assert(hasText("天气"))
        assertTrue(store.pinnedAt("a") != null)

        compose.onNodeWithText("天气").performTouchInput { longClick() }
        compose.onNodeWithTag("drawer-menu-pin").assert(hasText("Unpin")).performClick()
        compose.waitForIdle()
        compose.waitUntil(5_000) { compose.onAllNodesWithTag("conversation-pin", useUnmergedTree = true).fetchSemanticsNodes().isEmpty() }
        compose.onNodeWithText("Pin").assertDoesNotExist()
        assertEquals(null, store.pinnedAt("a"))
    }

    @Test fun fixedReminderHasNoTimelineButARealRunStillDoes() {
        store.append("reminder", Turn("午间提醒", "喝水", "succeeded", runId = "reminder:plan:100"))
        store.append("task", Turn("查天气", "晴", "succeeded", runId = "run-1"))
        val vm = vm()
        compose.runOnUiThread { vm.openConversation("reminder") }
        show(vm, drawerOpen = false)
        compose.onNodeWithText("喝水", substring = true).assertExists()
        compose.onAllNodesWithText("See how it went", substring = true).assertCountEquals(0)

        compose.runOnIdle { vm.openConversation("task") }
        compose.onNodeWithText("See how it went", substring = true).assertExists()
    }

    // Long-pressingMessages弹出Menu;选「Select text」后那条Use回系统的Long-pressing选Medium,Sidebar不跟着Open
    @Test fun answerAndUserTextAreSelectableFromTheMenu() {
        store.append("s", Turn("Today天气怎么样", "Up海Today**晴**,详见 [天气](https://example.com)", "succeeded"))
        val vm = vm()
        compose.runOnUiThread { vm.openConversation("s") }
        show(vm, drawerOpen = false)

        compose.onNode(hasText("Up海Today", substring = true) and hasAnyAncestor(hasTestTag("selectable-answer"))).assertDoesNotExist()
        compose.onNodeWithText("Up海Today", substring = true).performTouchInput { longClick() }
        compose.onNodeWithTag("message-menu-select").assert(hasText("Select text")).performClick()
        compose.waitForIdle()
        val answer = compose.onNode(hasText("Up海Today", substring = true) and hasAnyAncestor(hasTestTag("selectable-answer")))
        answer.assertExists()
        answer.performTouchInput { longClick() }
        compose.waitForIdle()
        compose.onNodeWithTag("message-menu").assertDoesNotExist()
        compose.onNodeWithTag("drawer").assertIsNotDisplayed()

        compose.onNodeWithText("Today天气怎么样").performTouchInput { longClick() }
        compose.onNodeWithTag("message-menu-select").performClick()
        compose.waitForIdle()
        compose.onNode(hasText("Today天气怎么样") and hasAnyAncestor(hasTestTag("selectable-user"))).assertExists()
    }

    // Long-pressingAnswer选「Quoted」:Input框Up方出现QuotedSmall条,写一句Send去,Quoted跟着这句话交给任务,Small条消失;气泡Up方Show引的那条
    @Test fun longPressQuoteThenSend() {
        store.append("q", Turn("Today天气怎么样", "Up海Today**晴**", "succeeded"))
        val vm = vm()
        compose.runOnUiThread { vm.openConversation("q") }
        show(vm, drawerOpen = false)

        compose.onNodeWithText("Up海Today晴").performTouchInput { longClick() }
        compose.onNodeWithTag("message-menu-copy").assert(hasText("Copy"))
        compose.onNodeWithTag("message-menu-quote").assert(hasText("Quoted")).performClick()
        compose.waitForIdle()
        compose.waitUntil(5_000) { compose.onAllNodesWithTag("message-menu").fetchSemanticsNodes().isEmpty() }
        compose.onNodeWithTag("quote-item-0").assertExists()

        compose.onNodeWithTag("composer-field").performTextReplacement("那Tomorrow呢")
        compose.onNodeWithContentDescription("Send").performClick()
        compose.waitForIdle()
        assertEquals(listOf("> [Quoting your earlier reply]\n> Up海Today晴\n\n那Tomorrow呢"), started)
        compose.onNodeWithTag("quote-item-0").assertDoesNotExist()
        compose.onNodeWithTag("sent-quote").assertExists()

        // × Remove quote
        compose.runOnUiThread { vm.quote(QuoteMessage.From.You, "Today天气怎么样") }
        compose.onNodeWithContentDescription("Remove quote").performClick()
        compose.onNodeWithTag("quote-item-0").assertDoesNotExist()
    }

    // Long-pressing一条答完的Answer「Branch from here」:Copy到这一轮(含),切到New chat,Title带后缀,原Conversations不变
    @Test fun branchFromAnAnswerOpensTheCopiedChat() {
        store.append("s", Turn("Today天气怎么样", "Up海Today晴", "succeeded"))
        store.append("s", Turn("那Tomorrow呢", "Tomorrow多Cloud", "succeeded"))
        val vm = vm()
        compose.runOnUiThread { vm.openConversation("s") }
        show(vm, drawerOpen = false)

        compose.onNodeWithText("Tomorrow多Cloud").performTouchInput { longClick() }
        compose.onNodeWithTag("message-menu-branch").assert(hasText("Branch from here")).performClick()
        compose.waitUntil(10_000) { vm.ui.value.conversationId != "s" }
        val branch = vm.ui.value.conversationId
        assertNotNull(branch)
        assertEquals(listOf("Today天气怎么样", "那Tomorrow呢"), store.turns(branch!!).map { it.userText })
        assertEquals("Today天气怎么样 · 分支", store.title(branch))
        assertEquals(store.branchOrigin(branch)?.parentId, "s")
        assertEquals(listOf("Today天气怎么样", "那Tomorrow呢"), vm.ui.value.exchanges.map { it.goal })
        // 原Conversations还是两轮
        assertEquals(2, store.turns("s").size)
    }

    // Long-pressing自己Speak过的话「Ask again from here」:Copy这一轮之前,Input框预填原话,不AutomaticSend
    @Test fun retryFromAUserMessagePrefillsTheNewChat() {
        store.append("s", Turn("Today天气怎么样", "Up海Today晴", "succeeded"))
        store.append("s", Turn("那Tomorrow呢", "Tomorrow多Cloud", "succeeded"))
        val vm = vm()
        compose.runOnUiThread { vm.openConversation("s") }
        show(vm, drawerOpen = false)

        compose.onNodeWithText("那Tomorrow呢").performTouchInput { longClick() }
        compose.onNodeWithTag("message-menu-branch-retry").assert(hasText("Ask again from here")).performClick()
        compose.waitUntil(10_000) { vm.ui.value.conversationId != "s" }
        val branch = vm.ui.value.conversationId
        assertNotNull(branch)
        assertEquals(listOf("Today天气怎么样"), store.turns(branch!!).map { it.userText })
        assertEquals(false, store.branchOrigin(branch)?.afterTurn)
        compose.onNodeWithTag("composer-field").assertTextContains("那Tomorrow呢")
    }
}
