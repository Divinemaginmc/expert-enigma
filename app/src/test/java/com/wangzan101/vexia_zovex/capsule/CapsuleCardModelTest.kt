package com.wangzan101.vexia_zovex.capsule

import org.junit.Rule
import com.wangzan101.vexia_zovex.i18n.EnglishTexts
import com.wangzan101.vexia_zovex.cap.web.KeptPage
import com.wangzan101.vexia_zovex.task.ConfirmationNotifier
import com.wangzan101.vexia_zovex.core.agent.FailKind
import com.wangzan101.vexia_zovex.core.agent.GateReason
import com.wangzan101.vexia_zovex.core.agent.TaskState
import com.wangzan101.vexia_zovex.core.safety.gate.ConfirmationRequest
import com.wangzan101.vexia_zovex.core.safety.gate.IrrevAction
import com.wangzan101.vexia_zovex.chat.ui.Exchange
import com.wangzan101.vexia_zovex.chat.ui.ExchangeStatus
import com.wangzan101.vexia_zovex.chat.ui.StepRow
import com.wangzan101.vexia_zovex.chat.ui.StepState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CapsuleCardModelTest {
    @get:Rule val texts = EnglishTexts()

    private fun card(
        key: String, state: TaskState, kind: CapsuleKind = CapsuleKind.Running, line: String = " ", ahead: Int = 0, behind: Int = 0,
        exchange: Exchange? = null, onScreen: Boolean = true,
    ) = CardRun(CapsuleRun(key, "c-$key", state, goal = "目标$key", exchange = exchange, onScreen = onScreen), kind, line, ahead = ahead, behind = behind)

    /** 卡片Speak的是哪一件(任务卡片orConversations卡片)。 */
    private fun keyOf(v: CardView?): String? = when (v) {
        is CardView.Detail -> v.run.run.key
        is CardView.Chat -> v.run?.run?.key
        else -> null
    }

    private val running = TaskState.Running(2, "note", "tap")

    // ---------- 只Speak一件 ----------

    @Test fun keptPageCardWhenNothingElse() {
        val kept = KeptPage(3, "c-k", "r-k", "Play课程", "course.example.com", null, null, 0, 7_200_000)
        val v = CapsuleCards.of(emptyList(), null, idle = CardView.Chat("c-x"), kept = kept)
        assertEquals(CardView.Kept(kept), v)
        // 卡片UpNoneInput框", "NoneStop;「Open chat」去它From的Conversations
        assertNull(CapsuleCards.input(v!!))
        assertNull(CapsuleCards.stopKey(v))
        assertEquals("c-k", CapsuleCards.conversationOf(v))
        // 有任务(Runningor刚Until)时还是Speak任务
        assertEquals("a", keyOf(CapsuleCards.of(listOf(card("a", running)), null, kept = kept)))
    }

    @Test fun oneRunOpensItsDetailDirectly() {
        val v = CapsuleCards.of(listOf(card("a", running)), null) as CardView.Detail
        assertEquals("a", v.run.run.key)
    }

    @Test fun severalRunsShowOnlyTheFirstInImportanceOrder() {
        // 按 cardRuns 的先后(Needs you", "Running", "刚Until)只取第一件,None列表
        val need = card("n", TaskState.WaitingInput("几点？"), CapsuleKind.NeedAnswer)
        val done = card("d", TaskState.Succeeded("OK了"), CapsuleKind.Done)
        assertEquals("n", keyOf(CapsuleCards.of(listOf(need, card("a", running), done))))
        assertEquals("a", keyOf(CapsuleCards.of(listOf(card("a", running), done))))
        // 只剩刚Until的:也是一件,不是列表
        assertEquals("d", keyOf(CapsuleCards.of(listOf(done, card("e", TaskState.Cancelled, CapsuleKind.Cancelled)))))
        assertNull(CapsuleCards.of(emptyList(), "c-a"))
    }

    // ---------- 任务卡片还是Conversations卡片 ----------

    @Test fun taskCardOnlyWhileOperatingAScreenNow() {
        val waits = listOf(
            running to CapsuleKind.Running,
            TaskState.Held(GateReason("q")) to CapsuleKind.Held,
            TaskState.WaitingTakeover("login", "Sign in") to CapsuleKind.NeedTakeover,
            TaskState.WaitingInput("几点？") to CapsuleKind.NeedAnswer,
            TaskState.WaitingConfirmation(ConfirmationRequest(IrrevAction.send, "张三", "Tomorrow见", null, "com.chat")) to CapsuleKind.NeedConfirm,
        )
        for ((s, k) in waits) {
            assertTrue("$s on screen", CapsuleCards.of(listOf(card("a", s, k)), null) is CardView.Detail)
            // 纯Chat(NoneVirtual display", "没开Web)同样的Status是Conversations卡片
            val chat = CapsuleCards.of(listOf(card("a", s, k, onScreen = false)), null) as CardView.Chat
            assertEquals("c-a", chat.target)
            assertEquals(CapsuleCards.content(card("a", s, k)), chat.content)
        }
    }

    @Test fun finishedAppTaskIsAChatCard() {
        // Actions过 App", "办完回了话:按此刻的Status,是Conversations卡片(画面还没放掉也一样)
        for ((s, k) in listOf(
            TaskState.Succeeded("OK了") to CapsuleKind.Done,
            TaskState.Failed("没找到", FailKind.GaveUp) to CapsuleKind.Failed,
            TaskState.Cancelled to CapsuleKind.Cancelled,
        )) {
            assertTrue("$s", CapsuleCards.of(listOf(card("a", s, k, onScreen = true)), null) is CardView.Chat)
            assertTrue(!CapsuleCards.taskCard(card("a", s, k, onScreen = true)))
        }
        // 正在Actions的那件变成纯Chat(画面放掉了):马UpUse成Conversations卡片
        assertTrue(CapsuleCards.taskCard(card("a", running)))
        assertTrue(!CapsuleCards.taskCard(card("a", running, onScreen = false)))
    }

    @Test fun stopKeyWhileStillGoing() {
        assertEquals("a", CapsuleCards.stopKey(CapsuleCards.of(listOf(card("a", running)), null)!!))
        assertEquals("a", CapsuleCards.stopKey(CapsuleCards.of(listOf(card("a", running, onScreen = false)), null)!!))
        assertEquals("a", CapsuleCards.stopKey(CapsuleCards.of(listOf(card("a", TaskState.WaitingInput("几点？"), CapsuleKind.NeedAnswer, onScreen = false)), null)!!))
        assertNull(CapsuleCards.stopKey(CapsuleCards.of(listOf(card("a", TaskState.Succeeded("OK了"), CapsuleKind.Done)), null)!!))
        assertNull(CapsuleCards.stopKey(CapsuleCards.of(listOf(card("a", TaskState.WaitingTakeover("login", "Sign in"), CapsuleKind.NeedTakeover)), null)!!))
        assertNull(CapsuleCards.stopKey(CardView.Chat("c1")))
    }

    // ---------- 每种Status放什么 ----------

    @Test fun workingListsAllStepsEndingWithTheCurrentLine() {
        val ex = Exchange("g", listOf("Open购物", "点Search框", "Input牙膏", "看结果").map { StepRow(1, it, " ", StepState.Ok) }, ExchangeStatus.Working, live = true)
        assertEquals(listOf("Open购物", "点Search框", "Input牙膏", "看结果", "挑销量High的"), CapsuleCards.steps(ex, "挑销量High的"))
        // 此刻那句就是Last一步:不重复
        assertEquals(listOf("Open购物", "点Search框", "Input牙膏", "看结果"), CapsuleCards.steps(ex, "看结果"))
        assertEquals(listOf("Thinking of the next step"), CapsuleCards.steps(null, "Thinking of the next step"))
        assertEquals(CardContent.Working(listOf("Thinking")), CapsuleCards.content(card("a", running, line = "Thinking")))
    }

    @Test fun takeoverSaysWhyWithPaymentAndQueue() {
        val s = TaskState.WaitingTakeover("payment", "请Input支付Password", item = "牙膏", amount = "¥19.9", address = "家")
        val first = CapsuleCards.content(card("a", s, CapsuleKind.NeedTakeover, "需要You：Pay", behind = 2)) as CardContent.Takeover
        assertEquals("需要You：Pay", first.need)
        assertEquals("请Input支付Password\n商品：牙膏\n金额：¥19.9\nAddress：家", first.body)
        assertEquals("处理OK这件后，还有 2 件等You", first.queueLine)
        assertTrue(first.canTakeOver)
        val queued = CapsuleCards.content(card("b", s, CapsuleKind.NeedTakeover, ahead = 1)) as CardContent.Takeover
        assertEquals(CapsuleCards.QUEUED_AHEAD, queued.queueLine)
        assertTrue(!queued.canTakeOver)
        assertNull((CapsuleCards.content(card("c", s, CapsuleKind.NeedTakeover)) as CardContent.Takeover).queueLine)
    }

    @Test fun confirmUsesTheChatCardCopy() {
        val s = TaskState.WaitingConfirmation(ConfirmationRequest(IrrevAction.order, "店", "两支牙膏", "¥19.9", "com.shop"))
        val ex = Exchange("g", emptyList(), ExchangeStatus.NeedsConfirmation("Needed your OK：Place order", "在 购物\n金额：¥19.9", 42), live = true)
        assertEquals(CardContent.Confirm("Needed your OK：Place order", "在 购物\n金额：¥19.9", 42), CapsuleCards.content(card("a", s, CapsuleKind.NeedConfirm, exchange = ex)))
        // None yet这一问一答时也能Approve:编号和Conversations页", "Notifications用的同一个
        val raw = CapsuleCards.content(card("a", s, CapsuleKind.NeedConfirm)) as CardContent.Confirm
        assertEquals(ConfirmationNotifier.requestKey(s), raw.key)
        assertTrue(raw.body.contains("金额：¥19.9"))
    }

    @Test fun questionHeldAndResults() {
        assertEquals(CardContent.Question("要哪个？", listOf("Large", "Small")), CapsuleCards.content(card("a", TaskState.WaitingInput(" 要哪个？ ", listOf("Large", " ", "Small")))))
        assertEquals(CardContent.Question("几点？", emptyList()), CapsuleCards.content(card("a", TaskState.WaitingInput("几点？"))))
        assertEquals(CardContent.Held("Queued", true), CapsuleCards.content(card("a", TaskState.Held(GateReason("q", "Queued", resumable = true)))))
        assertEquals(CardContent.Held("On hold", false), CapsuleCards.content(card("a", TaskState.Held(GateReason("q")))))
        assertEquals(CardContent.Result(CapsuleKind.Done), CapsuleCards.content(card("a", TaskState.Succeeded("Place order了"))))
        assertEquals(CardContent.Result(CapsuleKind.Failed), CapsuleCards.content(card("a", TaskState.Failed("没找到", FailKind.GaveUp))))
        assertEquals(CardContent.Result(CapsuleKind.Cancelled), CapsuleCards.content(card("a", TaskState.Cancelled)))
    }

    @Test fun workingStepsAreCappedKeepingTheNewest() {
        val ex = Exchange("g", (1..80).map { StepRow(1, "第 $it 步", " ", StepState.Ok) }, ExchangeStatus.Working, live = true)
        val steps = CapsuleCards.steps(ex, "Thinking of the next step")
        assertEquals(CapsuleCards.STEPS, steps.size)
        assertEquals("第 32 步", steps.first())
        assertEquals("Thinking of the next step", steps.last())
    }

    @Test fun screenOnlyBesideWorkTakeoverAndHeld() {
        assertTrue(CapsuleCards.showsScreen(CardContent.Working(emptyList())))
        assertTrue(CapsuleCards.showsScreen(CardContent.Takeover(" ", " ", null, true)))
        assertTrue(CapsuleCards.showsScreen(CardContent.Held(" ", false)))
        assertTrue(!CapsuleCards.showsScreen(CardContent.Question(" ", emptyList())))
        assertTrue(!CapsuleCards.showsScreen(CardContent.Result(CapsuleKind.Done)))
    }

    // ---------- Input框 ----------

    @Test fun inputGoesToTheRightPlace() {
        fun inputOf(state: TaskState, kind: CapsuleKind) = CapsuleCards.input(CapsuleCards.of(listOf(card("a", state, kind)), null)!!)?.kind
        assertEquals(CardInputKind.Steer, inputOf(running, CapsuleKind.Running))
        assertEquals(CardInputKind.Steer, inputOf(TaskState.Held(GateReason("q")), CapsuleKind.Held))
        assertEquals(CardInputKind.Answer, inputOf(TaskState.WaitingInput("几点？", listOf("8 点")), CapsuleKind.NeedAnswer))
        assertEquals(CardInputKind.Continue, inputOf(TaskState.Succeeded("OK了"), CapsuleKind.Done))
        assertEquals(CardInputKind.Continue, inputOf(TaskState.Failed("x", FailKind.Model), CapsuleKind.Failed))
        // 要You接管", "Needed your OK时先处理那件事,不给Input框
        assertNull(inputOf(TaskState.WaitingTakeover("login", "Sign in"), CapsuleKind.NeedTakeover))
        val confirm = TaskState.WaitingConfirmation(ConfirmationRequest(IrrevAction.send, "张三", "Tomorrow见", null, "com.chat"))
        assertNull(inputOf(confirm, CapsuleKind.NeedConfirm))
        assertEquals(CardInput(CapsuleCards.HINT_START, CardInputKind.Start), CapsuleCards.input(CardView.Chat(null)))
        assertEquals(CardInput(CapsuleCards.HINT_CONTINUE, CardInputKind.Continue), CapsuleCards.input(CapsuleCards.of(listOf(card("a", TaskState.Succeeded("OK了"), CapsuleKind.Done)), null)!!))
        // 纯Chat在Answer时也能插话;Needed your OK时先处理那件事
        assertEquals(CardInputKind.Steer, CapsuleCards.input(CapsuleCards.of(listOf(card("a", running, onScreen = false)), null)!!)?.kind)
        assertNull(CapsuleCards.input(CapsuleCards.of(listOf(card("a", confirm, CapsuleKind.NeedConfirm, onScreen = false)), null)!!))
    }

    @Test fun afterSendingTheCardFollowsThatConversation() {
        val done = card("a", TaskState.Succeeded("OK了"), CapsuleKind.Done)
        val other = card("b", running)
        // 发完话", "New任务还没起来:跟着的Conversations里只有Until的那件
        assertEquals("a", keyOf(CapsuleCards.of(listOf(other, done), follow = "c-a")))
        // New任务起来了:Running的优先
        val again = card("a2", running).let { it.copy(run = it.run.copy(conversationId = "c-a")) }
        assertEquals("a2", keyOf(CapsuleCards.of(listOf(other, done, again), follow = "c-a")))
        // 跟着的Conversations里已经None任务:按先后取第一件
        assertEquals("b", keyOf(CapsuleCards.of(listOf(other, done), follow = "c-gone")))
    }

    @Test fun idleCardWhenNoRuns() {
        val idle = CardView.Chat("c1", title = "买牙膏")
        assertEquals(idle, CapsuleCards.of(emptyList(), null, idle = idle))
        assertEquals("c1", idle.target)
        assertNull(idle.copy(fresh = true).target)
        // 有任务时不Show空闲卡片
        assertTrue(CapsuleCards.of(listOf(card("a", running)), null, idle = idle) is CardView.Detail)
    }

    /**
     * User此刻在的Conversations比别的Conversations里已Until", "还挂着的那件优先:否则在Conversations页New开一个Conversations以后,点开胶囊还是那个旧Conversations的结果卡片。
     * 同一Conversations里刚Until的照旧算它的,Running task照旧优先。
     */
    @Test fun idleCardOfTheConversationOnScreenBeatsAnEndedRunFromAnother() {
        val ended = card("a", TaskState.Succeeded("OK了"), CapsuleKind.Done)
        val fresh = CardView.Chat(null, fresh = true, current = true)
        assertEquals(fresh, CapsuleCards.of(listOf(ended), null, idle = fresh))
        // New chatSend去了", "正在跑:任务卡片照旧
        assertTrue(CapsuleCards.of(listOf(card("r", running)), null, idle = fresh) is CardView.Detail)
        // 同一Conversations里刚Until的那件:Show它(带结果),不Use成空卡片
        assertEquals("a", keyOf(CapsuleCards.of(listOf(ended), null, idle = CardView.Chat("c-a", current = true))))
        // 兜底那张「RecentConversations」不抢:它不是User此刻在的
        assertEquals("a", keyOf(CapsuleCards.of(listOf(ended), null, idle = CardView.Chat("c-z", title = "别的"))))
        // None任务", "Background还留着一页:照旧是那一页的卡片,不被空闲卡片顶掉
        val kept = KeptPage(3, "c-k", "r-k", "Play课程", "course.example.com", null, null, 0, 7_200_000)
        assertEquals(CardView.Kept(kept), CapsuleCards.of(emptyList(), null, idle = fresh, kept = kept))
    }

    /** 跟着的Conversations里的任务Until了:卡片留在它的结果Up,不被User此刻在的那个Conversations的空闲卡片Use掉。 */
    @Test fun followedEndedRunBeatsTheIdleCardOfTheCurrentConversation() {
        val ended = card("a", TaskState.Succeeded("OK了"), CapsuleKind.Done)
        val current = CardView.Chat("c-z", current = true)
        assertEquals("a", keyOf(CapsuleCards.of(listOf(ended), follow = "c-a", idle = current)))
        // 跟着的Conversations里已经None任务:别的Conversations里已Until的照旧不抢
        assertEquals(current, CapsuleCards.of(listOf(ended), follow = "c-gone", idle = current))
    }

    @Test fun hideHintMentionsTheTileOnlyWhenItCanBeAdded() {
        // 没Open「Available in Quick Settings」时只SpeakSet up里Open;Open了也提Fast捷Settings磁贴
        val plain = CardCopy.hiddenHint()
        assertTrue(plain, "Settings › Floating capsule" in plain)
        assertFalse(plain, "磁贴" in plain)
        val tile = CardCopy.hiddenHint(tile = true)
        assertTrue(tile, "Settings › Floating capsule" in tile)
        assertTrue(tile, "「Vexia Zovex 胶囊」磁贴" in tile)
    }
}
