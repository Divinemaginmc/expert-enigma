package com.wangzan101.vexia_zovex.capsule

import org.junit.Rule
import com.wangzan101.vexia_zovex.i18n.EnglishTexts
import com.wangzan101.vexia_zovex.core.agent.DeskTurn
import com.wangzan101.vexia_zovex.core.agent.FailKind
import com.wangzan101.vexia_zovex.core.agent.TaskState
import com.wangzan101.vexia_zovex.core.agent.Turn
import com.wangzan101.vexia_zovex.core.run.record.RunEvent
import com.wangzan101.vexia_zovex.task.SteerNote
import com.wangzan101.vexia_zovex.task.SteerState
import com.wangzan101.vexia_zovex.chat.ui.Exchange
import com.wangzan101.vexia_zovex.chat.ui.ExchangeStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CapsuleThreadTest {
    @get:Rule val texts = EnglishTexts()

    private fun turn(user: String, outcome: String, status: String = "succeeded", runId: String? = null, steers: List<String> = emptyList()) =
        Turn(user, outcome, status, runId = runId, steers = steers)

    private fun live(key: String, state: TaskState, kind: CapsuleKind, runId: String? = null, draft: String? = null, line: String = " ") = CardRun(
        CapsuleRun(key, "c1", state, goal = "问题$key", runId = runId,
            exchange = Exchange("问题$key", emptyList(), ExchangeStatus.Working, live = true, draft = draft)),
        kind, line,
    )

    private fun texts(t: ChatThread) = t.items.map {
        when (it) {
            is ThreadItem.User -> "You:${it.text}"
            is ThreadItem.Note -> "注:${it.text}"
            is ThreadItem.Answer -> if (it.cut) "断:${it.text}" else "答:${it.text}"
        }
    }

    // ---------- 一轮怎么排 ----------

    @Test fun chatTurnIsBubbleAndFullAnswer() {
        // Answer原样留着 Markdown,卡片里排版
        val t = CapsuleThreads.build(listOf(PastTurn(turn("在吗", "# 在\n\n**有事**请Speak\n\n| 项 | Value |\n|---|---|\n| a | 1 |\n"))), 10, emptyList())
        assertEquals(listOf("You:在吗", "答:# 在\n\n**有事**请Speak\n\n| 项 | Value |\n|---|---|\n| a | 1 |"), texts(t))
        assertEquals("在吗", t.title)
    }

    @Test fun appTurnCollapsesToOneLineThenItsAnswer() {
        val past = listOf(
            PastTurn(turn("买牙膏", "Place order了，共 ¥19.9", runId = "r1"), places = listOf("购物")),
            PastTurn(turn("查车票", "None余票", status = "failed", runId = "r2"), places = listOf("12306", "Browser", "Maps")),
            PastTurn(turn("发Messages", "Cancelled", status = "cancelled"), places = listOf("Chat")),
        )
        assertEquals(listOf(
            "You:买牙膏", "注:✓ 购物 · Done", "答:Place order了，共 ¥19.9",
            "You:查车票", "注:12306", "Browser 等 · Could not finish it", "答:None余票",
            "You:发Messages", "注:Chat · Stopped",
        ), texts(CapsuleThreads.build(past, 10, emptyList())))
    }

    @Test fun plainChatFailuresSayItAndSteersAreBubbles() {
        val past = listOf(
            PastTurn(turn("算一Down", "Model没回", status = "failed")),
            PastTurn(turn("写首诗", "Cancelled", status = "cancelled", steers = listOf("短一点"))),
        )
        assertEquals(listOf("You:算一Down", "注:Could not finish it", "答:Model没回", "You:写首诗", "You:短一点", "注:Stopped"), texts(CapsuleThreads.build(past, 10, emptyList())))
    }

    // 停了的那一轮:「Stopped」那一行Down面是交代;交代还在写时是「Wrapping up what was done…」
    @Test fun deskRepliesAndReportsReadAsRepliesNotFailures() {
        // 前台回的话", "前台的汇报都是Works的回话;汇报那一轮NoneUser的话,不画User气泡;只派了单没回话的一轮不留空的Answer
        val past = listOf(
            PastTurn(turn("帮我查Down天气", "OK,我让Background去查", status = DeskTurn.STATUS, runId = "desk:1")),
            PastTurn(turn(" ", "天气查OK了:晴", status = DeskTurn.REPORT_STATUS, runId = "desk:2")),
            PastTurn(turn("再订个闹钟", " ", status = DeskTurn.STATUS, runId = "desk:3")),
        )
        val t = CapsuleThreads.build(past, 10, emptyList())
        assertEquals(listOf("You:帮我查Down天气", "答:OK,我让Background去查", "答:天气查OK了:晴", "You:再订个闹钟"), texts(t))
        assertTrue(t.items.none { it is ThreadItem.Note })
    }

    @Test fun deskTurnThatCouldNotReplyShowsItsReason() {
        val failed = Turn("Take a look这个Files", " ", DeskTurn.STATUS, note = "Files没准备OK", runId = "desk:1")
        assertEquals(listOf("You:Take a look这个Files", "注:Could not finish it", "答:Files没准备OK"), texts(CapsuleThreads.build(listOf(PastTurn(failed)), 10, emptyList())))
    }

    @Test fun stoppedTurnShowsItsSummaryUnderTheNote() {
        val past = listOf(
            PastTurn(turn("看Settings", "Stop前看完了网络", "蓝牙;Show", "Sound还没看。", status = "cancelled", runId = "r1"), places = listOf("Settings")),
            PastTurn(turn("写首诗", "Cancelled", status = "cancelled", runId = "r2")),
        )
        assertEquals(listOf(
            "You:看Settings", "注:Settings · Stopped", "答:Stop前看完了网络", "蓝牙;Show", "Sound还没看。",
            "You:写首诗", "注:Stopped", "注:Wrapping up what was done…",
        ), texts(CapsuleThreads.build(past, 10, emptyList(), summarizing = setOf("r2"))))
        // 写不成:只留那一行
        assertEquals(listOf("You:写首诗", "注:Stopped"), texts(CapsuleThreads.build(past.drop(1), 10, emptyList())))
        // 还没记进Conversations的那一件也一样
        val r = live("a", TaskState.Cancelled, CapsuleKind.Cancelled, runId = "r3")
        assertEquals(listOf("You:问题a", "注:Stopped", "注:Wrapping up what was done…"),
            texts(CapsuleThreads.build(emptyList(), 10, listOf(r), summarizing = setOf("r3"))))
    }

    @Test fun oldEvidenceSectionIsDropped() {
        val t = CapsuleThreads.build(listOf(PastTurn(turn("几点开门", "九点开门\n依据：官网"))), 10, emptyList())
        assertEquals(listOf("You:几点开门", "答:九点开门"), texts(t))
    }

    @Test fun placesAreAppsAndSitesInOrder() {
        fun act(target: String?) = RunEvent.Activity(0, 1, "act", "tap", target)
        val acts = listOf(act("com.shop.app"), act("网站 example.com"), act("com.shop.app"), act("ls -l"), act(null), act("/workspace/a.txt"))
        assertEquals(listOf("购物", "example.com"), CapsuleThreads.places(acts) { if (it == "com.shop.app") "购物" else it })
    }

    // ---------- Running的那一件 ----------

    @Test fun streamingAnswerGrowsAfterTheQuestion() {
        val r = live("a", TaskState.Running(1, "n"), CapsuleKind.Running, runId = "ra", draft = "**Today**晴")
        val t = CapsuleThreads.build(listOf(PastTurn(turn("早", "Good morning", runId = "r0"))), 10, listOf(r))
        assertEquals(listOf("You:早", "答:Good morning", "You:问题a", "答:**Today**晴"), texts(t))
        assertTrue((t.items.last() as ThreadItem.Answer).streaming)
        // 还没写出字:Speak此刻在做什么
        val thinking = live("a", TaskState.Running(1, "n"), CapsuleKind.Running, line = "Thinking of the next step")
        assertEquals(listOf("You:问题a", "注:Thinking of the next step"), texts(CapsuleThreads.build(emptyList(), 10, listOf(thinking))))
    }

    @Test fun liveWaitsShowTheQuestionAndAppLine() {
        val ask = live("a", TaskState.WaitingInput("要Large的还是Small的？"), CapsuleKind.NeedAnswer)
        assertEquals(listOf("You:问题a", "答:要Large的还是Small的？"), texts(CapsuleThreads.build(emptyList(), 10, listOf(ask))))
        val inApp = live("b", TaskState.Running(2, "n"), CapsuleKind.Running, draft = "在看")
        assertEquals(listOf("You:问题b", "注:购物 · Working", "答:在看"),
            texts(CapsuleThreads.build(emptyList(), 10, listOf(inApp)) { listOf("购物") }))
        val done = live("c", TaskState.Succeeded("OK了"), CapsuleKind.Done)
        assertEquals(listOf("You:问题c", "注:✓ 购物 · Done", "答:OK了"),
            texts(CapsuleThreads.build(emptyList(), 10, listOf(done)) { listOf("购物") }))
    }

    @Test fun liveTailSkipsWhatIsAlreadyRecorded() {
        val recorded = live("a", TaskState.Succeeded("OK了"), CapsuleKind.Done, runId = "r1")
        val notYet = live("b", TaskState.Failed("x", FailKind.Model), CapsuleKind.Failed, runId = "r2")
        val queuedCancel = live("c", TaskState.Cancelled, CapsuleKind.Cancelled)
        val going = live("d", TaskState.Running(1, "n"), CapsuleKind.Running)
        val other = live("e", TaskState.Running(1, "n"), CapsuleKind.Running).let { it.copy(run = it.run.copy(conversationId = "c2")) }
        // 卡片里Until的按Recent在前排;来回里先Until的在Up,Running的Last
        val tail = CapsuleThreads.liveTail(listOf(going, other, notYet, recorded, queuedCancel), "c1", setOf("r1"))
        assertEquals(listOf("b", "d"), tail.map { it.run.key })
    }

    @Test fun keysStayWhenTheLiveTurnGetsRecorded() {
        val r = live("a", TaskState.Succeeded("OK了"), CapsuleKind.Done, runId = "r9")
        val before = CapsuleThreads.build(emptyList(), 10, listOf(r)).items.map { it.key }
        val after = CapsuleThreads.build(listOf(PastTurn(turn("问题a", "OK了", runId = "r9"))), 10, emptyList()).items.map { it.key }
        assertEquals(before, after)
    }

    // ---------- 分页与Open时停在哪 ----------

    @Test fun latestTenTurnsFirstThenEarlier() {
        val past = (1..25).map { PastTurn(turn("问$it", "答$it", runId = "r$it")) }
        val first = CapsuleThreads.build(past, CapsuleThreads.PAGE, emptyList())
        assertTrue(first.hasEarlier)
        assertEquals("You:问16", texts(first).first())
        assertEquals("问1", first.title)
        val more = CapsuleThreads.build(past, CapsuleThreads.PAGE * 2, emptyList())
        assertEquals("You:问6", texts(more).first())
        // 往前加的几轮都在前面:原来那几条的 key 不变,列表据此停在原处
        assertEquals(first.items.map { it.key }, more.items.takeLast(first.items.size).map { it.key })
        val all = CapsuleThreads.build(past, CapsuleThreads.PAGE * 3, emptyList())
        assertTrue(!all.hasEarlier)
        assertEquals(50, all.items.size)
    }

    @Test fun anchorIsTheLatestQuestion() {
        val past = listOf(PastTurn(turn("一", "甲")), PastTurn(turn("二", "乙\n很长的Answer")))
        val t = CapsuleThreads.build(past, 10, emptyList())
        assertEquals(2, t.anchor)
        assertEquals(ThreadItem.User("p1-u0", "二"), t.items[t.anchor])
        // Running的那一问在Last:从它读起
        val going = CapsuleThreads.build(past, 10, listOf(live("a", TaskState.Running(1, "n"), CapsuleKind.Running, draft = "在写")))
        assertEquals("You:问题a", texts(going)[going.anchor])
        assertEquals(0, ChatThread(emptyList()).anchor)
    }

    // Running插的话接在原话后面,Down面写着去向(和Conversations页同一套Speak法);最New那句是Open时的落点
    @Test fun liveSteersFollowTheGoalWithWhereTheyWent() {
        val base = live("a", TaskState.Running(1, "n"), CapsuleKind.Running, draft = "在写")
        val run = base.copy(run = base.run.copy(steers = listOf(
            SteerNote("s1", "Change成后天", SteerState.Joined),
            SteerNote("s2", "顺便订午饭", SteerState.Received),
        )))
        val t = CapsuleThreads.build(emptyList(), 10, listOf(run))
        val users = t.items.filterIsInstance<ThreadItem.User>()
        assertEquals(listOf("问题a", "Change成后天", "顺便订午饭"), users.map { it.text })
        assertEquals(listOf(null, "Added to the current task", "Got it — the next step will adjust the current task"), users.map { it.note })
        assertEquals("You:顺便订午饭", texts(t)[t.anchor])
        assertEquals(t.items.size, t.items.map { it.key }.toSet().size)
    }

    @Test fun withdrawnSteersAreNotShown() {
        val base = live("a", TaskState.Running(1, "n"), CapsuleKind.Running)
        val run = base.copy(run = base.run.copy(steers = listOf(
            SteerNote("s1", "已撤回的话", SteerState.Withdrawn),
            SteerNote("s2", "留Down的话", SteerState.Received),
        )))
        val t = CapsuleThreads.build(emptyList(), 10, listOf(run))
        assertEquals(listOf("问题a", "留Down的话"), t.items.filterIsInstance<ThreadItem.User>().map { it.text })
    }

    // 插话打断的那段Reply排在那句插话前面(和Conversations页一样);Remember的一轮和Running的一件同样排,key 不重复
    @Test fun interruptedReplySitsAboveItsSteer() {
        val past = listOf(PastTurn(Turn("查天气", "Tomorrow多Cloud", "succeeded", runId = "r1",
            steers = listOf("Change成查Tomorrow", "顺便Take a look后天"), interruptedReplies = listOf("Today晴,Maximum", " "))))
        assertEquals(listOf("You:查天气", "断:Today晴,Maximum", "You:Change成查Tomorrow", "You:顺便Take a look后天", "答:Tomorrow多Cloud"),
            texts(CapsuleThreads.build(past, 10, emptyList())))

        val base = live("a", TaskState.Running(2, "n"), CapsuleKind.Running, draft = "Tomorrow")
        val run = base.copy(run = base.run.copy(steers = listOf(SteerNote("s1", "Change成查Tomorrow", SteerState.Joined, interrupted = "Today晴,Maximum"))))
        val t = CapsuleThreads.build(emptyList(), 10, listOf(run))
        assertEquals(listOf("You:问题a", "断:Today晴,Maximum", "You:Change成查Tomorrow", "答:Tomorrow"), texts(t))
        assertEquals(t.items.size, t.items.map { it.key }.toSet().size)
        assertEquals("You:Change成查Tomorrow", texts(t)[t.anchor])
    }

    // 插话之前已经Speak完的Reply排在那句插话前面,照Answer的Look;还没交给Model的插话排在正在写的Answer后面
    @Test fun finishedReplyAndWaitingSteerOrder() {
        val past = listOf(PastTurn(Turn("查天气", "Tomorrow多Cloud", "succeeded", runId = "r1",
            steers = listOf("Change成查Tomorrow"), finishedReplies = listOf("Today晴,Maximum 25 度。"))))
        assertEquals(listOf("You:查天气", "答:Today晴,Maximum 25 度。", "You:Change成查Tomorrow", "答:Tomorrow多Cloud"),
            texts(CapsuleThreads.build(past, 10, emptyList())))

        val base = live("a", TaskState.Running(2, "n"), CapsuleKind.Running, draft = "Tomorrow多")
        val run = base.copy(run = base.run.copy(steers = listOf(
            SteerNote("s1", "Change成查Tomorrow", SteerState.Joined, finished = "Today晴"),
            SteerNote("s2", "Brief点", SteerState.Received),
        )))
        val t = CapsuleThreads.build(emptyList(), 10, listOf(run))
        assertEquals(listOf("You:问题a", "答:Today晴", "You:Change成查Tomorrow", "答:Tomorrow多", "You:Brief点"), texts(t))
        assertEquals(t.items.size, t.items.map { it.key }.toSet().size)
        assertEquals("You:Brief点", texts(t)[t.anchor])
    }
}
