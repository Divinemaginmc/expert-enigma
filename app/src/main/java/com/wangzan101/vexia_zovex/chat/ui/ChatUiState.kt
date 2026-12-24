package com.wangzan101.vexia_zovex.chat.ui

import com.wangzan101.vexia_zovex.R
import com.wangzan101.vexia_zovex.i18n.tr
import com.wangzan101.vexia_zovex.i18n.uiLocale
import com.wangzan101.vexia_zovex.chat.SharedDraft
import com.wangzan101.vexia_zovex.cap.sandbox.SharedFile
import com.wangzan101.vexia_zovex.cap.sandbox.AttachmentFailure
import com.wangzan101.vexia_zovex.core.agent.QuoteMessage
import com.wangzan101.vexia_zovex.core.agent.NoticeTurn
import com.wangzan101.vexia_zovex.core.agent.Turn
import com.wangzan101.vexia_zovex.core.learn.memory.MemoryNote
import com.wangzan101.vexia_zovex.core.run.record.RunEvent
import com.wangzan101.vexia_zovex.core.learn.skills.SkillNote
import com.wangzan101.vexia_zovex.settings.Problem
import com.wangzan101.vexia_zovex.takeover.Takeover
import com.wangzan101.vexia_zovex.task.REMINDER_RUN_PREFIX
import com.wangzan101.vexia_zovex.task.RunRecovery
import com.wangzan101.vexia_zovex.task.SCHEDULE_FAILED_RUN_PREFIX
import com.wangzan101.vexia_zovex.task.SCHEDULE_UNCERTAIN_RUN_PREFIX
import com.wangzan101.vexia_zovex.task.SteerNote
import com.wangzan101.vexia_zovex.task.SteerState
import com.wangzan101.vexia_zovex.task.QueuedFollowUp
import com.wangzan101.vexia_zovex.core.agent.AttachedPage
import com.wangzan101.vexia_zovex.core.screen.user.UserScreenMessage

enum class StepState { Ok, Run, Wait, Dim }

/**
 * 一步里的一个动作:做了什么([label],Tools的界面Speak法,不是Tools名)", "对什么", "结果如何(Run records里的 effect)。
 * 点开这一步时逐条列出来——一行Title写的是汇总,Think看它到底点了什么", "打了什么字,看这里。
 */

/**
 * 执行过程里的一行,From实际做过的事(运行事件里的活动):[title] 是做了什么(Read类合并成「看了WeChat的Chat列表」),
 * [reason] 是Model给那一步写的用意(没写时为空),[subtitle] 是Failed时的Speak明,平时为空。
 */
data class StepRow(val step: Int, val title: String, val subtitle: String, val state: StepState, val reason: String = " ") {
    /** 这一步在界面Up的Speak法:Model自己的话,None时用Tools的Speak法。 */
    val text: String get() = if (shouldHideRawReason(reason)) title else reason.ifEmpty { title }

    companion object {
        /**
         * 当界面Language为非Chinese环境（如CurrentLanguage为英文），而Model未遵循InstructionsOutput了Package含Chinese字符的用意时，
         * 避免在界面Up展示突兀的生硬Chinese，回退为已本地化的动作Title（如 Tap · WeChat）。
         * 「像Chinese」要求含汉字且不含假名:Japanese书面语几乎必混假名(助词/活用),只有假名能把Japanese从汉字里分出来,
         * 否则Japanese界面DownModel按LanguageInstructions写的Japanese用意会被整条Hide。
         */
        internal fun shouldHideRawReason(reason: String, isChineseLocale: Boolean = uiLocale().language == "zh"): Boolean {
            if (reason.isEmpty()) return false
            if (isChineseLocale) return false
            return reason.any { it in '\u4e00'..'\u9fa5' } && reason.none { it in '\u3040'..'\u30ff' }
        }
    }
}

