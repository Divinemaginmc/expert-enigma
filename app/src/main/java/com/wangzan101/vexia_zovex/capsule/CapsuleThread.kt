package com.wangzan101.vexia_zovex.capsule

import com.wangzan101.vexia_zovex.R
import com.wangzan101.vexia_zovex.i18n.tr
import com.wangzan101.vexia_zovex.core.agent.Conversation
import com.wangzan101.vexia_zovex.core.agent.DeskTurn
import com.wangzan101.vexia_zovex.core.agent.TaskState
import com.wangzan101.vexia_zovex.core.agent.Turn
import com.wangzan101.vexia_zovex.core.run.record.RunEvent
import com.wangzan101.vexia_zovex.core.tool.PACKAGE_NAME_RE
import com.wangzan101.vexia_zovex.settings.ui.StatusCopy
import com.wangzan101.vexia_zovex.chat.ui.answerParts
import com.wangzan101.vexia_zovex.task.SteerNote
import com.wangzan101.vexia_zovex.chat.ui.steerLabel
import com.wangzan101.vexia_zovex.chat.ui.steersAroundDraft

/**
 * Conversations卡片里的一条。[key] 在同一个Conversations里不变(有Run records编号时按它,None时按这一轮在Conversations里的Location):
 * 往Up加载Earlier的几轮", "正在进行的那一轮记进Conversations后,列表都据此停在原处。
 */
sealed interface ThreadItem {
    val key: String

    /** YouSpeak的话(原话和任务Running插的话):Right边的Small气泡;[note] 是插的话Down面那行去向(「Got it — the next step will adjust the current task」),None为 null。 */
    data class User(override val key: String, val text: String, val note: String? = null) : ThreadItem

    /** 一行Small字:Actions过 App orWeb的那一轮收成的一行(「✓ WeChat · Done」),or纯ChatCould not finish it", "停了", "还Thinking时那一行。 */
    data class Note(override val key: String, val text: String, val kind: CapsuleKind) : ThreadItem

    /**
     * Vexia Zovex 的Answer全文(原样的 Markdown,卡片里排版);[streaming] 时还在往Down写。
     * [cut] 时是被插话打断的那段(和Conversations页一样淡色,Down面一行「Interrupted by your message」)。
     */
    data class Answer(override val key: String, val text: String, val streaming: Boolean = false, val cut: Boolean = false) : ThreadItem
}

/** Conversations卡片的来回,旧的在Up", "New的在Down;[hasEarlier] 时往Up还有Earlier的几轮没加载;[title] 是Conversations的Title(第一句话)。 */
data class ChatThread(val items: List<ThreadItem>, val hasEarlier: Boolean = false, val title: String? = null) {
    /** Open时停在哪一条:最New的那句YouSpeak的话放在可见区域顶Up,从这一问一答读起;NoneYouSpeak的话时从头。 */
    val anchor: Int get() = items.indexOfLast { it is ThreadItem.User }.coerceAtLeast(0)
}

/** 已经记进Conversations的一轮,连同它Actions过的 App 和网站([places],从Run records里读;纯Chat", "Records已清掉时为空)。 */
data class PastTurn(val turn: Turn, val places: List<String> = emptyList())

/**
 * Conversations卡片的来回怎么排(纯逻辑):已经记进Conversations的几轮(和Conversations页同一份 [com.wangzan101.vexia_zovex.chat.ConversationStore])在前,
 * 还没记进去的", "这个Conversations里此刻的任务接在后面。Actions过 App 的那一轮只留一行和Answer,不放步骤", "画面和Source。
 * 先只排Recent [PAGE] 轮,滚到顶再往前多排 [PAGE] 轮。
 */
object CapsuleThreads {
    const val PAGE = 10

    /**
     * [past] 是这个ConversationsRemember的All轮次,排Last [shown] 轮;[live] 是还没记进去的任务(见 [liveTail]),
     * [livePlaces] 给出它们Actions过的 App 和网站;[summarizing] 是Stop后交代还在写的那几次运行(运行编号)。
     */
    fun build(
        past: List<PastTurn>, shown: Int, live: List<CardRun>, summarizing: Set<String> = emptySet(),
        livePlaces: (CardRun) -> List<String> = { emptyList() },
    ): ChatThread {
        val from = (past.size - shown).coerceAtLeast(0)
        val items = (from until past.size).flatMap { i -> pastItems(i, past[i], summarizing) } +
            live.flatMap { liveItems(it, livePlaces(it), summarizing) }
        val title = past.firstOrNull()?.turn?.userText ?: live.firstOrNull()?.run?.goal
        return ChatThread(items, hasEarlier = from > 0, title = title?.takeIf(String::isNotBlank))
    }

