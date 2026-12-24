package com.wangzan101.vexia_zovex.core.learn.memory

import com.wangzan101.vexia_zovex.core.model.TokenEstimate

/** [message] 为 null 表示这次NoneMemory可带;[usedIds] 是块里实际列出的条目,顺序同列表。 */
data class MemoryBlock(val message: String?, val usedIds: List<String>)

/**
 * 每个任务的Memory块:作为一条UserMessages放在ConversationsUp文之后", "任务原文之前。
 *
 * 两种给法:
 * - [Mode.Relevant]:Pin的 + 过阈Value的检索结果(已批准的How-tos单列且有Up限),总长受 [MAX_TOKENS] 约束。Memory多的老How-tos。
 * - [Mode.Full]:一条不落全给(How-tos仍受 [MAX_PROCEDURES] 约束),总长受 [FULL_MAX_TOKENS] 约束。
 *
 * 产品的Default是 [Mode.Auto]:Memory加起来没超过 [FULL_MAX_TOKENS] 就全量注入(How-tos也全给),超了才退回检索。
 * Memory本来就不多(几十条", "几千字),而Now的ModelContext动辄几十万;全量注入不会漏,
 * 前缀还固定,命MediumContext缓存后比"每次检索出来的都不一样"更便宜。
 * 但Memory涨到几万字以后全塞会把Context吃光,所以保留检索这条退路。
 */
object MemoryContext {
    const val MAX_TOKENS = 800
    /** 全量注入的总Up限;超过就Speak明该退回检索了(见 [Mode.Auto])。 */
    const val FULL_MAX_TOKENS = 4_000
    /** Context窗口Large时全量注入能放得More;最少仍是 [FULL_MAX_TOKENS],最多 [FULL_CAP_TOKENS]。 */
    const val FULL_CAP_TOKENS = 32_000

    /** 全量注入的Up限跟着Main model窗口走:窗口的 1/16,夹在 [FULL_MAX_TOKENS] 与 [FULL_CAP_TOKENS] 之间;窗口Unknown(≤0)按最SmallValue。 */
    fun fullBudget(contextTokens: Int?): Int =
        ((contextTokens ?: 0) / 16).coerceIn(FULL_MAX_TOKENS, FULL_CAP_TOKENS)
    const val MAX_PINNED = 5
    const val MAX_RELEVANT = 8
    const val MAX_PROCEDURES = 3
    const val MIN_SCORE = 0.5

    /** [Relevant]:只带Pin与检索到的;[Full]:全量(超预算时丢最旧的);[Auto]:能全量就全量,否则退回 [Relevant]。 */
    enum class Mode { Relevant, Full, Auto }

    private const val FACTS_HEADER = "Memories about the user (things the user told you; may be out of date; when they conflict with what the user says now, follow what they say now):"
    const val INFERRED = "inferred"
    private const val INFERRED_MARK = " (your own earlier inference, saved at the user's request; the user did not say this)"
    private const val PROCEDURES_HEADER = "Ways of doing things the user approved (when they conflict with what the user says now, follow what they say now):"

