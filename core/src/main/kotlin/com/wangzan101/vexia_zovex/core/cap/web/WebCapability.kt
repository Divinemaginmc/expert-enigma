package com.wangzan101.vexia_zovex.core.cap.web

import com.wangzan101.vexia_zovex.core.agent.AttachedPage
import com.wangzan101.vexia_zovex.core.capability.Capability
import com.wangzan101.vexia_zovex.core.capability.CapabilityKey
import com.wangzan101.vexia_zovex.core.capability.CapabilityStatus
import com.wangzan101.vexia_zovex.core.capability.PromptEnv
import com.wangzan101.vexia_zovex.core.screen.uistate.Surface
import com.wangzan101.vexia_zovex.core.screen.observation.Look
import com.wangzan101.vexia_zovex.core.net.UrlHost
import com.wangzan101.vexia_zovex.core.prompt.Prompts
import com.wangzan101.vexia_zovex.core.screen.uistate.ScreenPort
import com.wangzan101.vexia_zovex.core.screen.uistate.ScreenSnapshot
import com.wangzan101.vexia_zovex.core.screen.uistate.ActionResult
import com.wangzan101.vexia_zovex.core.tool.AgentTool
import com.wangzan101.vexia_zovex.core.tool.ArgError
import com.wangzan101.vexia_zovex.core.tool.ToolContext
import com.wangzan101.vexia_zovex.core.workspace.WorkspacePathCheck
import kotlinx.coroutines.CancellationException
import com.wangzan101.vexia_zovex.core.screen.uistate.sessions
import com.wangzan101.vexia_zovex.core.screen.uistate.DwellStop
import com.wangzan101.vexia_zovex.core.screen.uistate.IdleScroll
import com.wangzan101.vexia_zovex.core.screen.uistate.PlacePace

private const val EVIDENCE_PAGE_CHARS = 3000
private val HOST_RE = Regex("^[a-z0-9-]+(\\.[a-z0-9-]+)+$")

/**
 * Built-in browser:Web那一套屏幕Tools,再加Open web page", "读页", "页面Script", "DownloadUp传;接了WebPort([port])才提供Tools。
 * [workspacePath] 是Up传时的Workspace路径检查(规范化", "符号链接解析由 app 侧做)。
 * [pacing] 是一页一页看的节奏(见 [PagePacing]):Use页的动作之前补足这一页的停留;[sitePace] 按主机名给出站点知识对浏览Fast慢的Speak法;
 * [idle] 给了时停留里轻轻滚几Down页面(见 [IdleScroll])。
 */
