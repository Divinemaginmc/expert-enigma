package com.wangzan101.vexia_zovex.memory.ui

import com.wangzan101.vexia_zovex.ChineseUi
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.wangzan101.vexia_zovex.core.learn.memory.MemoryItem
import com.wangzan101.vexia_zovex.core.learn.memory.MemoryKind
import com.wangzan101.vexia_zovex.core.learn.memory.MemoryPersistence
import com.wangzan101.vexia_zovex.core.learn.memory.MemorySource
import com.wangzan101.vexia_zovex.core.learn.memory.MemoryStatus
import com.wangzan101.vexia_zovex.core.learn.memory.MemoryStore
import com.wangzan101.vexia_zovex.skills.PersonalSkillFiles
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import com.wangzan101.vexia_zovex.settings.ui.models.use

@RunWith(AndroidJUnit4::class)
class MemoryScreenTest {
    @get:Rule(order = Int.MIN_VALUE) val chinese = ChineseUi()

    @get:Rule val compose = createComposeRule()

    private val store = MemoryStore(object : MemoryPersistence {
        override fun load() = emptyList<MemoryItem>()
        override fun save(items: List<MemoryItem>) {}
    }, System::currentTimeMillis, { java.util.UUID.randomUUID().toString() })

    private fun vm(skills: PersonalSkillFiles? = null): MemoryViewModel {
        return MemoryViewModel(store, skills, CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate))
    }

    /** Memory页。 */
    private fun show() {
        val vm = vm()
        compose.setContent {
            MemoryScreen(vm, onBack = {})
        }
    }

    /** Skills页。 */
    private fun showSkills(skills: PersonalSkillFiles? = null, onTeach: (() -> Unit)? = null) {
        val vm = vm(skills)
        compose.setContent {
            SkillsScreen(vm, onBack = {}, onTeach = onTeach)
        }
    }

    @Test fun addEditDeleteRoundTrip() {
        show()
        compose.onNodeWithText("Write one yourself").performClick()
        compose.onNodeWithTag("memory-content").performTextInput("User住在张江")
        compose.onNodeWithTag("memory-save").performClick()
        // 点一行升起Actions面板,选「Edit」
        compose.onNodeWithText("User住在张江").performClick()
        compose.onNodeWithText("Edit").performClick()
        compose.onNodeWithTag("memory-content").performTextClearance()
        compose.onNodeWithTag("memory-content").performTextInput("User住在张江High科")
        compose.onNodeWithTag("memory-save").performClick()
        compose.waitForIdle()
        assertEquals("User住在张江High科", store.items.value.single().content)
        compose.onNodeWithText("User住在张江High科").performClick()
        compose.onNodeWithText("Delete").performClick()
        compose.waitForIdle()
        assertTrue(store.items.value.isEmpty())
    }

    /** 存不进去时框还开着", "打的字还在", "原因写在框里;Change对了才存进去并关掉。 */
    @Test fun invalidSaveKeepsDialogOpenWithText() {
        show()
        compose.onNodeWithText("Write one yourself").performClick()
        compose.onNodeWithTag("memory-content").performTextInput("字".repeat(205))
        // 还没点Save,超长就已经在Input框Down面报字数
        compose.onNodeWithTag("memory-length").assertTextContains("205 / 200", substring = true)
        compose.onNodeWithTag("memory-save").performClick()
        compose.waitForIdle()
        // 页面Up不另弹Notes:原因只在框里出现一次
        compose.onNodeWithTag("memory-problem").assertExists()
        compose.onNodeWithTag("memory-content").assertTextContains("字".repeat(205))
        assertTrue(store.items.value.isEmpty())
        // 删到 200 字以内再存:存进去", "框关掉
        compose.onNodeWithTag("memory-content").performTextClearance()
        compose.onNodeWithTag("memory-content").performTextInput("User住在张江")
        compose.onNodeWithTag("memory-save").performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("memory-content").assertDoesNotExist()
        assertEquals("User住在张江", store.items.value.single().content)
    }

    /** 空白存不进去:框还开着", "字不丢", "原Content不动;User自己手写的照存,不按敏感词拦。 */
    @Test fun blankSaveKeepsDialogOpenAndOwnTextSavesAsWritten() {
        store.add(MemoryKind.fact, "User住在张江", emptyList(), MemorySource("manual", atMs = 1)).getOrThrow()
        show()
        compose.onNodeWithText("User住在张江").performClick()
        compose.onNodeWithText("Edit").performClick()
        compose.onNodeWithTag("memory-content").performTextClearance()
        compose.onNodeWithTag("memory-content").performTextInput("   ")
        compose.onNodeWithTag("memory-save").performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("memory-problem").assertTextContains("A memory must be 1 to 200 characters")
        compose.onNodeWithTag("memory-content").assertTextContains("   ")
        assertEquals("User住在张江", store.items.value.single().content)
        // User自己写的就是他要记的:带Password字样也照存,框关掉
        compose.onNodeWithTag("memory-content").performTextClearance()
        compose.onNodeWithTag("memory-content").performTextInput("我的支付Password是123456")
        compose.onNodeWithTag("memory-save").performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("memory-content").assertDoesNotExist()
        assertEquals("我的支付Password是123456", store.items.value.single().content)
    }

    /** How-tos是User亲口要求的:直接Remember,列在Memory页「How-tos」里,不等批准。 */
    @Test fun procedureListedOnMemoryPageWithoutApproval() {
        store.add(MemoryKind.procedure, "点外卖先比价", emptyList(), MemorySource("user_said", "以后点外卖先比价", atMs = 1)).getOrThrow()
        show()
        compose.onNodeWithText("How-tos").performScrollTo().assertExists()
        compose.onNodeWithText("点外卖先比价").assertExists()
        compose.onAllNodesWithText("OK").assertCountEquals(0)
    }

    /** Skills页只有My skills和Import;How-tos", "App 知识", "Actions路线", "等You确认都不在这里。 */
    @Test fun skillsPageOnlyListsSkillsAndImport() {
        store.add(MemoryKind.procedure, "点外卖先比价", emptyList(), MemorySource("user_said", "以后点外卖先比价", atMs = 1)).getOrThrow()
        showSkills()
        compose.onNodeWithText("My skills").assertExists()
        compose.onNodeWithTag("skills-import").assertExists()
        listOf("点外卖先比价", "How-tos", "App 知识", "记住的Actions路线", "Skills市场", "开关").forEach {
            compose.onAllNodesWithText(it).assertCountEquals(0)
        }
    }

    /** 「教 Vexia Zovex」和「Import skills」都在My skills卡里,点了Open教学页。 */
    @Test fun skillsPageOffersTeach() {
        var taught = 0
        showSkills(onTeach = { taught++ })
        compose.onNodeWithTag("skills-teach").performScrollTo().performClick()
        compose.onNodeWithTag("skills-import").assertExists()
        org.junit.Assert.assertEquals(1, taught)
    }

    /** Memory页只有三类Memory和Write one yourself:None开关", "AllClear", "办过的任务", "Notifications入口", "网站Sign in;Write one yourself不填检索词。 */
    @Test fun memoryPageHasOnlyMemoriesAndAdd() {
        show()
        listOf("UseMemory", "Automatic记住我Speak过的事", "让 Vexia Zovex 自己归纳着记", "记住办过的任务", "ClearMemory", "办过的任务", "从Notifications里认识的", "网站Sign in").forEach {
            compose.onAllNodesWithText(it).assertCountEquals(0)
        }
        compose.onNodeWithText("Write one yourself").performClick()
        compose.onNodeWithTag("memory-content").assertExists()
        compose.onNodeWithTag("memory-keywords").assertDoesNotExist()
    }
}