    /**
     * [rewrite]:How-tos里提到的旧Tools名Use成Now的(见 LegacyNames.rewrite);Default原样。
     * [mode] Default保持老的检索行为;产品路径(AgentLoop)显式传 [Mode.Auto]。
     */
    fun build(
        items: List<MemoryItem>,
        goal: String,
        lastUserTurn: String?,
        rewrite: (String) -> String = { it },
        mode: Mode = Mode.Relevant,
        /** Main modelContext窗口(token);决定全量注入的Up限,见 [fullBudget]。 */
        contextTokens: Int? = null,
    ): MemoryBlock {
        val fullMax = fullBudget(contextTokens)
        val active = items.filter { it.status == MemoryStatus.active }
        if (active.isEmpty()) return MemoryBlock(null, emptyList())
        if (mode == Mode.Full) full(active, rewrite, fullMax)?.let { return it }
        // Auto:装得Down就一条不落全给;装不Down(Memory已经很多)退回检索,不硬塞几万字进Context
        if (mode == Mode.Auto) fullIfFits(active, rewrite, fullMax)?.let { return it }

        val query = listOfNotNull(goal, lastUserTurn).joinToString("\n")
        val ranked = MemoryIndex(active).search(query, limit = active.size)
        val score = ranked.associate { it.first.id to it.second }

        // How-tos的Up限把Pin的也算在内
        var procedures = 0
        fun procedureFits(m: MemoryItem) = m.kind != MemoryKind.procedure || procedures < MAX_PROCEDURES

        val pinned = mutableListOf<MemoryItem>()
        for (m in active.filter { it.pinned }
            .sortedWith(compareByDescending<MemoryItem> { score[it.id] ?: 0.0 }.thenByDescending { it.updatedAt })) {
            if (pinned.size == MAX_PINNED) break
            if (!procedureFits(m)) continue
            if (m.kind == MemoryKind.procedure) procedures++
            pinned += m
        }
        val relevant = mutableListOf<MemoryItem>()
        for ((item, s) in ranked) {
            if (s < MIN_SCORE || relevant.size == MAX_RELEVANT) break
            if (item.pinned || !procedureFits(item)) continue
            if (item.kind == MemoryKind.procedure) procedures++
            relevant += item
        }

        // 保留优先级从High到Low:Pin(按分数)在前,相关(按分数)在后;超长从末尾去掉
        val keep = (pinned + relevant).toMutableList()
        while (keep.isNotEmpty()) {
            val (message, ids) = render(keep, rewrite)
            if (TokenEstimate.of(message) <= MAX_TOKENS) return MemoryBlock(message, ids)
            keep.removeAt(keep.lastIndex)
        }
        return MemoryBlock(null, emptyList())
    }

    /**
     * 全量:Pin的在前,其余按UpdateTime倒序;How-tos最多 [MAX_PROCEDURES] 条。
     * 超 [FULL_MAX_TOKENS] 时先丢最旧的普通条目,再丢How-tos;全丢光了还超就Back null(交给检索)。
     */
    private fun full(active: List<MemoryItem>, rewrite: (String) -> String, max: Int): MemoryBlock? {
        val (allFacts, allProcedures) = ordered(active)
        val facts = allFacts.toMutableList()
        val procedures = allProcedures.toMutableList()
        while (facts.isNotEmpty() || procedures.isNotEmpty()) {
            val (message, ids) = render(facts + procedures, rewrite)
            if (TokenEstimate.of(message) <= max) return MemoryBlock(message, ids)
            if (facts.isNotEmpty()) facts.removeAt(facts.lastIndex) else procedures.removeAt(procedures.lastIndex)
        }
        return null
    }

    /**
     * 装得Down才全量;装不DownBack null,由Calls方退回检索。
     * How-tos也一条不落:按UpdateTime截前几条会丢掉和这次任务相关的那条(截断只在检索里按相关度做)。
     */
    private fun fullIfFits(active: List<MemoryItem>, rewrite: (String) -> String, max: Int): MemoryBlock? {
        val (facts, procedures) = ordered(active, maxProcedures = Int.MAX_VALUE)
        val (message, ids) = render(facts + procedures, rewrite)
        return if (TokenEstimate.of(message) <= max) MemoryBlock(message, ids) else null
    }

    private fun ordered(active: List<MemoryItem>, maxProcedures: Int = MAX_PROCEDURES): Pair<List<MemoryItem>, List<MemoryItem>> {
        val sorted = active.sortedWith(compareByDescending<MemoryItem> { it.pinned }.thenByDescending { it.updatedAt })
        return sorted.filter { it.kind != MemoryKind.procedure } to
            sorted.filter { it.kind == MemoryKind.procedure }.take(maxProcedures)
    }

    private fun render(items: List<MemoryItem>, rewrite: (String) -> String): Pair<String, List<String>> {
        val (procedures, facts) = items.partition { it.kind == MemoryKind.procedure }
        val sections = listOf(FACTS_HEADER to facts, PROCEDURES_HEADER to procedures).filter { it.second.isNotEmpty() }
        val message = sections.joinToString("\n\n") { (header, list) ->
            header + "\n" + list.withIndex().joinToString("\n") { (i, m) ->
                "${i + 1}. ${if (m.kind == MemoryKind.procedure) rewrite(m.content) else m.content}" +
                    // Vexia Zovex 自己归纳出来的那几条不是UserSpeak的:这一段的TitleSpeak的是「User告诉You的」,逐条标出来
                    if (m.source.type == INFERRED) INFERRED_MARK else " "
            }
        }
        return message to (facts + procedures).map { it.id }
    }
}
