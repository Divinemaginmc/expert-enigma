package com.wangzan101.vexia_zovex.capsule

import com.wangzan101.vexia_zovex.R
import com.wangzan101.vexia_zovex.cap.web.KeptPage
import com.wangzan101.vexia_zovex.i18n.tr
import com.wangzan101.vexia_zovex.i18n.trPlural
import com.wangzan101.vexia_zovex.task.ConfirmationCopy
import com.wangzan101.vexia_zovex.settings.ui.StatusCopy
import com.wangzan101.vexia_zovex.core.agent.RunProgress
import com.wangzan101.vexia_zovex.core.agent.TaskState
import com.wangzan101.vexia_zovex.takeover.Takeover
import com.wangzan101.vexia_zovex.task.SteerNote
import com.wangzan101.vexia_zovex.chat.ui.Exchange
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Settings里「Floating capsule」的三选一;存成Name,认不出(没设过", "旧Versions)时是Default的「Always」(随时能点开扇形Ask about this screen)。 */
enum class CapsuleMode {
    Off, DuringTasks, Always;

    companion object {
        val DEFAULT = Always
        fun parse(name: String?): CapsuleMode = entries.firstOrNull { it.name == name } ?: DEFAULT
    }
}

/** 一颗胶囊静置后的不透明度;滑块只停在这四档,Settings里存百分比。 */
enum class CapsuleIdleOpacity(val percent: Int) {
    P20(20), P40(40), P70(70), P100(100);

    val alpha: Float get() = percent / 100f

    companion object {
        val DEFAULT = P40
        fun snap(percent: Int): CapsuleIdleOpacity = entries.minBy { kotlin.math.abs(it.percent - percent) }
        fun parse(percent: Int): CapsuleIdleOpacity = entries.firstOrNull { it.percent == percent } ?: DEFAULT
    }
}

/** Expand的胶囊卡片整体缩放的档位;滑块只停在这四档,Settings里存百分比(85 = 0.85×)。只缩放Expand的卡片,
 * Collapse的一颗", "胶囊条和Hold to talk面板不跟着变。 */
enum class CapsuleCardScale(val percent: Int) {
    Small(85), Normal(100), Large(115), XLarge(130);

    val factor: Float get() = percent / 100f

    /**
     * 卡片在缩放前用的宽(Standard dp):卡片Content按 [factor] 放Large渲染,所以Up限除回 [factor],
     * 任何档位渲染出来都不超过「屏宽 − 24dp」", "不Small于 240dp,和Standard档同一个界。
     */
    fun width(screenWidthDp: Int): Dp = minOf(CardWidth, ((screenWidthDp - 24) / factor).coerceAtLeast(240f / factor).dp)

    companion object {
        val DEFAULT = Normal
        fun parse(percent: Int): CapsuleCardScale = entries.firstOrNull { it.percent == percent } ?: DEFAULT
    }
}

/** Standard档Down卡片的宽;放Large", "缩Small档见 [CapsuleCardScale.width]。 */
val CardWidth = 322.dp

/**
 * 一个任务此刻的Look:编号([TaskRun.key])", "所在Conversations", "Status", "接管走到哪一步;
 * 卡片还要它的目标 [goal] 和这一问一答此刻的Look [exchange](步骤", "要You做的事", "结果,和Conversations页同一套推法)。
 * [queueAhead]/[queueBehind] 是它在接管队里前后各有几件(主屏一次只交一个 App);不在队里or不知道时 [queueAhead] 为 -1,
 * 这时按它From等接管的先后算。[runId] 是它的Run records(Conversations里Remember的那一轮带着同一个编号;还没开起Records时为 null)。
 * [onScreen] 是它此刻在Actions一块画面:有自己的Virtual display([com.wangzan101.vexia_zovex.task.TaskRun.displayId] 不是 -1),
 * or正In useBuilt-in browser([com.wangzan101.vexia_zovex.task.TaskRun.webOpen]);卡片据此选任务卡片还是Conversations卡片。
 * [steers] 是它Running插的话和去向([com.wangzan101.vexia_zovex.task.TaskRun.steers]),Conversations卡片的来回里接在原话后面。
 */
