package com.wangzan101.vexia_zovex.chat.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.wangzan101.vexia_zovex.ChineseUi
import com.wangzan101.vexia_zovex.chat.ConversationStore
import com.wangzan101.vexia_zovex.chat.ConversationSummary
import com.wangzan101.vexia_zovex.core.agent.TaskState
import com.wangzan101.vexia_zovex.core.agent.Turn
import com.wangzan101.vexia_zovex.settings.Prerequisites
import com.wangzan101.vexia_zovex.takeover.Takeover
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Before
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID

/** SidebarScrollLocation:重开后保持历史Location", "首次空到非空停在顶部", "切Search和Archive从顶部看且不打乱普通列表Location。 */
@RunWith(AndroidJUnit4::class)
class ChatDrawerScrollTest {
    @get:Rule(order = Int.MIN_VALUE) val chinese = ChineseUi()
    @get:Rule val compose = createComposeRule()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val dir = File(context.cacheDir, "drawer-scroll-" + UUID.randomUUID())
    private val store = ConversationStore(dir)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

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

    // Sidebar功能列表的Expand与否", "顺序存在本机;别的TestExpand过「More」会把Conversations挤到Down面,这里从DefaultStatusFrom
    @Before fun resetDrawerNav() {
        context.getSharedPreferences("drawer_nav", android.content.Context.MODE_PRIVATE).edit().clear().commit()
    }

    @After
    fun cleanUp() {
        scope.cancel()
        dir.deleteRecursively()
    }

    private fun seedConversations(activeCount: Int, archivedCount: Int = 0): List<ConversationSummary> {
        val baseTime = 1_700_000_000_000L
        val active = (1..activeCount).map { i ->
            val id = "c-%02d".format(i)
            val title = "历史Conversations %02d".format(i)
            store.append(id, Turn(title, "Reply $i", "succeeded"))
            store.setTitle(id, title)
            ConversationSummary(id = id, title = title, updatedAt = baseTime - i * 60_000L)
        }
        val archived = (1..archivedCount).map { i ->
            val id = "a-%02d".format(i)
            val title = "ArchiveConversations %02d".format(i)
            store.append(id, Turn(title, "ArchiveReply $i", "succeeded"))
            store.setTitle(id, title)
            store.setArchived(id, true)
            ConversationSummary(
                id = id,
                title = title,
                updatedAt = baseTime - (activeCount + i) * 60_000L,
                archivedAt = baseTime - i * 60_000L,
            )
        }
        return active + archived
    }

    /**
     * 滚到最底Down的「Archived」入口并点开。Scroll只保证它进了列表的可见范围,可能正OK停在悬浮的玻璃底栏Down面,
     * 按坐标点会点到底栏;这里像Reading the screen一样直接触发它的Tap。
     */
    private fun openArchiveEntry() {
        drawerList().performScrollToNode(hasTestTag("drawer-archive"))
        compose.onNodeWithTag("drawer-archive").performSemanticsAction(SemanticsActions.OnClick)
    }

    private fun drawerList() = compose.onNode(hasScrollAction() and hasAnyAncestor(hasTestTag("drawer")))

    @Test
    fun reopeningDrawerAfterOpeningOldConversationKeepsScrollPosition() {
        val summaries = seedConversations(activeCount = 30)
        val vm = ChatViewModel(
            scope, MutableStateFlow(TaskState.Idle), MutableStateFlow(Takeover.Stage.None), actions, store,
            io = Dispatchers.Main.immediate,
        )
        var resetKey by mutableIntStateOf(0)
        compose.setContent {
            VexiaZovexTheme {
                Box(Modifier.width(360.dp).height(640.dp)) {
                    ChatWithDrawer(
                        vm, Prerequisites.Check(emptyList()), reduceMotion = true,
                        conversations = { summaries }, conversationChanges = store.changes,
                        conversationTitle = store::title,
                        onSettings = {},
                        onRegularChat = { resetKey++ },
                        resetKey = resetKey,
                    ) { open ->
                        Button(open, Modifier.testTag("open-drawer")) { Text("Menu") }
                    }
                }
            }
        }
        compose.waitForIdle()

        compose.onNodeWithTag("open-drawer").performClick()
        compose.waitUntil(5_000) {
            compose.onAllNodes(hasTestTag("conversation-row") and hasText("历史Conversations 01")).fetchSemanticsNodes().isNotEmpty()
        }
        drawerList().performScrollToNode(hasText("历史Conversations 22"))
        compose.onNode(hasTestTag("conversation-row") and hasText("历史Conversations 22")).assertIsDisplayed()
        compose.onNode(hasTestTag("conversation-row") and hasText("历史Conversations 01")).assertDoesNotExist()

        // 滚到的那一行可能正OK在底部浮着的Search框Down面,手指点到的是Search框;这里测的是ScrollLocation,直接触发这一行的Tap
        compose.onNode(hasTestTag("conversation-row") and hasText("历史Conversations 22")).performSemanticsAction(SemanticsActions.OnClick)
        compose.waitUntil(5_000) { vm.ui.value.conversationId == "c-22" }
        compose.onNodeWithTag("drawer").assertIsNotDisplayed()

        compose.onNodeWithTag("open-drawer").performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("drawer").assertIsDisplayed()
        compose.onNode(hasTestTag("conversation-row") and hasText("历史Conversations 22")).assertIsDisplayed()
        compose.onNode(hasTestTag("conversation-row") and hasText("历史Conversations 01")).assertDoesNotExist()
        assertEquals("c-22", vm.ui.value.conversationId)
    }

