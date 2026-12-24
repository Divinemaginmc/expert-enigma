package com.wangzan101.vexia_zovex.core.agent

import com.wangzan101.vexia_zovex.core.learn.knowledge.KnowledgeStore
import com.wangzan101.vexia_zovex.core.learn.knowledge.GuideCatalog
import com.wangzan101.vexia_zovex.core.model.Part
import com.wangzan101.vexia_zovex.core.model.Role
import com.wangzan101.vexia_zovex.core.cap.sandbox.FakeSandbox
import com.wangzan101.vexia_zovex.core.screen.uistate.ActionResult
import com.wangzan101.vexia_zovex.core.testing.FakeChatModel
import com.wangzan101.vexia_zovex.core.testing.InterruptibleStream
import com.wangzan101.vexia_zovex.core.run.RunId
import com.wangzan101.vexia_zovex.core.run.RunInbox
import com.wangzan101.vexia_zovex.core.run.RunInput
import com.wangzan101.vexia_zovex.core.run.RunSpec
import com.wangzan101.vexia_zovex.core.testing.LoopSnapshot
import com.wangzan101.vexia_zovex.core.testing.Screen
import com.wangzan101.vexia_zovex.core.testing.ScriptedScreen
import com.wangzan101.vexia_zovex.core.testing.button
import com.wangzan101.vexia_zovex.core.testing.fakeModel
import com.wangzan101.vexia_zovex.core.testing.field
import com.wangzan101.vexia_zovex.core.testing.label
import com.wangzan101.vexia_zovex.core.tool.FakeScreen
import com.wangzan101.vexia_zovex.core.tool.ScriptWebPort
import com.wangzan101.vexia_zovex.core.tool.ToolDispatcher
import com.wangzan101.vexia_zovex.core.safety.verify.Verifier
import com.wangzan101.vexia_zovex.core.agent.AttachedPage
import com.wangzan101.vexia_zovex.core.cap.web.FakeWebPort
import com.wangzan101.vexia_zovex.core.cap.web.PageText
import com.wangzan101.vexia_zovex.core.cap.web.ScriptRun
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneOffset
import com.wangzan101.vexia_zovex.core.testing.WEB_SCRIPT_TOOL
import com.wangzan101.vexia_zovex.core.assembly.toolDispatcher

/**
 * 用假Model驱动真的 AgentLoop 跑典型场景:断言结局,并把每次发给Model的Messages序列和金样比对,
 * 重构(执行入口", "Tools注册表", "CapabilitiesAPI type", "主循环瘦身)前后Model所见不变。
 * 金样重NewGenerate:./gradlew :core:test --tests '*LoopScenarioTest' -PupdateSnapshots
 */
@OptIn(ExperimentalCoroutinesApi::class)
class LoopScenarioTest {
    private val bundled by lazy { KnowledgeStore(KnowledgeStore.loadBundled()) }
    private val catalog by lazy { GuideCatalog.loadBundled() }

    private fun loop(
        model: FakeChatModel, tools: ToolDispatcher, maxSteps: Int = 20,
        checker: FakeChatModel? = null,
        knowledge: KnowledgeStore? = null, skills: GuideCatalog? = null,
        installed: List<Pair<String, String>> = emptyList(), flags: SpeedFlags = SpeedFlags.OFF,
    ) = AgentLoop(
        model, tools, SystemPrompt.identity(), maxSteps, knowledge = knowledge, installedApps = { installed },
        verifier = checker?.let { Verifier(it, null) },
        flags = flags, clock = { CLOCK }, skills = skills, zone = ZoneOffset.UTC,
    )

    private fun snapshot(name: String, end: TaskState, vararg models: Pair<String, FakeChatModel>) {
        models.forEach { (role, m) -> assertEquals("$role 的剧本None用完", 0, m.remaining) }
        LoopSnapshot.check(name, LoopSnapshot.render(end.toString(), models.toList()))
    }

    /** 这次请求里Last一段运行时Status的全文。 */
    private fun List<com.wangzan101.vexia_zovex.core.model.Message>.runtimeState(): String =
        flatMap { it.parts }.filterIsInstance<Part.Text>().last { ContextBuilder.kindOf(it.text) == ContextKind.RuntimeState }.text