data class CapsuleRun(
    val key: String,
    val conversationId: String,
    val state: TaskState,
    val stage: Takeover.Stage = Takeover.Stage.None,
    val goal: String = " ",
    val exchange: Exchange? = null,
    val queueAhead: Int = -1,
    val queueBehind: Int = 0,
    val runId: String? = null,
    val onScreen: Boolean = false,
    val steers: List<SteerNote> = emptyList(),
)

/**
 * 决定胶囊Show什么的AllInput:各任务([runs],含刚Until", "Status已是终态的)", "开关", "Vexia Zovex 自己的界面在不在前台", "
 * 屏幕亮着且没锁", "Accessibility service在运行且浮层画得出来", "卡片是不是Expand着([cardOpen])", "任务Until后留在Background运行的那一页([kept])。
 */
data class CapsuleInputs(
    val runs: List<CapsuleRun>,
    val mode: CapsuleMode,
    val vexia_zovexInForeground: Boolean,
    val screenInteractive: Boolean,
    val serviceAvailable: Boolean,
    val cardOpen: Boolean = false,
    val kept: KeptPage? = null,
    val fullscreen: Boolean = false,
    /** 主动Capabilities判为Worth a look", "User还没在提醒列表里看过的条数(只要个数,Don’t sendNotifications里的任何字)。 */
    val notices: Int = 0,
    /** User在 Vexia Zovex 里此刻开着的Conversations(见 [com.wangzan101.vexia_zovex.chat.CurrentChat]);只在 [vexia_zovexInForeground] 时算看过它。 */
    val viewing: String? = null,
)

/** 胶囊的Status,按优先级从High到Low排([ordinal] Small的先Show);[Idle] 是「Always」时没任务的图标。 */
enum class CapsuleKind {
    HandedOver, NeedTakeover, NeedConfirm, NeedAnswer,
    /** 要You在PhoneUp动一Down手(如在系统的Choose框里Choose),动完Automatic接着做。 */
    NeedStep,
    Held, Running, Done, Failed, Cancelled,
    /** None任务在跑,任务Until后留Down的那一页在Background运行(「Background page running」,绿点)。 */
    KeptPage,
    /** None别的事时,有判为Worth a look", "还没看过的Notifications:空闲图标角Previous match数,点开是提醒列表。不Expand", "不写字。 */
    Notice,
    Idle;

    /** Needs you(胶囊变橙)。App 已经交到You手Up([HandedOver])是顶部那一条,不算在内。 */
    val needsYou: Boolean get() = this == NeedTakeover || this == NeedConfirm || this == NeedAnswer || this == NeedStep

    /** 还没Until(在跑", "等You", "等条件);[KeptPage]", "[Notice]", "[Idle] 不算。 */
    val active: Boolean get() = this != Done && this != Failed && this != Cancelled && this != KeptPage && this != Notice && this != Idle
}

sealed interface CapsuleView {
    data object Hidden : CapsuleView

    /**
     * Show capsule(or「You’re on it」那一条):[text] 是那一行字(已拼OK「共 N 件」),[detail] 只在 [CapsuleKind.HandedOver] 时有,
     * 是那条Down面的Small字。[count] 是Running task数([CapsuleKind.Notice] 时是还没看的提醒条数),[needCount] 是其MediumNeeds you的件数。
     * [runKey]/[conversationId] 是胶囊Speak的那件事。平时是一颗 Vexia Zovex 图标(Status画在圈和角标Up),
     * [pill] 时Expand成带这一行字的胶囊(有Needs you的", "刚办完时)。[widthEpoch] 不变时胶囊只变宽不变窄,
     * 变了(Use了StatusorUse了一件事)重New定宽。
     */
    data class Shown(
        val kind: CapsuleKind,
        val text: String,
        val detail: String? = null,
        val count: Int = 0,
        val needCount: Int = 0,
        val runKey: String? = null,
        val conversationId: String? = null,
        val pill: Boolean = false,
        val widthEpoch: Int = 0,
    ) : CapsuleView
}

