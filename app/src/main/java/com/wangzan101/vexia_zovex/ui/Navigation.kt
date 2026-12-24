package com.wangzan101.vexia_zovex.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedContentScope
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.SaveableStateHolder
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.IntOffset
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexMotion
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexTheme

/** App 里的页面。Conversations是根页面,其余都从它(or从Settings)进去,Back时回到进来的那一页。 */
enum class Route { Chat, Settings, Memory, Skills, Plans, Browser, Files, Run, Source, PhoneSetup, Models, Usage, SpeechModel, VoiceModel, ImageModel, Welcome, ModelSetup, About, License, UpdateMirrors, Teach, Calls, Report, Playback, Persona, VoiceCatalog, RealtimeVoice, VoiceServices, CallMode, CallThink, VoiceCall, VideoModel, VoicePacks, MiniApps, Skydive }

/** 页面的整体样式。 */
enum class PageStyle {
    /** 简约列表:浅灰页面", "纯白分组(Settings和从Settings", "Sidebar进去的列表页)。 */
    PlainList,
    /** 页面自己定样式:Conversations页", "通话", "Up手流程", "Run records这类不是分组列表的页。 */
    Own,
}

/**
 * 每个页面用哪种样式,只在这里定,`VexiaZovexRoot` 按它统一套Up,页面和Calls处不再各自Package一层。
 * 写成穷举的 when:New加页面时编译会要求在这里选一种,不会漏。
 */
val Route.style: PageStyle
    get() = when (this) {
        Route.Settings, Route.Models, Route.Usage, Route.SpeechModel, Route.VoiceModel, Route.ImageModel, Route.VideoModel,
        Route.VoicePacks, Route.VoiceServices, Route.VoiceCatalog, Route.RealtimeVoice, Route.CallMode, Route.CallThink,
        Route.Persona, Route.About, Route.License, Route.UpdateMirrors, Route.Browser, Route.Files, Route.Memory, Route.Skills,
        Route.Plans, Route.MiniApps, Route.PhoneSetup, Route.Teach, Route.Calls,
        -> PageStyle.PlainList
        Route.Chat, Route.Welcome, Route.ModelSetup, Route.VoiceCall, Route.Run, Route.Source,
        Route.Report, Route.Playback, Route.Skydive,
        -> PageStyle.Own
    }

/** 按 [style] 给页面套Up对应的配色和组件样式。 */
@Composable
fun RouteStyle(style: PageStyle, content: @Composable () -> Unit) {
    when (style) {
        PageStyle.PlainList -> com.wangzan101.vexia_zovex.ui.components.PlainListTheme(content)
        PageStyle.Own -> content()
    }
}

/**
 * 页面栈:最底Down永远是Conversations页。[push] 进一页,[back] 回Up一页(已在Conversations页时Back false,交给系统退出)。
 * Back键和页面Up的Back按钮走同一个 [back],所以两者总是一致。
 */
@Stable
class NavStack(initial: List<Route> = listOf(Route.Chat), fromDrawer: Boolean = false) {
    var stack: List<Route> by mutableStateOf(normalize(initial))
        private set

    /** 这一串页面是从Sidebar进去的:退Back to chat页时要回到Open的Sidebar。 */
    private var fromDrawer = fromDrawer && stack.size > 1

    /** 刚从Sidebar进去的页面退回到了Conversations页,Sidebar该Open again;Open后调 [drawerReopened]。 */
    var reopenDrawer: Boolean by mutableStateOf(false)
        private set

    /** 每次外部跳转or系统Share回到Conversations页时递增,让已Expand的Sidebar一并Collapse。 */
    var resetSerial: Int by mutableStateOf(0)
        private set

    val current: Route get() = stack.last()
    val canGoBack: Boolean get() = stack.size > 1

    /** 进一页;已经在这一页时不重复压栈。 */
    fun push(route: Route) {
        if (route == Route.Chat) return reset()
        if (current != route) stack = stack + route
    }

    /** 从Sidebar进一页:之后一路退Back to chat页时,Sidebar是Open的。 */
    fun pushFromDrawer(route: Route) {
        fromDrawer = true
        push(route)
    }

    fun back(): Boolean {
        if (!canGoBack) return false
        stack = stack.dropLast(1)
        if (!canGoBack && fromDrawer) {
            fromDrawer = false
            reopenDrawer = true
        }
        return true
    }

    /** 把 [route] 摆到最Up面:它已在栈里就退回到它(Up面的页面关掉),不在就压进去。 */
    fun bringToTop(route: Route) {
        if (route == Route.Chat) return reset()
        val at = stack.indexOf(route)
        stack = if (at < 0) stack + route else stack.take(at + 1)
    }

    /** [route] Leave页面栈:在最Up面时就是退一页,压在Down面时把它抽掉;不在栈里不动。 */
    fun leave(route: Route) {
        if (route == Route.Chat || route !in stack) return
        if (current == route) back() else stack = stack - route
    }

    fun drawerReopened() {
        reopenDrawer = false
    }

    /** 只留Conversations页和 [route] 两层(首次Up手的每一步用)。 */
    fun show(route: Route) {
        fromDrawer = false
        stack = normalize(listOf(route))
    }

    /** 回到Conversations页(Open某个Conversations时)。 */
    fun reset() {
        fromDrawer = false
        reopenDrawer = false
        stack = listOf(Route.Chat)
        resetSerial++
    }

