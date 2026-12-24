package com.wangzan101.vexia_zovex.knowledge

import com.wangzan101.vexia_zovex.core.learn.knowledge.AppKnowledgeDraft
import com.wangzan101.vexia_zovex.core.learn.knowledge.AppKnowledgeStage
import com.wangzan101.vexia_zovex.core.learn.knowledge.LearnedNote
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class AppKnowledgeFilesTest {
    @get:Rule val tmp = TemporaryFolder()
    private val facts = "- 首页顶部有Search入口。\n- 「我的」页里有Settings。"
    private fun draft(id: String, md: String = facts, lesson: Boolean = false, revises: String? = null) =
        AppKnowledgeDraft(id, "qq", "com.tencent.mobileqq", md, "run-$id", AppKnowledgeStage.Draft, 1, lesson = lesson, revises = revises)

    @Test fun draftTrialVerifiedAndArchive() {
        val files = AppKnowledgeFiles(tmp.root)
        assertTrue(files.putPending(draft("d1")))
        // 同一个 App 至多一份Unknown的
        assertFalse(files.putPending(draft("d2")))
        assertTrue(files.notes().isEmpty())
        assertTrue(File(tmp.root, "knowledge/app-drafts/d1/APP.md").isFile)
        assertTrue(files.approve("d1"))
        assertTrue(files.notes().getValue("qq").trial)
        assertEquals(facts, files.notes().getValue("qq").text)
        assertEquals(AppKnowledgeStage.Verified, files.recordTrial("qq", true)?.stage)
        assertFalse(files.notes().getValue("qq").trial)
        assertTrue(File(tmp.root, "knowledge/app-drafts/archive").listFiles().orEmpty().isNotEmpty())
    }

    private fun verifiedD1(): AppKnowledgeFiles {
        val files = AppKnowledgeFiles(tmp.root)
        files.putPending(draft("d1")); files.approve("d1"); files.recordTrial("qq", true)
        return files
    }

    @Test fun revisionReplacesTheOneInUseOnceItWorks() {
        val files = verifiedD1()
        // In use的那份不挡New的修订
        assertTrue(files.putPending(draft("d2", "$facts\n- Messages页RightUp角的加号能建群。", revises = "d1")))
        assertEquals(facts, files.notes().getValue("qq").text)
        assertTrue(files.approve("d2"))
        // 试用期间注入修订,旧的那份留着
        assertEquals("d2", files.inUse("qq")?.id)
        assertTrue(files.notes().getValue("qq").let { it.trial && it.text.contains("加号") })
        assertEquals(AppKnowledgeStage.Verified, files.all().single { it.id == "d1" }.stage)
        assertEquals(AppKnowledgeStage.Verified, files.recordTrial("qq", true)?.stage)
        assertEquals(AppKnowledgeStage.Archived, files.all().single { it.id == "d1" }.stage)
        assertEquals("d2", files.inUse("qq")?.id)
    }

    @Test fun badTrialOfRevisionRestoresThePreviousNotes() {
        val files = verifiedD1()
        files.putPending(draft("d2", "$facts\n- Messages页RightUp角的加号能建群。", revises = "d1")); files.approve("d2")
        assertEquals(AppKnowledgeStage.Archived, files.recordTrial("qq", false)?.stage)
        assertEquals("d1", files.inUse("qq")?.id)
        assertEquals(LearnedNote(facts, trial = false), AppKnowledgeFiles(tmp.root).notes().getValue("qq"))
        // User把试用Medium的修订Archive也一样
        files.putPending(draft("d3", "- 别的。", revises = "d1")); files.approve("d3"); files.reject("d3")
        assertEquals("d1", files.inUse("qq")?.id)
    }

    @Test fun staleRevisionIsRefused() {
        val files = verifiedD1()
        // 两次运行都对着 d1 起草;先收Down的那份In use之后,另一份过时了
        assertTrue(files.putPending(draft("r1", "- 一。", revises = "d1"))); assertTrue(files.approve("r1"))
        assertFalse(files.putPending(draft("r2", "- 二。", revises = "d1")))
        // 已经存Down的修订过时了(它修订的那份被Archive):收不Down,当场Archive,不再挡这个 App 的New草稿
        assertTrue(files.putPending(draft("r3", "- 三。", revises = "r1")))
        files.reject("r1")
        assertEquals(AppKnowledgeStage.Archived, files.all().single { it.id == "r3" }.stage)
        assertFalse(files.approve("r3"))
        assertEquals("d1", files.inUse("qq")?.id)
        assertTrue(files.putPending(draft("r4", "- 四。", revises = "d1")))
    }

    @Test fun badTrialArchivesDraftsThatRevisedIt() {
        val files = verifiedD1()
        files.putPending(draft("r1", "- 一。", revises = "d1")); files.approve("r1")
        assertTrue(files.putPending(draft("r2", "- 二。", revises = "r1")))
        // 试用不灵,r1 Archive", "Use回 d1:对着 r1 起草的 r2 过时了
        assertEquals(AppKnowledgeStage.Archived, files.recordTrial("qq", false)?.stage)
        assertEquals(AppKnowledgeStage.Archived, files.all().single { it.id == "r2" }.stage)
        assertFalse(files.approve("r2"))
        assertTrue(files.putPending(draft("r3", "- 三。", revises = "d1")))
        assertTrue(files.approve("r3"))
        assertEquals("r3", files.inUse("qq")?.id)
    }

    @Test fun goodTrialKeepsDraftsThatStillMatch() {
        val files = AppKnowledgeFiles(tmp.root)
        files.putPending(draft("a1")); files.approve("a1")
        assertTrue(files.putPending(draft("a2", revises = "a1")))
        // 转正式不UseIn use的那份:a2 照旧Unknown", "收得Down
        assertEquals(AppKnowledgeStage.Verified, files.recordTrial("qq", true)?.stage)
        assertEquals(AppKnowledgeStage.Draft, files.all().single { it.id == "a2" }.stage)
        assertTrue(files.approve("a2"))
    }

    @Test fun failedTrialIsArchivedAndNeverInjected() {
        val files = AppKnowledgeFiles(tmp.root)
        assertTrue(files.putPending(draft("d1")))
        files.approve("d1")
        assertEquals(AppKnowledgeStage.Archived, files.recordTrial("qq", false)?.stage)
        assertTrue(files.notes().isEmpty())
        assertEquals(AppKnowledgeStage.Archived, AppKnowledgeFiles(tmp.root).all().single().stage)
    }

    @Test fun lessonSurvivesOneBadTrial() {
        val files = AppKnowledgeFiles(tmp.root)
        files.putPending(draft("d1", lesson = true)); files.approve("d1")
        assertEquals(AppKnowledgeStage.Trial, files.recordTrial("qq", false)?.stage)
        assertTrue(AppKnowledgeFiles(tmp.root).all().single().lesson)
        assertEquals(AppKnowledgeStage.Archived, files.recordTrial("qq", false)?.stage)
        assertNull(files.inUse("qq"))
    }

    @Test fun olderFullAppMdDraftsInjectOnlyTheirBody() {
        val files = AppKnowledgeFiles(tmp.root)
        files.putPending(draft("d1", "---\nname: qq\npackages: [com.tencent.mobileqq]\n---\n## 是什么\nQQ Apply。")); files.approve("d1")
        assertEquals("## 是什么\nQQ Apply。", files.notes().getValue("qq").text)
    }

    /** 以前的Versions把草稿留着等User在Skills页收Down,那一页NowNone了:Open again存储时照New规矩收Down,几个 App 的各收各的。 */
    @Test fun draftsLeftByAnOlderVersionAreAcceptedWhenTheStoreReopens() {
        val older = AppKnowledgeFiles(tmp.root)
        assertTrue(older.putPending(draft("d1")))
        assertTrue(older.putPending(draft("w1", "- WeChat。").copy(appName = "wechat", packageName = "com.tencent.mm")))
        assertTrue(older.notes().isEmpty())

        val reopened = AppKnowledgeFiles(tmp.root)
        assertTrue(reopened.all().all { it.stage == AppKnowledgeStage.Trial })
        assertEquals(setOf("qq", "wechat"), reopened.notes().keys)
        assertTrue(reopened.notes().values.all { it.trial })
    }

    /** 留Down的是对In use那份的修订:收Down后试用期间顶替它,旧的那份留着(办砸了Use回来),和Now起草完直接收Down一样。 */
    @Test fun leftoverRevisionReplacesTheOneInUseWhileOnTrial() {
        val files = verifiedD1()
        files.putPending(draft("d2", "$facts\n- Messages页RightUp角的加号能建群。", revises = "d1"))
        assertEquals(facts, files.notes().getValue("qq").text)

        val reopened = AppKnowledgeFiles(tmp.root)
        assertEquals("d2", reopened.inUse("qq")?.id)
        assertTrue(reopened.notes().getValue("qq").let { it.trial && it.text.contains("加号") })
        assertEquals(AppKnowledgeStage.Verified, reopened.all().single { it.id == "d1" }.stage)
        assertEquals(AppKnowledgeStage.Archived, reopened.recordTrial("qq", false)?.stage)
        assertEquals("d1", reopened.inUse("qq")?.id)
    }
}