/**
 * 胶囊的纯逻辑:每次Input变了(or到了 [nextChangeAt])调 [update],得到此刻该Show什么。规则:
 * - 不Show:开关关着", "Accessibility serviceUnavailable", "Vexia Zovex 自己的界面在前台", "屏幕关着or锁着;
 * - 一次只Show最要紧的那件事,优先级见 [CapsuleKind];OK几件事时拼Up「共 N 件」,有Needs you的变橙:「1 件Needs you · 共 2 件」;
 * - 平时是一颗图标:在跑", "等条件时只在圈和角标Up变,Use了一步不Expand;
 * - 有Needs you的", "而User还没在卡片里看过它时Expand成胶囊,一直停着,直到Open卡片or那件事不再要You;
 *   Open卡片时看到的那几件(同一件事", "同一个Wait)记为看过,Collapse后回到一颗(橙色),来了New的才再Expand;
 * - Done / Could not finish it / Stopped先Expand [PILL_MS],再缩回一颗带着结果角标,共停 [LINGER_MS] 后消失(「Always」时回到图标);
 *   消失后扇形里的「看结果」入口还留着,直到User看过那件事(见 [unseen]);
 *   在卡片里看过的直接是一颗;卡片Expand着时这段Time停表:User正看着的结果不会被收走,Collapse卡片后接着走剩Down的Time;
 *   停完消失的不再回来(Calls方之后还列着它也不算);Conversations删掉了([forget])时它已Until的任务马Up消失;
 * - None任务", "结果也停完了,而任务Until后留Down的那一页还在Background运行时,Expand成「Background page running」一直停着(开关是「从不Show」时照样不Show,
 *   只靠Notifications);
 * - 再None别的事", "开关是「Always」时,有判为Worth a look", "还没看过的Notifications就在图标角Up写个数([CapsuleKind.Notice]),不Expand", "不计时;
 * - 同一件事", "同一个Status里Use句时每句至少停 [MIN_SENTENCE_MS],这期间来的只留Last一句;Use了StatusorUse了一件事马UpUse。
 * 卡片按什么先后挑那一件见 [cardRuns]。
 * [reasonLabel] 把接管原因(login 等)Use成给人看的Name,认不出为 null。Time由Calls方给,Test里用假时钟。
 */
class CapsuleModel(private val reasonLabel: (String) -> String? = { null }) {
    private class Ended(val run: CapsuleRun, val at: Long)

    /** 一件事此刻在等的那一Down:同一件", "同一个Status", "同一个接管阶段算同一个。 */
    private data class Mark(val key: String, val state: TaskState, val stage: Takeover.Stage)

    /** 各任务第一次出现的时刻:同样要紧时按先后排,卡片UpShowTime taken。 */
    private val firstSeen = HashMap<String, Long>()
    private val ended = HashMap<String, Ended>()
    /** 停完orConversations删掉而拿掉的已Until任务:Calls方还列着时不再记进 [ended];Calls方不再列的就忘掉。 */
    private val dropped = HashSet<String>()
    /** 在等接管or已经接手的任务,按From等的先后:主屏一次只交一个,排在前面的先处理。 */
    private val takeoverSince = LinkedHashMap<String, Long>()
    /** User在卡片里看过的Needs you和结果:不再Expand成胶囊。 */
    private val seen = HashSet<Mark>()
    /**
     * 办完了", "User还没看过的结果,RecentUntil的在前,最多 [UNSEEN_KEEP] 件:胶囊停完回到别的Look后,扇形里照样有它的「看结果」入口。
     * 在卡片里看了那个Conversations", "在 Vexia Zovex 里开着那个Conversations([viewed])", "Conversations删掉([forget])", "关掉胶囊时拿掉。
     */
    private val unseenRuns = ArrayList<CapsuleRun>()
    /** 卡片Expand起的时刻;Expand着时Until的任务不往Down计时。 */
    private var frozenSince: Long? = null
    private var lastRuns: List<CapsuleRun> = emptyList()

