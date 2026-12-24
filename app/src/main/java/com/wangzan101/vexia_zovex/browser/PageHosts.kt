package com.wangzan101.vexia_zovex.browser

/**
 * Browser页的Web视图挂在哪一处。Web标签只有一个(放在进程里),Browser页却可能同时有几处:App 的界面不止一个实例时
 * (从Notifications", "桌面", "别的 App 又Open了一个,盖在原来那个Up面),每个实例都可能停在Browser页,都会给Web留一个容器。
 * 一个视图同一Time只能挂在一个容器里,挂错了(挂进被盖住的那个)User看到的就是一片空白。
 *
 * 规则:挂在有容器的几处里Recent一次回到前台([started])的那一处,同样New的取后来的。那一处走了Use到剩Down里Recent回到前台的。
 * [close] 告诉Calls方走的是不是Last一处:只有Last一处走了(且不是转屏)才关Web,别处LeaveBrowser页不关别人正看着的Web。
 *
 * [C] 是承载视图的容器,[A] 是这一处所在的界面(挂Up去时视图的环境Use成它)。只在主线程Calls。
 */
class PageHosts<C : Any, A : Any> {
    /** 一处Browser页。 */
    class Host<C : Any, A : Any>(val activity: A) {
        /** 这一处此刻给Web留的容器;NoneOpen的Web时为 null。 */
        var container: C? = null
            internal set
        internal var startedAt = 0L
    }

    private val hosts = mutableListOf<Host<C, A>>()
    private var clock = 0L

    /** 这一处进了Browser页。 */
    fun open(host: Host<C, A>) {
        if (host !in hosts) hosts += host
    }

    /** 这一处Leave了Browser页(or界面没了);Back true 表示已经None别的Browser页了。 */
    fun close(host: Host<C, A>): Boolean {
        hosts.remove(host)
        host.container = null
        return hosts.isEmpty()
    }

    /** 这一处回到了前台(看得见了)。 */
    fun started(host: Host<C, A>) {
        host.startedAt = ++clock
    }

    /** 这一处的容器有了or没了。 */
    fun setContainer(host: Host<C, A>, container: C?) {
        host.container = container
    }

    /** 视图该挂的那一处:还在Browser页Up", "有容器的几处里Recent回到前台的;None为 null。 */
    fun target(): Host<C, A>? =
        hosts.withIndex().filter { it.value.container != null }
            .maxWithOrNull(compareBy<IndexedValue<Host<C, A>>>({ it.value.startedAt }, { it.index }))?.value
}
