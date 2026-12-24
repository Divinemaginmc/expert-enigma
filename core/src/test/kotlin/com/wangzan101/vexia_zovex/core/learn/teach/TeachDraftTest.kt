package com.wangzan101.vexia_zovex.core.learn.teach

import com.wangzan101.vexia_zovex.core.model.Capabilities
import com.wangzan101.vexia_zovex.core.model.ChatModel
import com.wangzan101.vexia_zovex.core.model.Message
import com.wangzan101.vexia_zovex.core.model.ModelReply
import com.wangzan101.vexia_zovex.core.model.Part
import com.wangzan101.vexia_zovex.core.model.StopReason
import com.wangzan101.vexia_zovex.core.model.ToolSpec
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TeachDraftTest {
    private val id = "b".repeat(32)

    private class FixedModel(private val reply: String) : ChatModel {
        override val capabilities = Capabilities(toolCalls = true, vision = false, contextTokens = 8_000, reasoning = false)
        override suspend fun complete(system: String, messages: List<Message>, tools: List<ToolSpec>): ModelReply =
            ModelReply(listOf(Part.Text(reply)), StopReason.EndTurn, null)
    }

    private suspend fun drafted(reply: String) = TeachDraft.draft(
        session(), route(), FixedModel(reply), emptySet(), null, emptySet(), { false }, 1_000L,
    )

    private fun session() = TeachSession(
        id = id,
        goal = "在Small红书Search装修并收藏第一条",
        phase = TeachPhase.Reviewing,
        steps = listOf(
            TeachStep(
                id = 1, atMs = 1_000L, packageName = "com.xingin.xhs", window = "首页",
                kind = TeachKind.Click, nodeName = "Search", viewId = null,
                insufficient = false, sensitiveOmitted = false, needsClarification = false,
            ),
        ),
    )

    private fun route() = TeachRoute(
        steps = listOf(
            RouteStep("com.xingin.xhs", "启动 com.xingin.xhs", null),
            RouteStep("com.xingin.xhs", "[观察到] 点了「Search」（com.xingin.xhs · 首页）", TeachKind.Click),
        ),
        apps = listOf(RouteApp("com.xingin.xhs", "com.xingin.xhs", false)),
        folded = listOf("切到「桌面」", "点了「Small红书」"),
    )

    @Test fun requestTellsTheModelToUseDirectLaunchesAndLinks() {
        val req = TeachDraft.request(session(), route())
        assertTrue(req.contains("启动 com.xingin.xhs"))
        assertTrue(req.contains("直接Open"))
        assertTrue(req.contains("不要写") && req.contains("桌面"))
    }

    @Test fun requestCarriesTheFoldedHumanSteps() {
        val req = TeachDraft.request(session(), route())
        assertTrue(req.contains("已按 Vexia Zovex 的直达Capabilities省掉"))
        assertTrue(req.contains("点了「Small红书」"))
        assertTrue(req.contains("Input的TextNoneSave"))
    }

    @Test fun localAssemblyNeverMentionsTheDesktop() {
        val md = TeachDraft.assemble(session(), route(), "xhs-search")
        assertFalse(md.contains("桌面"))
        assertTrue(md.contains("启动 com.xingin.xhs"))
    }

    @Test fun localAssemblyKeepsTheEvidenceCaveats() {
        val md = TeachDraft.assemble(session(), route(), "xhs-search")
        assertTrue(md.contains(TeachSkill.NOT_ABSENT))
        assertTrue(md.contains(TeachSkill.NOT_TRIAL_RUN))
        assertTrue(md.contains(TeachSkill.STOP_IF_UNMATCHED))
    }

    /** 目标是什么Language，Model就按什么Language写；Skills正文Don’t sendChinese的「观察到」也不能因此丢掉Model稿。 */
    @Test fun modelDraftInTheGoalLanguageIsKeptWithoutChineseEvidenceLabels() = runBlocking {
        val reply = " ""
            ---
            name: xhs-search-save
            display: Search Xiaohongshu and save the first note
            description: When the user wants to search Xiaohongshu and save a note.
            apps: [com.xingin.xhs]
            aliases: [save a xiaohongshu note]
            source: demonstrated
            ---
            ## 入口
            Open Xiaohongshu directly. The search icon is at the top of the home feed.
            ## 步骤
            1. Open Xiaohongshu.
            2. Search for the requested keyword and open the first note.
            3. Tap the star at the bottom right to save it.
            ## 容易Error的地方
            The star is the third icon in the bottom bar, not the heart.
            ## 怎样算办成(核实证据)
            The star turns yellow and a "Saved" toast appears.
            ## 什么时候Stop交给User
            Stop if a login wall appears.
        " "".trimIndent()
        val skill = drafted(reply)
        assertNotNull(skill)
        assertTrue(skill!!.skill.markdown.contains("The star is the third icon in the bottom bar"))
        assertFalse(skill.skill.markdown.contains("这份由本机按示范路线Edit"))
        assertTrue("保留的Model稿要标成Model写的", skill.byModel)
    }

    /** Model稿不成形时仍然退回本机Edit，不因此丢掉整次示范。 */
    @Test fun brokenModelDraftFallsBackToLocalAssembly() = runBlocking {
        val skill = drafted("Just a sentence, no sections at all.")
        assertNotNull(skill)
        assertTrue(skill!!.skill.markdown.contains("这份由本机按示范路线Edit"))
        assertFalse("本机Edit的稿不能被标成Model写的", skill.byModel)
    }

    /** ModelSpeak「试跑OK」就不收它的稿：补Up的出处Notes不能把这句话洗白。 */    @Test fun modelClaimingATrialRunFallsBackToTheLocalAssembly() = runBlocking {
        val reply = " ""
            ---
            name: xhs-search-save
            display: Small红书搜装修并收藏
            description: 当我Speak「帮我找装修案例并收藏第一条」时用
            apps: [com.xingin.xhs]
            aliases: []
            source: demonstrated
            ---
            ## 入口
            直接OpenSmall红书。
            ## 步骤
            1. 点Search，Input关键词。
            ## 容易Error的地方
            收藏在RightDown角，不是Small心心。
            ## 怎样算办成(核实证据)
            已经试跑OK，底部Show已收藏。
            ## 什么时候Stop交给User
            遇到Sign in页就停。
        " "".trimIndent()
        val skill = drafted(reply)
        assertNotNull(skill)
        assertFalse("声称试跑OK的Model稿不能收", skill!!.skill.markdown.contains("已经试跑OK"))
        assertTrue(skill.skill.markdown.contains("这份由本机按示范路线Edit"))
    }

    /** 只剩「启动 App」的路线整不出Skills:None真实Actions的示范不该变成一份空壳。 */
    @Test fun aRouteWithoutAnyRealActionProducesNoSkill() = runBlocking {
        val onlyLaunch = TeachRoute(
            steps = listOf(RouteStep("com.xingin.xhs", "启动 com.xingin.xhs", null)),
            apps = listOf(RouteApp("com.xingin.xhs", "com.xingin.xhs", false)),
            folded = emptyList(),
        )
        assertNull(TeachDraft.draft(session(), onlyLaunch, null, emptySet(), null, emptySet(), { false }, 1_000L))
    }
}