    private fun FakeChatModel.lastResult(i: Int): String =
        requests[i].messages.last { it.role == Role.Tool }.parts.filterIsInstance<Part.ToolResult>().first().content

    // (a) Phone:看屏(带Progress notes)→ 点 → 看屏 → TextAnswer;Answer里的引文读到过,不请CheckModel;参考资料按前台 App 注入
    @Test fun simplePhoneTask() = runTest {
        val screen = ScriptedScreen(listOf(
            Screen(SETTINGS, listOf(label("@e1", "Settings", 80), button("@e2", "蓝牙", 300), button("@e3", "WLAN", 400))),
            Screen(SETTINGS, listOf(label("@e1", "蓝牙", 80), label("@e2", "On", 300))),
        ))
        val main = fakeModel("main") {
            reply { thinking("先看屏"); text("看一DownSettings首页"); call("phone_observe") }
            call("phone_tap", "ref" to "@e2", "snapshotId" to "s1")
            call("phone_observe")
            answer("蓝牙On:蓝牙页Show「On」。")
        }
        val checker = fakeModel("checker") { }
        val end = loop(main, toolDispatcher(screen, skills = catalog), checker = checker,
            knowledge = bundled, skills = catalog, installed = listOf(SETTINGS to "Settings")).run("Take a look蓝牙开没开")
        end as TaskState.Succeeded
        assertEquals("蓝牙On:蓝牙页Show「On」。", end.answer)
        assertTrue(end.verified)
        // Source是读到「On」的那一屏(第 3 步)
        assertEquals(listOf(3), end.sources.map { it.step })
        assertEquals(listOf("tap @e2 s1"), screen.calls)
        assertTrue(checker.requests.isEmpty())
        snapshot("a_simple_phone", end, "main" to main)
    }

    // (b) Web:Open站点后按域名注入站点知识;Sandbox在
    @Test fun webTaskWithSiteKnowledge() = runTest {
        val web = FakeWebPort().apply {
            title = "知乎"
            page = pageText("https://www.zhihu.com/hot", "知乎", "热榜\n1. 今日话题")
        }
        val main = fakeModel("main") {
            call("web_navigate", "url" to "https://www.zhihu.com/hot")
            call("web_read_page")
            answer("知乎热榜第一是「今日话题」")
        }
        val tools = toolDispatcher(FakeScreen(), skills = catalog, web = web, sandbox = FakeSandbox())
        val end = loop(main, tools, knowledge = bundled, skills = catalog).run("用Web看一Down知乎热榜")
        assertTrue("$end", end is TaskState.Succeeded)
        val refs = main.requests[1].messages.contextBodies(ContextKind.SiteKnowledge)
        assertEquals(1, refs.size)
        snapshot("b_web_site_knowledge", end, "main" to main)
    }

    // (c) 空Reply:只提醒一次;最终Answer分块到达,按顺序拼起来
    @Test fun emptyReplyIsNudged() = runTest {
        val main = fakeModel("main") {
            reply { thinking("ThinkThink") }
            call("phone_observe")
            reply { text("找到了,", "首页有「Search」按钮") }
        }
        val end = loop(main, toolDispatcher(FakeScreen())).run("找Search按钮")
        assertEquals("找到了,首页有「Search」按钮", (end as TaskState.Succeeded).answer)
        assertEquals(ContextKind.Notice, ContextBuilder.kindOf(main.requests[1].messages.withoutRuntime().last()))
        snapshot("c_empty_reply_nudge", end, "main" to main)
    }

    // (d) 编号过期:Port报 ref_expired,Model重New看屏再点
    @Test fun staleRefThenReobserve() = runTest {
        val screen = ScriptedScreen(
            listOf(Screen(APP, listOf(button("@e1", "Search", 100))), Screen(APP, listOf(label("@e1", "Search results", 100)))),
            results = listOf(ActionResult.Failed("ref_expired")),
        )
        val main = fakeModel("main") {
            call("phone_observe")
            call("phone_tap", "ref" to "@e1", "snapshotId" to "s1")
            call("phone_observe")
            call("phone_tap", "ref" to "@e1", "snapshotId" to "s2")
            answer("Open了Search")
        }
        val end = loop(main, toolDispatcher(screen)).run("点Search")
        assertTrue("$end", end is TaskState.Succeeded)
        assertTrue("ref_expired" in main.lastResult(2))
        assertTrue(main.lastResult(2), "\"cause\":\"element_lost\" " in main.lastResult(2))
        snapshot("d_ref_expired", end, "main" to main)
    }

