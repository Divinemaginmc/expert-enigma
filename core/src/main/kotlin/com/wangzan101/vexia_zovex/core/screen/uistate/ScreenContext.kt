package com.wangzan101.vexia_zovex.core.screen.uistate

import com.wangzan101.vexia_zovex.core.capability.CapabilityKey
import com.wangzan101.vexia_zovex.core.prompt.Feedback
import com.wangzan101.vexia_zovex.core.tool.FAILURE_MESSAGES
import com.wangzan101.vexia_zovex.core.tool.HINT_NOT_SETTLED
import com.wangzan101.vexia_zovex.core.tool.HINT_TAP_UNCHANGED
import com.wangzan101.vexia_zovex.core.tool.ToolContext
import com.wangzan101.vexia_zovex.core.tool.ToolDispatcher
import com.wangzan101.vexia_zovex.core.tool.ToolExecution
import com.wangzan101.vexia_zovex.core.tool.fail
import com.wangzan101.vexia_zovex.core.tool.refExpired
import com.wangzan101.vexia_zovex.core.tool.okObj
import com.wangzan101.vexia_zovex.core.tool.switchHint
import com.wangzan101.vexia_zovex.core.screen.vision.LocateRegistry
import com.wangzan101.vexia_zovex.core.screen.vision.Locator
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/*
 * ToolsContext里的界面Status:开局由 [Interfaces.attach] 放进去,有界面的Tools(Phone", "Web", "通用Tools里点名屏幕的)从这里取。
 * Tools引擎(core/tool)不认识这些,只经 [com.wangzan101.vexia_zovex.core.tool.SurfaceLayer] 用到界面一侧。
 */

/** 界面Status在ToolsContext里的键。 */
internal val INTERFACES = CapabilityKey<Interfaces>("interfaces")

/** 本任务的界面Status(开局放进来的那一份)。 */
internal val ToolContext.interfaces: Interfaces get() = this[INTERFACES] ?: error("interfaces not attached")

/** 分发器那个任务的界面Status(执行入口", "回放按Reading the screen判Scheduled用)。 */
internal val ToolDispatcher.interfaces: Interfaces get() = ctx.interfaces

/** 每块屏的Reading the screenStatus,按Capabilities的 id。 */
internal val ToolContext.sessions: Map<String, ScreenSession> get() = interfaces.sessions

/** RecentActions的是哪块屏。 */
internal val ToolContext.focus: SurfaceFocus get() = interfaces.focus

/** 此刻在Actions的那块屏的Reading the screenStatus(分发器在每次Calls前按Tools所属的屏Remember,见 [focus])。 */
internal val ToolContext.session: ScreenSession get() = sessions.getValue(focus.current.id)
internal val ToolContext.screen: ScreenPort get() = session.screen

/** 此刻在Actions的那块屏。 */
internal val ToolContext.surface: Surface get() = focus.current
internal val ToolContext.lastSnapshot: ScreenSnapshot? get() = session.lastSnapshot

/** 此刻那块屏Up find_visually 找到的点(@vN);那块屏Up任何写Actions后Clear。 */
internal val ToolContext.located: LocateRegistry get() = session.located
internal val ToolContext.locatedInfo: MutableMap<String, Located> get() = session.locatedInfo

/** Up次写Actions之后看过 describe:这期间的坐标Tap按View image得来的点对待。 */
internal var ToolContext.described: Boolean
    get() = session.described
    set(v) { session.described = v }
internal val ToolContext.locator: Locator? get() = session.locator

internal fun ToolContext.clearLocated() = session.clearLocated()

