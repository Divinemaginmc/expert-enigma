package com.wangzan101.vexia_zovex.core.agent

import com.wangzan101.vexia_zovex.core.model.ChatModel
import com.wangzan101.vexia_zovex.core.tool.Verb

/** 决定Next用哪个Model时看的Previous情况。 */
data class StepContext(
    val step: Int,
    val lastOk: Boolean,
    val lastHadGuard: Boolean,
    /** Previous之后画面变没变;Reading the screen一类不报时为 null。 */
    val lastChanged: Boolean?,
    /** 回放Hand back", "批量Stop", "Sent back by the check", "接管or追问Restore。 */
    val lastWasRecovery: Boolean,
    val sameAppAsLast: Boolean,
    /** 要Send的Context里有Screenshot;不View image的Light model不能接。 */
    val hasImages: Boolean = false,
    /** Up一条ModelReply之后User又Speak了话(插话):要重New理解目标,这一步给Main model。 */
    val userSpoke: Boolean = false,
)

/**
 * Experiments开关 lightSteps 的分工:简单步给Light model,其余给Main model。
 * Light model没配", "No tool calling时恒Use main model。一步出了错误", "守卫Notesor画面没变,接Down来 [TROUBLE_STEPS] 步强制Main model。
 * User刚插了话的那一步([StepContext.userSpoke])也给Main model。
 *
 * 轻量侧沿用多级备援(Light Waterfall Chain):CurrentLight modelUnavailable时依次切到Next match,All用尽才回退Main model。
 * Main model", "Light model都可以是Model groups([ModelPool]);[pick] Back的是池本身,池再按Members选,ErrorUseMembers。
 */