    private var shownIdentity: Triple<CapsuleKind, String?, Boolean>? = null
    private var shownText: String? = null
    private var shownAt = 0L
    private var epoch = 0

    /** Input不变时OutputDown一次会变的时刻(等着Use的那句话", "办完后缩回一颗和消失);None为 null。 */
    var nextChangeAt: Long? = null
        private set

    fun update(inputs: CapsuleInputs, now: Long): CapsuleView {
        nextChangeAt = null
        lastRuns = inputs.runs
        val keys = inputs.runs.map { it.key }.toSet()
        inputs.runs.forEach { firstSeen.getOrPut(it.key) { now } }
        if (inputs.cardOpen) {
            if (frozenSince == null) frozenSince = now
        } else frozenSince?.let { since ->
            // Collapse卡片:Expand的这段Time不算,Until的任务接着走剩Down的Time
            val paused = now - since
            ended.replaceAll { _, e -> Ended(e.run, e.at + paused) }
            frozenSince = null
        }
        dropped.retainAll(keys)
        inputs.runs.filter { it.state.ended() && it.key !in dropped && it.key !in ended }.forEach {
            ended[it.key] = Ended(it, frozenSince ?: now)
            // New办完的排在最前,挤掉放不Down的旧的
            unseenRuns.removeAll { u -> u.key == it.key }
            unseenRuns.add(0, it)
            while (unseenRuns.size > UNSEEN_KEEP) unseenRuns.removeAt(unseenRuns.lastIndex)
        }
        // 关掉了胶囊:留着的结果入口一起清掉;在 Vexia Zovex 里开着那个Conversations就算看过了
        if (inputs.mode == CapsuleMode.Off) unseenRuns.clear()
        if (inputs.vexia_zovexInForeground) inputs.viewing?.let(::viewed)
        if (frozenSince == null) drop(ended.filterValues { now - it.at >= LINGER_MS }.keys)
        firstSeen.keys.retainAll(keys + ended.keys)
        val waiting = inputs.runs.filter { it.state is TaskState.WaitingTakeover && it.stage != Takeover.Stage.None }.map { it.key }
        takeoverSince.keys.retainAll(waiting.toSet())
        waiting.forEach { takeoverSince.getOrPut(it) { now } }
        // 看过的只留还在的;卡片Expand着时此刻的Needs you和结果都算看过
        val marks = needMarks(inputs.runs) + ended.values.map { it.run.mark() }
        seen.retainAll(marks)
        if (inputs.cardOpen) seen += marks

        if (inputs.mode == CapsuleMode.Off || !inputs.serviceAvailable || inputs.fullscreen || inputs.vexia_zovexInForeground || !inputs.screenInteractive) {
            // 再出现时直接Show最New的那句,不接着Up次的节流
            shownIdentity = null
            shownText = null
            return CapsuleView.Hidden
        }
        val candidate = activeView(inputs.runs) ?: endedView(now) ?: keptView(inputs.kept) ?: noticeView(inputs) ?: idleView(inputs.mode) ?: run {
            shownIdentity = null
            shownText = null
            return CapsuleView.Hidden
        }
        return throttle(candidate, now)
    }

    /** Conversations [conversationId] 删掉了:它已Until的任务马Up从胶囊和卡片Up拿掉(留着的结果入口也是),Running的照旧。 */
    fun forget(conversationId: String) {
        drop(ended.filterValues { it.run.conversationId == conversationId }.keys)
        viewed(conversationId)
    }

    /** User看过了Conversations [conversationId](卡片里Expand着它", "在 Vexia Zovex 里开着它):它办完的结果不再留入口。 */
    fun viewed(conversationId: String) {
        unseenRuns.removeAll { it.conversationId == conversationId }
    }

    /** 办完了还没看过的结果(RecentUntil的在前,见 [unseenRuns]):扇形里每件一个「看结果」入口,胶囊回到空闲后也还在。 */
    fun unseen(): List<CardRun> = unseenRuns.map { r ->
        val (kind, text) = endedLine(r.state)
        CardRun(r, kind, text)
    }