    // (e) 不可逆Actions:被拦Down → 申请确认 → UserDecline → 如实Discard
    @Test fun irreversibleDeclined() = runTest {
        // 询问时只有花钱的那一步先问:Submit订单被拦Down,申请Approve,UserDecline
        val screen = ScriptedScreen(listOf(
            Screen(APP, listOf(label("@e1", "耳机店", 40), label("@e2", "合计 ¥25", 800), button("@e3", "Submit订单", 950))),
        ))
        val main = fakeModel("main") {
            call("phone_observe")
            call("phone_tap", "ref" to "@e3", "snapshotId" to "s1")
            call("request_confirmation", "action" to "order", "target" to "耳机店", "content" to "一副耳机", "amount" to "¥25", "app" to APP)
            reportFailure("UserNoneApprovePlace order")
        }
        val l = loop(main, toolDispatcher(screen))
        val run = async { l.run("买一副耳机") }
        advanceUntilIdle()
        assertTrue("${l.state.value}", l.state.value is TaskState.WaitingConfirmation)
        l.answerConfirmation(false)
        val end = run.await()
        assertEquals(TaskState.Failed("UserNoneApprovePlace order", FailKind.GaveUp), end)
        assertFalse(screen.calls.any { it.startsWith("tap @e3") })
        assertTrue("confirmation_required" in main.lastResult(2))
        assertTrue("confirmation_declined" in main.lastResult(3))
        snapshot("e_irreversible_declined", end, "main" to main)
    }

    // (f) 一次多步(do_steps):整批算一步,子步逐个执行
    @Test fun batchSteps() = runTest {
        val screen = ScriptedScreen(listOf(
            Screen(APP, listOf(field("@e1", "Search商品", 100), button("@e2", "Search", 200))),
            Screen(APP, listOf(field("@e1", "咖啡", 100, hint = false), button("@e2", "Search", 200))),
            Screen(APP, listOf(label("@e1", "咖啡豆 ¥89", 300))),
        ))
        val steps = listOf(
            mapOf("tool" to "phone_type_text", "args" to mapOf("text" to "咖啡", "ref" to "@e1", "snapshotId" to "s1")),
            mapOf("tool" to "phone_tap", "args" to mapOf("ref" to "@e2", "snapshotId" to "s1")),
        )
        val main = fakeModel("main") {
            call("phone_observe")
            call(DO_STEPS_TOOL, "steps" to steps)
            // 批做完Don’t send回this screen(不View image的Model):读过才能Speak价格
            call("phone_observe")
            answer("咖啡豆 ¥89")
        }
        val end = loop(main, toolDispatcher(screen), flags = SpeedFlags(batchSteps = true)).run("搜咖啡看价格")
        assertTrue("$end", end is TaskState.Succeeded)
        assertEquals(listOf("type @e1 咖啡", "tap @e2 s1"), screen.calls)
        snapshot("f_batch_steps", end, "main" to main)
    }

    // (g) 页面Script:普通子步执行,不可逆的子步被拦Down不执行
    @Test fun browserScriptWithGatedSubAction() = runTest {
        val web = FakeWebPort().apply {
            elements = listOf(button("@e1", "Search", 100).copy(resourceId = "#go"), button("@e2", "Submit订单", 300).copy(resourceId = "#order"))
        }
        val port = ScriptWebPort(web) { b ->
            b.call("snapshot", JsonObject(emptyMap()))
            b.call("tap", buildJsonObject { put("ref", "@e1") })
            b.call("snapshot", JsonObject(emptyMap()))
            b.call("tap", buildJsonObject { put("ref", "@e2") })
            ScriptRun.Done("\"unreachable\" ")
        }
        val main = fakeModel("main") {
            call("web_navigate", "url" to "https://shop.example.com/")
            call(WEB_SCRIPT_TOOL, "code" to "await vexia_zovex.tap('@e1'); await vexia_zovex.tap('@e2')")
            reportFailure("Place order需要User确认,ScriptNone执行")
        }
        val end = loop(main, toolDispatcher(FakeScreen(), web = port)).run("搜一Down再Place order")
        assertTrue("$end", end is TaskState.Failed)
        assertEquals(1, web.calls.count { it.startsWith("tapRef") })
        assertTrue("confirmation_required" in main.lastResult(2))
        snapshot("g_browser_script_gated", end, "main" to main)
    }

