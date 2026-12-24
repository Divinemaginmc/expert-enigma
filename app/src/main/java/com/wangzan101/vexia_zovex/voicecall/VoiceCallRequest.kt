package com.wangzan101.vexia_zovex.voicecall

import com.wangzan101.vexia_zovex.core.frontdesk.DeskWords

/** 回声窗容量:只保留助手RecentSpeak过的这么多个字,Earlier的Content不再参与回声判定。 */
const val ECHO_WINDOW_CAPACITY_CHARS = 500

/**
 * Voice请求执行安全闸:通话里Model调前台Tools时带的User原话(words),必须先过这几条规则才Allow执行。
 *
 * ① None当轮转写 → Reject(例外:这通会话里Server端从没回过任何转写结果——比如兼容Server没开转写——User又开过口,
 * None转写可核对,就认Model给的原话,不让Tools永远过不了闸);② callId 已见过(含跨轮重放)→ Reject;
 * ③ utterance 不是在复述当轮转写([DeskWords.matches]:容忍Change写——Realtime modelListen的是Sound,不是那份转写,数字写法", "
 * 省略的词", "标点", "Language变体都会不同;添了Large段User没Speak的话", "orSpeak的是另一件事则拒)→ Reject;
 * ④ 当轮整句转写Large半是回声窗里助手刚Speak过的话(播音回流成了User转写)→ Reject。按整句判,不By model摘的片段判:
 * User从刚念的问题里挑一个选项Answer(「七点还是八点?」→「七点吧」)不算回声;太短的一句(不到
 * [ECHO_MIN_CHARS] 个字)分不清是回声还是BriefAnswer,也不算;
 * ⑤ Pass → Accept(User整句原文)。交给Background的永远是整句——Model摘片段只用来核对,摘掉否定词", "条件Change不了User的意思。
 * 一句话可以办几件事:放行不消费转写,同一轮里各次Calls都带整句,各件办哪部分由前台的Title", "备注Speak明;
 * UserDown一轮开口([onUserTurnStart])orNew转写登记时,Up一轮转写作废。
 *
 * 它也是这通Phone给前台执行器的原话核对([DeskWords]):过闸时 words 已Use成整句,执行时再核对一遍是放行过的。
 *
 * @param echoWindow 助手已SpeakContent的环形缓冲,容量 [ECHO_WINDOW_CAPACITY_CHARS] 字。
 */
class VoiceCallRequest(
    private val echoWindow: RingBuffer<String> = RingBuffer(ECHO_WINDOW_CAPACITY_CHARS),
) : DeskWords {
    /** offer 过的 callId 即刻作废:即使当时被拒,之后用同一 callId 重放也一律 Reject。 */
    private val seenCallIds = mutableSetOf<String>()

    /** 当轮User转写,只留最New一条;UserDown一轮开口时作废。 */
    private var currentTranscript: String? = null

    /** 这通会话里Server端回过转写结果(有字", "空的", "Error的都算):回过就Speak明它在转写,当轮没转写就拒。 */
    private var transcribing = false

    /** User开过口(Server端报过FromTalk)。 */
    private var userSpoke = false

    /** Recent放行过的原话(过闸的转写", "User打的字),前台执行Tools时据此核对;只留Recent [ACCEPTED_KEPT] 条。 */
    private val accepted = ArrayDeque<String>()

    /** 这句是Recent放行过的User原话时原样Back(过闸时已是整句)。 */
    @Synchronized
    override fun said(fragment: String): String? = fragment.takeIf { it in accepted }

    /** Cancel只认Recent放行的那一句:User此刻Speak的,不是Earlier的。 */
    @Synchronized
    override fun saidNow(fragment: String): String? = fragment.takeIf { it == accepted.lastOrNull() }

    /** User打的字本就是亲述(闸防的是Model伪造),直接记成放行过的原话。 */
    @Synchronized
    fun acceptTyped(text: String) {
        remember(text)
    }

    private fun remember(text: String) {
        if (accepted.lastOrNull() == text) return
        accepted.addLast(text)
        while (accepted.size > ACCEPTED_KEPT) accepted.removeFirst()
    }

    /** User又开口了:Up一轮的转写不再能Grant任何Calls。 */
    @Synchronized
    fun onUserTurnStart() {
        currentTranscript = null
        userSpoke = true
    }

    /** Server端回了一次转写结果(final", "空", "Error都算)。 */
    @Synchronized
    fun onTranscriptionObserved() {
        transcribing = true
    }

    /** 登记当轮 final+complete 的User转写;New一轮覆盖旧转写。[fromProvider] 为 false 是User打的字,不Speak明Server端在转写。 */
    @Synchronized
    fun onUserTranscript(text: String, fromProvider: Boolean = true) {
        currentTranscript = text
        if (fromProvider) transcribing = true
    }

    @Synchronized
    fun offer(callId: String, utterance: String): VoiceCallDecision {
        if (!seenCallIds.add(callId)) return VoiceCallDecision.Reject
        // Server端从没回过转写时None可核对的,Model给的原话就是这一轮唯一的Records
        val transcript = currentTranscript
            ?: utterance.takeIf { !transcribing && userSpoke && it.isNotBlank() }
            ?: return VoiceCallDecision.Reject
        if (!DeskWords.matches(transcript, utterance)) return VoiceCallDecision.Reject
        val normalizedTranscript = normalizeForMatch(transcript)
        val echo = normalizeForMatch(echoWindow.snapshot().joinToString(" "))
        if (isMostlyEcho(normalizedTranscript, echo)) return VoiceCallDecision.Reject
        remember(transcript)
        return VoiceCallDecision.Accept(transcript)
    }

    private companion object {
        const val ACCEPTED_KEPT = 16
    }
}

