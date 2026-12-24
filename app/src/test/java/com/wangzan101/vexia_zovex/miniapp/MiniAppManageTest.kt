package com.wangzan101.vexia_zovex.miniapp

import com.wangzan101.vexia_zovex.core.miniapp.ActionResult
import com.wangzan101.vexia_zovex.core.miniapp.FeedDecl
import com.wangzan101.vexia_zovex.core.miniapp.FeedOn
import com.wangzan101.vexia_zovex.core.miniapp.FeedState
import com.wangzan101.vexia_zovex.core.miniapp.LogLine
import com.wangzan101.vexia_zovex.core.miniapp.NotificationOn
import com.wangzan101.vexia_zovex.core.miniapp.ScheduleOn
import com.wangzan101.vexia_zovex.miniapp.ui.FeedControl
import com.wangzan101.vexia_zovex.miniapp.ui.LogBatch
import com.wangzan101.vexia_zovex.miniapp.ui.LogSource
import com.wangzan101.vexia_zovex.miniapp.ui.UndoOutcome
import com.wangzan101.vexia_zovex.miniapp.ui.feedControl
import com.wangzan101.vexia_zovex.miniapp.ui.logBatches
import com.wangzan101.vexia_zovex.miniapp.ui.logSource
import com.wangzan101.vexia_zovex.miniapp.ui.shownApps
import com.wangzan101.vexia_zovex.miniapp.ui.undoOutcome
import org.junit.Assert.assertEquals
import org.junit.Test

/** 管理页（Data source", "Change log）里不碰安卓的规则。 */
class MiniAppManageTest {
    @Test fun undoOutcomeIsHonest() {
        assertEquals(UndoOutcome.Done, undoOutcome(ActionResult.Wrote(5, "undo", listOf(1L))))
        // Skipped了之后又Change过的字段：不能只Speak「Undone」
        assertEquals(UndoOutcome.Partial, undoOutcome(ActionResult.Wrote(5, "undo", listOf(1L), "skipped later edits: amount")))
        // UndoInsert时那一行后来Change过：行删了", "Change动跟着没了，不Speak成「之后又Change过的没动」；和真Skipped的混在一起时仍是一部分
        assertEquals(UndoOutcome.EditsRemoved, undoOutcome(ActionResult.Wrote(5, "undo", listOf(1L), "removed later edits: note")))
        assertEquals(UndoOutcome.Partial, undoOutcome(ActionResult.Wrote(5, "undo", listOf(1L, 2L), "skipped later edits: entries#2.amount; removed later edits: entries#1.note")))
        assertEquals(UndoOutcome.AlreadyUndone, undoOutcome(ActionResult.Rejected("already_undone", "x")))
        assertEquals(UndoOutcome.NothingLeft, undoOutcome(ActionResult.Rejected("nothing_to_undo", "x")))
        assertEquals(UndoOutcome.Failed, undoOutcome(ActionResult.Rejected("no_batch", "x")))
        assertEquals(UndoOutcome.Failed, undoOutcome(null))
    }

    @Test fun sourcesAreNamedByKind() {
        assertEquals(LogSource.You, logSource("user"))
        assertEquals(LogSource.Vexia Zovex, logSource("vexia_zovex:run-1"))
        assertEquals(LogSource.Computer, logSource("mcp"))
        assertEquals(LogSource.Feed, logSource("feed:bank"))
        assertEquals(LogSource.Script, logSource("script:categorize"))
        assertEquals(LogSource.Import, logSource("import"))
        assertEquals(LogSource.Other, logSource("something"))
    }

    @Test fun linesOfOneBatchBecomeOneRowAndOnlyOthersWritesCanBeUndone() {
        val lines = listOf(
            LogLine(4, 400, "feed:bank", "add", "insert", "entries", "entries +2"),
            LogLine(4, 400, "feed:bank", "tag", "insert", "tags", "tags +1"),
            LogLine(3, 300, "vexia_zovex:r1", "add", "insert", "entries", "entries +1"),
            LogLine(2, 200, "user", "add", "insert", "entries", "entries +1"),
        )
        assertEquals(
            listOf(
                LogBatch(4, 400, "feed:bank", listOf("add", "tag"), listOf("entries +2", "tags +1"), undoable = true),
                // 已经Undo过的不再给Undo；User自己写的本来就不给
                LogBatch(3, 300, "vexia_zovex:r1", listOf("add"), listOf("entries +1"), undoable = false),
                LogBatch(2, 200, "user", listOf("add"), listOf("entries +1"), undoable = false),
            ),
            logBatches(lines, undone = setOf(3L)),
        )
    }

    @Test fun notificationFeedWithoutAccessAsksForItFirst() {
        assertEquals(FeedControl.GrantAccess, feedControl(notification = true, enabled = false, authorized = false))
        // 已经开着的照样能关掉
        assertEquals(FeedControl.Switch, feedControl(notification = true, enabled = true, authorized = false))
        assertEquals(FeedControl.Switch, feedControl(notification = true, enabled = false, authorized = true))
        assertEquals(FeedControl.Switch, feedControl(notification = false, enabled = false, authorized = false))
    }

    @Test fun boundAppsWinOverTheManifestsApps() {
        val feed = FeedDecl("notice", "取件码", FeedOn(notification = NotificationOn(listOf("com.courier"), "x")), "add")
        assertEquals(listOf("com.courier"), shownApps(null, feed))
        assertEquals(listOf("com.courier"), shownApps(FeedState(), feed))
        assertEquals(listOf("com.mine"), shownApps(FeedState(apps = listOf("com.mine")), feed))
        val timed = FeedDecl("daily", "Daily", FeedOn(schedule = ScheduleOn(everyMinutes = 60)), "add")
        assertEquals(emptyList<String>(), shownApps(FeedState(apps = listOf("com.mine")), timed))
    }
}