    /**
     * 卡片里这个Conversations([conversationId])还没记进Conversations的任务:记进去的一轮带着同一个Run records编号([recorded] 里有),就用Remember的那份;
     * 没开起Records就Until的(Queued被Cancel)只看Remember的那份。Until了的在前(先Until的在Up),Running的在后。
     */
    fun liveTail(runs: List<CardRun>, conversationId: String, recorded: Set<String>): List<CardRun> {
        val mine = runs.filter { r ->
            r.run.conversationId == conversationId && (r.run.runId?.let { it !in recorded } ?: r.kind.active)
        }
        val (active, ended) = mine.partition { it.kind.active }
        return ended.reversed() + active
    }

    /** Remember的一轮:YouSpeak的话(和插的话)", "Actions过 App 时那一行", "AnswerorCould not finish it的原因;停了的是Stop后补Up的交代。 */
    fun pastItems(index: Int, t: PastTurn, summarizing: Set<String> = emptySet()): List<ThreadItem> {
        val turn = t.turn
        val base = turn.runId?.let { "r$it" } ?: "p$index"
        // 前台回的话", "前台的汇报都是Works的回话(汇报那一轮NoneUser的话,Down面不画User气泡)
        val kind = when {
            Conversation.replied(turn) -> CapsuleKind.Done
            turn.status == "cancelled" -> CapsuleKind.Cancelled
            else -> CapsuleKind.Failed
        }
        val answer = when (kind) {
            CapsuleKind.Done -> answerParts(turn.outcome).first
            CapsuleKind.Failed -> DeskTurn.failure(turn) ?: turn.outcome
            else -> Conversation.stopSummary(turn).orEmpty()
        }
        // 原话,再是插的话;插话之前已经Speak完的", "被它打断的那段Reply排在它前面(和Conversations页一样)
        val users = listOfNotNull(turn.userText.takeIf(String::isNotBlank)?.let { ThreadItem.User("$base-u0", it) }) +
            turn.steers.withIndex().filter { it.value.isNotBlank() }.flatMap { (i, text) ->
                listOfNotNull(
                    turn.finishedReplies.getOrNull(i)?.takeIf(String::isNotBlank)?.let { ThreadItem.Answer("$base-f${i + 1}", it) },
                    turn.interruptedReplies.getOrNull(i)?.takeIf(String::isNotBlank)?.let { ThreadItem.Answer("$base-c${i + 1}", it, cut = true) },
                    ThreadItem.User("$base-u${i + 1}", text),
                )
            }
        return users + ended(base, kind, t.places, answer, pending = kind == CapsuleKind.Cancelled && turn.runId in summarizing)
    }

