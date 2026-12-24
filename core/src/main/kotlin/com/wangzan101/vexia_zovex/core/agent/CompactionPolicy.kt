package com.wangzan101.vexia_zovex.core.agent

/**
 * 一个Model的压缩记账:本任务是否已Change成狠压缩(Model报过超长),Up一次Send时折叠了几步", "用的什么力度。
 * 每个Model各一份,Light model的压缩不连累Main model。
 */
internal data class CompactionState(val aggressive: Boolean = false, val lastFolded: Int = 0, val lastAggressive: Boolean = false)

/** 压缩时机:什么时候记一条压缩事件", "Context超长时还要不要压得更狠再发。纯函数。 */
internal object CompactionPolicy {
    /** 这次Send时折叠了 [folded] 步。Back之后的记账,以及要不要记一条压缩事件(折叠的Stepsor力度变了才记)。 */
    fun sent(s: CompactionState, folded: Int): Pair<CompactionState, Boolean> {
        val report = folded > 0 && (folded != s.lastFolded || s.aggressive != s.lastAggressive)
        return s.copy(lastFolded = folded, lastAggressive = s.aggressive) to report
    }

    /**
     * Model报Context超长。每次超长只Resend一次:[retried] 为真(这次Calls已因超长Resend过)就不再发;
     * 否则 [shrinks] 从完整历史重New狠压一次,压得比刚Send的Small才Resend(Up次狠压之后历史又长了也算)。之后一律狠压缩。
     */
    fun overflow(s: CompactionState, retried: Boolean, shrinks: () -> Boolean): Pair<CompactionState, Boolean> =
        s.copy(aggressive = true) to (!retried && shrinks())
}
