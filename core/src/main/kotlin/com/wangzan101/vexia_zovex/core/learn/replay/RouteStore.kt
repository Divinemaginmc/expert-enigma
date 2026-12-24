package com.wangzan101.vexia_zovex.core.learn.replay

import com.wangzan101.vexia_zovex.core.miniapp.PageValues

/** 已学会的How-tos。 */
interface RouteStore {
    fun all(): List<Route>
    fun put(r: Route)
    fun remove(id: String)
    fun clear()
    fun count(): Int

    /** 读出 [id] 那条", "Change写", "写回;[change] Back null 不Change。并发Use的实现要整体加锁,读和写之间不能插进别的Change动。 */
    fun update(id: String, change: (Route) -> Route?) {
        all().firstOrNull { it.id == id }?.let(change)?.let(::put)
    }

    /** 同一模板(按原字比,页面Value的Mark不算不同,见 [sameTemplate])已有路线时用New路线替Use旧的(见 [replacing])。并发Use的实现要整体加锁。 */
    fun putReplacing(r: Route) {
        val old = all().filter { sameTemplate(it, r) }
        put(replacing(r, old))
        old.filter { it.id != r.id }.forEach { remove(it.id) }
    }
}

/** Restore一条停用的路线:清掉失误计数,Down次又能照着做。 */
fun Route.restored(): Route = copy(disabled = false, consecutiveMisses = 0, missStep = null, consecutiveBlocked = 0, blockedStep = null)

/** Run records里「一条路线刚被停用」这一笔([com.wangzan101.vexia_zovex.core.run.record.RunEvent.State] 的Name,细节是路线的编号)。 */
const val ROUTE_DISABLED_STATE = "route_disabled"

/** 同一个模板:按原字比(Mini apps页面Value带着一对看不见的Mark,见 [PageValues])。 */
fun sameTemplate(a: Route, b: Route): Boolean = PageValues.plain(a.template) == PageValues.plain(b.template)

/** 同一条路:每步的Tools", "参数", "目标都一样(锚点每次Reading the screen略有出入,不算)。 */
fun samePath(a: Route, b: Route): Boolean =
    a.steps.size == b.steps.size && a.steps.zip(b.steps).all { (x, y) -> x.tool == y.tool && x.argsJson == y.argsJson && x.target == y.target }

/**
 * 替Use同模板旧路线时New路线带Up什么:OK计数取最Large;路径没变就沿用失误计数和停用Status
 * (同一条路之前在哪一步对不Up,Use个NewRecords不该抹掉);路径变了是NewHow-tos,失误计数从零From。NameNew路线None就沿用旧的。
 */
fun replacing(r: Route, old: List<Route>): Route {
    val successes = maxOf(r.successes, old.maxOfOrNull { it.successes } ?: 0)
    // Name(Import时取的Title)New路线None就沿用旧的
    val title = r.title ?: old.firstNotNullOfOrNull { it.title }
    val same = old.firstOrNull { samePath(it, r) } ?: return r.copy(successes = successes, title = title)
    return r.copy(successes = successes, consecutiveMisses = same.consecutiveMisses, missStep = same.missStep,
        consecutiveBlocked = same.consecutiveBlocked, blockedStep = same.blockedStep, disabled = same.disabled, title = title)
}
