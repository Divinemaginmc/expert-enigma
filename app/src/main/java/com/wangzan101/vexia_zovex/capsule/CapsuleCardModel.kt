package com.wangzan101.vexia_zovex.capsule

import com.wangzan101.vexia_zovex.R
import com.wangzan101.vexia_zovex.cap.web.KeptPage
import com.wangzan101.vexia_zovex.i18n.tr
import com.wangzan101.vexia_zovex.i18n.trPlural
import com.wangzan101.vexia_zovex.task.ConfirmationCopy
import com.wangzan101.vexia_zovex.task.ConfirmationNotifier
import com.wangzan101.vexia_zovex.core.agent.TaskState
import com.wangzan101.vexia_zovex.chat.ui.Exchange
import com.wangzan101.vexia_zovex.chat.ui.ExchangeStatus
import com.wangzan101.vexia_zovex.settings.ui.StatusCopy

/**
 * 卡片里的一件事:[kind]/[line] 和胶囊Up那件事的Speak法一致;[startedAt] 在跑", "等条件时有(ShowTime taken);
 * [ahead]/[behind] 是接管队里排在它前面", "后面还有几件(主屏一次只交一个 App)。
 */
data class CardRun(
    val run: CapsuleRun,
    val kind: CapsuleKind,
    val line: String,
    val startedAt: Long? = null,
    val ahead: Int = 0,
    val behind: Int = 0,
)

/**
 * 卡片此刻Show什么:卡片只Speak一件事,不是列表(怎么挑见 [CapsuleCards.of])。那件此刻在Use apps orWeb就是任务卡片([Detail]),
 * 否则是那个Conversations的Conversations卡片([Chat]);None任务(开关是「Always」)时也是Conversations卡片,Don’t send任务。
 */
sealed interface CardView {
    /** 任务卡片:Small画面", "步骤", "要You做的事和按钮。 */
    data class Detail(val run: CardRun, val content: CardContent) : CardView

    /**
     * Conversations卡片:[conversationId] 那个Conversations的来回(见 [ChatThread])。带着 [run] 时是那件事所在的Conversations,[content] 是它此刻的Look
     * (要YouAnswer", "Approve时按钮固定在ConversationsDown面)。Don’t send任务时是空闲卡片:接着User此刻在的那个Conversations([current]),NoneRecords时接着Recent的
     * 那个([title] 是它的Title);[fresh] 时是New chat;None任何Conversations时 [conversationId] 为 null,只能开New chat。
     */
    data class Chat(
        val conversationId: String?,
        val run: CardRun? = null,
        val content: CardContent? = null,
        val title: String? = null,
        val fresh: Boolean = false,
        /**
         * User此刻在 App 里就在这个Conversations(见 [CapsuleIdle]):别的Conversations里已Until", "还挂着的那件不把卡片抢过去。
         * 兜底那张「接着RecentConversations」是 false。
         */
        val current: Boolean = false,
    ) : CardView {
        /** 卡片里列哪个Conversations", "Send去的话进哪个Conversations:空闲卡片的New chat时为 null(由Calls方New开一个)。 */
        val target: String? get() = if (fresh) null else conversationId
    }

    /** 留在Background运行的那一页:Live view", "还剩多久Automatic关", "From哪个Conversations,「Open chat」「Close page」。NoneInput框。 */
    data class Kept(val page: KeptPage) : CardView
}

/** 卡片底部Input框里的话交给谁:插话给在跑的任务", "Answer Vexia Zovex 的提问", "同一个Conversations接着Speak", "空闲时FromSpeak。 */
enum class CardInputKind { Steer, Answer, Continue, Start }

data class CardInput(val hint: String, val kind: CardInputKind)

/** Details里按Status放的Content;按钮都转成任务Server现有的动作。 */
sealed interface CardContent {
    /** 干活Medium:做过的步骤(最多 [CapsuleCards.STEPS] 步),Last一步是此刻在做的;Stop在Input框Right边。 */
    data class Working(val steps: List<String>) : CardContent

    /**
     * 要You接管:[need] 是那一句「需要You:…」,[body] 是为什么(Model写的话,Pay时加Up商品", "金额", "Address);
     * 排在别的接管后面时 [canTakeOver] 为 false,[queueLine] 写明先后。
     */
    data class Takeover(val need: String, val body: String, val queueLine: String?, val canTakeOver: Boolean) : CardContent

    /** Needed your OK一次花钱的Actions(只能Approve这一次):和Conversations页的确认卡片同一套字和编号 [key]。 */
    /** [taskWide] 时多给「这次任务内同类都Allow」。 */
    data class Confirm(val title: String, val body: String, val key: Int, val taskWide: Boolean = false) : CardContent