    private fun drop(keys: Set<String>) {
        ended.keys.removeAll(keys)
        dropped += keys
    }

    private fun needMarks(runs: List<CapsuleRun>): Set<Mark> =
        runs.filter { it.state != TaskState.Idle && !it.state.ended() && describe(it).kind.needsYou }.map { it.mark() }.toSet()

    private fun CapsuleRun.mark() = Mark(key, state, stage)

    private fun activeView(runs: List<CapsuleRun>): CapsuleView.Shown? {
        val active = runs.filter { it.state != TaskState.Idle && !it.state.ended() }
        if (active.isEmpty()) return null
        val described = active.map { it to describe(it) }
        // 同样要紧的几件里先Speak接管队里排在前面的,再Speak先From的那件
        val (top, line) = described.minWith(order)
        val count = active.size
        val needCount = described.count { it.second.kind.needsYou }
        var detail: String? = null
        val text = when {
            line.kind == CapsuleKind.HandedOver -> {
                val behind = spot(top)?.second ?: described.count { it.first !== top && it.second.kind == CapsuleKind.NeedTakeover }
                detail = if (behind > 0) trPlural(R.plurals.capsule_behind, behind)
                    else listOfNotNull(line.reason, tr(R.string.capsule_then_tap_right)).joinToString(" · ")
                line.text
            }
            count >= 2 && needCount > 0 -> tr(R.string.capsule_need_of_total, needCount, count)
            count >= 2 -> tr(R.string.capsule_of_total, line.text, count)
            else -> line.text
        }
        // 有还没在卡片里看过的Needs you:Expand成胶囊,一直停着
        val pill = line.kind.needsYou && described.any { (r, l) -> l.kind.needsYou && r.mark() !in seen }
        return CapsuleView.Shown(line.kind, text, detail, count, needCount, top.key, top.conversationId, pill = pill)
    }

    /** RecentUntil的那件:先Expand成胶囊,再缩回一颗带着结果角标;在卡片里看过的直接是一颗;卡片Expand着时停表。 */
    private fun endedView(now: Long): CapsuleView.Shown? {
        val last = ended.values.maxByOrNull { it.at } ?: return null
        val age = (frozenSince ?: now) - last.at
        val pill = age < PILL_MS && last.run.mark() !in seen
        if (frozenSince == null) later(last.at + if (pill) PILL_MS else LINGER_MS)
        val (kind, text) = endedLine(last.run.state)
        return CapsuleView.Shown(kind, text, runKey = last.run.key, conversationId = last.run.conversationId, pill = pill)
    }

    private fun endedLine(s: TaskState): Pair<CapsuleKind, String> = when (s) {
        is TaskState.Succeeded -> CapsuleKind.Done to tr(R.string.capsule_done_tap)
        is TaskState.Failed -> CapsuleKind.Failed to tr(R.string.capsule_failed_tap)
        else -> CapsuleKind.Cancelled to tr(R.string.capsule_stopped)
    }

    /**
     * 卡片从Medium挑一件的几件事(Up一次 [update] 的Input,见 [CapsuleCards.of]):Running的按要紧程度排(同样要紧的先From的在前),
     * 后面是还没消失的已Until的(RecentUntil的在前)。在跑", "等条件时带From的时刻;等接管的带排在它前后的件数。
     */
    fun cardRuns(): List<CardRun> {
        val active = lastRuns.filter { it.state != TaskState.Idle && !it.state.ended() }
            .map { it to describe(it) }
            .sortedWith(order)
        val activeKeys = active.map { it.first.key }.toSet()
        return active.map { (r, line) ->
            val (ahead, behind) = spot(r) ?: (0 to 0)
            val timed = line.kind == CapsuleKind.Running || line.kind == CapsuleKind.Held
            CardRun(r, line.kind, line.text, startedAt = if (timed) firstSeen[r.key] else null, ahead = ahead, behind = behind)
        } + ended.values.filter { it.run.key !in activeKeys }.sortedByDescending { it.at }.map { e ->
            val (kind, text) = endedLine(e.run.state)
            CardRun(e.run, kind, text)
        }
    }

