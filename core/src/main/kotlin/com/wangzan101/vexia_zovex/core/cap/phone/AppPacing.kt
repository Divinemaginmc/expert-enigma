package com.wangzan101.vexia_zovex.core.cap.phone

import com.wangzan101.vexia_zovex.core.screen.uistate.Pace
import kotlin.random.Random
import com.wangzan101.vexia_zovex.core.screen.uistate.IdleScroll

/**
 * 在 App 里一步一步Actions的节奏(纯逻辑,不碰时钟和界面):人点完一Down总要看一眼才点Down一Down,到了New的一屏还要先看一会儿。
 * 每做完一个Change动屏幕的动作([noteAction])按它有NoneUse到New的一屏定Down离Next match动作至少隔多久;Next match动作之前问 [waitBefore]:
 * 还没隔够就补足余Down的Time。
 *
 * - 同一屏Up接着做(Type", "拨开关", "只变了一两个元素):停 [Limits.sameScreenMs] 里随机取的一段;
 * - Use到了New的一屏(界面Large变", "Use了 App):停 [Limits.newScreenMs] 里的一段,另按this screenUp的字数加一段读的Time
 *   ([Limits.readMsPerChar],至多 [Limits.maxReadMs]);
 * - 偶尔([Limits.pauseChance])多停一会儿([Limits.pauseMs]);一次停留不超过 [Limits.maxDwellMs];
 * - 停留从Previous match动作做完算起,ModelThink", "Reading the screen花掉的Time都算在内,只补不够的部分。
 * - 这个 App 的实际节奏是 [AppTempo.CAREFUL](Settings里Human-like", "按Apply覆盖", "App 知识Speak它限制浏览Fast慢)时按 [careful] 的范围停(更久);
 *   [AppTempo.FAST] 的 App 里做完的动作不记停留,还把之前Remember的清掉:里面不等,出去也不补旧的停留。
 * - 限制浏览Fast慢的 App([capped] 为真)Use到New的一屏的次数照样记;给了 [screenCap] 时一个任务里Use屏至多这么多次,到了之后 [capReached] 为真,
 *   Calls方不再Use屏;User答过话([userAnswered])后重New计数;本任务在这个 App 里做成过对外动作([outwardDone],Send", "Submit一类)
 *   之后不再设Up限。Default不设Up限([screenCap] 为 null):硬Stop来问人会让读", "汇总一类的任务和没人在旁边的任务做不完,
 *   被拦的风险靠更久的停留去压。和Web一页一页看的节奏([com.wangzan101.vexia_zovex.core.cap.web.PagePacing])是同一套Speak法。
 *
 * [Off] 从不Wait,也不设Up限(「Fast」", "Test", "不需要节奏的Calls方用它)。
 */
