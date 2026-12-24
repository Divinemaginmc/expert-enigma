package com.wangzan101.vexia_zovex.cap.phone.display

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * 用到时才建的Virtual display:任务第一次Open app", "or第一次用System command", "事件Tools时由 [get] 建OK,之后一直是同一块;纯Conversations的任务从头到尾不建。
 * [width]", "[height] 是将要建的屏的尺寸,屏还没建时Reading the screen用它们报尺寸。
 * 泛型只为让单元Test能Use成假对象,产品里是 [LazyAgentDisplay]。
 */
class LazyDisplay<T : Any>(width: Int, height: Int, private val sizeOf: ((T) -> Pair<Int, Int>)? = null, private val create: suspend () -> T) {
    private val initialWidth = width
    private val initialHeight = height
    val width: Int get() = made?.let { sizeOf?.invoke(it)?.first } ?: initialWidth
    val height: Int get() = made?.let { sizeOf?.invoke(it)?.second } ?: initialHeight
    private val lock = Mutex()
    @Volatile private var made: T? = null

    /** 已经建OK屏;还没建时为 null。不会去建。 */
    val current: T? get() = made

    /** 取屏,第一次调Time taken建;建Error抛出,Down次再调会Retry。 */
    suspend fun get(): T = made ?: lock.withLock { made ?: create().also { made = it } }
}

typealias LazyAgentDisplay = LazyDisplay<AgentDisplay>