    /**
     * 单独一件事在卡片里的Look(不经 [update]", "不排先后):别处只跟着一件事时用(Browser页Up那一页的Conversations面板)。
     * 已Until的按Until的Speak法;等接管的排位用它自带的队列Location。
     */
    fun cardRunOf(r: CapsuleRun): CardRun {
        if (r.state.ended()) {
            val (kind, text) = endedLine(r.state)
            return CardRun(r, kind, text)
        }
        val line = describe(r)
        return CardRun(r, line.kind, line.text, ahead = r.queueAhead.coerceAtLeast(0), behind = r.queueBehind)
    }

    /** 要紧的在前;同样要紧的,接管队里排在前面的在前,再按From的先后。 */
    private val order = compareBy<Pair<CapsuleRun, Line>>(
        { it.second.kind.ordinal }, { spot(it.first)?.first ?: Int.MAX_VALUE }, { firstSeen[it.first.key] ?: 0L },
    )

    /** 在接管队里前后各有几件:有真实的队列Location用它,None时按From等接管的先后;不在等接管为 null。 */
    private fun spot(r: CapsuleRun): Pair<Int, Int>? {
        if (r.queueAhead >= 0) return r.queueAhead to r.queueBehind
        val queue = takeoverSince.keys.toList()
        val i = queue.indexOf(r.key)
        return if (i < 0) null else i to queue.size - 1 - i
    }

    /** 留在Background运行的那一页:Expand成胶囊,Speak的是它From的那个Conversations。 */
    private fun keptView(kept: KeptPage?): CapsuleView.Shown? =
        kept?.let { CapsuleView.Shown(CapsuleKind.KeptPage, KEPT, conversationId = it.conversationId, pill = true) }

    /**
     * Worth a look的条数:和空闲图标一样只在「Always」时有(「During tasks」只管任务;那时从主动Capabilities页进提醒列表)。
     * 只是一颗图标角Up的数,不Expand", "不写字:Notifications里的字(谁都能发)不Up胶囊。
     */
    private fun noticeView(inputs: CapsuleInputs): CapsuleView.Shown? =
        if (inputs.mode == CapsuleMode.Always && inputs.notices > 0) CapsuleView.Shown(CapsuleKind.Notice, " ", count = inputs.notices) else null

    private fun idleView(mode: CapsuleMode): CapsuleView.Shown? =
        if (mode == CapsuleMode.Always) CapsuleView.Shown(CapsuleKind.Idle, " ") else null

    /**
     * 同一件事", "同一个Status里Use句:离Up一句不到 [MIN_SENTENCE_MS] 就先留着Up一句,到时候再Use成那时最New的。
     * Expand", "缩回也算Use了一段,胶囊重New定宽。
     */
    private fun throttle(v: CapsuleView.Shown, now: Long): CapsuleView.Shown {
        val identity = Triple(v.kind, v.runKey, v.pill)
        if (identity != shownIdentity) {
            shownIdentity = identity
            shownText = v.text
            shownAt = now
            epoch++
            return v.copy(widthEpoch = epoch)
        }
        if (v.text != shownText) {
            if (now - shownAt >= MIN_SENTENCE_MS) {
                shownText = v.text
                shownAt = now
            } else {
                later(shownAt + MIN_SENTENCE_MS)
            }
        }
        return v.copy(text = shownText ?: v.text, widthEpoch = epoch)
    }

    private fun later(at: Long) {
        nextChangeAt = nextChangeAt?.coerceAtMost(at) ?: at
    }

    private class Line(val kind: CapsuleKind, val text: String, val reason: String? = null)

