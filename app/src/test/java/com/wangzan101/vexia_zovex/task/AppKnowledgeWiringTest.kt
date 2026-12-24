package com.wangzan101.vexia_zovex.task

import com.wangzan101.vexia_zovex.i18n.EnglishTexts
import com.wangzan101.vexia_zovex.core.agent.FailKind
import com.wangzan101.vexia_zovex.core.agent.RunOutcome
import com.wangzan101.vexia_zovex.core.agent.TaskState
import com.wangzan101.vexia_zovex.core.assembly.knownTools
import com.wangzan101.vexia_zovex.core.learn.knowledge.AppKnowledgeDrafter
import com.wangzan101.vexia_zovex.core.learn.knowledge.AppKnowledgeDraft
import com.wangzan101.vexia_zovex.core.learn.knowledge.AppKnowledgeStage
import com.wangzan101.vexia_zovex.core.learn.knowledge.KnowledgeStore
import com.wangzan101.vexia_zovex.core.learn.knowledge.GuideCatalog
import com.wangzan101.vexia_zovex.core.screen.observation.Place
import com.wangzan101.vexia_zovex.core.run.record.RunEvent
import com.wangzan101.vexia_zovex.core.run.RunOrigin
import com.wangzan101.vexia_zovex.knowledge.AppKnowledgeFiles
import com.wangzan101.vexia_zovex.settings.MemorySwitches
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class AppKnowledgeWiringTest {
    @get:Rule val texts = EnglishTexts()

    @get:Rule val tmp = TemporaryFolder()
    private val knowledge = KnowledgeStore(KnowledgeStore.loadBundled())
    private val facts = "- 首页顶部的Search框进入Search页,结果分商品和User两个标签。"
    private val more = "$facts\n- 「我的」页里的「我发布的」列出自己挂出的商品。"
    private val unreviewed = TaskState.Succeeded("已View", verified = false, reviewed = false)

    private fun runEvents(trial: Boolean = false, steps: Int = 5): List<RunEvent> {
        val out = mutableListOf<RunEvent>(RunEvent.Observed(1, 1, "闲鱼首页", place = Place.app("com.taobao.idlefish")))
        listOf("phone_launch_app", "phone_tap", "phone_tap", "phone_scroll", "phone_tap").take(steps).forEachIndexed { i, name ->
            out += RunEvent.ModelReply((i + 2).toLong(), i + 1, " ", name,
                if (i == 0) " ""{"package":"com.taobao.idlefish"}" "" else " ""{"x":500,"y":500}" "", null, null, null)
            out += RunEvent.ToolResult((i + 20).toLong(), i + 1, name, " ""{"ok":true}" "", true, null)
        }
        if (trial) out += RunEvent.State(99, "knowledge_trial_used", "xianyu")
        out += RunEvent.TaskEnded(100, "succeeded", "done")
        return out
    }

    private fun aftermath(events: List<RunEvent>, end: TaskState = unreviewed, outcome: RunOutcome = RunOutcome.Done, origin: RunOrigin = RunOrigin.Ui) =
        RunAftermath("c1", "r1", "View闲鱼", end, emptyList(), emptyList(), emptyList(), emptySet(), knownTools(), { events },
            origin = origin, knowledge = knowledge, outcome = outcome)

    private var seq = 0
    private fun learning(files: AppKnowledgeFiles, model: TextModel, learn: Boolean = true) = RunLearning(MemorySwitches(learnSkills = learn), null, MapSkills(),
        GuideCatalog.loadBundled(), null, null, { "d${++seq}" }, appDrafter = AppKnowledgeDrafter(model), appDrafts = files)

    /** 起草OK直接进试用,不问User", "结果卡片Up也不Speak;用它办成就转正式。 */
    @Test fun draftGoesStraightToTrialThenDoneTrialVerifies() = runBlocking {
        val files = AppKnowledgeFiles(tmp.root)
        val learning = learning(files, TextModel(facts))
        val notes = learning.learn(aftermath(runEvents()))
        assertEquals(AppKnowledgeStage.Trial, files.all().single().stage)
        assertTrue(notes.skillNotes.isEmpty())
        assertTrue(files.notes().getValue("xianyu").trial)
        // 判Down来办成", "没跑Check:试用转正式
        learning.learn(aftermath(runEvents(trial = true, steps = 1)))
        assertEquals(AppKnowledgeStage.Verified, files.all().single().stage)
    }

    @Test fun failedRunLearnsALessonAndLaterRevisionReplaces() = runBlocking {
        val files = AppKnowledgeFiles(tmp.root)
        val gaveUp = TaskState.Failed("找不到「我发布的」入口", FailKind.GaveUp)
        learning(files, TextModel(facts)).learn(aftermath(runEvents(steps = 3), gaveUp, RunOutcome.Unknown))
        val first = files.all().single()
        assertTrue(first.lesson)
        assertEquals(AppKnowledgeStage.Trial, first.stage)
        // 再来一次:对In use的那份起草修订,也直接试用
        learning(files, TextModel(more)).learn(aftermath(runEvents()))
        val revision = files.all().single { it.id != first.id }
        assertEquals(first.id, revision.revises)
        assertEquals(AppKnowledgeStage.Trial, revision.stage)
    }

    /**
     * 以前的Versions把草稿留着等User在Skills页收Down,那一页NowNone了。升级前留Down的草稿在Open again存储时照New规矩收Down:
     * 留着的话这个 App 的知识既不注入,又会挡住往后的起草(draftApps 见到Unknown的就不再起草)。
     */
    @Test fun draftsLeftByAnOlderVersionGoToTrialAndStopBlockingNewOnes() = runBlocking {
        val dir = tmp.newFolder()
        val older = AppKnowledgeFiles(dir)
        assertTrue(older.putPending(AppKnowledgeDraft("old", "xianyu", "com.taobao.idlefish", facts, "r0", AppKnowledgeStage.Draft, 1)))
        assertTrue(older.notes().isEmpty())

        val files = AppKnowledgeFiles(dir)
        val model = TextModel(more)
        learning(files, model).learn(aftermath(runEvents()))
        assertEquals(AppKnowledgeStage.Trial, files.all().single { it.id == "old" }.stage)
        // 没被旧草稿挡住:对着它起草了修订,直接试用
        assertEquals("old", files.all().single { it.id != "old" }.revises)
        assertTrue(model.requests.isNotEmpty())
    }

    @Test fun notLearnedWhenOffCancelledOrNotFromChat() = runBlocking {
        for ((a, learn) in listOf(
            aftermath(runEvents()) to false,
            aftermath(runEvents(), TaskState.Cancelled, RunOutcome.Unknown) to true,
            aftermath(runEvents(), origin = RunOrigin.Trigger) to true,
        )) {
            val files = AppKnowledgeFiles(tmp.newFolder())
            val model = TextModel(facts)
            learning(files, model, learn).learn(a)
            assertTrue(files.all().isEmpty() && model.requests.isEmpty())
        }
    }
}