sealed interface ExchangeStatus {
    data object Working : ExchangeStatus
    data object WaitingUnlock : ExchangeStatus
    /** Pay接管时 [item]/[amount]/[address] 单独列在卡片Up。 */
    data class NeedsTakeover(
        val reason: String, val message: String,
        val item: String? = null, val amount: String? = null, val address: String? = null,
    ) : ExchangeStatus
    data class NeedsInput(val prompt: String, val options: List<String>?) : ExchangeStatus
    /**
     * 等UserApprove一次要花钱的Actions(只能Approve这一次);[title]「Needed your OK:<动作>」,[body] 一行一个字段(App", "对象", "完整Content", "金额)。
     * [key] 是这次申报的编号,按钮带着它,点在旧卡片Up不算数。
     */
    /** [taskWide] 时卡片多给「这次任务内同类都Allow」。 */
    data class NeedsConfirmation(val title: String, val body: String, val key: Int, val taskWide: Boolean = false) : ExchangeStatus
    /** Stop来等;[resumable] 时点「Resume」接着做,否则条件满足后AutomaticResume(卡片Up不给「Resume」)。 */
    data class Paused(val why: String, val resumable: Boolean = true) : ExchangeStatus
    /** Not started yet,排在From队列里;轮到时AutomaticFrom,只能Cancel。 */
    data class Queued(val why: String) : ExchangeStatus
    /**
     * [verified] 为 false 表示办完了但Couldn’t verify,[note] 是原因;这时不打绿勾。[unconfirmed] 是Answer里核对后仍没找到出处的几处,
     * 卡片Up逐条列出。[reviewed] 为 false 是什么也没核对(Chat", "Answer里None可核对的Value):不打任何标。[evidence] 只有旧Records里Model自己写的「依据:」段才有;New的AnswerSource从Run records里取(见 [SourceScreen])。
     */
    data class Done(
        val answer: String, val evidence: String?, val verified: Boolean = true, val note: String? = null,
        val unconfirmed: List<String> = emptyList(), val reviewed: Boolean = true,
    ) : ExchangeStatus {
        val unverifiedLine: String? get() = when {
            unconfirmed.isNotEmpty() -> tr(R.string.chat_unconfirmed, unconfirmed.joinToString(tr(R.string.list_sep)))
            verified || !reviewed -> null
            else -> note?.let { tr(R.string.chat_unverified_because, it) } ?: tr(R.string.chat_unverified)
        }
    }
    data class Failed(val reason: String) : ExchangeStatus
    /**
     * UserStop了。[summary] 是Stop后补Up的交代(做过什么", "哪些没做完),当作这一轮的Answer;还没写OK", "没什么可交代时为 null。
     * [summarizing] 时交代还在写(「Wrapping up what was done…」)。
     */
    data class Cancelled(val summary: String? = null, val summarizing: Boolean = false) : ExchangeStatus
}

/**
 * 一问一答:User的一句话", "执行过程", "此刻的Statusor结果。[live] 表示是这次Open app 后跑的任务(带步骤)。
 * [runId] 是任务Until后可以View的Run records;在跑orNoneRecords时为 null。
 */