class ModelRouter(
    private val main: ChatModel,
    private val light: ChatModel?,
    private val fallbacks: List<ChatModel> = emptyList(),
) {
    private val mainPool: ModelPool = main.asPool()
    /** 轻量侧备援链;每一级都可能是单个Modelor一个Model groups。 */
    private val lightChain: List<ChatModel> = listOfNotNull(light) + fallbacks
    private val lightPools: List<ModelPool> = lightChain.map { it.asPool() }
    private var lightIndex = 0
    private var forcedMain = 0
    private var disabled = false

    /** Current活跃的Light model(可能是组)。 */
    val currentLight: ChatModel? get() = lightChain.getOrNull(lightIndex)
    private val currentPool: ModelPool? get() = lightPools.getOrNull(lightIndex)

    /** Light model能不能接Phone步;不能时 lightSteps 不Worked。组里只要有一个SupportedTools的Members就行,具体到每一步再按 need 过滤。 */
    val active: Boolean get() = !disabled && currentPool?.members?.any { it.model.capabilities.toolCalls } == true

    /**
     * Light model出了Retry也没用的错(Key", "额度", "Model name", "请求不对):
     * 若有备援Light model，切Use到Next match备援；否则余Down都Use main model。
     */
    fun disable() {
        if (!switchToNextLight()) {
            disabled = true
        }
    }

    /** 尝试切到Next match轻量Backup models，OKBack true，NoneMore备援Back false */
    fun switchToNextLight(): Boolean {
        if (lightIndex + 1 < lightChain.size) {
            lightIndex++
            return true
        }
        disabled = true
        return false
    }

    fun pick(ctx: StepContext): ChatModel {
        if (!ctx.lastOk || ctx.lastHadGuard || ctx.lastChanged == false) noteTrouble()
        if (forcedMain > 0) {
            forcedMain--
            return main
        }
        val l = currentLight?.takeIf { active } ?: return main
        val simple = ctx.step > 1 && !ctx.lastWasRecovery && !ctx.userSpoke && ctx.sameAppAsLast && (!ctx.hasImages || l.capabilities.vision)
        return if (simple) l else main
    }

    /** 出了状况(含Light modelCallsError", "Reply被Change派给Main model):之后 [TROUBLE_STEPS] 步Use main model。 */
    fun noteTrouble() { forcedMain = TROUBLE_STEPS }

    /** 这个Model是不是轻量侧(含备援)的Members(不是按对象相等:组里Use过Members也要认得出);轻量池本身也算。 */
    fun isLight(m: ChatModel): Boolean = lightChain.any { it === m } || lightPools.any { it.owns(m) }

    /** 这个Members属于哪个Model groups;单Model为 null。组本身作为Members传进来时也算。 */
    fun groupOf(m: ChatModel): String? {
        val pool = if (isLight(m)) {
            lightChain.firstOrNull { it === m }?.asPool() ?: lightPools.firstOrNull { it.owns(m) }
        } else {
            mainPool.takeIf { it === m || it.owns(m) }
        }
        return pool?.groupName
    }

    companion object {
        const val TROUBLE_STEPS = 2
        /** Light model给出这些Calls(还有 do_steps)时不执行,这一步Change问Main model:Discard", "确认", "接管", "追问", "Sandbox命令", "Root command都由Main model决定。 */
        private val MAIN_ONLY_VERBS = setOf(Verb.EndNotDone, Verb.RequestConfirmation, Verb.HandToUser, Verb.AskUser, Verb.HandleObstacle,
            Verb.PhoneRun, Verb.Collect, Verb.PhoneFind, Verb.PhoneDialog, Verb.PhoneGesture, Verb.PhoneCommand,
            // 以 root 身份跑的是Model写的命令,和 phone_system_command 一样只让Main model写
            Verb.RootCommand) +
            // Sandbox里跑的是Model写的命令:只让Main model写
            setOf(Verb.RunCommand, Verb.RunBundledScript, Verb.ReadFile, Verb.WriteFile, Verb.SearchFiles, Verb.ShareFile, Verb.ViewImage,
                Verb.EditFile, Verb.ListFiles, Verb.JobStatus, Verb.JobOutput, Verb.JobStop)
        /** 只能由Main model给出的Calls([name] 是Tools名,[verb] 是它做的动作)。 */
        fun mainOnly(name: String, verb: Verb?): Boolean = name == DO_STEPS_TOOL || verb in MAIN_ONLY_VERBS

        /** 这些动作之后的一步算Restore(等过User)。 */
        internal val RECOVERY_VERBS = setOf(Verb.HandToUser, Verb.AskUser, Verb.RequestConfirmation)
        /** 这些动作会Use前台 App orWeb(Open URL", "Use标签);之后的一步不算同一个地方。 */
        internal val APP_SWITCH_VERBS = setOf(Verb.LaunchApp, Verb.OpenLink, Verb.ShareText, Verb.ShowAlarms, Verb.AddCalendarEvent, Verb.Navigate, Verb.Tabs)
    }
}

/** AgentLoop 用:Remember每一步的情况,拼出Next的 [StepContext]。 */
internal class StepTrack {
    private var ok = true
    private var guard = false
    private var changed: Boolean? = null
    private var recovery = false
    private var app: String? = null
    private var appBefore: String? = null
    private var switched = false

    fun context(step: Int, hasImages: Boolean) =
        StepContext(step, ok, guard, changed, recovery, !switched && app != null && app == appBefore, hasImages)

    /** [app] 为 null 表示这一步的结果没报前台 App,沿用之前的。 */
    /** 刚从回放Hand back", "批量Stop这类状况里Restore:Next按Restore步算。在 [after] 之后Calls。 */
    fun markRecovery() { recovery = true }

    fun after(verb: Verb?, ok: Boolean, guard: Boolean, changed: Boolean?, recovery: Boolean, app: String?) {
        this.ok = ok
        this.guard = guard
        this.changed = changed
        this.recovery = recovery || verb in ModelRouter.RECOVERY_VERBS
        appBefore = this.app
        if (app != null) this.app = app
        switched = verb in ModelRouter.APP_SWITCH_VERBS
    }
}