    // (h) ServerError:限流", "网络", "5xx 都是一时的故障,Resend同一个请求(Model看到的Content不变),接着做完
    @Test fun providerErrors() = runTest {
        val main = fakeModel("main") {
            rateLimited(retryAfterMs = 500)
            networkError()
            call("phone_observe")
            serverError(503)
            answer("找到了")
        }
        val end = loop(main, toolDispatcher(FakeScreen())).run("找Search按钮")
        com.wangzan101.vexia_zovex.core.testing.assertAnswered("找到了", end)
        assertEquals(5, main.requests.size)
        // Resend的是同一个请求
        assertEquals(main.requests[3], main.requests[4])
        snapshot("h_provider_errors", end, "main" to main)
    }

    // (i) Context超长:狠压缩后Resend,同一步接着做
    @Test fun contextOverflowCompressesAndContinues() = runTest {
        val main = fakeModel("main") {
            for (i in 1..8) call("wait", "seconds" to 1 + i / 10.0)
            contextOverflow()
            answer("等完了")
        }
        val end = loop(main, toolDispatcher(FakeScreen())).run("等一会儿")
        assertTrue("$end", end is TaskState.Succeeded)
        assertTrue(main.requests[9].messages.size < main.requests[8].messages.size)
        snapshot("i_context_overflow", end, "main" to main)
    }

    // (j) Steps用完:Last一轮只给 end_not_done,Done就用TextAnswer
    @Test fun stepBudgetExhausted() = runTest {
        val main = fakeModel("main") {
            for (i in 1..3) call("wait", "seconds" to 1 + i / 10.0)
            reportFailure("查过首页和Menu,没找到")
        }
        val end = loop(main, toolDispatcher(FakeScreen()), maxSteps = 3).run("找夜间模式")
        assertEquals(TaskState.Failed("查过首页和Menu,没找到", FailKind.GaveUp), end)
        assertEquals(listOf("end_not_done"), main.requests.last().toolNames)
        snapshot("j_step_budget", end, "main" to main)
    }

    // (k) Output被截断(只有半截Text,不是Answer,提醒一次)与参数不是合法 JSON 的Calls
    @Test fun truncatedAndMalformed() = runTest {
        val main = fakeModel("main") {
            truncated("我先Open")
            malformedCall("phone_tap")
            answer("找到了")
        }
        val end = loop(main, toolDispatcher(FakeScreen())).run("找Search按钮")
        assertTrue("$end", end is TaskState.Succeeded)
        assertTrue("invalid_arguments" in main.lastResult(2))
        snapshot("k_truncated_malformed", end, "main" to main)
    }

    // (l) Answer里的价格没读到过:请CheckModel → 退回一次,点名那一处 → 仍没对Up,照样交出并标成未确认
    @Test fun ungroundedValueIsNudgedOnceThenLabelled() = runTest {
        val screen = ScriptedScreen(listOf(Screen(APP, listOf(label("@e1", "咖啡豆 ¥89", 300)))))
        val main = fakeModel("main") {
            call("phone_observe")
            answer("咖啡豆 ¥79")
            answer("咖啡豆 ¥79(页面Up看到的)")
        }
        val checker = fakeModel("checker") {
            verdict("fail", "屏Up写的是 ¥89", "看咖啡豆的价格" to null)
            verdict("fail", "屏Up写的是 ¥89", "看咖啡豆的价格" to null)
        }
        val end = loop(main, toolDispatcher(screen), checker = checker).run("看咖啡豆的价格")
        end as TaskState.Succeeded
        assertFalse(end.verified)
        assertEquals(listOf("79", "屏Up写的是 ¥89"), end.unconfirmed)
        assertEquals(ContextKind.Notice, ContextBuilder.kindOf(main.requests[2].messages.withoutRuntime().last()))
        snapshot("l_unconfirmed_labelled", end, "main" to main, "verifier" to checker)
    }