    private fun describe(r: CapsuleRun): Line = when (val s = r.state) {
        is TaskState.WaitingTakeover -> when (r.stage) {
            Takeover.Stage.HandedOver -> Line(CapsuleKind.HandedOver, HANDED_OVER, reasonLabel(s.reason))
            Takeover.Stage.Waiting -> Line(
                CapsuleKind.NeedTakeover,
                tr(R.string.capsule_needs_you, reasonLabel(s.reason) ?: oneLine(s.message).ifEmpty { tr(R.string.capsule_handle_it) }),
            )
            // 已Hand back", "循环还没往Down走的那一Small段
            Takeover.Stage.None -> Line(CapsuleKind.Running, CONTINUING)
        }
        is TaskState.WaitingConfirmation -> Line(CapsuleKind.NeedConfirm, tr(R.string.capsule_needs_ok, ConfirmationCopy.actionLabel(s.request.action)))
        is TaskState.WaitingInput -> Line(CapsuleKind.NeedAnswer, tr(R.string.capsule_asks, oneLine(s.prompt)))
        is TaskState.Held -> if (s.reason.needsYou) Line(CapsuleKind.NeedStep, tr(R.string.capsule_needs_you, oneLine(s.reason.why).ifEmpty { tr(R.string.capsule_handle_it) }))
        else Line(CapsuleKind.Held, oneLine(s.reason.why).let { if (it.isEmpty()) tr(R.string.capsule_hold) else tr(R.string.capsule_hold_why, it) })
        is TaskState.Running -> Line(CapsuleKind.Running, runningText(s))
        else -> Line(CapsuleKind.Running, THINKING)
    }

    companion object {
        const val MIN_SENTENCE_MS = 1_500L
        /** 办完后Expand成胶囊多久。 */
        const val PILL_MS = 4_000L
        /** 办完后一共停多久(Expand的那段加Up缩回一颗带角标的那段)。 */
        const val LINGER_MS = 10_000L
        /** 办完没看的结果在扇形里最多留几件入口。 */
        const val UNSEEN_KEEP = 1
        val HANDED_OVER: String get() = tr(R.string.capsule_you_handle)
        val THINKING: String get() = tr(R.string.capsule_thinking)
        val PREPARING: String get() = tr(R.string.runtime_preparing)
        val CONTINUING: String get() = tr(R.string.capsule_continuing)
        val KEPT: String get() = tr(R.string.kept_capsule)

        /** 此刻在做什么:正在调 MCP 先Speak哪个Connection器;回放", "批量执行写进度;否则先用Model随Calls写的话,再用Calls里的用意,都None用固定Speak法。 */
        fun runningText(s: TaskState.Running): String {
            s.mcpConnector?.let { return StatusCopy.callingMcp(it) }
            s.progress?.let { return progressText(it) }
            val said = listOfNotNull(s.narration, s.reason).map(::oneLine).firstOrNull { it.isNotEmpty() }
            return said ?: if (s.step == 0) PREPARING else THINKING
        }

        fun progressText(p: RunProgress): String = when (p) {
            is RunProgress.Replay -> tr(R.string.capsule_replay, p.step, p.total)
            is RunProgress.Batch -> trPlural(R.plurals.capsule_batch, p.steps)
            is RunProgress.Task -> StatusCopy.progress(p)
            is RunProgress.WaitingForApp -> tr(R.string.progress_waiting_app, p.app)
        }

        /** Model写的字压成一行。 */
        private fun oneLine(s: String) = s.replace(Regex("\\s+"), " ").trim()

        private fun TaskState.ended() = this is TaskState.Succeeded || this is TaskState.Failed || this == TaskState.Cancelled
    }
}

/**
 * 胶囊的透明度:一颗图标不碰它 [IDLE_MS] 后淡到 [BALL](圈和角标保持实色,由界面管);
 * 碰到orStatus变了马UpRestore(Calls方从那一刻重New计时)。Expand成胶囊时", "Needs you时", "「Your turn」那一条不淡。
 */
object CapsuleFade {
    const val IDLE_MS = 3_000L
    const val BALL = 0.4f

    /** [idleFor] 是离Up次碰到orStatus变了过了多久。 */
    fun alpha(kind: CapsuleKind, needCount: Int, pill: Boolean, idleFor: Long, idleAlpha: Float = BALL): Float = when {
        pill || kind.needsYou || needCount > 0 || kind == CapsuleKind.HandedOver -> 1f
        idleFor < IDLE_MS -> 1f
        else -> idleAlpha
    }
}