data class Exchange(
    val goal: String,
    val steps: List<StepRow>,
    val status: ExchangeStatus,
    val live: Boolean,
    val runId: String? = null,
    /** Model请求在途时只ShowStatus，不把Wait伪装成一次执行步骤。 */
    val waitingForModel: Boolean = false,
    /** Model这次请求已经给出的可见Text；Done前可能成为Progress notesor答复。 */
    val draft: String? = null,
    /** 结果卡片Down的MemoryNotes(记住了 / Update了 / 忘掉了 / 要我以后都这样做吗)。 */
    val memoryNotes: List<MemoryNote> = emptyList(),
    /** 这次Memory used条目编号(代码Records的,不是Model自述)。 */
    val usedMemory: List<String> = emptyList(),
    /** 结果卡片Down的SkillsNotes(Learned / Recent不灵先停用了)。 */
    val skillNotes: List<SkillNote> = emptyList(),
    /** 这一轮Export到「Download/Vexia Zovex」的Files,Show成Files卡片。 */
    val files: List<SharedFile> = emptyList(),
    /** 这一轮 Vexia Zovex Generate并留在Workspace里的Audio,Show成Audio卡片。 */
    val audios: List<com.wangzan101.vexia_zovex.core.agent.GeneratedAudio> = emptyList(),
    /** 这一轮 Vexia Zovex Generate并留在Workspace里的图,Show成Photo格子。 */
    val photos: List<com.wangzan101.vexia_zovex.core.agent.GeneratedPhoto> = emptyList(),
    /** 这一轮 Vexia Zovex Generate并留在Workspace里的Video,Show成Video卡片。 */
    val videos: List<com.wangzan101.vexia_zovex.core.agent.GeneratedVideo> = emptyList(),
    /** 这一轮 Vexia Zovex 存的Mini apps", "往Mini apps里写的几批,Show成Mini apps卡片和「已记进…」那一行。 */
    val miniapps: List<com.wangzan101.vexia_zovex.core.miniapp.MiniAppMark> = emptyList(),
    /** 这次Open app 后From跟的时刻(毫秒);不知道时为 0。 */
    val startedAt: Long = 0L,
    /** Until时算出的Time taken;没Untilor不知道From时刻时为 null。 */
    val elapsedMs: Long? = null,
    /** 到此刻实际做过的事(运行事件);[steps] 由它推出。 */
    val activities: List<RunEvent.Activity> = emptyList(),
    /** Model给各步写的话(Progress notesorCalls用意),按步号。 */
    val notes: Map<Int, String> = emptyMap(),
    /** 此刻在做什么:Model这一步的话,or不经Model连做几步时的进度;None时为空。 */
    val line: String = " ",
    /** 在等Phone座位时占着Phone的那个Conversations([line] 写的是等它);点那一行Open它。不在等座位or不知道是谁时为 null。 */
    val seatHolder: String? = null,
    /** 任务RunningUser在这里插的话和它们的去向。 */
    val steers: List<SteerNote> = emptyList(),
    /** 这一轮Until后留在Background运行的那一页的站点(见 [Turn.keptPage]);没留为 null。 */
    val keptPage: String? = null,
    /** 那一页后来关掉的原因([Turn.keptPageClosed]);还开着or不知道为 null。 */
    val keptPageClosed: String? = null,
    val edited: Boolean = false,
    val editHistory: List<String> = emptyList(),
    /**
     * 前台这一轮的回话(Chat走前台时):不为 null 表示这一行是前台的一问一答,画成前台气泡,不画任务卡片;
     * 空串是还Thinking(画三个点)。Done但前台一句话没Speak(只派了单)时不画空气泡。
     */
    val deskReply: String? = null,
    /** 前台这一轮派出(or汇报所指)的任务编号,按先后;每件在这一问一答Down面画一张任务卡片。 */
    val deskTasks: List<String> = emptyList(),
    /** 前台这一轮给已有任务补话", "回话orCancel时的一枚Small标签(只在这次Open时Show,不落盘)。 */
    val deskTool: String? = null,
    /** 这一轮是哪一通Voice call里Speak的([com.wangzan101.vexia_zovex.core.agent.Turn.callId]);Type聊的为 null。 */
    val callId: String? = null,
    /** 存Down这一轮的时刻;还没存的(正在进行的)为 null。没Talk的通话按它排进Conversations里。 */
    val atMs: Long? = null,
    /** 这一轮的话是经哪个 AI Speak的([com.wangzan101.vexia_zovex.core.agent.Turn.via]);在 Vexia Zovex 里打的为 null。 */
    val via: String? = null,
)

/**
 * 有Run records可看的那次运行。Notifications提醒([NoticeTurn])", "固定提醒,以及Scheduled task「未能启动」「Result needs checking」的Speak明轮,都是 Vexia Zovex 直接写进Conversations的,
 * 没跑过任务,它的编号只是用来认它的:界面Up「See how it went」", "Source", "重NewFrom都按这个给,那一轮就都None(不然点进去只会Speak「Records已过期」)。
 * 「任务Interrupt」那一轮是 RunRecovery 补写的,编号前面挂着真实运行的编号:Records在,给那一次的。
 * 认轮次", "和存Down的那份对Up([ChatViewModel] 里按 [Exchange.runId])照旧用原来的编号。
 */
val Exchange.recordedRun: String? get() = runId?.removePrefix(RunRecovery.INTERRUPTED_RUN_PREFIX)?.takeUnless {
    it.startsWith(NoticeTurn.RUN_PREFIX) || it.startsWith(DeskChatOps.RUN_PREFIX) || it.startsWith(REMINDER_RUN_PREFIX) ||
        it.startsWith(SCHEDULE_FAILED_RUN_PREFIX) || it.startsWith(SCHEDULE_UNCERTAIN_RUN_PREFIX)
}

/**
 * 这一轮New派出去的任务。前台汇报那一行(NoneUser的话)的第一件是被汇报的那件([deskRef]),不算New派;
 * 汇报那一轮前台顺手又派的排在后面,算New派。「这个Conversations里的事」按它列。
 */
val Exchange.deskCards: List<String> get() = if (goal.isEmpty()) deskTasks.drop(1) else deskTasks