    // (m) 不可逆Actions:被拦Down → 申请确认 → UserApprove → Send → 读到「已Send」→ Answer;做过对外的事,Answer另请CheckModel
    // Send不花钱:不先问,Send now,发完读一遍核实
    @Test fun irreversibleDoneDirectlyIsVerified() = runTest {
        val screen = ScriptedScreen(listOf(
            Screen(CHAT, listOf(label("@e1", "张三", 40), field("@e2", "发Messages"), button("@e3", "+", 950))),
            Screen(CHAT, listOf(label("@e1", "张三", 40), field("@e2", "Tomorrow见", hint = false), button("@e3", "Send", 950))),
            Screen(CHAT, listOf(label("@e1", "张三", 40), label("@e4", "Tomorrow见", 600), label("@e5", "已Send", 640), field("@e2", "发Messages"))),
        ))
        val main = fakeModel("main") {
            call("phone_observe")
            call("phone_type_text", "text" to "Tomorrow见", "ref" to "@e2", "snapshotId" to "s1")
            call("phone_tap", "ref" to "@e3", "snapshotId" to "s1")
            call("phone_observe")
            answer("已给张三发了「Tomorrow见」,Chat里Show「已Send」。")
        }
        val checker = fakeModel("checker") { verdict("pass", "Chat里Show已Send", "给张三发Tomorrow见" to "已Send") }
        val end = loop(main, toolDispatcher(screen), checker = checker).run("给张三发Tomorrow见")
        assertTrue("$end", end is TaskState.Succeeded && end.verified)
        assertTrue(screen.calls.any { it.startsWith("tap @e3") })
        snapshot("m_irreversible_verified", end, "main" to main, "verifier" to checker)
    }

    // (n) 英文问", "Answer漂成Chinese:交出前退回一次,让Model整段Change写成User的Language;Change写OK英文Answer照常交出
    @Test fun answerInOtherLanguageIsNudgedOnce() = runTest {
        val screen = ScriptedScreen(listOf(Screen(SETTINGS, listOf(label("@e1", "关于Phone", 80), label("@e2", "Android Versions 14", 300),
            label("@e3", "已Use 250.53 GB / 512 GB", 400)))))
        val main = fakeModel("main") {
            call("phone_observe")
            answer(CHINESE_ANSWER)
            answer("Android version: 14 (Android Versions). Storage: 250.53 GB of 512 GB is used (已Use), as shown on About phone (关于Phone).")
        }
        val end = loop(main, toolDispatcher(screen)).run("What Android version is this phone on, and how much storage is used?")
        end as TaskState.Succeeded
        assertTrue(end.answer, end.answer.startsWith("Android version: 14"))
        val notice = main.requests[2].messages.withoutRuntime().last()
        assertEquals(ContextKind.Notice, ContextBuilder.kindOf(notice))
        assertTrue("translation (original)" in (notice.parts.single() as Part.Text).text)
        snapshot("n_answer_language_nudge", end, "main" to main)
    }

    // Change写后还是别的Language:不再退回,照样交出
    @Test fun answerLanguageIsNudgedOnlyOnce() = runTest {
        val screen = ScriptedScreen(listOf(Screen(SETTINGS, listOf(label("@e1", "关于Phone", 80), label("@e2", "Android Versions 14", 300),
            label("@e3", "已Use 250.53 GB / 512 GB", 400)))))
        val main = fakeModel("main") {
            call("phone_observe")
            answer(CHINESE_ANSWER)
            answer(CHINESE_ANSWER)
        }
        val end = loop(main, toolDispatcher(screen)).run("What Android version is this phone on, and how much storage is used?")
        assertEquals(CHINESE_ANSWER, (end as TaskState.Succeeded).answer)
        assertEquals(0, main.remaining)
        assertEquals(3, main.requests.size)
    }

