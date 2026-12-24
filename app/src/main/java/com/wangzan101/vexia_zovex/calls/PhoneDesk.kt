package com.wangzan101.vexia_zovex.calls

import com.wangzan101.vexia_zovex.core.agent.TaskState
import com.wangzan101.vexia_zovex.core.frontdesk.DeskBackground
import com.wangzan101.vexia_zovex.core.frontdesk.DeskPrompt
import com.wangzan101.vexia_zovex.core.frontdesk.DeskTaskPhase
import com.wangzan101.vexia_zovex.core.frontdesk.DeskTools
import com.wangzan101.vexia_zovex.core.frontdesk.deskPhaseOf
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** 问题送到了哪儿:弹了Notifications(会话里也有)", "只进了会话(Notifications发不出去)", "哪儿都没送到。 */
enum class OwnerReach { Notified, InConversation, Unreachable }

/** Phone里请示主人的通道:写进这通Phone所属的会话,同时发一条能直接Reply的Notifications。 */
interface OwnerAsk {
    /** 把 [question] 送给主人;主人(在会话里orNotifications里)Reply时用原文调 [onReply],先到的算数。 */
    fun ask(question: String, onReply: (String) -> Unit): OwnerReach

    /** 撤掉还没回的问题和它的Notifications;之后迟到的Reply不再回调。 */
    fun cancel()
}

/**
 * AI calls里的前台:Phone那头是第三方,所以它只有一个Tools [DeskTools.ASK_OWNER](请示主人),
 * None派活", "补充", "Cancel,也None查询类Tools;User那套前台Tools名到这里一律 unsupported,绝不走User前台的执行器。
 *
 * 主人的Reply和所属任务的Status都只交给Model", "由它转述,绝不原样念给Other party:
 * - Reply用 [cue](一条Notes,Model读了接着Speak);没Speak出去(被打断)Resend一次;两次都没Speak出去就留着,ModelDown次请示时作为结果拿到。
 * - 协议收不了Notes([canCue] 为 false):Reply一律留着,请示结果和Notes词都明SpeakReply不会自己到", "要再请示一次去取;
 *   再请示时还没回就是 still_waiting(不算忙)。Hang up时还没取走的交给 [unrelayed] 记进通话Records。
 * - Status:Standard通话每轮作为尾随附注([Companion.background]);Live call开场写进Notes词,之后变了用 [context] 当背景推,
 *   推不了就只在请示结果里带着。
 */