    /** 还没记进Conversations的一件:在进行时Answer跟着写出来,Waiting for your answer", "Approve时是那一问,Until了和Remember的一样。 */
    fun liveItems(r: CardRun, places: List<String>, summarizing: Set<String> = emptySet()): List<ThreadItem> {
        val run = r.run
        val base = run.runId?.let { "r$it" } ?: "l${run.key}"
        // 任务正等着User处理时,Steer要到Resume后才Worked,插话Down面那行Small字Speak清楚
        val paused = r.kind == CapsuleKind.NeedTakeover || r.kind == CapsuleKind.NeedConfirm ||
            r.kind == CapsuleKind.NeedAnswer || r.kind == CapsuleKind.NeedStep || r.kind == CapsuleKind.Held
        // 原话,再是Running插的话(带着去向,和Conversations页同一套Speak法);插话之前已经Speak完的", "被它打断的那段Reply排在它前面。
        // 还没交给Model的插话排在正在写的Answer后面(和Conversations页一样,见 steersAroundDraft)
        fun steer(n: SteerNote) = listOfNotNull(
            n.finished?.takeIf(String::isNotBlank)?.let { ThreadItem.Answer("$base-f${n.id}", it) },
            n.interrupted?.takeIf(String::isNotBlank)?.let { ThreadItem.Answer("$base-c${n.id}", it, cut = true) },
            ThreadItem.User("$base-s${n.id}", n.text, steerLabel(n.state, paused)),
        )
        val (joined, waiting) = steersAroundDraft(run.steers)
        val user = listOfNotNull(run.goal.takeIf(String::isNotBlank)?.let { ThreadItem.User("$base-u0", it) }) + joined.flatMap(::steer)
        val rest = when (val s = run.state) {
            is TaskState.Succeeded -> ended(base, CapsuleKind.Done, places, s.answer)
            is TaskState.Failed -> ended(base, CapsuleKind.Failed, places, s.reason)
            TaskState.Cancelled -> ended(base, CapsuleKind.Cancelled, places, " ", pending = run.runId in summarizing)
            else -> {
                val note = if (places.isNotEmpty()) ThreadItem.Note("$base-n", appLine(places, r.kind), r.kind) else null
                val answer = when (val c = CapsuleCards.content(r)) {
                    is CardContent.Question -> ThreadItem.Answer("$base-a", c.prompt)
                    is CardContent.Confirm -> ThreadItem.Answer("$base-a", c.title + "\n" + c.body)
                    is CardContent.Takeover -> ThreadItem.Answer("$base-a", listOf(c.need, c.body).filter(String::isNotBlank).joinToString("\n"))
                    is CardContent.Held -> ThreadItem.Note("$base-a", c.why, r.kind)
                    else -> run.exchange?.draft?.takeIf(String::isNotBlank)
                        ?.let { ThreadItem.Answer("$base-a", it, streaming = true) }
                        // 还没写出字:Speak此刻在做什么(在 App 里时那一行已经Speak了)
                        ?: ThreadItem.Note("$base-a", r.line, r.kind).takeIf { note == null && r.line.isNotBlank() }
                }
                listOfNotNull(note, answer)
            }
        }
        return user + rest + waiting.flatMap(::steer)
    }

    /**
     * Until的一轮:Actions过 App 时那一行(纯Chat只在Could not finish it", "停了时有一行),再是Answer全文。
     * [pending] 时Stop后的交代还在写:那一行Down面一行「Wrapping up what was done…」。
     */
    private fun ended(base: String, kind: CapsuleKind, places: List<String>, answer: String, pending: Boolean = false): List<ThreadItem> {
        val line = when {
            places.isNotEmpty() -> appLine(places, kind)
            kind == CapsuleKind.Failed -> CapsuleCards.status(kind)
            kind == CapsuleKind.Cancelled -> CapsuleCards.status(kind)
            else -> null
        }
        val text = answer.trim()
        return listOfNotNull(
            line?.let { ThreadItem.Note("$base-n", it, kind) },
            if (pending && text.isEmpty()) ThreadItem.Note("$base-s", StatusCopy.STOP_SUMMARIZING, kind) else null,
            text.takeIf(String::isNotEmpty)?.let { ThreadItem.Answer("$base-a", it) },
        )
    }

    /** Actions过 App 的那一轮收成的一行:「✓ WeChat", "淘宝 · Done」「12306 · Could not finish it」;最多列两处。 */
    fun appLine(places: List<String>, kind: CapsuleKind): String {
        val where = places.take(2).joinToString(tr(R.string.list_sep)) + if (places.size > 2) tr(R.string.and_more) else " "
        val mark = if (kind == CapsuleKind.Done) "✓ " else " "
        return "$mark$where · ${CapsuleCards.status(kind)}"
    }

    /** 这一轮实际Actions过的 App 和网站(活动的对象是Package名or「网站 域名」的),按先后去重;Package名Use成 App 名。 */
    fun places(acts: List<RunEvent.Activity>, appLabel: (String) -> String): List<String> =
        acts.mapNotNull { a ->
            val t = a.target?.trim().orEmpty()
            when {
                t.startsWith(SITE_PREFIX) -> t.removePrefix(SITE_PREFIX).trim().ifEmpty { null }
                PACKAGE_NAME_RE.matches(t) -> appLabel(t)
                else -> null
            }
        }.distinct()

    /** Run records里Web那一屏的对象写成「网站 <域名>」。 */
    private const val SITE_PREFIX = "网站 "
}
