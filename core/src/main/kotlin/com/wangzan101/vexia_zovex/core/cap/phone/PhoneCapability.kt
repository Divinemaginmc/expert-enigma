package com.wangzan101.vexia_zovex.core.cap.phone

import com.wangzan101.vexia_zovex.core.capability.Capability
import com.wangzan101.vexia_zovex.core.capability.CapabilityKey
import com.wangzan101.vexia_zovex.core.capability.CapabilityStatus
import com.wangzan101.vexia_zovex.core.capability.Paced
import com.wangzan101.vexia_zovex.core.screen.uistate.DwellStop
import com.wangzan101.vexia_zovex.core.screen.uistate.IdleScroll
import com.wangzan101.vexia_zovex.core.screen.uistate.PlacePace
import com.wangzan101.vexia_zovex.core.screen.uistate.dwellStopped
import com.wangzan101.vexia_zovex.core.capability.PromptEnv
import com.wangzan101.vexia_zovex.core.screen.uistate.Surface
import com.wangzan101.vexia_zovex.core.screen.observation.Look
import com.wangzan101.vexia_zovex.core.prompt.Prompts
import com.wangzan101.vexia_zovex.core.screen.uistate.ScreenPort
import com.wangzan101.vexia_zovex.core.tool.AgentTool
import com.wangzan101.vexia_zovex.core.tool.ArgError
import com.wangzan101.vexia_zovex.core.tool.PACKAGE_NAME_RE
import com.wangzan101.vexia_zovex.core.tool.ToolContext
import com.wangzan101.vexia_zovex.core.tool.Verb
import com.wangzan101.vexia_zovex.core.screen.uistate.EffectKind
import com.wangzan101.vexia_zovex.core.screen.uistate.ScreenSnapshot
import com.wangzan101.vexia_zovex.core.screen.uistate.sessions
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * Phone:Phone那一套屏幕Tools", "Open app 与链接。
 * [pacing] 是在 App 里一步一步Actions的节奏(见 [AppPacing]):Change动屏幕的动作之前补足停留,限制浏览Fast慢的 App 屏数有Up限;
 * [appTempo] 按Package名给出这个 App 的实际节奏([AppTempo]),[appCapped] Speak哪些 App 限制浏览Fast慢(计屏数", "受Up限);
 * [idle] 给了时New的一屏Up的停留里轻轻滚几Down(见 [IdleScroll])。
 */