    @Test
    fun initialLoadFromEmptyStartsAtTop() {
        var sections by mutableStateOf(DrawerSections(emptyList(), emptyList()))
        compose.setContent {
            VexiaZovexTheme {
                Box(Modifier.width(320.dp).height(480.dp)) {
                    ChatDrawer(
                        check = Prerequisites.Check(emptyList()),
                        sections = sections,
                        showProjectsSection = false,
                        onNew = {},
                        onSettings = {},
                        onOpen = {},
                    )
                }
            }
        }
        compose.waitForIdle()

        val rows = (1..30).map { i ->
            DrawerConversation(
                id = "c-%02d".format(i),
                title = "历史Conversations %02d".format(i),
                subtitle = " ",
                running = false,
                current = false,
                enabled = true,
            )
        }
        compose.runOnUiThread { sections = DrawerSections(emptyList(), rows) }
        compose.waitForIdle()

        compose.onNode(hasTestTag("conversation-row") and hasText("历史Conversations 01")).assertIsDisplayed()
        compose.onNode(hasTestTag("conversation-row") and hasText("历史Conversations 30")).assertDoesNotExist()
    }

    @Test
    fun switchingSearchAndArchiveStartsAtTopAndPreservesNormalScroll() {
        val summaries = seedConversations(activeCount = 30, archivedCount = 15)
        val vm = ChatViewModel(
            scope, MutableStateFlow(TaskState.Idle), MutableStateFlow(Takeover.Stage.None), actions, store,
            io = Dispatchers.Main.immediate,
        )
        compose.setContent {
            VexiaZovexTheme {
                Box(Modifier.width(360.dp).height(640.dp)) {
                    ChatWithDrawer(
                        vm, Prerequisites.Check(emptyList()), reduceMotion = true,
                        conversations = { summaries }, conversationChanges = store.changes,
                        conversationTitle = store::title,
                        search = store.search,
                        onSettings = {},
                        reopen = true,
                    ) { open ->
                        Button(open, Modifier.testTag("open-drawer")) { Text("Menu") }
                    }
                }
            }
        }
        compose.waitUntil(5_000) {
            compose.onAllNodes(hasTestTag("conversation-row") and hasText("历史Conversations 01")).fetchSemanticsNodes().isNotEmpty()
        }

        // 先滚到Medium部,切进Search应从顶部展示结果,Clear后回到原来的普通列表Location
        drawerList().performScrollToNode(hasText("历史Conversations 22"))
        compose.onNode(hasTestTag("conversation-row") and hasText("历史Conversations 22")).assertIsDisplayed()

        compose.onNodeWithTag("drawer-search").performClick().performTextInput("历史Conversations")
        compose.waitUntil(5_000) {
            compose.onAllNodes(hasText("Search results")).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("Search results").assertIsDisplayed()
        compose.onNodeWithTag("drawer-search-clear").performClick()
        compose.waitForIdle()
        compose.onNode(hasTestTag("conversation-row") and hasText("历史Conversations 22")).assertIsDisplayed()

        // 滚到底部进入Archive视图:Archive页从顶部From,退出后普通列表仍留在底部附近
        openArchiveEntry()
        compose.waitForIdle()
        compose.onNodeWithTag("drawer-archive-back").assertIsDisplayed()
        compose.onNode(hasTestTag("conversation-row") and hasText("ArchiveConversations 01")).assertIsDisplayed()

        compose.onNodeWithTag("drawer-archive-back").performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("drawer-archive").assertIsDisplayed()
        compose.onNode(hasTestTag("conversation-row") and hasText("历史Conversations 01")).assertDoesNotExist()
    }

    @Test
    fun searchMultiSelectKeepsHitsAndAppliesActionsToCheckedConversations() {
        val summaries = seedConversations(activeCount = 51, archivedCount = 2)
        val vm = ChatViewModel(
            scope, MutableStateFlow(TaskState.Idle), MutableStateFlow(Takeover.Stage.None), actions, store,
            io = Dispatchers.Main.immediate,
        )
        compose.runOnUiThread { vm.openConversation("c-01") }
        compose.waitUntil(5_000) { vm.ui.value.conversationId == "c-01" }
        compose.setContent {
            VexiaZovexTheme {
                ChatWithDrawer(
                    vm, Prerequisites.Check(emptyList()), reduceMotion = true,
                    conversations = {
                        val stored = store.list(includeArchived = true).associateBy { it.id }
                        summaries.mapNotNull { summary -> stored[summary.id]?.copy(updatedAt = summary.updatedAt) }
                    },
                    conversationChanges = store.changes, conversationTitle = store::title,
                    search = store.search, onSettings = {}, reopen = true,
                ) {}
            }
        }

        fun row(title: String) = compose.onNode(hasTestTag("conversation-row") and hasText(title))
        fun select(title: String) {
            compose.waitUntil(5_000) {
                compose.onAllNodes(hasTestTag("conversation-row") and hasText(title)).fetchSemanticsNodes().isNotEmpty()
            }
            row(title).performTouchInput { longClick() }
            compose.onNodeWithTag("drawer-menu-select").performClick()
        }
        fun assertCount(count: Int) {
            compose.onNode(hasText("已选 $count 条") and hasAnyAncestor(hasTestTag("drawer-select-bar"))).assertIsDisplayed()
        }
        fun archived(id: String) = store.list(includeArchived = true).single { it.id == id }.archivedAt != null

        select("历史Conversations 02")
        assertCount(1)
        compose.onNodeWithTag("drawer-archive-selected").assertIsEnabled()
        compose.onNodeWithTag("drawer-select-cancel").performClick()

        openArchiveEntry()
        select("ArchiveConversations 01")
        assertCount(1)
        compose.onNodeWithTag("drawer-unarchive-selected").assertIsEnabled()
        compose.onNodeWithTag("drawer-select-cancel").performClick()
        compose.onNodeWithTag("drawer-archive-back").performClick()

        compose.onNodeWithTag("drawer-search").performClick().performTextInput("ArchiveConversations")
        compose.onNodeWithTag("drawer-search-filter-archived").performClick()
        select("ArchiveConversations 01")
        row("ArchiveConversations 01").assertIsDisplayed().assertIsOn()
        assertCount(1)
        compose.onNodeWithTag("drawer-select-all").performClick()
        assertCount(2)
        row("ArchiveConversations 02").performClick()
        assertCount(1)
        compose.onNodeWithTag("drawer-select-cancel").performClick()
        compose.onNodeWithTag("drawer-search-filter-archived").assertIsDisplayed()
        row("ArchiveConversations 01").assertIsDisplayed()

        select("ArchiveConversations 01")
        compose.onNodeWithTag("drawer-unarchive-selected").performClick()
        compose.waitUntil(5_000) { !archived("a-01") }
        assertEquals(true, archived("a-02"))
        assertEquals("c-01", vm.ui.value.conversationId)

        compose.onNodeWithTag("drawer-search-clear").performClick()
        compose.onNodeWithTag("drawer-search").performClick().performTextInput("历史Conversations 51")
        compose.onNodeWithTag("drawer-search-filter-active").performClick()
        select("历史Conversations 51")
        row("历史Conversations 51").assertIsDisplayed().assertIsOn()
        assertCount(1)
        compose.onNodeWithTag("drawer-archive-selected").performClick()
        compose.waitUntil(5_000) { archived("c-51") }
        assertEquals(false, archived("c-01"))
        assertEquals("c-01", vm.ui.value.conversationId)
    }
}