/** 前台汇报那一行汇报的是哪件;不是汇报为 null。 */
val Exchange.deskRef: String? get() = if (goal.isEmpty()) deskTasks.firstOrNull() else null

/** 前台这一行画不画字:还Thinking(三个点)", "Speak了话", "or没回成都画;Done却一句没Speak(只派了单)不画空气泡。 */
internal fun deskReplyShown(ex: Exchange): Boolean =
    ex.deskReply != null && (ex.status == ExchangeStatus.Working || ex.deskReply.isNotBlank() || ex.status is ExchangeStatus.Failed)

/**
 * 前台没回成时写给User看的原因;没Error", "没记原因的为 null。
 * 带Attachments的一句不经前台Model,Remember的是派单的内部原因(`files_not_ready` 一类),不给User看。
 */
internal fun deskFailureReason(ex: Exchange): String? =
    (ex.status as? ExchangeStatus.Failed)?.reason?.takeIf { it.isNotBlank() && !AttachmentMessage.parse(ex.goal).hasAttachments }

/** 插话Down面那行Small字;None yet去向时不写。[paused] 时任务正等着User处理,Speak明这句要等Resume后才Worked。 */
fun steerLabel(state: SteerState, paused: Boolean = false): String? = when (state) {
    SteerState.Pending, SteerState.Withdrawn -> null
    SteerState.Received -> tr(if (paused) R.string.steer_received_paused else R.string.steer_received)
    SteerState.Joined -> tr(R.string.steer_joined)
    SteerState.Next -> tr(R.string.steer_next)
    SteerState.Cancelled -> tr(R.string.steer_cancelled)
}

/**
 * 插话能不能取回Edit。Floating capsule插的带着屏幕", "Browser页Up选了字插的带着页面Speak明,取回来时Input框开头是
 * `[[screen:…]]` 那一行or几行页面Speak明原文,删掉就丢了屏幕和页面,Change坏就认不出页面,这两种不给Edit。
 */
internal fun editableSteer(text: String): Boolean = !UserScreenMessage.has(text) && AttachedPage.parse(text).page == null

/**
 * 选OK", "等着随Down一句话Send去的Attachments:ContentAddress([uri])", "Name和LargeSmall;Send时才Copy进Conversation workspaces。
 * [photo] 的在Input框Up方是缩略图,其余是FilesSmall卡片。
 */
data class PendingAttachment(
    val uri: String,
    val name: String,
    val size: Long,
    val photo: Boolean = AttachmentMessage.isPhoto(name),
    val workspaceConversationId: String? = null,
    val workspacePath: String? = null,
)

enum class PipMode { Running, NeedsYou, Done }

/**
 * 画Medium画只放画面:Status只靠边框光(绿色Working", "橙色呼吸Needs you),要You做的事在Conversations卡片里。
 * [closed]:User把这个任务的Small画面关掉了,只剩RightDown角一个Small按钮(点它再Open;Needs you时它变橙色)。
 * 关掉只管这一个任务,Next match任务照常出Small画面。
 */
data class PipUi(
    val visible: Boolean = false,
    val mode: PipMode = PipMode.Running,
    val expanded: Boolean = false,
    val closed: Boolean = false,
)

enum class ComposerMode {
    /** None任务,Send去就是New任务。 */
    Idle,
    /** 这个Conversations里直接开的任务在跑(带Attachments开的,or旧Conversations里的):没Type时给Stop按钮;打的字照样交给前台。 */
    Busy,
    /** Agent 在等Answer,Send去就是Answer。 */
    Answer,
}

/** Floating capsule里任务Running发补充Messages时,这句话交给谁:Current任务(Next带Up),还是这个Conversations的Down一件任务(Chat页走前台,不再用它)。 */
enum class FollowUpMode { Steer, Queue }

