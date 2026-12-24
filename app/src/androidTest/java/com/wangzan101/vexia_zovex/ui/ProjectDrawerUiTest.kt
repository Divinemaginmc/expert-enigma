package com.wangzan101.vexia_zovex.ui

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.wangzan101.vexia_zovex.R
import com.wangzan101.vexia_zovex.ChineseUi
import com.wangzan101.vexia_zovex.chat.ConversationStore
import com.wangzan101.vexia_zovex.chat.DeleteImpact
import com.wangzan101.vexia_zovex.chat.ProjectDeleteImpact
import com.wangzan101.vexia_zovex.chat.ProjectEnvStore
import com.wangzan101.vexia_zovex.chat.ProjectStore
import com.wangzan101.vexia_zovex.chat.ui.ProjectEnvDialog
import com.wangzan101.vexia_zovex.settings.KeyCipher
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
import org.junit.Assert.assertTrue
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID
import com.wangzan101.vexia_zovex.chat.ui.ChatScreen
import com.wangzan101.vexia_zovex.chat.ui.ChatViewModel
import com.wangzan101.vexia_zovex.chat.ui.ChatWithDrawer
import com.wangzan101.vexia_zovex.chat.ui.TaskActions

/**
 * SidebarProject分组 UI Test:New project并在其Medium发起Conversations", "Chat页顶部ShowProject胶囊", "
 * 折叠/ExpandProject", "Rename project", "以及DeleteProject时ClearMembersConversations并保留独立Conversations。
 */
@RunWith(AndroidJUnit4::class)
class ProjectDrawerUiTest {
    @get:Rule(order = Int.MIN_VALUE) val chinese = ChineseUi()

