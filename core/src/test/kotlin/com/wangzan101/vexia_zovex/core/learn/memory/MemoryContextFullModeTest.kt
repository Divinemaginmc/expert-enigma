package com.wangzan101.vexia_zovex.core.learn.memory

import com.wangzan101.vexia_zovex.core.model.TokenEstimate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Memory全量注入(产品的Default:装得Down就一条不落,装不Down才退回检索)。
 */
class MemoryContextFullModeTest {
    @Test fun fullGivesEveryActiveItem() {
        // 与 goal 词面完全None关,以前会被检索丢掉
        val items = (1..12).map { mem("None关事实第${it}条:UserWeekends去爬山") }
        val block = MemoryContext.build(items, goal = "帮我点个外卖", lastUserTurn = null, mode = MemoryContext.Mode.Full)
        assertEquals(items.map { it.id }.toSet(), block.usedIds.toSet())
        assertEquals(12, block.usedIds.size)
    }

    @Test fun autoGivesEveryItemWhenItFits() {
        val items = (1..30).map { mem("事实第${it}条") }
        val block = MemoryContext.build(items, goal = "随便", lastUserTurn = null, mode = MemoryContext.Mode.Auto)
        assertEquals(30, block.usedIds.size)
    }

    @Test fun autoFallsBackToRelevantWhenTooBig() {
        val filler = "很".repeat(120)
        // 只有前 8 条讲外卖:退回检索时应当挑出它们,而不是因为每条都带同一个词就一条也不给
        val items = (1..120).map { mem("第${it}条$filler", keywords = if (it <= 8) listOf("外卖") else emptyList()) }
        val block = MemoryContext.build(items, goal = "点外卖", lastUserTurn = null, mode = MemoryContext.Mode.Auto)
        assertTrue(block.usedIds.size in 1..MemoryContext.MAX_RELEVANT)
        val message = block.message
        assertNotNull(message)
        assertTrue(TokenEstimate.of(message!!) <= MemoryContext.MAX_TOKENS)
    }

    @Test fun fullBudgetFollowsTheContextWindow() {
        assertEquals(MemoryContext.FULL_MAX_TOKENS, MemoryContext.fullBudget(null))
        assertEquals(MemoryContext.FULL_MAX_TOKENS, MemoryContext.fullBudget(32_000))
        assertEquals(16_000, MemoryContext.fullBudget(256_000))
        assertEquals(MemoryContext.FULL_CAP_TOKENS, MemoryContext.fullBudget(1_000_000))
        // Small窗口放不Down的那批,Large窗口照样全量给
        val filler = "很".repeat(120)
        val items = (1..120).map { mem("第${it}条$filler") }
        val small = MemoryContext.build(items, goal = "随便", lastUserTurn = null, mode = MemoryContext.Mode.Auto, contextTokens = 64_000)
        val large = MemoryContext.build(items, goal = "随便", lastUserTurn = null, mode = MemoryContext.Mode.Auto, contextTokens = 1_000_000)
        assertTrue(small.usedIds.size < items.size)
        assertEquals(items.size, large.usedIds.size)
    }

    @Test fun fullDropsOldestFactsBeforePinned() {
        val filler = "很".repeat(120)
        val pinned = mem("Pin的住址在张江$filler", pinned = true)
        val facts = (1..80).map { mem("第${it}条$filler") }
        val block = MemoryContext.build(facts + pinned, goal = "随便", lastUserTurn = null, mode = MemoryContext.Mode.Full)
        assertTrue(pinned.id in block.usedIds)
        assertTrue(TokenEstimate.of(block.message!!) <= MemoryContext.FULL_MAX_TOKENS)
        assertTrue(block.usedIds.size < facts.size)
    }

    @Test fun pendingNeverInjected() {
        val pending = mem("还没批准的How-tos", kind = MemoryKind.procedure, status = MemoryStatus.pending)
        assertNull(MemoryContext.build(listOf(pending), "随便", null, mode = MemoryContext.Mode.Full).message)
    }

    // Automatic模式装得Down时How-tos也全给:按UpdateTime截前几条可能正OK丢掉这次用得Up的那条
    @Test fun autoGivesEveryProcedureWhenItFits() {
        val procs = (1..6).map { mem("How-tos$it", kind = MemoryKind.procedure) }
        val block = MemoryContext.build(procs, "随便", null, mode = MemoryContext.Mode.Auto)
        assertEquals(procs.map { it.id }.toSet(), block.usedIds.toSet())
    }

    @Test fun fullKeepsProceduresCapped() {
        val procs = (1..6).map { mem("How-tos$it", kind = MemoryKind.procedure) }
        val block = MemoryContext.build(procs, "随便", null, mode = MemoryContext.Mode.Full)
        assertEquals(MemoryContext.MAX_PROCEDURES, block.usedIds.size)
    }
}