internal class PhoneCapability(
    val screen: ScreenPort,
    /** 提速开关 deepLinks:提供Open link的Tools。 */
    val deepLinks: Boolean,
    pacing: AppPacing = AppPacing.Off,
    appTempo: (String) -> AppTempo = { AppTempo.NORMAL },
    appCapped: (String) -> Boolean = { false },
    idle: IdleScroll? = null,
) : Capability {
    val dwell = AppDwell(pacing, appTempo, appCapped, idle)

    override val id = PHONE
    private val tools = PhoneGroup.tools

    override val folds = true

    override fun status(): CapabilityStatus = CapabilityStatus.Available

    override fun tools(): List<AgentTool> = tools

    override val family = PHONE_FAMILY

    override val surface = Surface(PHONE_FAMILY, screen, declaredTarget = { app ->
        if (!PACKAGE_NAME_RE.matches(app)) throw ArgError("app", "must be an Android package name")
        app
    }, targetNote = "the exact package name of the app")

    /**
     * Phone一段跟着Open", "列出 App 的Tools走;Phone那一组收着时不给。
     * App access的规则只在User禁用了 App(orSettings读不出来)时接在后面:List empty时PhoneTools不会因它被拒,Model用不着这段。
     */
    override fun sections(env: PromptEnv): List<String> {
        if (!env.isOpen(id) || tools.none { it.verb in SECTION_VERBS && it.name in env.offered }) return emptyList()
        val access = screen.appAccess.current()
        return listOfNotNull(
            env.gate(Prompts.capability(PHONE)),
            Prompts.capability(APP_ACCESS).takeIf { access.blocked.isNotEmpty() },
        )
    }

    override fun onTaskStart(ctx: ToolContext) {
        ctx[KEY] = this
        dwell.onIdleScroll = { ctx.sessions[id]?.movedByVexiaZovex() }
    }

    /** User答过话:限制浏览Fast慢的 App 的屏数重New算(User答应了接着看)。 */
    override fun onUserAnswered(ctx: ToolContext) = dwell.userAnswered()

    /** App 里的对外动作做成之后,这个 App 不再设屏数Up限(成批联系", "投递做到 App 自己的Up限为止)。 */
    override fun onOutwardEnd(ctx: ToolContext, site: String, done: Boolean) = dwell.outwardEnd(site, done)

    /**
     * Change动屏幕的动作之前按 App 里的节奏停:此刻在哪个 App", "this screen多少字By modelRecent读到的那一屏算。
     * 在 App 里Use屏的动作(点", "滑", "Back", "Press key", "手势)在限制浏览Fast慢的 App 里到了屏数Up限就不做,报 page_limit;Type", "Clear", "Scroll", "
     * Turn picker wheel", "Open别的 App 和对外动作本身不拦。接Down来的动作不按屏Up的Location做(Back", "Press key", "按方向滚)时,停留里可以轻轻滚几Down。
     */
    override suspend fun beforeWrite(ctx: ToolContext, verb: Verb?, outward: Boolean): Paced {
        if (!dwell.paced) return Paced.NONE
        val shown = ctx.sessions[id]?.lastSnapshot
        return try {
            val d = dwell.before(shown?.packageName, shown?.let(::textChars) ?: 0, gate = !outward && verb in BROWSES,
                port = screen.takeIf { verb in IDLE_BEFORE })
            Paced(d.waitMs, d.idleScrolls)
        } catch (e: DwellStop) {
            Paced(stop = dwellStopped(e))
        }
    }

    /** 动作做完:界面Large变orUse了 App 算Use到了New的一屏(往Down滚读同一页余Down的Content不算进屏数)。 */
    override fun afterWrite(ctx: ToolContext, verb: Verb?, result: JsonObject) {
        if (!dwell.paced) return
        val effect = result["effect"] as? JsonObject
        val kind = EffectKind.of((effect?.get("kind") as? JsonPrimitive)?.contentOrNull)
        val newScreen = kind == EffectKind.Done || kind == EffectKind.PlaceChanged
        val app = (effect?.get("to") as? JsonPrimitive)?.contentOrNull ?: ctx.sessions[id]?.lastSnapshot?.packageName
        dwell.after(app, newScreen, counts = verb != Verb.Scroll)
    }

    /** 再看一眼:此刻PhoneUp那个 App 的界面Status。 */
    override suspend fun freshLook(ctx: ToolContext, withImage: Boolean): Look? = ctx.sessions[id]?.freshLook(withImage)

    /** Open app 之后在Background盯晚来的开屏广告(见 [SplashAdSkipper.watch]);再Open app 时Use掉。 */
    var splashWatch: kotlinx.coroutines.Job? = null

    /** System command连着Error了几次;OK一次清零。 */
    var commandFailures = 0

    /** 本任务已提醒过System commandUse回专门Tools:之后再做那几类事的命令不执行。 */
    var commandSteered = false

    companion object {
        val KEY = CapabilityKey<PhoneCapability>(PHONE)
        private val SECTION_VERBS = setOf(Verb.LaunchApp, Verb.ListApps)

        /** App access规则那一段(capabilities/app-access.md)。 */
        private const val APP_ACCESS = "app-access"

        /** 在 App 里Use屏的动作:Restricted制浏览Fast慢的 App 的屏数Up限拦。 */
        private val BROWSES = setOf(Verb.Tap, Verb.Swipe, Verb.Back, Verb.PressKey, Verb.PhoneGesture)

        /** 不按屏Up的Location做的动作:之前的停留里轻轻滚几Down不会让它点偏。 */
        private val IDLE_BEFORE = setOf(Verb.Back, Verb.PressKey, Verb.Scroll)

        /** 一屏Up给人看的字数(Input框里的字", "Notes语不算)。 */
        internal fun textChars(s: ScreenSnapshot): Int =
            s.elements.filter { !it.editable && !it.hint }.sumOf { it.name.codePointCount(0, it.name.length) }

        /** Phone一组可能提供的AllTools。 */
        fun tools(): List<AgentTool> = PhoneGroup.tools
    }
}

/** 本任务的PhoneCapabilities。 */
internal val ToolContext.phone: PhoneCapability get() = this[PhoneCapability.KEY]!!
