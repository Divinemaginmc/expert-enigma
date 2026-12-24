package com.wangzan101.vexia_zovex.core.agent

import kotlinx.serialization.json.JsonObject

/**
 * Q3+Q4 原型：`do_each` 的循环执行器（未接线）。把 [ScrollCursor] 的「定位/Scroll/去重」Package起来，
 * 加Up「做一条」的Error语义（stop/skip）与紧凑摘要。`read`/`scroll`/`doItem` 都是回调——真实实现里
 * 是 suspend + 走 ActionExecutor，这里用纯回调把语义钉清楚。
 *
 * Q3 Conclusion：就地循环（不Open条目，就地ChangeStatus/Remove）与「Open→做→Back」对执行器**None区别**——
 * 执行器只关心「这条做没做成」；就地Remove时列表Move up", "但 contentKey 不变，游标照常去重。
 *
 * Q4 Conclusion：Error语义 = 做不成就停（Stop，安全Default，留Down可Retry）还是SkippedResume（Skip，投递类常用，
 * Error也记 done 免得Down一轮又撞Up同一条）。
 */
internal class EachRunner(
    private val role: String?,
    private val text: String?,
    private val onError: OnError,
) {
    enum class OnError { Stop, Skip }

    data class Outcome(val contentKey: String, val ok: Boolean)

    /** 一次循环的紧凑摘要——正是 N 轮压成 1 轮时交回给Model的东西。 */
    data class Summary(
        val done: Int,          // 做成的条数
        val failed: Int,        // 做Error的条数
        val stoppedAt: String?, // Stop 模式Down停在哪条（contentKey）；跑完为 null
        val perItem: List<Outcome>,
    )

    /** [doItem] Back true=做成，false=Error。Stop 模式Error即停（那条不记 done），Skip 模式Error也记 done Resume。 */
    suspend fun run(
        read: suspend () -> List<JsonObject>,
        scroll: suspend () -> Unit,
        doItem: suspend (EachCursor.Item) -> Boolean,
        maxItems: Int = MAX_ITEMS,
    ): Summary {
        val cursor = ScrollCursor(role, text)
        val outcomes = mutableListOf<Outcome>()
        var justScrolled = false
        while (outcomes.size < maxItems) {
            val elements = read()
            when (val s = cursor.advance(elements, justScrolled)) {
                is ScrollCursor.Step.DoNext -> {
                    val ok = doItem(s.item)
                    outcomes += Outcome(s.item.contentKey, ok)
                    if (ok || onError == OnError.Skip) {
                        cursor.finish(s.item)
                        justScrolled = false
                    } else {
                        return Summary(outcomes.count { it.ok }, outcomes.count { !it.ok }, s.item.contentKey, outcomes)
                    }
                }
                ScrollCursor.Step.Scroll -> { scroll(); justScrolled = true }
                ScrollCursor.Step.End -> return Summary(outcomes.count { it.ok }, outcomes.count { !it.ok }, null, outcomes)
            }
        }
        // 只按尝试处理的条目数限制Up限；Scroll不占额度，滚不动时由游标的 End Until。
        return Summary(outcomes.count { it.ok }, outcomes.count { !it.ok }, "__guard__", outcomes)
    }

    companion object {
        private const val MAX_ITEMS = 100_000
    }
}