data class ChatUi(
    val conversationId: String? = null,
    val exchanges: List<Exchange> = emptyList(),
    /** 所属Project分组 id;New chat还没发第一句话时只Save在草稿/界面Status,Send首条Messages时写入旁Files。 */
    val projectId: String? = null,
    /** 这个ConversationsDown一次任务Use的Main model;未发首句时Choose只留在界面进程内。 */
    val mainModel: MainModelUi = MainModelUi(),
    /** Up次Send被拦Down时缺的条件;为空表示没被拦。 */
    val blocked: List<Problem>? = null,
    val pip: PipUi = PipUi(),
    val composer: ComposerMode = ComposerMode.Idle,
    /** 这个Conversations明确Queue", "Not started yet的Down一件(按先后);FromorCancel后从这里拿掉。 */
    val queued: List<QueuedFollowUp> = emptyList(),
    /** 这条会话前台派过的任务和各自阶段(按派单先后);On it的Show在Input框Up方的「On it」条里,每件对应Conversations里的一张卡片。 */
    val deskTasks: List<com.wangzan101.vexia_zovex.core.frontdesk.DeskTaskView> = emptyList(),
    val takeoverStage: Takeover.Stage = Takeover.Stage.None,
    /** Sandbox就绪时Input框旁才有Attachments按钮。 */
    val attachEnabled: Boolean = false,
    val input: String = " ",
    val attachments: List<PendingAttachment> = emptyList(),
    /** 正在把AttachmentsCopy进Workspace(Send时)。 */
    val importing: Boolean = false,
    /** 没收Down的Attachments(太Largeor读不了);为空不Notes。 */
    val rejectedAttachments: List<AttachmentFailure> = emptyList(),
    /** 超过一次能带的个数([AttachTray.LIMIT])没加Up的个数;为 0 不Notes。 */
    val overLimit: Int = 0,
    /** 系统Share刚预填到New chat的Content;只供Input框展示,不会触发任务。 */
    val sharedDraft: SharedDraft? = null,
    /** Current conversation已有草稿时,Background收到的系统Share先挂在这里,等User确认替UseorCancel。 */
    val pendingSharedDraft: SharedDraft? = null,
    /** Input框Up方要随Down一句话Send去的Quoted(SwipeMessages", "Long-pressing选「Quoted」or选Text「Quote & annotate」);None为 null。随会话草稿保留。 */
    val quote: QuoteMessage.Quotes? = null,
    /** Active in-place edit session for a previously sent user message (`u<turn>`). */
    val editing: EditingMessage? = null,
)

data class ComposerDraft(
    val input: String = " ",
    val attachments: List<PendingAttachment> = emptyList(),
    val quote: QuoteMessage.Quotes? = null,
    val sharedDraft: SharedDraft? = null,
    val importing: Boolean = false,
    val rejected: List<AttachmentFailure> = emptyList(),
    val overLimit: Int = 0,
    val projectId: String? = null,
) {
    val hasContent: Boolean get() = input.isNotEmpty() || attachments.isNotEmpty() || quote != null || importing || rejected.isNotEmpty()
    fun applyTo(ui: ChatUi) = ui.copy(input = input, attachments = attachments, quote = quote,
        sharedDraft = sharedDraft, importing = importing,
        rejectedAttachments = rejected, overLimit = overLimit, projectId = projectId ?: ui.projectId)
}

internal fun ChatUi.draft() = ComposerDraft(input, attachments, quote, sharedDraft,
    importing, rejectedAttachments, overLimit, projectId)

data class EditingMessage(
    val turnIndex: Int,
    val originalGoal: String,
    val previewText: String,
    val hasLaterTurns: Boolean,
    val hasReply: Boolean,
    val hasNonTextPayload: Boolean,
    val stashedDraft: ComposerDraft,
)

/**
 * UseConversations时统一重建界面:任务和InputContent属于各自Conversations,Attachments按钮Capabilities属于Device,不随Conversations重建丢掉。
 * 每条切Use路径都从这里走,再Restore目标Conversations自己的草稿。系统Share可以显式填入它自己的Text和Attachments。
 * 原地Edit也属于原Conversations:切Use时UntilEdit,Edit前的草稿已由 [ChatSession.keepDraft] 留在原Conversations。
 */
internal fun ChatUi.rebuildForConversation(
    conversationId: String?,
    exchanges: List<Exchange> = emptyList(),
    takeoverStage: Takeover.Stage = Takeover.Stage.None,
    input: String = " ",
    sharedDraft: SharedDraft? = null,
    attachments: List<PendingAttachment> = emptyList(),
    projectId: String? = null,
) = copy(
    conversationId = conversationId,
    exchanges = exchanges,
    projectId = projectId,
    blocked = null,
    pip = PipUi(),
    composer = ComposerMode.Idle,
    input = input,
    queued = emptyList(),
    deskTasks = emptyList(),
    takeoverStage = takeoverStage,
    attachments = attachments,
    importing = false,
    rejectedAttachments = emptyList(),
    overLimit = 0,
    sharedDraft = sharedDraft,
    pendingSharedDraft = null,
    quote = null,
    editing = null,
)