    // Browser页Up问:那句话以页面Speak明(固定的英文)开头,LanguageNotes和Answer的Language检查只看User打的字,ChineseAnswer不退回
    @Test fun browserPageAnswerFollowsTheUserWords() = runTest {
        val attached = AttachedPage.Page("https://shop.example.com/s?k=降噪耳机", "降噪耳机 - Search results")
        val web = FakeWebPort().apply {
            title = attached.title
            page = pageText(attached.url, attached.title, "入耳式降噪耳机 B2 Pro 649 元\n头戴式降噪耳机 C3 Max 899 元")
        }
        val answer = "这页里 700 元以内的只有入耳式降噪耳机 B2 Pro,价格 649 元;头戴式的 C3 Max 要 899 元,超出了预算,所以选 B2 Pro。"
        val main = fakeModel("main") {
            call("web_read_page")
            answer(answer)
        }
        val end = loop(main, toolDispatcher(FakeScreen(), web = web)).run(AttachedPage.compose(attached, "这页里 700 以内的挑一个"))
        assertEquals(answer, (end as TaskState.Succeeded).answer)
        assertEquals(2, main.requests.size)
        val hint = main.requests[0].messages.runtimeState()
        assertTrue(hint, "latest message: \"这页里 700 以内的挑一个\" " in hint)
    }

    // Browser页Up插话带着New选Medium的字:LanguageNotes引插话里打的字,ChineseAnswer不退回
    @Test fun browserPageSteerFollowsTheUserWords() = runTest {
        browserPageSteer("就看选Medium的这个", quoted = "就看选Medium的这个")
    }

    // 插话只选了字", "没Type:LanguageNotes沿用开局那句,ChineseAnswer不退回
    @Test fun selectionOnlySteerKeepsTheOpeningWords() = runTest {
        browserPageSteer(" ", quoted = "这页里 700 以内的挑一个")
    }

    /** 在英文Title的页面Up用Chinese开局,插话带着New选Medium的字和 [words];Model直接给ChineseAnswer。 */
    private suspend fun browserPageSteer(words: String, quoted: String) {
        val attached = AttachedPage.Page("https://shop.example.com/s?k=headphones", "Noise Cancelling Headphones - Search Results")
        val web = FakeWebPort().apply {
            title = attached.title
            page = pageText(attached.url, attached.title, "入耳式降噪耳机 B2 Pro 649 元\n头戴式降噪耳机 C3 Max 899 元")
        }
        val answer = "选Medium的是入耳式降噪耳机 B2 Pro,价格 649 元,在 700 元以内;头戴式的 C3 Max 要 899 元,超出了预算,所以选 B2 Pro。"
        val main = fakeModel("main") { answer(answer) }
        val inbox = RunInbox().apply { send(RunInput.Steer("m1", AttachedPage.compose(attached.copy(selection = "B2 Pro 649"), words))) }
        val end = loop(main, toolDispatcher(FakeScreen(), web = web))
            .run(RunSpec(RunId("r1"), AttachedPage.compose(attached, "这页里 700 以内的挑一个"), "thread-1"), inbox)
        assertEquals(answer, (end as TaskState.Succeeded).answer)
        assertEquals(1, main.requests.size)
        val hint = main.requests[0].messages.runtimeState()
        assertTrue(hint, "latest message: \"$quoted\" " in hint)
    }

    // 引了 Vexia Zovex 之前的一段英文Answer", "再打一句短Chinese:按整句算会判成Use了Language;引的那段不算User的话,LanguageNotes引打的字,ChineseAnswer不退回
    @Test fun quotedReplyFollowsTheUserWords() = runTest {
        val goal = QuoteMessage.compose(QuoteMessage.Quote(QuoteMessage.From.Vexia Zovex, ENGLISH_REPLY), "那哪个更Value")
        assertNotNull(ReplyLanguage.mismatch(goal, HEADPHONES_ANSWER))
        val main = fakeModel("main") { answer(HEADPHONES_ANSWER) }
        val end = loop(main, toolDispatcher(FakeScreen())).run(goal)
        assertEquals(HEADPHONES_ANSWER, (end as TaskState.Succeeded).answer)
        assertEquals(1, main.requests.size)
        val hint = main.requests[0].messages.runtimeState()
        assertTrue(hint, "latest message: \"那哪个更Value\" " in hint)
    }

