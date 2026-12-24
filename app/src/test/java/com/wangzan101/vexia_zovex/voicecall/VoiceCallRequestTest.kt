package com.wangzan101.vexia_zovex.voicecall

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 执行安全闸:5 条规则各有正反例,另含跨轮重放", "同轮多次 offer", "回声按整句判定", "回声窗环形边界。 */
class VoiceCallRequestTest {

    // 规则①:None当轮转写 → Reject
    @Test
    fun offerWithoutTranscriptRejects() {
        val gate = VoiceCallRequest(RingBuffer(10))
        assertEquals(VoiceCallDecision.Reject, gate.offer("c1", "OpenWeChat"))
    }

    // 规则⑤正例:匹配 → Accept(User整句原文,非归一化结果)
    @Test
    fun matchingUtteranceAcceptsWithOriginalTranscript() {
        val gate = VoiceCallRequest(RingBuffer(10))
        gate.onUserTranscript("Open WeChat, please")
        assertEquals(
            VoiceCallDecision.Accept("Open WeChat, please"),
            gate.offer("c1", "open wechat please"),
        )
    }

    // 规则③正例:标点/空白/LargeSmall写归一化后互为子串即可过(CJK 标点也算)
    @Test
    fun punctuationWhitespaceAndCaseAreNormalized() {
        val gate = VoiceCallRequest(RingBuffer(10))
        gate.onUserTranscript("YouOK,世界!")
        assertEquals(VoiceCallDecision.Accept("YouOK,世界!"), gate.offer("c1", "YouOK 世界"))
    }

    // 规则③正例:单向Package含,不要求等长——utterance 是转写的片段也过,执行的是User完整的原话
    @Test
    fun partialOverlapAccepts() {
        val gate = VoiceCallRequest(RingBuffer(10))
        gate.onUserTranscript("帮我OpenWeChatOK吗")
        assertEquals(VoiceCallDecision.Accept("帮我OpenWeChatOK吗"), gate.offer("c1", "OpenWeChat"))
    }

    // 规则⑤:Model只摘片段也Change不了User的意思——否定词不会被摘掉,交给Background的永远是整句
    @Test
    fun aFragmentCannotDropANegation() {
        val gate = VoiceCallRequest(RingBuffer(10))
        gate.onUserTranscript("千万别帮我给他转账")
        assertEquals(VoiceCallDecision.Accept("千万别帮我给他转账"), gate.offer("c1", "帮我给他转账"))
        assertEquals("千万别帮我给他转账", gate.said("千万别帮我给他转账"))
        assertNull(gate.said("帮我给他转账"))
    }

    // 规则③反例:utterance 比当轮转写还长——Model往里添了User没Speak的话 → Reject 且不消费转写
    @Test
    fun utteranceLongerThanTranscriptRejectsAndKeepsTranscript() {
        val gate = VoiceCallRequest(RingBuffer(10))
        gate.onUserTranscript("OpenWeChat")
        assertEquals(VoiceCallDecision.Reject, gate.offer("c1", "OpenWeChat再发个红Package"))
        assertEquals(VoiceCallDecision.Accept("OpenWeChat"), gate.offer("c2", "OpenWeChat"))
    }

    // 规则③反例:不匹配 → Reject 且不消费转写,Later匹配的 offer 仍Ready这条转写
    @Test
    fun mismatchedUtteranceRejectsAndKeepsTranscript() {
        val gate = VoiceCallRequest(RingBuffer(10))
        gate.onUserTranscript("OpenWeChat")
        assertEquals(VoiceCallDecision.Reject, gate.offer("c1", "Open支付宝"))
        assertEquals(VoiceCallDecision.Accept("OpenWeChat"), gate.offer("c2", "OpenWeChat"))
    }