class PhoneDesk(
    private val ownerTask: () -> StateFlow<TaskState>?,
    private val ask: OwnerAsk,
    private val cue: (text: String, ended: (spoken: Boolean) -> Unit) -> Boolean = { _, _ -> false },
    private val context: (text: String) -> Boolean = { false },
    /** 这条通话的协议能不能收Notes([cue]);不能时Reply不会自己到,让Model再请示一次去取。见 [canCue]。 */
    private val canCue: Boolean = true,
    private val languageTag: String? = null,
    private val unrelayed: (reply: String) -> Unit = {},
) {
    private val lock = Any()
    private var pending = false
    private var closed = false
    /** 主人回了", "还没能交给Model的那句。 */
    private var held: String? = null
    private val ended = CompletableDeferred<Unit>()

    suspend fun execute(name: String, args: JsonObject): JsonObject {
        if (name != DeskTools.ASK_OWNER) return status("unsupported")
        val question = (args["question"] as? JsonPrimitive)?.takeIf { it.isString }?.content?.trim()
            ?.take(MAX_QUESTION_CHARS)
        if (question.isNullOrEmpty()) return status("invalid_arguments")
        synchronized(lock) {
            if (closed) return unavailable()
            held?.let { reply ->
                held = null
                return result("owner_replied", "The owner has answered. Relay it to the caller in your own words; never read it out verbatim.") {
                    put("reply", reply)
                }
            }
            if (pending) {
                // 收不了Notes时,再请示就是来取Reply的:还没回,不算忙
                return if (canCue) result("busy", "Still waiting for the owner. Ask the caller to hold on a moment, or offer to get back to them.")
                else result("still_waiting", "No answer from the owner yet. Ask the caller to hold on a moment, or offer to get back to them; " +
                    "call ask_owner again a little later to collect the answer.")
            }
            pending = true
        }
        // 只认这一次提问的Reply:回过一次就不再收
        var answered = false
        val reach = ask.ask(question) { reply ->
            val relay = synchronized(lock) {
                if (closed || answered) return@synchronized false
                answered = true
                pending = false
                true
            }
            if (relay && reply.isNotBlank()) relay(reply.trim(), attemptsLeft = 2)
        }
        return when (reach) {
            OwnerReach.Unreachable -> {
                synchronized(lock) { pending = false }
                unavailable()
            }
            OwnerReach.Notified -> result("asked", "Tell the caller you are checking and will reply shortly. " + collectHint())
            OwnerReach.InConversation -> result("asked", "The owner may not see this right away. Tell the caller you have " +
                "passed the question on; if no answer comes during this call, say the owner will get back to them. " + collectHint())
        }
    }

    /** Reply怎么到:能收Notes时会作为Notes送来;收不了时要Model自己再请示去取。 */
    private fun collectHint() = if (canCue) "The owner's answer will reach you as a note; relay it in your own words."
    else "The owner's answer will NOT arrive by itself: call ask_owner again to collect it when the caller is waiting " +
        "or after a short while, then relay it in your own words."

    /** 这通Phone所属任务此刻的Status,一句话;None所属任务时为 null。 */
    fun ownerTaskLine(): String? = renderOwnerTask(ownerTask()?.value, languageTag)

    /**
     * Live call:开场的Status已经写进Notes词,之后Status变了(在做 → 做完这一级的变化,不是每一步)就当背景推一句,不让Model为此开口。
     * 一直等到 [close] 才Back。
     */
    suspend fun pushOwnerTaskChanges() {
        val flow = ownerTask() ?: return
        val cueMark = cueMarkFor(languageTag)
        coroutineScope {
            val watcher = launch {
                flow.map { renderOwnerTask(it, languageTag) }.distinctUntilChanged().drop(1).collect { line ->
                    if (line != null && !isClosed()) context(cueMark + line)
                }
            }
            ended.await()
            watcher.cancel()
        }
    }

    /** 通话Until:撤掉待回的问题和Notifications,迟到的Reply不再转进来;还没交给Model的Reply记进通话Records。 */
    fun close() {
        val left = synchronized(lock) {
            if (closed) return
            closed = true
            pending = false
            held.also { held = null }
        }
        ask.cancel()
        ended.complete(Unit)
        left?.let(unrelayed)
    }

    private fun isClosed() = synchronized(lock) { closed }

    private fun relay(reply: String, attemptsLeft: Int) {
        if (attemptsLeft <= 0) return hold(reply)
        if (isClosed()) return unrelayed(reply)
        if (!canCue) return hold(reply)
        val accepted = cue(replyCue(reply, languageTag)) { spoken -> if (!spoken) relay(reply, attemptsLeft - 1) }
        // 协议NoneNotesInput:Resend也没用,直接留给Down一次请示
        if (!accepted) hold(reply)
    }

    private fun hold(reply: String) {
        val stored = synchronized(lock) {
            if (closed) false else { held = reply; true }
        }
        if (!stored) unrelayed(reply)
    }

    private fun status(value: String) = buildJsonObject { put("status", value) }

    private fun result(status: String, next: String, extra: JsonObjectBuilder.() -> Unit = {}) = buildJsonObject {
        put("status", status)
        extra()
        put("next", next)
        ownerTaskLine()?.let { put("owner_task", it) }
    }

    private fun unavailable() = result("unavailable",
        "The owner can't be reached right now. Don't commit to anything; offer to get back to the caller later.")

    companion object {
        /** Notes的开头:告诉Model这不是Other partySpeak的话,也不要照念。 */
        const val CUE_MARK = "[Vexia Zovex 给You的Notes，不是Other partySpeak的话，不要照念] "
        const val CUE_MARK_EN = "[Vexia Zovex hint for you, not spoken by the other party; do not read verbatim] "
        const val OWNER_TASK_PREFIX = "这通Phone所属的任务："
        const val OWNER_TASK_PREFIX_EN = "Call task status: "
        const val MAX_QUESTION_CHARS = 300

        private fun isChinese(languageTag: String?): Boolean =
            languageTag == null || CallPolicy.isChineseLanguage(languageTag)

        fun cueMarkFor(languageTag: String? = null): String =
            if (isChinese(languageTag)) CUE_MARK else CUE_MARK_EN

        /** 主人Reply交给Model的那条Notes。 */
        fun replyCue(reply: String, languageTag: String? = null): String =
            if (isChinese(languageTag)) CUE_MARK + "主人Reply了You刚才的请示：「" + reply + "」。用You自己的话Brief转告Other party。"
            else CUE_MARK_EN + "The owner replied to your question: \" " + reply + "\". Relay this briefly in your own words."

        /** Standard通话的尾随附注:每次调Model前取一次 [owner] 的CurrentStatus,不进 system Notes(保住缓存前缀)。 */
        fun background(owner: StateFlow<TaskState>, languageTag: String? = null): DeskBackground =
            DeskBackground { renderOwnerTask(owner.value, languageTag) }

        fun renderOwnerTask(state: TaskState?, languageTag: String? = null): String? = state?.let {
            if (isChinese(languageTag)) {
                OWNER_TASK_PREFIX + when (deskPhaseOf(it)) {
                    DeskTaskPhase.Running -> "Running"
                    DeskTaskPhase.Queued -> "Queued"
                    DeskTaskPhase.NeedsYou -> "等主人处理"
                    DeskTaskPhase.Done -> "Done"
                    DeskTaskPhase.Failed -> "没做成"
                    DeskTaskPhase.Cancelled -> "Cancelled"
                }
            } else {
                OWNER_TASK_PREFIX_EN + when (deskPhaseOf(it)) {
                    DeskTaskPhase.Running -> "Running"
                    DeskTaskPhase.Queued -> "Queued"
                    DeskTaskPhase.NeedsYou -> "Waiting for owner"
                    DeskTaskPhase.Done -> "Completed"
                    DeskTaskPhase.Failed -> "Failed"
                    DeskTaskPhase.Cancelled -> "Cancelled"
                }
            }
        }

        /**
         * Phone的系统Notes:现有PhoneNotes([phonePrompt],含通话规则和本次任务)在前,前台Speak明在后。
         * [openingOwnerTask] 只在Live call给(开场时的任务Status);Standard通话的Status走尾随附注,Notes保持字节不变。
         */
        fun systemPrompt(
            phonePrompt: String,
            task: CallTaskBrief?,
            openingOwnerTask: String?,
            canCue: Boolean = true,
            languageTag: String? = null,
        ): String {
            val chinese = isChinese(languageTag)
            val brief = buildString {
                if (chinese) {
                    append(task?.let { "目标：" + it.goal } ?: "本通PhoneNone交代具体目标。")
                    task?.questions?.takeIf { it.isNotEmpty() }?.let { append("\n必问事项：").append(it.joinToString("；")) }
                    openingOwnerTask?.let { append('\n').append(it) }
                    append('\n').append(if (canCue) RELAY_BY_CUE else RELAY_BY_ASKING)
                } else {
                    append(task?.let { "Goal: " + it.goal } ?: "No specific goal was provided for this call.")
                    task?.questions?.takeIf { it.isNotEmpty() }?.let { append("\nQuestions to ask: ").append(it.joinToString("; ")) }
                    openingOwnerTask?.let { append('\n').append(it) }
                    append('\n').append(if (canCue) RELAY_BY_CUE_EN else RELAY_BY_ASKING_EN)
                }
            }
            return phonePrompt + "\n\n" + DeskPrompt.phone(brief, if (chinese) POLICY else POLICY_EN)
        }

        private const val POLICY = "以Up文的通话规则和Grant边界为准；与Up文冲突时从严。"
        private const val POLICY_EN = "Follow the call rules and authorization boundaries above; if anything conflicts, apply the stricter rule."

        /**
         * 这条通话能不能把Notes交给Model", "让它接着Speak:Standard通话(记进Model历史的一轮)和能加 system Text项的Realtime协议(加一项再请它回话)能;
         * 双工Conversations协议能交给Model的Text只有照念的 speech_text_buffer,不能。和各会话的 sendCue 保持一致。
         */
        fun canCue(standard: Boolean, protocol: CallVoiceProtocol): Boolean = standard || protocol == CallVoiceProtocol.OPENAI_REALTIME

        /** 能收Notes的通话:Reply会自己送到。 */
        const val RELAY_BY_CUE = "主人的Reply会以「[Vexia Zovex 给You的Notes…]」开头的Notes送到You这里：用You自己的话转告Other party，不要照念Notes。"
        const val RELAY_BY_CUE_EN = "The owner's reply will arrive as a hint starting with \"[Vexia Zovex hint for you...]\"; relay it in your own words without reading the hint verbatim."

        /** 收不了Notes的通话:Reply不会自己到,要再请示一次去取。 */
        const val RELAY_BY_ASKING = "主人的Reply不会自己送到You这里：请示之后，Other party在等or过一会儿，再Calls一次请示主人去取；" +
            "结果是 owner_replied 就用You自己的话转告Other party，是 still_waiting 就请Other party稍等orSpeak回头答复。"
        const val RELAY_BY_ASKING_EN = "The owner's reply will not arrive automatically: after asking, if the other party is waiting or after a brief pause, call ask_owner again to collect it; if the status is owner_replied, relay it in your own words, and if it is still_waiting, ask them to hold or offer to follow up later."
    }
}