    companion object {
        private const val DRAWER_MARK = "fromDrawer"

        private fun normalize(list: List<Route>): List<Route> =
            listOf(Route.Chat) + list.filter { it != Route.Chat }

        val Saver: Saver<NavStack, ArrayList<String>> = Saver(
            save = { ArrayList(it.stack.map(Route::name) + listOfNotNull(DRAWER_MARK.takeIf { _ -> it.fromDrawer })) },
            restore = { names ->
                NavStack(names.mapNotNull { n -> Route.entries.firstOrNull { it.name == n } }, fromDrawer = DRAWER_MARK in names)
            },
        )
    }
}

@Composable
fun rememberNavStack(first: Route = Route.Chat): NavStack =
    rememberSaveable(saver = NavStack.Saver) { NavStack(listOf(first)) }

/**
 * Use页时各页的界面Status(ScrollLocation", "Input框", "Expand的子页……)。规则跟Back栈一致:
 * 页面还压在栈里(比Current页浅)时留着,按Back回去原样Restore;退出栈(Back到更浅的页", "同层Use成别的页)就丢掉,
 * Down次从入口重New进来是New的一页。[keep] 为真的页面一直留着(Conversations页", "个人助理这类根页面来回切)。
 *
 * 由Calls方 remember 在Use页动效外面:页面框架(Sidebar常驻/抽屉)Use形态时 [NavSlide] 会重New组合,Status不能跟着丢。
 */
@Stable
class PageStates internal constructor(
    internal val holder: SaveableStateHolder,
    private val depths: HashMap<String, Int>,
    private val keep: (String) -> Boolean,
) {
    /** 进入 [key] 这一页(层级 [depth]):同层及更深的Other页已出栈,扔掉它们存着的Status。 */
    internal fun enter(key: String, depth: Int) {
        for (gone in stalePages(depths, key, depth, keep)) {
            depths -= gone
            holder.removeState(gone)
        }
        depths[key] = depth
    }

    internal companion object {
        /** 进入 [key]/[depth] 时该丢掉的页面:层级不比它浅", "不是它自己", "也不是常驻页。 */
        fun stalePages(known: Map<String, Int>, key: String, depth: Int, keep: (String) -> Boolean): List<String> =
            known.filter { (k, d) -> k != key && d >= depth && !keep(k) }.keys.toList()

        val DepthsSaver: Saver<HashMap<String, Int>, ArrayList<String>> = Saver(
            save = { m -> ArrayList(m.map { (k, d) -> "$d:$k" }) },
            restore = { list -> HashMap(list.associate { it.substringAfter(':') to it.substringBefore(':').toInt() }) },
        )
    }
}

@Composable
fun rememberPageStates(keep: (String) -> Boolean = { false }): PageStates {
    val holder = rememberSaveableStateHolder()
    val depths = rememberSaveable(saver = PageStates.DepthsSaver) { HashMap() }
    return remember(holder, depths) { PageStates(holder, depths, keep) }
}

/**
 * 页面切Use的Swipe推入过渡:[depth] 变深时New页从Right滑入", "旧页Small幅Left移(视差),变浅时反向。
 * 同级替Use按推入处理;系统关了动画([VexiaZovexTheme.reduceMotion])时直接替Use。
 * Content里要用 [targetState] 的Value(动画期间旧页还在),别读导航的RealtimeStatus。
 *
 * 给了 [states] 时每页的界面Status按 [pageKey] 存进去(规则见 [PageStates]),[pageKey] 相同视为同一页:
 * 只是页面Data变了不重演Use页动效,也不会两份同名页同时在组合树里。
 */
@Composable
fun <T> NavSlide(
    targetState: T,
    depth: (T) -> Int,
    modifier: Modifier = Modifier,
    states: PageStates? = null,
    pageKey: (T) -> String = { it.toString() },
    content: @Composable AnimatedContentScope.(T) -> Unit,
) {
    val reduce = VexiaZovexTheme.reduceMotion
    if (states != null) {
        val key = pageKey(targetState)
        val level = depth(targetState)
        SideEffect { states.enter(key, level) }
    }
    AnimatedContent(
        targetState = targetState,
        modifier = modifier,
        transitionSpec = {
            if (reduce) {
                fadeIn(snap()) togetherWith fadeOut(snap())
            } else {
                val slide = tween<IntOffset>(VexiaZovexMotion.PAGE_MS, easing = VexiaZovexMotion.Decelerate)
                val forward = depth(targetState) >= depth(initialState)
                val spec = if (forward) {
                    (slideInHorizontally(slide) { it } + fadeIn(tween(140, easing = VexiaZovexMotion.Decelerate))) togetherWith
                        (slideOutHorizontally(slide) { -it / VexiaZovexMotion.NAV_PARALLAX } + fadeOut(tween(200, easing = VexiaZovexMotion.Decelerate)))
                } else {
                    (slideInHorizontally(slide) { -it / VexiaZovexMotion.NAV_PARALLAX } + fadeIn(tween(180, easing = VexiaZovexMotion.Decelerate))) togetherWith
                        (slideOutHorizontally(slide) { it } + fadeOut(tween(VexiaZovexMotion.PAGE_MS, easing = VexiaZovexMotion.Decelerate)))
                }
                spec.apply { targetContentZIndex = if (forward) 1f else -1f }
            }
        },
        label = "nav-slide",
        contentKey = { if (states != null) pageKey(it) else it },
    ) { page ->
        if (states != null) states.holder.SaveableStateProvider(pageKey(page)) { content(page) }
        else content(page)
    }
}