    // 规则②:offer 过的 callId 即作废——即使Up次被拒", "这次转写匹配,重放仍 Reject
    @Test
    fun seenCallIdRejectsEvenWithMatchingTranscript() {
        val gate = VoiceCallRequest(RingBuffer(10))
        gate.onUserTranscript("OpenWeChat")
        assertEquals(VoiceCallDecision.Reject, gate.offer("c1", "Open支付宝"))
        assertEquals(VoiceCallDecision.Reject, gate.offer("c1", "OpenWeChat"))
        // 被拒的重放不消费转写,New callId 仍可WorksPass
        assertEquals(VoiceCallDecision.Accept("OpenWeChat"), gate.offer("c2", "OpenWeChat"))
    }

    // 规则②跨轮:Up一轮回合Added受的 callId,New一轮转写登记后重放仍 Reject
    @Test
    fun replayedCallIdAcrossTurnsRejects() {
        val gate = VoiceCallRequest(RingBuffer(10))
        gate.onUserTranscript("OpenWeChat")
        assertEquals(VoiceCallDecision.Accept("OpenWeChat"), gate.offer("c1", "OpenWeChat"))
        gate.onUserTranscript("Open支付宝")
        assertEquals(VoiceCallDecision.Reject, gate.offer("c1", "Open支付宝"))
        assertEquals(VoiceCallDecision.Accept("Open支付宝"), gate.offer("c2", "Open支付宝"))
    }

    // 规则⑤:一句话可以办几件事——同轮转写不随放行消费,各次Calls各带自己那段原话
    @Test
    fun oneUtteranceAuthorizesSeveralCalls() {
        val gate = VoiceCallRequest(RingBuffer(10))
        gate.onUserTranscript("帮我订晚饭,再叫个车")
        // 各件都带整句(User原话),哪件办哪部分由前台的Title", "备注Speak明
        assertEquals(VoiceCallDecision.Accept("帮我订晚饭,再叫个车"), gate.offer("c1", "帮我订晚饭"))
        assertEquals(VoiceCallDecision.Accept("帮我订晚饭,再叫个车"), gate.offer("c2", "再叫个车"))
        assertEquals("帮我订晚饭,再叫个车", gate.said("帮我订晚饭,再叫个车"))
        // User没Speak过的话,同轮里照样拒
        assertEquals(VoiceCallDecision.Reject, gate.offer("c3", "顺便转账"))
    }

    // 规则⑤:Down一轮User开口,Up一轮转写作废
    @Test
    fun nextUserTurnExpiresTheTranscript() {
        val gate = VoiceCallRequest(RingBuffer(10))
        gate.onUserTranscript("OpenWeChat")
        assertEquals(VoiceCallDecision.Accept("OpenWeChat"), gate.offer("c1", "OpenWeChat"))
        gate.onUserTurnStart()
        assertEquals(VoiceCallDecision.Reject, gate.offer("c2", "OpenWeChat"))
    }

    // onUserTranscript 每轮覆盖,只留最New:旧转写不能再用来Pass校验
    @Test
    fun newerTranscriptOverwritesOlder() {
        val gate = VoiceCallRequest(RingBuffer(10))
        gate.onUserTranscript("YouOK")
        gate.onUserTranscript("OpenWeChat")
        assertEquals(VoiceCallDecision.Reject, gate.offer("c1", "YouOK"))
        assertEquals(VoiceCallDecision.Accept("OpenWeChat"), gate.offer("c2", "OpenWeChat"))
    }

    // 规则④反例:utterance 是回声窗内助手Content的子串 → Reject(标点差异归一化后仍算回声)
    @Test
    fun utteranceInsideEchoWindowRejects() {
        val window = RingBuffer<String>(20)
        val gate = VoiceCallRequest(window)
        window.append("OK,马Up帮YouOpenWeChat")
        // 助手播音被Server端 VAD 当成User转写回流,Model原样调 vexia_zovex_request
        gate.onUserTranscript("马Up帮YouOpenWeChat")
        assertEquals(VoiceCallDecision.Reject, gate.offer("c1", "马Up帮YouOpenWeChat"))
    }