sealed interface VoiceCallDecision {
    /** 放行,携带原始(未归一化)的当轮User整句转写。 */
    data class Accept(val text: String) : VoiceCallDecision

    data object Reject : VoiceCallDecision
}

/** 归一化,和原话核对同一套([DeskWords.normalize])。 */
private fun normalizeForMatch(text: String): String = DeskWords.normalize(text)

/** 一句至少这么多个字(归一化后)才可能判成回声。 */
private const val ECHO_MIN_CHARS = 4

/** 回声盖住一句的比例到这个份Up,就当这句是播音回流。 */
private const val ECHO_COVER_RATIO = 0.8

/** 归一化后的整句 [turn] 里,和回声 [echo] 最长的一段公共连续Content盖住了这句的Large半(且这段不太短)。 */
private fun isMostlyEcho(turn: String, echo: String): Boolean {
    if (turn.length < ECHO_MIN_CHARS || echo.isEmpty()) return false
    val covered = longestCommonRun(turn, echo)
    return covered >= ECHO_MIN_CHARS && covered >= turn.length * ECHO_COVER_RATIO
}

/** 两串最长公共连续子串的长度(按行Scroll的动态规划)。 */
private fun longestCommonRun(a: String, b: String): Int {
    var best = 0
    var previous = IntArray(b.length + 1)
    for (i in 1..a.length) {
        val row = IntArray(b.length + 1)
        for (j in 1..b.length) {
            if (a[i - 1] == b[j - 1]) {
                row[j] = previous[j - 1] + 1
                if (row[j] > best) best = row[j]
            }
        }
        previous = row
    }
    return best
}

/**
 * 按字符计容量的环形缓冲:逐条追加,总字符数超出 [capacityChars] 时从最旧整条丢弃;
 * 单条超过容量只保留尾部Recent的Content。
 */
class RingBuffer<T : CharSequence>(private val capacityChars: Int) {
    init {
        require(capacityChars > 0) { "capacityChars must be positive" }
    }

    private val entries = ArrayDeque<T>()
    private var totalChars = 0

    @Synchronized
    fun append(item: T) {
        if (item.isEmpty()) return
        if (item.length >= capacityChars) {
            @Suppress("UNCHECKED_CAST")
            val tail = item.subSequence(item.length - capacityChars, item.length) as T
            entries.clear()
            entries.addLast(tail)
            totalChars = tail.length
            return
        }
        entries.addLast(item)
        totalChars += item.length
        while (totalChars > capacityChars) {
            totalChars -= entries.removeFirst().length
        }
    }

    @Synchronized
    fun snapshot(): List<T> = entries.toList()
}