/** Port的动作结果转成Tools结果:No change", "被切到别的 App", "页面没静Down来都写进Notes;Error按错误码给Speak明。 */
internal fun ToolContext.action(r: ActionResult): ToolExecution = when (r) {
    is ActionResult.Ok -> {
        // 被切到别的 App(不是目标 App 自己调起的Pay页之类):Pay申报作废
        if (r.appSwitched != null && !r.switchedByTarget) refusedPay = null
        val hints = listOfNotNull(
            HINT_TAP_UNCHANGED.takeIf { r.changed == false && !reportsEffect && r.opened == null },
            // 开到User主屏Up又挪回来的,由Down面那句Speak清,不再Speak被切走
            r.appSwitched?.takeIf { r.opened == null }?.let { switchHint(it, r.switchedByTarget) },
            HINT_NOT_SETTLED.takeIf { r.settled == false },
            r.coveredBy?.let { Feedback.format("covered_by", "pkg" to it) },
            r.opened?.let { openedHint(it) },
            // 系统在User屏Up问的,留给User选:不Speak怎么选
            r.chooser?.takeIf { r.opened?.picker != true }?.let { Feedback.format("launch.chooser", "pkg" to it.packageName) },
            // 要的就是另一份时,开出另一份None再提醒;开出的不是要的那份,照实Speak
            (r.opened?.inProfile ?: r.inProfile)?.takeIf { it == OpenedElsewhere.OTHER_PROFILE && r.requestedUser == null }?.let { Feedback["profile.other"] },
            r.requestedUser?.takeIf { r.profileUser != null && r.profileUser != it }?.let { wanted ->
                if (r.inProfile == OpenedElsewhere.MAIN_PROFILE) Feedback["profile.main_not_requested"]
                else Feedback.format("profile.copy_not_requested", "user" to "${r.profileUser}", "wanted" to "$wanted")
            },
            r.hint,
        )
        ToolExecution(okObj {
            r.changed?.let { put("changed", it) }
            r.appSwitched?.let { put("app_switched", it) }
            if (r.appSwitched != null && r.switchedByTarget) put("opened_by_target", true)
            if (r.relocated) put("relocated", true)
            r.relocatedTo?.takeIf { r.relocated }?.let { put("relocatedTo", it) }
            if (r.settled == false) put("settled", false)
            r.coveredBy?.let { put("coveredBy", it) }
            r.chooser?.let { put("chooser", it.toJson()) }
            r.opened?.let { put("opened", it.toJson()) }
            r.inProfile?.let { put("inProfile", it) }
            r.profileUser?.let { put("profileUser", it) }
            r.requestedUser?.let { wanted -> r.profileUser?.let { put("requestedCopy", it == wanted) } }
            if (hints.isNotEmpty()) put("hint", hints.joinToString(" "))
        }, changed = r.changed)
    }
    is ActionResult.Failed ->
        if (r.reason == "ref_expired") refExpired(Feedback["ref_expired"], "element_lost")
        else {
            val code = r.reason.takeIf { Regex("^[a-z][a-z0-9_]*$").matches(it) } ?: "action_failed"
            val message = FAILURE_MESSAGES[code] ?: Feedback.format("action_failed", "reason" to r.reason)
            fail(code, r.hint?.let { "$message $it" } ?: message)
        }
}

/**
 * 动作让 App 开到了User主屏Up时给Model的那句:挪回来了就Speak在 Vexia Zovex 的屏Up接着做", "别再点一次;系统在User屏Up问Open哪一个的,
 * Speak留给User选", "别再点也别替User选,Next match动作会等User选完;User关了那个问题", "User亲手处理完了的,照实Speak;
 * 要User亲手处理的弹窗(Sign inVerify一类)留在User屏Up,Speak别挪回来", "请User在那里点;留在User屏Up没动的(User正用着),
 * Speak别再来", "请User处理。
 */
internal fun openedHint(o: OpenedElsewhere): String {
    val app = o.app ?: o.packageName
    return when {
        o.closed -> Feedback["spill.picker_closed"]
        o.byUser -> Feedback.format("spill.user_done", "app" to app)
        o.picker && o.onUserScreen -> Feedback.format("spill.user_picking", "app" to app)
        o.needsUser && o.onUserScreen -> Feedback.format("spill.user_popup", "app" to app)
        o.onUserScreen -> Feedback.format("spill.in_use", "app" to app)
        else -> Feedback.format("spill.pulled_back", "app" to app)
    }
}

/**
 * 稳定编号开着时先把Model编号翻译成Port编号再交给 [act]:编号已退役Back ref_expired,不执行;
 * 旧一屏的编号仍在最New一屏时照常执行并标 relocated。Run records里另记Port编号。
 */
internal suspend fun ToolContext.withPortRef(ref: Pair<String, String>?, act: suspend (Pair<String, String>?) -> ToolExecution): ToolExecution {
    val st = session.stabilizer
    if (st == null || ref == null) return act(ref)
    val r = when (val resolved = st.resolve(ref.first, ref.second)) {
        is Resolved.Current -> resolved
        is Resolved.Stale -> return refExpired(Feedback["ref_expired"], resolved.cause.wire)
    }
    val e = act(r.portRef to r.portSnapshotId)
    val content = if (r.relocated && e.content["ok"] == JsonPrimitive(true)) JsonObject(e.content + ("relocated" to JsonPrimitive(true))) else e.content
    return ToolExecution(content, changed = e.changed, outcome = e.outcome, frame = e.frame, images = e.images,
        record = JsonObject(e.record + buildJsonObject { put("portRef", r.portRef); put("portSnapshotId", r.portSnapshotId) }))
}

/** 坐标Use算用的一屏:Recent一次Reading the screen,还没读过就读一次。 */
internal suspend fun ToolContext.lastOrSnapshot(): ScreenSnapshot = session.lastSnapshot ?: session.snapshot()

/** 确认申报的 app 按Current那块屏的写法校验(PhoneUp是Package名,WebUp是站点主机名)。 */
internal fun ToolContext.confirmTarget(app: String): String = surface.declaredTarget(app)