    /** Vexia Zovex 问You:给了 [options] 就列成按钮;None选项的Answer在 Vexia Zovex 里Type(卡片里的InputNext再做)。 */
    data class Question(val prompt: String, val options: List<String>) : CardContent

    /** 等条件:为什么停;[resumable] 时给「Resume」。 */
    data class Held(val why: String, val resumable: Boolean) : CardContent

    /** Done / Could not finish it / Stopped:Answer在Conversations卡片的来回里。 */
    data class Result(val kind: CapsuleKind) : CardContent
}

/** 卡片Content的纯逻辑:挑哪一件", "任务卡片还是Conversations卡片,每种Status放什么,步骤取哪几条。 */
object CapsuleCards {
    /** 干活Medium最多带几步(只为限住内存):卡片里那段和Small画面一样High,放不Down的旧步骤往Up滚着看。 */
    const val STEPS = 50

    val QUEUED_AHEAD: String get() = tr(R.string.card_queued_ahead)

    /**
     * Expand时Show哪一件(只一件,None列表,也不在卡片里切Use;同时有别的事,到 Vexia Zovex 的Conversations页看):
     * 先是刚在卡片里发了话的那个Conversations([follow])的任务(Running的优先),OK让User在卡片里看到Answer;
     * 否则按 [runs] 的先后取第一件——[CapsuleModel.cardRuns] 已排成Needs you(接管", "Approve", "Answer)在前,再是Running的,
     * Last是刚Until", "还没消失的;一件都None时,任务Until后留Down的那一页还在Background运行([kept])就是它的卡片,
     * 再None是 [idle](为 null 就Collapse)。选出的那件是任务卡片还是Conversations卡片见 [taskCard]。
     *
     * [idle] 是User此刻在的那个Conversations([CardView.Chat.current])时,别的Conversations里已Until", "还挂着的结果不把卡片抢过去:
     * 否则在Conversations页New开一个Conversations,点开胶囊看到的还是Previous matchConversations的结果卡片。跟着的Conversations([follow])里已Until的那件不在此列,照旧Show它的结果。
     */
    fun of(runs: List<CardRun>, follow: String? = null, idle: CardView.Chat? = null, kept: KeptPage? = null): CardView? {
        val pick = follow?.let { f ->
            runs.firstOrNull { it.run.conversationId == f && it.kind.active } ?: runs.firstOrNull { it.run.conversationId == f }
        } ?: runs.firstOrNull()
        // 只顶掉「别的Conversations里已Until", "还挂着」的那件(跟着的Conversations除外);一件都None时留Down来那页照旧是它的卡片(见 kept 一路)
        val elsewhere = idle?.current == true && pick != null && !pick.kind.active && pick.run.conversationId != idle.conversationId &&
            pick.run.conversationId != follow
        if (elsewhere) return idle
        pick ?: return kept?.let(CardView::Kept) ?: idle
        return if (taskCard(pick)) CardView.Detail(pick, content(pick))
            else CardView.Chat(pick.run.conversationId, pick, content(pick))
    }

    /**
     * 按此刻的Status,不按经过:还没Until", "此刻在Use apps orWeb([CapsuleRun.onScreen])的是任务卡片;
     * 别的(纯Chat", "已经Until的,Package括Actions过 App", "办完回了话的)都是Conversations卡片。
     */
    fun taskCard(r: CardRun): Boolean = r.kind.active && r.run.onScreen

    val HINT_STEER: String get() = tr(R.string.chat_placeholder_busy)
    val HINT_ANSWER: String get() = tr(R.string.card_hint_answer)
    val HINT_CONTINUE: String get() = tr(R.string.card_hint_continue)
    val HINT_START: String get() = tr(R.string.chat_empty_prompt)

    /** 卡片底部有NoneInput框", "交给谁:要You接管", "Needed your OK时None(先处理那件事);空闲卡片是FromSpeak。 */
    fun input(card: CardView): CardInput? = when (card) {
        is CardView.Chat -> card.content?.let(::inputFor) ?: CardInput(HINT_START, CardInputKind.Start).takeIf { card.run == null }
        is CardView.Detail -> inputFor(card.content)
        is CardView.Kept -> null
    }

    private fun inputFor(content: CardContent): CardInput? = when (content) {
        is CardContent.Working, is CardContent.Held -> CardInput(HINT_STEER, CardInputKind.Steer)
        is CardContent.Question -> CardInput(HINT_ANSWER, CardInputKind.Answer)
        is CardContent.Result -> CardInput(HINT_CONTINUE, CardInputKind.Continue)
        is CardContent.Takeover, is CardContent.Confirm -> null
    }