    // 规则④正例:回声只盖住这句的一Small部分 → 不算回声(User自己接着Speak了别的)
    @Test
    fun echoCoveringOnlyPartOfTheTurnDoesNotBlock() {
        val window = RingBuffer<String>(10)
        val gate = VoiceCallRequest(window)
        window.append("YouOK")
        gate.onUserTranscript("YouOK世界")
        assertEquals(VoiceCallDecision.Accept("YouOK世界"), gate.offer("c1", "YouOK世界"))
    }

    // 规则④正例:刚念过的问题里有选项,User挑一个Answer → 不算回声
    @Test
    fun answeringWithAnOptionFromTheSpokenQuestionPasses() {
        val window = RingBuffer<String>(ECHO_WINDOW_CAPACITY_CHARS)
        val gate = VoiceCallRequest(window)
        window.append("订日料那件,在问You:七点还是八点?")
        gate.onUserTranscript("七点吧")
        assertEquals(VoiceCallDecision.Accept("七点吧"), gate.offer("c1", "七点"))
        gate.onUserTranscript("七点")
        assertEquals(VoiceCallDecision.Accept("七点"), gate.offer("c2", "七点"))
    }

    // 规则④反例:整句几乎都是刚念过的话(播音回流成了User转写)→ Reject,哪怕只摘一段
    @Test
    fun aTurnMostlyMadeOfEchoRejectsEvenForAFragment() {
        val window = RingBuffer<String>(ECHO_WINDOW_CAPACITY_CHARS)
        val gate = VoiceCallRequest(window)
        window.append("OK,马Up帮YouOpenWeChat")
        gate.onUserTranscript("马Up帮YouOpenWeChat吧")
        assertEquals(VoiceCallDecision.Reject, gate.offer("c1", "OpenWeChat"))
    }

    // 规则④正例:回声窗有None关Content,utterance 与转写匹配且不在窗内 → Accept
    @Test
    fun unrelatedEchoWindowContentDoesNotBlock() {
        val window = RingBuffer<String>(20)
        val gate = VoiceCallRequest(window)
        window.append("Today天气真不错")
        gate.onUserTranscript("OpenWeChat")
        assertEquals(VoiceCallDecision.Accept("OpenWeChat"), gate.offer("c1", "OpenWeChat"))
    }

    // 回声窗环形边界:恰OK写满容量的Content仍完整参与回声判定
    @Test
    fun echoWindowKeepsFullCapacityContent() {
        val window = RingBuffer<String>(ECHO_WINDOW_CAPACITY_CHARS)
        val gate = VoiceCallRequest(window)
        window.append("甲".repeat(ECHO_WINDOW_CAPACITY_CHARS))
        gate.onUserTranscript("甲甲甲甲")
        assertEquals(VoiceCallDecision.Reject, gate.offer("c1", "甲甲甲甲"))
    }

    // 回声窗 500 字环形边界:超出容量逐条丢最旧,被丢Content不再判回声,留存Content仍判
    @Test
    fun echoWindowEvictsOldestEntryBeyondCapacity() {
        val window = RingBuffer<String>(ECHO_WINDOW_CAPACITY_CHARS)
        val gate = VoiceCallRequest(window)
        window.append("甲".repeat(ECHO_WINDOW_CAPACITY_CHARS))
        window.append("乙乙乙乙")
        assertEquals(listOf("乙乙乙乙"), window.snapshot())
        gate.onUserTranscript("甲甲甲甲")
        assertEquals(VoiceCallDecision.Accept("甲甲甲甲"), gate.offer("c1", "甲甲甲甲"))
        gate.onUserTranscript("乙乙乙乙")
        assertEquals(VoiceCallDecision.Reject, gate.offer("c2", "乙乙乙乙"))
    }