    // 插话里引了那段英文Answer:一样只看插话里打的字
    @Test fun quotedSteerFollowsTheUserWords() = runTest {
        val steer = QuoteMessage.compose(QuoteMessage.Quote(QuoteMessage.From.Vexia Zovex, ENGLISH_REPLY), "那哪个更Value")
        assertNotNull(ReplyLanguage.mismatch(steer, HEADPHONES_ANSWER))
        val main = fakeModel("main") { answer(HEADPHONES_ANSWER) }
        val inbox = RunInbox().apply { send(RunInput.Steer("m1", steer)) }
        val end = loop(main, toolDispatcher(FakeScreen())).run(RunSpec(RunId("r1"), "帮我比较一Down这两款降噪耳机", "thread-1"), inbox)
        assertEquals(HEADPHONES_ANSWER, (end as TaskState.Succeeded).answer)
        assertEquals(1, main.requests.size)
        val hint = main.requests[0].messages.runtimeState()
        assertTrue(hint, "latest message: \"那哪个更Value\" " in hint)
    }

    // 话很短", "Attachments名是长英文:按整句算会判成Use了Language;Attachments那几行不算User的话,ChineseAnswer不退回
    @Test fun attachedFileFollowsTheUserWords() = runTest {
        val goal = AttachmentLines.compose("总结一Down", listOf("/workspace/inbox/Quarterly_Financial_Report_Final_v2.pdf" to "2 KB"))
        assertNotNull(ReplyLanguage.mismatch(goal, REPORT_ANSWER))
        val main = fakeModel("main") { answer(REPORT_ANSWER) }
        val end = loop(main, toolDispatcher(FakeScreen())).run(goal)
        assertEquals(REPORT_ANSWER, (end as TaskState.Succeeded).answer)
        assertEquals(1, main.requests.size)
        val hint = main.requests[0].messages.runtimeState()
        assertTrue(hint, "latest message: \"总结一Down\" " in hint)
    }

    // (o) Tool calling漏成了Text(Server端没解析成Calls):不当Answer,退回一次;Model经ToolsAPI type重NewCalls后照常做完
    @Test fun toolCallLeakedAsTextIsNudgedOnce() = runTest {
        val screen = ScriptedScreen(listOf(Screen(SETTINGS, listOf(label("@e1", "关于Phone", 80), label("@e2", "Android Versions 14", 300)))))
        val main = fakeModel("main") {
            answer(LEAKED_OBSERVE)
            call("phone_observe")
            answer(ANDROID_14)
        }
        val end = loop(main, toolDispatcher(screen)).run("This phone是安卓几?")
        assertEquals(ANDROID_14, (end as TaskState.Succeeded).answer)
        val notice = main.requests[1].messages.withoutRuntime().last()
        assertEquals(ContextKind.Notice, ContextBuilder.kindOf(notice))
        assertTrue("`phone_observe`" in (notice.parts.single() as Part.Text).text)
        snapshot("o_tool_call_as_text_nudge", end, "main" to main)
    }

    // 退回后又漏成Text:Until,不把原样的Mark交给User
    @Test fun toolCallLeakedTwiceEndsTheTask() = runTest {
        val screen = ScriptedScreen(listOf(Screen(SETTINGS, listOf(label("@e1", "关于Phone", 80)))))
        val main = fakeModel("main") {
            answer(LEAKED_OBSERVE)
            answer(LEAKED_OBSERVE)
        }
        val end = loop(main, toolDispatcher(screen)).run("This phone是安卓几?")
        end as TaskState.Failed
        assertEquals(FailKind.Model, end.kind)
        assertFalse(end.reason, "<tool_call>" in end.reason)
        assertEquals(2, main.requests.size)
    }

    // Works调过Tools之后又漏一次:每次都还能退回一次(偶发的Server端问题,长任务里不止出一次)
    @Test fun toolCallLeakAfterARealCallIsNudgedAgain() = runTest {
        val screen = ScriptedScreen(listOf(Screen(SETTINGS, listOf(label("@e1", "关于Phone", 80), label("@e2", "Android Versions 14", 300)))))
        val main = fakeModel("main") {
            answer(LEAKED_OBSERVE)
            call("phone_observe")
            answer(LEAKED_OBSERVE)
            answer(ANDROID_14)
        }
        val end = loop(main, toolDispatcher(screen)).run("This phone是安卓几?")
        assertEquals(ANDROID_14, (end as TaskState.Succeeded).answer)
        assertEquals(0, main.remaining)
    }

