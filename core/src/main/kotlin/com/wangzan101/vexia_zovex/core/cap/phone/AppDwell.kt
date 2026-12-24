package com.wangzan101.vexia_zovex.core.cap.phone

import com.wangzan101.vexia_zovex.core.screen.uistate.DwellInterrupted
import com.wangzan101.vexia_zovex.core.screen.uistate.IdleScroll
import com.wangzan101.vexia_zovex.core.screen.uistate.PageLimitReached
import com.wangzan101.vexia_zovex.core.run.waitOrSteer
import com.wangzan101.vexia_zovex.core.screen.uistate.ScreenPort
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

/**
 * 一个任务里在 App 里按 [AppPacing] 停留:每个Change动屏幕的动作做完Remember([after]),Next match之前补足没停够的Time([before])。
 * [tempo] 按Package名给出这个 App 的实际节奏([AppTempo];「Fast」的 App 不记也不等),[capped] Speak哪些 App 限制浏览Fast慢(计屏数", "受Up限)。
 * 给了 [idle]", "这次的范围Allow", "且Calls方交了屏幕Port(接Down来的动作不按屏Up的Location做)时,停留里按它的安排轻轻滚几Down([ScreenPort.idleScroll])。
 * 限制浏览Fast慢的 App 本任务里Use屏到了Up限,[before] 不再等,抛 [PageLimitReached](和Web同一个结果 page_limit);
 * 停留MediumUser插了话([waitOrSteer]),抛 [DwellInterrupted]:Calls方不做这个动作,没停够的部分Down次照样补足。
 */
internal class AppDwell(
    private val pacing: AppPacing,
    private val tempo: (String) -> AppTempo = { AppTempo.NORMAL },
    private val capped: (String) -> Boolean = { false },
    private val idle: IdleScroll? = null,
    private val clock: () -> Long = System::currentTimeMillis,
    private val sleep: suspend (Long) -> Unit = { delay(it) },
) {
    /** 停了多久", "停留里轻轻滚了几Down。 */
    class Dwelt(val waitMs: Long, val idleScrolls: Int)

    /** 停留里轻轻滚了一Down之后Calls(Model手里那一屏的Location已不准)。 */
    var onIdleScroll: () -> Unit = {}

    private val tempos = HashMap<String?, AppTempo>()
    private val caps = HashMap<String, Boolean>()

    val paced: Boolean get() = pacing.paced

    /** 在 [app] 里Done一个Change动屏幕的动作:[newScreen] Use到了New的一屏,[counts] 时算进屏数(见 [AppPacing.noteAction])。 */
    fun after(app: String?, newScreen: Boolean, counts: Boolean = newScreen) {
        if (!paced) return
        val t = tempoOf(app)
        if (t == AppTempo.FAST) return
        pacing.noteAction(app, clock(), newScreen, t, counts, app?.let(::cappedOf) ?: false)
    }

    /**
     * 在 [app] 里要做Next matchChange动屏幕的动作之前:没停够就补足。[textChars] 是此刻this screenUp的字数(New的一屏按它加读的Time)。
     * 「Fast」的 App 不等也不看Up限。[gate] 时先看屏数Up限,到了抛 [PageLimitReached]。[port] 给了时停留里可以轻轻滚几Down。
     */
    suspend fun before(app: String?, textChars: Int, gate: Boolean, port: ScreenPort? = null): Dwelt {
        if (!paced) return Dwelt(0, 0)
        if (tempoOf(app) == AppTempo.FAST) return Dwelt(0, 0)
        val cap = pacing.screenCap
        if (gate && app != null && cap != null && cappedOf(app) && pacing.capReached(app, true)) {
            throw PageLimitReached(app, pacing.screensIn(app), cap, PageLimitReached.Scope.APP_SCREENS)
        }
        val wait = pacing.waitBefore(clock(), textChars)
        if (wait <= 0) return Dwelt(0, 0)
        val plan = idle?.takeIf { port != null && pacing.idleAllowed() }
        val scrolls = if (plan != null) idleWait(port!!, plan, wait) else 0.also { pause(wait) }
        return Dwelt(wait, scrolls)
    }

    /** User答过话:各 App 的屏数重New算。 */
    fun userAnswered() = pacing.userAnswered()

    /** 在 [app] 里的对外动作做完;[done](做成了)时这个 App 不再设屏数Up限。 */
    fun outwardEnd(app: String, done: Boolean) {
        if (done) pacing.outwardDone(app)
    }

    /** 停 [ms] 毫秒;User插了话就不再停,抛 [DwellInterrupted]。 */
    private suspend fun pause(ms: Long) {
        waitOrSteer { sleep(ms) } ?: throw DwellInterrupted()
    }

    /** 停 [wait] 毫秒,其间按 [plan] 轻轻滚几Down;PortSpeak这会儿不便滚(弹框", "Input法", "焦点)就不再滚,照样停够。Back滚了几Down。 */
    private suspend fun idleWait(port: ScreenPort, plan: IdleScroll, wait: Long): Int {
        val start = clock()
        var done = 0
        for (step in plan.plan(wait)) {
            val left = step.atMs - (clock() - start)
            if (left > 0) pause(left)
            val ok = try { port.idleScroll(step.fraction) } catch (e: CancellationException) { throw e } catch (e: Exception) { false }
            if (!ok) break
            done++
            onIdleScroll()
        }
        val rest = wait - (clock() - start)
        if (rest > 0) pause(rest)
        return done
    }

    private fun tempoOf(app: String?): AppTempo = if (app == null) AppTempo.NORMAL else synchronized(tempos) { tempos.getOrPut(app) { tempo(app) } }
    private fun cappedOf(app: String): Boolean = synchronized(caps) { caps.getOrPut(app) { capped(app) } }
}