    @get:Rule val compose = createComposeRule()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val store = ConversationStore(File(context.cacheDir, "project-drawer-chat-" + UUID.randomUUID()))
    private val projects = ProjectStore(File(context.cacheDir, "project-drawer-proj-" + UUID.randomUUID()))
    private val recommendations = RecommendedTaskStore(File(context.cacheDir, "recommendations-" + UUID.randomUUID())).also {
        it.ensureLoaded { emptyList() }
    }
    private val removedProjects = mutableListOf<String>()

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
        projectImpact: ProjectDeleteImpact = ProjectDeleteImpact(conversations = 0, runningTasks = 0, schedules = 0),
    ) = ChatViewModel(
        CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
        MutableStateFlow(TaskState.Idle),
        MutableStateFlow(Takeover.Stage.None),
        actions,
        store,
        deletionImpact = { DeleteImpact(runningTask = false, schedules = 0) },
        removeConversation = { store.delete(it) },
        branchTitle = { "$it · 分支" },
        sandboxReady = MutableStateFlow(false),
        io = Dispatchers.Main.immediate,
        projectStore = projects,
        projectDeletionImpact = { projectImpact },
        removeProject = { id ->
            removedProjects += id
            store.list(includeArchived = true).filter { it.projectId == id }.forEach { store.delete(it.id) }
            projects.delete(id)
        },
    )

    private fun show(vm: ChatViewModel, drawerOpen: Boolean) {
        compose.setContent {
            ChatWithDrawer(
                vm, Prerequisites.Check(emptyList()), reduceMotion = true,
                conversations = { store.list(includeArchived = true) }, conversationChanges = store.changes, conversationTitle = store::title,
                onSettings = {}, reopen = drawerOpen,
            ) { open ->
                ChatScreen(
                    vm, Prerequisites.Check(emptyList()), MutableStateFlow(null), MutableStateFlow(false),
                    reduceMotion = true, onOpenDrawer = open, openSettings = {}, recommendations = recommendations,
                )
            }
        }
        compose.waitForIdle()
    }

    // Down面会Expand「More」,这个Status存在本机;前后都清掉,不影响别的SidebarTest
    @Before @After fun resetDrawerNav() {
        context.getSharedPreferences("drawer_nav", android.content.Context.MODE_PRIVATE).edit().clear().commit()
    }

    @Test fun projectEnvClearCanRetryAfterDirectoryBecomesWritable() {
        val dir = File(context.cacheDir, "project-env-" + UUID.randomUUID())
        val project = projects.create("Demo").getOrThrow()
        val cipher = object : KeyCipher {
            override fun encrypt(plain: ByteArray) = plain
            override fun decrypt(data: ByteArray) = data
        }
        val env = ProjectEnvStore(dir, cipher)
        val original = mapOf("REGION" to "north")
        var dismissed = false
        try {
            env.set(project.id, original).getOrThrow()
            compose.setContent { ProjectEnvDialog(project, env) { dismissed = true } }
            val field = compose.onNodeWithTag("project-env-field")
            val save = compose.onNodeWithTag("confirm-project-env")
            field.performTextReplacement("invalid")
            save.performClick()
            compose.onNodeWithText(context.getString(R.string.drawer_project_env_invalid, "1")).assertExists()

            field.performTextReplacement(" ")
            assertTrue(dir.setWritable(false, false))
            save.performClick()
            compose.onNodeWithText(context.getString(R.string.device_access_save_failed)).assertExists()
            assertTrue(!dismissed)
            assertEquals(original, env.get(project.id))
            assertEquals(original, ProjectEnvStore(dir, cipher).get(project.id))

            assertTrue(dir.setWritable(true))
            save.performClick()
            compose.waitForIdle()
            assertTrue(dismissed)
            assertTrue(env.get(project.id).isEmpty())
            assertTrue(ProjectEnvStore(dir, cipher).get(project.id).isEmpty())
        } finally {
            dir.setWritable(true)
            dir.deleteRecursively()
        }
    }

    @Test fun createProjectShowsPillAndSupportsQuickNewChatFromHeader() {
        val vm = vm()
        show(vm, drawerOpen = true)

        // NoneProject时SidebarNone「Project」段;New入口在「More」里(收着就先Expand)
        compose.onNodeWithTag("drawer-projects-new").assertDoesNotExist()
        if (compose.onAllNodesWithTag("drawer-new-project").fetchSemanticsNodes().isEmpty()) {
            compose.onNodeWithTag("drawer-all-features").performClick()
        }
        compose.onNodeWithTag("drawer-new-project").performClick()
        compose.onNodeWithText("Project里的Conversations共用一份Files", substring = true).assertIsDisplayed()
        compose.onNodeWithTag("project-name-field").performTextReplacement("Vexia Zovex 研发")
        compose.onNodeWithTag("confirm-create-project").performClick()
        compose.waitForIdle()

        val created = projects.projects.value.single()
        assertEquals("Vexia Zovex 研发", created.name)
        assertEquals(created.id, vm.ui.value.projectId)
        compose.onNode(hasText("Vexia Zovex 研发") and hasAnyAncestor(hasTestTag("chat-project-pill"))).assertIsDisplayed()

        compose.onNodeWithContentDescription("Menu").performClick()
        compose.onNode(hasTestTag("project-header") and hasText("Vexia Zovex 研发")).assertExists()
        // 有了Project,「More」里不再有New project,入口是「Project」Title旁的「+」
        compose.onNodeWithTag("drawer-new-project").assertDoesNotExist()
        compose.onNodeWithTag("drawer-projects-new").assertExists()
        compose.onNode(hasTestTag("project-new-chat") and hasAnyAncestor(hasTestTag("drawer"))).performClick()
        compose.waitForIdle()

        assertEquals(created.id, vm.ui.value.projectId)
        compose.onNode(hasText("Vexia Zovex 研发") and hasAnyAncestor(hasTestTag("chat-project-pill"))).assertIsDisplayed()
    }

    @Test fun collapseRenameAndDeleteProjectRemoveMembersOnly() {
        val existing = projects.create("客户端").getOrThrow()
        store.append("c1", Turn("架构讨论", "OK", "succeeded"))
        store.setTitle("c1", "架构讨论")
        store.setProject("c1", existing.id)
        store.append("c2", Turn("MembersChat", "OK", "succeeded"))
        store.setTitle("c2", "MembersChat")
        store.setProject("c2", existing.id)
        store.append("c3", Turn("独立Conversations", "OK", "succeeded"))
        store.setTitle("c3", "独立Conversations")

        val vm = vm(projectImpact = ProjectDeleteImpact(conversations = 2, runningTasks = 1, schedules = 2))
        show(vm, drawerOpen = true)

        // SidebarLeft边只有两条线:24 放普通Conversations,60 放导航Text", "Project名", "Project里的Conversations;Right边一条线离边 24
        fun bounds(node: androidx.compose.ui.test.SemanticsMatcher) = compose.onAllNodes(node, useUnmergedTree = true)[0].getUnclippedBoundsInRoot()
        val drawer = bounds(hasTestTag("drawer"))
        fun fromLeft(node: androidx.compose.ui.test.SemanticsMatcher) = (bounds(node).left - drawer.left).value
        val navText = context.getString(R.string.recommendations_title)
        val second = fromLeft(hasTestTag("project-name"))
        assertEquals(60f, second, 0.5f)
        assertEquals(second, fromLeft(hasText(navText) and hasAnyAncestor(hasTestTag("drawer-saved-tasks"))), 0.5f)
        assertEquals(second, fromLeft(hasText("MembersChat") and hasAnyAncestor(hasTestTag("conversation-row"))), 0.5f)
        assertEquals(24f, fromLeft(hasText("独立Conversations") and hasAnyAncestor(hasTestTag("conversation-row"))), 0.5f)
        compose.onAllNodes(hasTestTag("conversation-time"), useUnmergedTree = true).fetchSemanticsNodes().forEach {
            assertEquals(24f, (drawer.right - androidx.compose.ui.unit.Dp(it.boundsInRoot.right / context.resources.displayMetrics.density)).value, 0.5f)
        }

        // Expand/CollapseProject会Hide和重NewShowMembersConversations
        compose.onNode(hasTestTag("conversation-row") and hasText("MembersChat")).assertExists()
        compose.onNode(hasTestTag("project-header") and hasText("客户端")).performClick()
        compose.waitForIdle()
        assertEquals(0, compose.onAllNodesWithText("MembersChat").fetchSemanticsNodes().size)
        compose.onNode(hasTestTag("project-header") and hasText("客户端")).performClick()
        compose.waitForIdle()
        compose.onNode(hasTestTag("conversation-row") and hasText("MembersChat")).assertExists()

        // Long-pressingProject头重命名为「端侧内核」
        compose.onNode(hasTestTag("project-header") and hasText("客户端")).performTouchInput { longClick() }
        compose.onNodeWithTag("project-menu-rename").performClick()
        compose.onNodeWithTag("project-name-field").performTextReplacement("端侧内核")
        compose.onNodeWithTag("confirm-rename-project").performClick()
        compose.waitForIdle()
        compose.onNode(hasTestTag("project-header") and hasText("端侧内核")).assertExists()

        // Long-pressingProject头DeleteProject:确认弹窗写明影响并保留原有Conversations
        compose.onNode(hasTestTag("project-header") and hasText("端侧内核")).performTouchInput { longClick() }
        compose.onNodeWithTag("project-menu-delete").performClick()
        compose.onNodeWithTag("delete-project-body").assertExists()
        val body = compose.onNodeWithTag("delete-project-body").fetchSemanticsNode().config
            .getOrNull(SemanticsProperties.Text)?.joinToString { it.text }.orEmpty()
        assertTrue(body, "端侧内核" in body && "Stop" in body && "2" in body)

        compose.onNodeWithTag("confirm-delete-project").performClick()
        compose.waitUntil(5_000) { existing.id in removedProjects }
        compose.waitForIdle()

        assertEquals(0, compose.onAllNodesWithText("端侧内核").fetchSemanticsNodes().size)
        assertEquals(0, compose.onAllNodesWithText("架构讨论").fetchSemanticsNodes().size)
        assertEquals(0, compose.onAllNodesWithText("MembersChat").fetchSemanticsNodes().size)
        compose.onNode(hasTestTag("conversation-row") and hasText("独立Conversations")).assertExists()
    }

    @Test fun archivedListShowsProjectNameForProjectChats() {
        val project = projects.create("科研Project").getOrThrow()
        store.append("c-arch", Turn("ArchiveMembers", "OK", "succeeded"))
        store.setTitle("c-arch", "ArchiveMembers")
        store.setProject("c-arch", project.id)
        store.setArchived("c-arch", true)
        store.append("c-solo", Turn("Archive独立", "OK", "succeeded"))
        store.setTitle("c-solo", "Archive独立")
        store.setArchived("c-solo", true)

        val vm = vm()
        show(vm, drawerOpen = true)

        compose.onNodeWithTag("drawer-archive").performClick()
        compose.waitForIdle()

        compose.onNode(hasTestTag("conversation-row") and hasText("ArchiveMembers") and hasText("科研Project")).assertExists()
        compose.onNode(hasTestTag("conversation-row") and hasText("Archive独立")).assertExists()
    }
}