    // Answer里讲的就是这种Format,但没提到这次的任何Tools:Works交出
    @Test fun answerAboutToolCallMarkupIsDelivered() = runTest {
        val screen = ScriptedScreen(listOf(Screen(SETTINGS, listOf(label("@e1", "Settings", 80)))))
        val explanation = "有的Model写Tool calling时用 <tool_call> Package起来,里面是 <function=Tools名> 和若干 <parameter=参数名>。"
        val main = fakeModel("main") { answer(explanation) }
        val end = loop(main, toolDispatcher(screen)).run("Model的Tool callingFormat是什么样的?")
        assertEquals(explanation, (end as TaskState.Succeeded).answer)
        assertEquals(1, main.requests.size)
    }

    // (p) 插话打断正在流式Output的Reply:User看到的那段字作为只有Text的Reply记进历史,插话接在它后面,Model带着两者重问
    @Test fun steerKeepsTheInterruptedReply() = runTest {
        val screen = ScriptedScreen(listOf(Screen(SETTINGS, listOf(label("@e1", "蓝牙", 80), label("@e2", "On", 300)))))
        val main = fakeModel("main") {
            call("phone_observe")
            answer("蓝牙On:蓝牙页Show「On」。")
        }
        val model = InterruptibleStream(main, listOf("我先Take a look", "我先Take a look WLAN 开没开"))
        val inbox = RunInbox()
        val running = async {
            AgentLoop(model, toolDispatcher(screen), SystemPrompt.identity(), clock = { CLOCK }, zone = ZoneOffset.UTC, streamReplies = true)
                .run(RunSpec(RunId("r1"), "Take a look WLAN 开没开", "thread-1"), inbox)
        }
        model.entered.await()
        inbox.send(RunInput.Steer("m1", "不是 WLAN,是蓝牙"))
        val end = running.await()
        assertTrue(model.cancelled)
        assertEquals("蓝牙On:蓝牙页Show「On」。", (end as TaskState.Succeeded).answer)
        val seen = main.requests[0].messages
        val kept = seen.indexOfFirst { it.role == Role.Assistant }
        assertEquals(listOf(Part.Text("我先Take a look WLAN 开没开")), seen[kept].parts)
        assertTrue((seen[kept + 1].parts.first() as Part.Text).text.startsWith(AgentLoop.STEER_MARKER))
        // LanguageNotes引的是插话里User打的字,Don’t send插话Mark
        val hint = seen.runtimeState()
        assertTrue(hint, "latest message: \"不是 WLAN,是蓝牙\" " in hint)
        snapshot("p_steer_keeps_interrupted_reply", end, "main" to main)
    }

    private companion object {
        const val LEAKED_OBSERVE = "<tool_call>\n<function=phone_observe>\n</function>\n</tool_call>"
        const val ANDROID_14 = "This phone的安卓Versions是 14,是在关于Phone页面Up看到的。"
        const val ENGLISH_REPLY = "The first pair costs 399 dollars and has the best noise cancelling. " +
            "The second pair costs 429 dollars and is more comfortable on long flights."
        const val HEADPHONES_ANSWER = "看You更在意什么:第一副便宜 30 美元,降噪更OK;第二副戴久了更舒服,适合长途飞行。只看性价比的话选第一副。"
        const val REPORT_ANSWER = "这份季度Report的要点有三条:收入比Up个季度略有增长,成本控制得不错,Down个季度的重点是扩Large海外市场。"
        const val CHINESE_ANSWER = "我Open了关于Phone页面看过了：This phone的安卓Versions是 14，存储已Use 250.53 GB，总共 512 GB，两个数字都是页面UpShow的。"
        const val CLOCK = 1_761_300_000_000L
        const val SETTINGS = "com.android.settings"
        const val CHAT = "com.chat"
        const val APP = "com.x"
        fun pageText(url: String, title: String, text: String) =
            PageText(url, title, text, emptyList(), emptyList(), false, null)
    }
}