class AppPacing(
    private val random: Random?,
    val limits: Limits = Limits(),
    val careful: Limits = Limits.CAREFUL,
    /** 限制浏览Fast慢的 App 一个任务里(User答话之间)最多Use到多少次New的一屏;null 为不设Up限(Default)。 */
    val screenCap: Int? = null,
) {
    /** 时长单位毫秒。 */
    data class Limits(
        /** 同一屏Up接着做时的停留范围。 */
        val sameScreenMs: LongRange = 500L..1_200L,
        /** Use到New的一屏之后的停留范围(不含读的Time)。 */
        val newScreenMs: LongRange = 900L..2_000L,
        /** New的一屏Up每个字加多少读的Time;0 为不加。 */
        val readMsPerChar: Long = 0L,
        /** 读的Time的Up限。 */
        val maxReadMs: Long = 0L,
        /** 多停一会儿的机会。 */
        val pauseChance: Double = 0.05,
        /** 多停一会儿时另加的范围。 */
        val pauseMs: LongRange = 600L..1_500L,
        /** 一次停留的Up限。 */
        val maxDwellMs: Long = 3_500L,
        /** New的一屏Up停得够久时,停留里可以轻轻滚几Down(见 [com.wangzan101.vexia_zovex.core.screen.uistate.IdleScroll])。 */
        val idleScroll: Boolean = false,
    ) {
        companion object {
            /** 限制浏览Fast慢的 App(和「Human-like」时All apps):停得更久,按字数读,停留里轻轻滚几Down。 */
            val CAREFUL = Limits(
                sameScreenMs = 900L..2_200L, newScreenMs = 2_500L..5_000L, readMsPerChar = 15L, maxReadMs = 8_000L,
                pauseChance = 0.1, pauseMs = 2_000L..5_000L, maxDwellMs = 15_000L, idleScroll = true,
            )
        }
    }

    private class Last(val app: String?, val atMs: Long, val newScreen: Boolean, val baseMs: Long, val limits: Limits)

    private var last: Last? = null

    /** 本任务里(Up次User答话以来)各个限制浏览Fast慢的 App Use到过几次New的一屏。 */
    private val screens = HashMap<String, Int>()

    /** 本任务里做过对外动作的 App:屏数Up限对它们不再算;User答话也不清。 */
    private val outward = HashSet<String>()

    /** 有节奏(不是 [Off])。 */
    val paced: Boolean get() = random != null

    /**
     * 在 [app](Package名;不知道为 null)里Done一个Change动屏幕的动作:[newScreen] 是Use到了New的一屏,
     * [counts] 时this screen算进限制浏览Fast慢的 App 的屏数(往Down滚读同一页余Down的Content不算)。
     * [tempo] 是这个 App 的实际节奏([AppTempo.FAST] 的不记停留),[capped] Speak它是否限制浏览Fast慢(计屏数", "受Up限)。
     */
    @Synchronized
    fun noteAction(app: String?, nowMs: Long, newScreen: Boolean, tempo: AppTempo = AppTempo.NORMAL, counts: Boolean = newScreen, capped: Boolean = false) {
        val r = random ?: return
        // 「Fast」的 App 里做完的动作把之前Remember的停留清掉:里面不等,出去也不补旧的停留
        if (tempo == AppTempo.FAST) {
            last = null
            return
        }
        val l = limitsFor(tempo)
        var base = Pace.pick(r, if (newScreen) l.newScreenMs else l.sameScreenMs)
        if (r.nextDouble() < l.pauseChance) base += Pace.pick(r, l.pauseMs)
        last = Last(app, nowMs, newScreen, base.coerceAtMost(l.maxDwellMs), l)
        if (newScreen && counts && capped && app != null) screens[app] = (screens[app] ?: 0) + 1
    }

    /**
     * Next match动作之前还要等多久:Previous match动作之后还没停够时是余Down的Time,否则 0。
     * [textChars] 是此刻this screenUp的字数:Previous match动作Use到了New的一屏时按它加读的Time。[Off] 恒为 0。
     */
    @Synchronized
    fun waitBefore(nowMs: Long, textChars: Int = 0): Long {
        val l = last ?: return 0
        val read = if (l.newScreen) (textChars.coerceAtLeast(0) * l.limits.readMsPerChar).coerceAtMost(l.limits.maxReadMs) else 0L
        val dwell = (l.baseMs + read).coerceAtMost(l.limits.maxDwellMs)
        return (dwell - (nowMs - l.atMs)).coerceIn(0, l.limits.maxDwellMs)
    }

    /** 这次停留里可以轻轻滚几Down:Previous match动作Use到了New的一屏,且按的范围Allow。 */
    @Synchronized
    fun idleAllowed(): Boolean = last?.let { it.newScreen && it.limits.idleScroll } == true

    /** 本任务里(Up次User答话以来)[app] Use到过几次New的一屏。 */
    @Synchronized
    fun screensIn(app: String): Int = screens[app] ?: 0

    /** [app] Use到New的一屏的次数已到Up限([capped] 的 App 才查):再Use屏之前要先Stop(User答应了再看)。普通 App", "做过对外动作的 App", "[Off] 恒为 false。 */
    @Synchronized
    fun capReached(app: String?, capped: Boolean): Boolean =
        random != null && app != null && capped && app !in outward && screenCap != null && screensIn(app) >= screenCap

    /** 本任务在 [app] 里做了一次对外动作(Send", "Submit):这个 App 余Down的Time里不再设屏数Up限。 */
    @Synchronized
    fun outwardDone(app: String) {
        if (random != null) outward += app
    }

    /** User答过话(Answer了追问", "交回了接管):各 App 的屏数重New算。 */
    @Synchronized
    fun userAnswered() = screens.clear()

    private fun limitsFor(tempo: AppTempo) = if (tempo == AppTempo.CAREFUL) careful else limits

    companion object {
        /** 从不Wait。 */
        val Off = AppPacing(null)

        /** Human-like在 App 里一步一步Actions的节奏;[random] 可Use成固定种子(Test)。 */
        fun human(random: Random = Random.Default, limits: Limits = Limits(), careful: Limits = Limits.CAREFUL) =
            AppPacing(random, limits, careful)
    }
}