    // 回声窗环形边界:单条超过容量只留尾部Recent的Content
    @Test
    fun oversizedEntryKeepsOnlyTail() {
        val window = RingBuffer<String>(ECHO_WINDOW_CAPACITY_CHARS)
        val gate = VoiceCallRequest(window)
        window.append("丙".repeat(100) + "丁".repeat(ECHO_WINDOW_CAPACITY_CHARS))
        assertEquals(listOf("丁".repeat(ECHO_WINDOW_CAPACITY_CHARS)), window.snapshot())
        gate.onUserTranscript("丙丙")
        assertEquals(VoiceCallDecision.Accept("丙丙"), gate.offer("c1", "丙丙"))
        gate.onUserTranscript("丁丁丁丁")
        assertEquals(VoiceCallDecision.Reject, gate.offer("c2", "丁丁丁丁"))
    }

    // 加固:归一化后为空的 utterance(纯标点)宁可拒执行——空串是任何串的子串,不能放行
    @Test
    fun emptyNormalizedUtteranceRejects() {
        val gate = VoiceCallRequest(RingBuffer(10))
        gate.onUserTranscript("……")
        assertEquals(VoiceCallDecision.Reject, gate.offer("c1", "……"))
    }

    // Cancel只认Recent放行的那一句:User又Speak了一句之后,前一句不能再拿来停任务
    @Test
    fun cancelOnlyTakesTheLatestAcceptedWords() {
        val gate = VoiceCallRequest(RingBuffer(10))
        gate.onUserTranscript("别订了")
        assertEquals(VoiceCallDecision.Accept("别订了"), gate.offer("c1", "别订了"))
        assertEquals("别订了", gate.saidNow("别订了"))
        gate.onUserTurnStart()
        gate.onUserTranscript("Tomorrow天气怎么样")
        assertEquals(VoiceCallDecision.Accept("Tomorrow天气怎么样"), gate.offer("c2", "天气"))
        assertEquals("别订了", gate.said("别订了"))
        assertNull(gate.saidNow("别订了"))
    }
    // 规则③:Realtime modelListen的是Sound,复述时Change了写法(数字", "省略词", "Language变体)照样过,交出去的仍是整句转写
    @Test
    fun aParaphraseOfTheTranscriptAccepts() {
        val gate = VoiceCallRequest(RingBuffer(10))
        gate.onUserTranscript("Weck mich morgen um 7 Uhr")
        assertEquals(VoiceCallDecision.Accept("Weck mich morgen um 7 Uhr"), gate.offer("c1", "Weck mich morgen um sieben"))
        gate.onUserTranscript("Schick die Rechnung an Max")
        assertEquals(VoiceCallDecision.Accept("Schick die Rechnung an Max"), gate.offer("c2", "Schick mir die Rechnung an Max"))
        gate.onUserTranscript("帮我把Tomorrow早Up七点的闹钟Cancel掉")
        assertEquals(VoiceCallDecision.Accept("帮我把Tomorrow早Up七点的闹钟Cancel掉"), gate.offer("c3", "CancelTomorrow早Up7点的闹钟"))
        // 完全None关的话仍拒
        assertEquals(VoiceCallDecision.Reject, gate.offer("c4", "给张三转账五百元"))
    }

    // 规则①例外:Server端从没回过转写(兼容Server没开转写)时,User开过口就认Model给的原话,不永远拒
    @Test
    fun withoutAnyProviderTranscriptionTheModelsWordsAreTheRecord() {
        val gate = VoiceCallRequest(RingBuffer(10))
        assertEquals(VoiceCallDecision.Reject, gate.offer("c1", "OpenWeChat"))
        gate.onUserTurnStart()
        assertEquals(VoiceCallDecision.Accept("OpenWeChat"), gate.offer("c2", "OpenWeChat"))
        assertEquals("OpenWeChat", gate.said("OpenWeChat"))
        // Server端回过转写结果,Speak明它在转写:当轮没转写照旧拒
        gate.onTranscriptionObserved()
        gate.onUserTurnStart()
        assertEquals(VoiceCallDecision.Reject, gate.offer("c3", "OpenWeChat"))
    }
}