    /**
     * 卡片Input框里的话(连同截Down的屏幕)进哪个Conversations:任务卡片", "带着任务的Conversations卡片是那件事所在的Conversations;空闲卡片是它接着的Conversations,
     * 选了New chatorNone yet任何Conversations时为 null(由Calls方New开一个)。
     */
    fun conversationOf(card: CardView): String? = when (card) {
        is CardView.Detail -> card.run.run.conversationId
        is CardView.Chat -> card.run?.run?.conversationId ?: card.target
        is CardView.Kept -> card.page.conversationId
    }

    /** 任务还在进行(干活Medium", "Vexia Zovex 问You", "等条件)时Input框Right边的Stop键停哪件;别的时候为 null。 */
    fun stopKey(card: CardView): String? {
        val (run, content) = when (card) {
            is CardView.Detail -> card.run to card.content
            is CardView.Chat -> (card.run ?: return null) to (card.content ?: return null)
            is CardView.Kept -> return null
        }
        val live = content is CardContent.Working || content is CardContent.Question || content is CardContent.Held
        return run.run.key.takeIf { live }
    }

    fun content(r: CardRun): CardContent {
        val ex = r.run.exchange
        return when (val s = r.run.state) {
            is TaskState.WaitingTakeover -> CardContent.Takeover(
                need = r.line,
                body = listOfNotNull(s.message.trim().ifEmpty { null }, StatusCopy.paymentLines(s.item, s.amount, s.address)).joinToString("\n"),
                queueLine = when {
                    r.ahead > 0 -> QUEUED_AHEAD
                    r.behind > 0 -> trPlural(R.plurals.capsule_behind, r.behind)
                    else -> null
                },
                canTakeOver = r.ahead == 0 && r.kind == CapsuleKind.NeedTakeover,
            )
            is TaskState.WaitingConfirmation -> (ex?.status as? ExchangeStatus.NeedsConfirmation)
                ?.let { CardContent.Confirm(it.title, it.body, it.key, it.taskWide) }
                // 还没推出这一问一答时(刚From跟)用Package名代替 App 名
                ?: CardContent.Confirm(
                    ConfirmationCopy.title(s.request), ConfirmationCopy.detail(s.request, s.request.app),
                    ConfirmationNotifier.requestKey(s), s.taskWide,
                )
            is TaskState.WaitingInput -> CardContent.Question(s.prompt.trim(), s.options.orEmpty().filter(String::isNotBlank))
            is TaskState.Held -> CardContent.Held(s.reason.why.trim().ifEmpty { tr(R.string.capsule_hold) }, s.reason.resumable)
            is TaskState.Succeeded -> CardContent.Result(CapsuleKind.Done)
            is TaskState.Failed -> CardContent.Result(CapsuleKind.Failed)
            TaskState.Cancelled -> CardContent.Result(CapsuleKind.Cancelled)
            else -> CardContent.Working(steps(ex, r.line))
        }
    }

    /** Recent [STEPS] 步(旧的在前):实际做过的事(和Conversations页的步骤同一套Speak法),此刻在做的那句和Last一步不同时接在后面。 */
    fun steps(ex: Exchange?, line: String): List<String> {
        val done = ex?.steps.orEmpty().map { it.text }
        val all = if (line.isNotBlank() && done.lastOrNull() != line) done + line else done
        return all.takeLast(STEPS)
    }

    /** 卡片顶Up的Small字Speak这件事在什么Status。 */
    fun status(kind: CapsuleKind): String = when (kind) {
        CapsuleKind.HandedOver -> tr(R.string.capsule_handed_over)
        CapsuleKind.NeedTakeover -> tr(R.string.takeover_title)
        CapsuleKind.NeedConfirm -> tr(R.string.chat_wait_approval)
        CapsuleKind.NeedAnswer -> tr(R.string.chat_wait_answer)
        CapsuleKind.NeedStep -> tr(R.string.takeover_title)
        CapsuleKind.Held -> tr(R.string.capsule_hold)
        CapsuleKind.Running -> tr(R.string.capsule_running)
        CapsuleKind.Done -> tr(R.string.capsule_done)
        CapsuleKind.Failed -> tr(R.string.capsule_failed)
        CapsuleKind.Cancelled -> tr(R.string.capsule_stopped)
        CapsuleKind.KeptPage -> tr(R.string.kept_capsule)
        CapsuleKind.Notice -> tr(R.string.notice_hint_title)
        CapsuleKind.Idle -> "Vexia Zovex"
    }

    /** 这种Content旁边放不放Virtual displaySmall画面(还要那件事真有画面):干活Medium", "要You接管", "等条件时放。 */
    fun showsScreen(content: CardContent): Boolean =
        content is CardContent.Working || content is CardContent.Takeover || content is CardContent.Held
}
