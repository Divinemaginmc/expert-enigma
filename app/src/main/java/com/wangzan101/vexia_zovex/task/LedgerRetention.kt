package com.wangzan101.vexia_zovex.task

/** Files账本里已UntilRecordsDefault保留的条数（运行", "送达", "子任务账本共用）。 */
internal const val LEDGER_MAX_ENDED = 500

/**
 * 保留所有未Until的Records和Recent [maxEnded] 条已Until的Records。账本只增不减会让每次Status变化都重写越来越Large的Files；
 * 已Until的按 [records] 的Insert顺序留New删旧，刚Save的 [justSaved] None论在哪个Location都保留，写盘和内存才不会分叉。
 */
internal fun <K, V> retainRecent(
    records: Map<K, V>,
    maxEnded: Int,
    justSaved: Collection<K>,
    isEnded: (V) -> Boolean,
): LinkedHashMap<K, V> {
    val ended = records.filterValues(isEnded).keys
    val excess = ended.size - maxEnded
    if (excess <= 0) return LinkedHashMap(records)
    val keep = justSaved.toHashSet()
    val dropped = ended.asSequence().filter { it !in keep }.take(excess).toHashSet()
    return LinkedHashMap<K, V>().apply {
        records.forEach { (id, value) -> if (id !in dropped) put(id, value) }
    }
}