internal class WebCapability(
    val port: WebPort?,
    val workspacePath: ((String) -> WorkspacePathCheck)?,
    pacing: PagePacing = PagePacing.Off,
    sitePace: (String) -> PlacePace = { PlacePace.NORMAL },
    idle: IdleScroll? = null,
) : Capability {
    override val id = WEB

    val dwell = PageDwell(pacing, sitePace, idle)

    override val folds = true

    override fun status(): CapabilityStatus = if (port != null) CapabilityStatus.Available else CapabilityStatus.Unavailable("no browser")

    override fun tools(): List<AgentTool> = WebGroup.tools

    /** 这次的话是从Browser页Up对着一页问的(带着 [AttachedPage] 的Speak明):那一页已经是Current标签,开局就ExpandWeb一组。 */
    override fun preload(task: String): Boolean = port != null && AttachedPage.has(task)

    /** 页面Speak明里的Title", "URL和选Medium的字From page,去掉后剩DownUser打的字。 */
    override fun userWords(text: String): String = AttachedPage.words(text)

    override val family = WEB_FAMILY

    override val surface = port?.let { p ->
        Surface(WEB_FAMILY, WebScreen(p, dwell), declaredTarget = ::declaredHost, targetNote = "the site host shown as currentSite (e.g. shop.example.com)",
            mode = { siteMode(p) })
    }

    /** Web那一组收着时不给。 */
    override fun sections(env: PromptEnv): List<String> =
        if (env.isOpen(id) && WebGroup.tools.any { it.name in env.offered }) listOf(env.gate(Prompts.capability(WEB))) else emptyList()

    override fun onTaskStart(ctx: ToolContext) {
        ctx[KEY] = this
        dwell.onWait = { ctx.pacedWaitMs += it }
        dwell.onIdleScroll = { ctx.idleScrolls += it }
        dwell.afterIdle = { ctx.sessions[id]?.reprobe() }
    }

    /** User答过话:同一网站的页数Up限重New算(User答应了接着看)。 */
    override fun onUserAnswered(ctx: ToolContext) = dwell.userAnswered()

    /** WebUp的对外动作:做的这一次不受页数Up限拦;做成之后这个网站的页数Up限不再算(成批联系", "投递做到网站自己的Up限为止)。 */
    override fun onOutwardStart(ctx: ToolContext, site: String) = dwell.outwardStart(site)

    override fun onOutwardEnd(ctx: ToolContext, site: String, done: Boolean) = dwell.outwardEnd(site, done)

    /** 再看一眼:此刻这一页的界面Status,另附整页正文的开头(界面Status只有视口里的元素)。 */
    override suspend fun freshLook(ctx: ToolContext, withImage: Boolean): Look? {
        val p = port ?: return null
        return ctx.sessions[id]?.freshLook(withImage) { pageStart(p)?.let { webRead(it, null) } }
    }

    /** 确认申报的 app 在WebUp是站点主机名(International化域名按 ASCII 形式),和WebReading the screen的 packageName 一致。 */
    private fun declaredHost(app: String): String {
        val host = app.takeIf { it.isNotEmpty() && it.none { c -> c in "/:?#@\\ " } }?.let { UrlHost.of("https://$it") }
        if (host == null || !HOST_RE.matches(host))
            throw ArgError("app", "on the web surface, must be the site host shown as currentSite, e.g. shop.example.com")
        return host
    }

    /** 整页正文的开头。 */
    private suspend fun pageStart(p: WebPort): String? {
        val text = try { p.readPage(EVIDENCE_PAGE_CHARS, 0, scrollLazy = false).text } catch (e: CancellationException) { throw e } catch (e: Exception) { null }
        return text?.takeIf { it.isNotBlank() }?.let { "Web正文(开头):\n$it" }
    }

    /** Current标签此刻用的Versions(mobile / desktop);读不到为 null。 */
    private suspend fun siteMode(p: WebPort): String? = try { p.siteMode() } catch (e: CancellationException) { throw e } catch (e: Exception) { null }

    /**
     * Web那一套屏幕ToolsReading the screen与动作经它:Back键是页面的后退;Reading the screen的Package名Use成站点主机名
     * (确认关卡按它核对「申报的是不是眼前这个」)。Reading the screen时把Address交给 [dwell] 认New的一页;
     * 可能Use页的动作(Tap", "后退", "Press key", "往Down滚", "Swipe)之前先补足这一页的停留,Type", "Clear", "往Up滚不等。
     * 按编号点", "后退", "Press key", "往Down滚不按屏幕坐标做,停留里可以轻轻滚几Down页面;按坐标点", "Swipe的停留里不滚(坐标会对不Up)。
     * 这个网站本任务里的页到了Up限时,除往Down滚之外的这些动作都不做,报 page_limit。
     */
    private class WebScreen(private val port: WebPort, private val dwell: PageDwell) : ScreenPort by port {
        override suspend fun back(): ActionResult = paced(idle = true) { port.historyBack() }
        override suspend fun snapshot() = port.snapshot().withSite()
        override suspend fun peek() = port.peek().withSite()
        override suspend fun tapRef(ref: String, snapshotId: String): ActionResult = paced(idle = true) { port.tapRef(ref, snapshotId) }
        override suspend fun tapXY(x: Int, y: Int): ActionResult = paced(idle = false) { port.tapXY(x, y) }
        override suspend fun doubleTapRef(ref: String, snapshotId: String): ActionResult = paced(idle = true) { port.doubleTapRef(ref, snapshotId) }
        override suspend fun doubleTapXY(x: Int, y: Int): ActionResult = paced(idle = false) { port.doubleTapXY(x, y) }
        override suspend fun longPressRef(ref: String, snapshotId: String, holdMs: Long): ActionResult =
            paced(idle = true) { port.longPressRef(ref, snapshotId, holdMs) }
        override suspend fun longPressXY(x: Int, y: Int, holdMs: Long): ActionResult = paced(idle = false) { port.longPressXY(x, y, holdMs) }
        override suspend fun pressKey(keyCode: Int): ActionResult = paced(idle = true) { port.pressKey(keyCode) }
        override suspend fun swipe(x1: Int, y1: Int, x2: Int, y2: Int, durationMs: Long): ActionResult =
            paced(idle = false) { port.swipe(x1, y1, x2, y2, durationMs) }

        override suspend fun scroll(ref: String?, snapshotId: String?, down: Boolean): ActionResult {
            if (!down) return port.scroll(ref, snapshotId, false)
            // 往Down滚是读这一页余Down的Content:到了页数Up限也照滚;停留MediumUser插了话就不滚
            try { dwell.before(port = port, gate = false) } catch (e: DwellStop) { return ActionResult.Failed(e.code, e.detail) }
            val mark = dwell.scrollMark(port)
            return port.scroll(ref, snapshotId, true).also { dwell.afterScroll(port, mark) }
        }

        /** 先补足停留(到了页数Up限", "停留MediumUser插了话就不做,报 page_limit or skipped_for_new_message),再做 [action]。 */
        private suspend fun paced(idle: Boolean, action: suspend () -> ActionResult): ActionResult {
            try {
                dwell.before(port = port.takeIf { idle })
            } catch (e: DwellStop) {
                return ActionResult.Failed(e.code, e.detail)
            }
            return action()
        }

        private fun ScreenSnapshot.withSite() = web?.let { w ->
            dwell.seen(w.url)
            copy(packageName = UrlHost.of(w.url) ?: packageName)
        } ?: this
    }

    companion object {
        val KEY = CapabilityKey<WebCapability>(WEB)
    }
}

/** 本任务的WebPort;NoneWeb为 null。 */
internal val ToolContext.web: WebPort? get() = this[WebCapability.KEY]?.port

/** 本任务的一页一页的停留;NoneWebCapabilities为 null。 */
internal val ToolContext.dwell: PageDwell? get() = this[WebCapability.KEY]?.dwell

internal val ToolContext.workspacePath: ((String) -> WorkspacePathCheck)? get() = this[WebCapability.KEY]?.workspacePath
