package com.wangzan101.vexia_zovex.calls.persona

import com.wangzan101.vexia_zovex.voice.cascade.PlannedTurn
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CallPlannerTest {
    private val plan = " ""OK：{"purpose":"嗯，是这样，Think订周五晚Up的位子。","replies":[
        {"id":"yes","when":"Other partySpeak有位","say":"太OK啦，谢谢您！再见。"},
        {"id":"full","when":"Other partySpeak满了","say":"啊，那七点半以后呢？"}]}" ""
    private val faq = " ""{"faq":[{"id":"diet","when":"Other party问有None忌口","say":"None忌口的。"}]}" ""

    private fun planner(
        cfg: CallPersonaConfig = CallPersonaConfig(enabled = true, ownerName = "李女士"),
        chat: suspend (String, String) -> String? = { system, _ -> if ("常驻问答" in system) faq else plan },
        decide: suspend (Map<String, String>, String, Map<String, String>) -> Pair<String, Double>?,
        dispatcher: kotlinx.coroutines.CoroutineDispatcher,
        seen: MutableList<Map<String, String>> = mutableListOf(),
    ) = CallPlanner(cfg, "订周五晚Up六点半三位", "这类PhoneOther party常会问：忌口。", chat,
        { state, intro, options -> seen += options; decide(state, intro, options) }, threshold = 0.85, dispatcher = dispatcher)

    @Test
    fun answeredOpeningPlaysThePreparedPurpose() = runTest {
        val p = planner(decide = { _, _, _ -> "go" to 0.95 }, dispatcher = StandardTestDispatcher(testScheduler))
        assertTrue(p.prep())
        p.said("您OK，我是 Vexia Zovex AI calls助手。请问Now方便通话吗？")
        assertEquals(PlannedTurn.Say("嗯，是这样，Think订周五晚Up的位子。"), p.turn("方便，YouSpeak"))
        p.close()
    }

    @Test
    fun openingWithoutAPlanOrADoubtfulChoiceGoesLive() = runTest {
        val unprepared = planner(decide = { _, _, _ -> "go" to 0.99 }, dispatcher = StandardTestDispatcher(testScheduler))
        assertEquals(PlannedTurn.Live("嗯嗯，OK。"), unprepared.turn("喂"))
        val doubtful = planner(decide = { _, _, _ -> "go" to 0.6 }, dispatcher = StandardTestDispatcher(testScheduler))
        doubtful.prep()
        assertTrue(doubtful.turn("喂") is PlannedTurn.Live)
        unprepared.close(); doubtful.close()
    }

    @Test
    fun picksPreparedRepliesFaqAndKitLines() = runTest {
        var pick = "r_full"
        val seen = mutableListOf<Map<String, String>>()
        val p = planner(decide = { _, _, _ -> pick to 0.9 }, dispatcher = StandardTestDispatcher(testScheduler), seen = seen)
        p.prep()
        pick = "go"; p.turn("YouSpeak")
        p.said("嗯，是这样，Think订周五晚Up的位子。")
        pick = "r_full"
        assertEquals(PlannedTurn.Say("啊，那七点半以后呢？"), p.turn("六点半满了"))
        pick = "f_diet"
        assertEquals(PlannedTurn.Say("None忌口的。"), p.turn("有忌口吗"))
        pick = "k_who"
        assertEquals(PlannedTurn.Say("我是李女士的 AI 秘书，替李女士打的。"), p.turn("You是哪位"))
        val options = seen.last()
        assertTrue(options.keys.containsAll(listOf("noise", "ack", "r_yes", "r_full", "f_diet", "k_hear", "k_wait", "k_who", "repeat", "ask", "other")))
        p.close()
    }

    @Test
    fun quietLiveAndRepeatChoices() = runTest {
        var pick = "go"
        val p = planner(decide = { _, _, _ -> pick to 0.9 }, dispatcher = StandardTestDispatcher(testScheduler))
        p.prep()
        p.turn("YouSpeak")
        p.said("嗯，是这样，Think订周五晚Up的位子。")
        pick = "ack"; assertEquals(PlannedTurn.Quiet, p.turn("嗯"))
        pick = "noise"; assertEquals(PlannedTurn.Quiet, p.turn("妈You把电视关Small点"))
        pick = "ask"; assertEquals(PlannedTurn.Live("嗯，我Think一Down哈。"), p.turn("You们开什么车来"))
        pick = "other"; assertEquals(PlannedTurn.Live("嗯嗯，OK。"), p.turn("我们Today装修"))
        pick = "repeat"; assertEquals(PlannedTurn.Say("嗯，是这样，Think订周五晚Up的位子。"), p.turn("啊？You再Speak一遍"))
        p.close()
    }

    @Test
    fun ownerLinesWithoutAnOwnerNameAreNotScripted() = runTest {
        val seen = mutableListOf<Map<String, String>>()
        val p = planner(CallPersonaConfig(enabled = true), decide = { _, _, _ -> "k_who" to 0.99 },
            dispatcher = StandardTestDispatcher(testScheduler), seen = seen)
        p.turn("喂")
        assertTrue(p.turn("You是谁") is PlannedTurn.Live)
        assertFalse("k_who" in seen.last())
        p.close()
    }

    @Test
    fun slowDecisionGoesLive() = runTest {
        val p = planner(decide = { _, _, _ -> delay(10_000); "r_full" to 0.99 }, dispatcher = StandardTestDispatcher(testScheduler))
        p.prep()
        p.turn("喂")
        assertEquals(PlannedTurn.Live("嗯嗯，OK。"), p.turn("满了"))
        p.close()
    }

    @Test
    fun badPlanJsonKeepsTheCallLive() = runTest {
        val p = planner(chat = { _, _ -> "抱歉，我写不了" }, decide = { _, _, _ -> "go" to 0.99 },
            dispatcher = StandardTestDispatcher(testScheduler))
        assertFalse(p.prep())
        assertTrue(p.turn("喂") is PlannedTurn.Live)
        p.close()
    }

    @Test
    fun preparedLinesAreOfferedForSynthesis() = runTest {
        val p = planner(decide = { _, _, _ -> null }, dispatcher = StandardTestDispatcher(testScheduler))
        val offered = mutableListOf<String>()
        p.bind { offered += it }
        assertTrue("嗯嗯，OK。" in offered && "Listen得到的，您Speak～" in offered)
        p.prep()
        assertTrue(offered.containsAll(listOf("嗯，是这样，Think订周五晚Up的位子。", "啊，那七点半以后呢？", "None忌口的。")))
        p.close()
    }

    @Test
    fun lineIdsAreSanitizedAndUnique() {
        val json = CallPlanner.parseJson(" ""{"replies":[{"id":"a b","when":"x","say":"1"},{"id":"a b","when":"y","say":"2"},{"id":"c","when":" ","say":"3"}]}" "")
        val lines = CallPlanner.lines(json?.get("replies"), "r_")
        assertEquals(listOf("r_a_b", "r_a_b_"), lines.map { it.id })
    }
}
