package com.wangzan101.vexia_zovex.core.safety.verify

import com.wangzan101.vexia_zovex.core.screen.observation.ObsKind
import com.wangzan101.vexia_zovex.core.agent.FakeModel
import com.wangzan101.vexia_zovex.core.eval.Checks
import com.wangzan101.vexia_zovex.core.eval.RunFacts
import com.wangzan101.vexia_zovex.core.model.ModelReply
import com.wangzan101.vexia_zovex.core.model.Part
import com.wangzan101.vexia_zovex.core.model.StopReason
import com.wangzan101.vexia_zovex.core.run.record.Redactor
import com.wangzan101.vexia_zovex.core.run.record.RunEvent
import com.wangzan101.vexia_zovex.core.testing.RECORDED_TOOLS
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EvidenceLedgerTest {
    private val goal = "比较长江和黄河哪条更长,各多长"
    private val answer = "长江更长:长江 6300 公里,黄河 5464 公里\n依据: 「长江全长 6300 公里」「黄河全长 5464 公里」"
    private val criteria = Criteria(listOf("Answer给出两条河的长度并比较"), "read", fallback = false)
    private val pass = " ""{"checks": [{"criterion": "Answer给出两条河的长度并比较", "status": "met", "quote": "6300 公里"}], "verdict": "pass", "reason": "有"}" ""
    private fun reply(s: String) = ModelReply(listOf(Part.Text(s)), StopReason.EndTurn, null)
    private fun filler(i: Int) = "CurrentWeb:https://news.example.com/$i\n" + "None关的New闻正文。".repeat(700)

    /** 两个词条页读在前面,后面又读了很多页:旧的「Recent 3 屏」窗口里已经None它们。 */
    private fun ledger(): EvidenceLedger = EvidenceLedger().apply {
        add(2, ObsKind.Read, "https://wiki.example.com/长江", 1, "Web正文(https://wiki.example.com/长江)\n长江全长 6300 公里,是亚洲第一长河")
        add(4, ObsKind.Read, "https://wiki.example.com/黄河", 2, "Web正文(https://wiki.example.com/黄河)\n黄河全长 5464 公里")
        for (i in 1..20) add(4 + i, ObsKind.Read, "https://news.example.com/$i", 2L + i, filler(i))
    }

    @Test fun earlyPagesRelevantToTheAnswerAreChosen() {
        val l = ledger()
        val chosen = l.forAnswer(goal, answer)
        assertTrue(chosen.any { "6300" in it.text } && chosen.any { "5464" in it.text })
        // 选Medium的按读到的先后排;不沾边的只有Recent读的一条
        assertEquals(chosen.sortedBy { it.step }, chosen)
        assertEquals(listOf(2, 4, 24), chosen.map { it.step })
        assertEquals(true, Grounding.check(goal, answer, chosen.map { it.text }).found)
        // 交给CheckModel的是节选:总字数有Up限,含有Answer事实的行都在
        val shown = Verifier.excerpts(goal, answer, chosen, EvidenceLedger.EXCERPT_CHARS)
        assertTrue(shown.sumOf { it.text.length } <= EvidenceLedger.EXCERPT_CHARS)
        assertTrue(shown.any { "长江全长 6300 公里" in it.text } && shown.any { "黄河全长 5464 公里" in it.text })
    }

    @Test fun verifierPassesOnPagesReadLongAgo() = runTest {
        val m = FakeModel(reply(pass))
        val e = Evidence(freshOf(filler(20)), null, ledger(), listOf("第24步 web_observe() Worked"), protected = false)
        val v = Verifier(m, null).verify(goal, criteria, answer, e)
        assertEquals(Verdict.Pass, v.verdict)
        val body = (m.requests.single().single().parts.single() as Part.Text).text
        // 带来处:第几步", "哪种Source", "哪个URL
        assertTrue(body, "\"step\":2" in body && "\"kind\":\"read\" " in body && "wiki.example.com" in body)
    }

    // 账本只证得了读到过的:Answer里没读到过的数,账本挑多少都证不了
    @Test fun ledgerCannotVouchForWhatWasNeverRead() = runTest {
        val wrong = "长江更长:长江 6397 公里,黄河 5464 公里\n依据: 「长江全长 6397 公里」「黄河全长 5464 公里」"
        val l = ledger()
        assertFalse(l.forAnswer(goal, wrong).any { "6397" in it.text })
        val v = Verifier(FakeModel(reply(pass)), null).verify(goal, criteria, wrong,
            Evidence(freshOf(filler(20)), null, l, emptyList(), protected = false))
        assertEquals(Verdict.CannotVerify, v.verdict)
        assertEquals(Verifier.NOT_IN_READS, v.reason)
        assertTrue(v.notFound.toString(), v.notFound.any { "6397" in it })
        assertFalse(Checks.grounded(wrong, l.forAnswer(goal, wrong).map { it.text }, 2, goal))
    }

    // 助手自己打进Input框的字(回显)不给Answer作证
    @Test fun typedEchoCannotVouch() = runTest {
        val l = EvidenceLedger().apply {
            noteTyped("长江 6300 公里")
            add(3, ObsKind.Read, "com.example.search", 1, "Current App:com.example.search\n长江 6300 公里\nNo matches相关结果")
        }
        assertFalse(l.forAnswer(goal, answer).any { "6300" in it.text })
        val v = Verifier(FakeModel(reply(pass)), null).verify(goal, criteria, answer, Evidence(freshOf(" "), null, l, emptyList(), protected = false))
        assertEquals(Verdict.CannotVerify, v.verdict)
    }

    // 进账前只遮 Key;CAPTCHA照原样留着,User问「CAPTCHA是多少」时证得了
    @Test fun keysAreRedactedButCodesStay() {
        val key = "sk-" + "a".repeat(30)
        val l = EvidenceLedger().apply { add(1, ObsKind.Read, null, 1, "短信:您的CAPTCHA 482913,5 分钟内有效\n密钥 $key") }
        val t = l.all.single().text
        assertFalse(t, key in t)
        assertTrue(t, "482913" in t)
        assertTrue(l.forAnswer("我的CAPTCHA是多少", "CAPTCHA是 482913").any { "482913" in it.text })
    }

    @Test fun boundedByTotalSizeOldestFirstAndDeduplicated() {
        val l = EvidenceLedger(capChars = 10_000)
        for (i in 1..5) l.add(i, ObsKind.Read, null, i.toLong(), "第${i}屏\n" + "字".repeat(3_000))
        assertEquals(listOf(3, 4, 5), l.all.map { it.step })
        // 同样的原文只留Recent一次,来处跟着Update
        l.add(9, ObsKind.Read, null, 9, "第4屏\n" + "字".repeat(3_000))
        assertEquals(listOf(3, 5, 9), l.all.map { it.step })
        assertEquals(9L, l.all.last().atMs)
    }

    // 评测的核对和Check兜底从同一份Records", "同一个挑法拿证据:两边对同一个Answer的看法一致
    @Test fun evalAndVerifierReadTheSameLedger() {
        fun page(step: Int, url: String, text: String) =
            RunEvent.ToolResult(step.toLong(), step, "web_read_page", " ""{"ok":true,"url":"$url","text":"$text"}" "", null, null)
        val events = listOf(RunEvent.TaskStarted(0, goal, "m")) +
            page(2, "https://wiki.example.com/cj", "长江全长 6300 公里") + page(4, "https://wiki.example.com/hh", "黄河全长 5464 公里") +
            (1..8).map { page(4 + it, "https://news.example.com/$it", "None关的New闻正文 第${it}篇") } +
            RunEvent.ModelReply(30, 13, " ", "finish", " ""{"answer":${kotlinx.serialization.json.JsonPrimitive(answer)}}" "", null, null, null) +
            RunEvent.Verifier(31, "pass", "{}", 13)
        val (v, f) = RecordedVerifications.pairs(events).single()
        for ((a, ok) in listOf(answer to true, answer.replace("6300", "6397") to false)) {
            val forVerifier = RecordedVerifications.ledgerSources(events, v, f, goal, a)
            val forEval = RunFacts.evidence(events, RECORDED_TOOLS, goal, a)
            assertEquals(a, ok, Grounding.check(goal, a, forVerifier).found == true)
            assertEquals(a, ok, Checks.grounded(a, forEval, 2, goal))
        }
    }

    // ---------- Value属于哪个东西:CheckModel判,代码保证它看得到来处 ----------

    private val shopGoal = "华为手环 9 卖多少钱"
    private fun shop(): EvidenceLedger = EvidenceLedger().apply {
        add(2, ObsKind.Read, "https://shop.example.com/a", 1, "Web正文\nSmall米手环 9\n售价 ¥299", title = "Small米手环 9")
        add(6, ObsKind.Read, "https://shop.example.com/b", 2, "Web正文\n华为手环 9\n售价 ¥399", title = "华为手环 9")
    }
    private val shopCriteria = Criteria(listOf("Answer给出华为手环 9 的售价"), "read", fallback = false)
    private val shopPass = " ""{"checks": [{"criterion": "Answer给出华为手环 9 的售价", "status": "met", "quote": "¥299"}], "verdict": "pass", "reason": "有"}" ""
    private val shopUnmet = " ""{"checks": [{"criterion": "Answer给出华为手环 9 的售价", "status": "unmet", "quote": "¥299"}], "verdict": "fail", "reason": "¥299 是Small米手环 9 那一页的"}" ""

    /** 交给CheckModel的账本条目(JSON)。 */
    private fun shownLedger(m: FakeModel) = (m.requests.single().single().parts.first() as Part.Text).text
        .let { kotlinx.serialization.json.Json.parseToJsonElement(it.substring(it.indexOf('{'))) }
        .let { (it as kotlinx.serialization.json.JsonObject)["ledger"] as kotlinx.serialization.json.JsonArray }
        .map { e -> (e as kotlinx.serialization.json.JsonObject).mapValues { (it.value as kotlinx.serialization.json.JsonPrimitive).content } }

    // 反例:A 页的 ¥299 Speak成 B 的价格。代码只核字面(¥299 确实读到过),属于谁由CheckModel判:
    // 它拿到两页各自的来处(URL", "Title", "第几步)和价格那一行,Notes词Speak清了这条规则
    @Test fun valueFromAnotherPageIsTheModelsCallWithProvenance() = runTest {
        val wrong = "华为手环 9 售价 ¥299。\n依据:「¥299」"
        assertEquals(true, Grounding.check(shopGoal, wrong, shop().forAnswer(shopGoal, wrong).map { it.text }).found)
        val m = FakeModel(reply(shopUnmet))
        val v = Verifier(m, null).verify(shopGoal, shopCriteria, wrong, Evidence(freshOf("WebTitle:华为手环 9\n售价 ¥399"), null, shop(), emptyList(), protected = false))
        assertEquals(Verdict.Fail, v.verdict)
        val shown = shownLedger(m)
        val a = shown.single { it["where"] == "https://shop.example.com/a" }
        assertEquals("Small米手环 9", a["title"]); assertEquals("2", a["step"]); assertTrue(a["text"]!!, "Small米手环 9\n售价 ¥299" in a["text"]!!)
        // 后来读的那一页(AnswerSpeak的那个东西)也在
        assertTrue(shown.toString(), shown.any { it["title"] == "华为手环 9" && "¥399" in it["text"]!! })
        assertTrue(Verifier.PROMPT, "Value要属于AnswerSpeak的那个东西" in Verifier.PROMPT && "where", "title" in Verifier.PROMPT && "同一页Up另一行" in Verifier.PROMPT)
        // 对的Answer:代码和Model都放过
        val right = "华为手环 9 售价 ¥399。\n依据:「¥399」"
        val ok = Verifier(FakeModel(reply(shopPass.replace("299", "399"))), null).verify(shopGoal, shopCriteria, right,
            Evidence(freshOf("WebTitle:华为手环 9\n售价 ¥399"), null, shop(), emptyList(), protected = false))
        assertEquals(Verdict.Pass, ok.verdict)
        assertTrue(Checks.grounded(right, shop().forAnswer(shopGoal, right).map { it.text }, 1, shopGoal))
    }

    // ---------- 必须看的条目 ----------

    // 后来读到的同一页可能和Answer矛盾:那一页Recent的一次一定交给Check器
    @Test fun latestReadOfTheAnswersPlaceIsAlwaysIncluded() {
        val l = EvidenceLedger().apply {
            add(2, ObsKind.Read, "https://shop.example.com/b", 1, "WebTitle:华为手环 9\n售价 ¥299")
            for (i in 3..20) add(i, ObsKind.Read, "https://news.example.com/$i", 2, filler(i))
            add(21, ObsKind.Read, "https://shop.example.com/b", 3, "WebTitle:华为手环 9\n售价 ¥399(已调价)")
            for (i in 22..24) add(i, ObsKind.Read, "https://news.example.com/$i", 4, filler(i))
        }
        val chosen = l.forAnswer(shopGoal, "华为手环 9 售价 ¥299\n依据:「¥299」")
        assertEquals(listOf(2, 21, 24), chosen.map { it.step })
    }

    // ---------- Input框回显按控件认 ----------

    @Test fun echoIsJudgedByTheFieldNotTheText() {
        val l = EvidenceLedger().apply {
            noteTyped("长江长度")
            // Input框有焦点:框里的字和以它开头的联Think行都不算
            add(3, ObsKind.Read, "com.example.search", 1, "长江长度\n长江长度是 6300 公里\n长江长度和黄河比", inputs = listOf("长江长度"), focused = "长江长度")
            // 结果页:框里的字不算,和Search词一样的结果Title照样算
            add(5, ObsKind.Read, "com.example.search", 2, "长江长度\n长江长度\n全长 6211 公里", inputs = listOf("长江长度"))
        }
        val texts = l.forAnswer("长江有多长", "长江长度 6211 公里").associate { it.step to it.text }
        assertFalse(texts.toString(), texts[3].orEmpty().contains("6300"))
        assertEquals("长江长度\n全长 6211 公里", texts[5])
        // 只有框里有的数,证不了
        assertFalse(Grounding.check("长江有多长", "长江长 6300 公里", l.forAnswer("长江有多长", "长江长 6300 公里").map { it.text }).found == true)
    }

    // ---------- 脱敏 ----------

    @Test fun codesNearCodeWordsAreMaskedInEitherDirection() {
        for (raw in listOf("CAPTCHA 4 8 2 9 1 3,5 分钟内有效", "482913 是您的Sign inCAPTCHA", "短信 code: 4829", "Your OTP is 7712-3390")) {
            val t = Redactor.evidence(raw)
            assertFalse(t, Regex("\\d(?:[ \\-]?\\d){3,}").containsMatchIn(t))
        }
        // 和这类词不沾边的数照常
        assertEquals("售价 ¥2026,库存 1288 件", Redactor.evidence("售价 ¥2026,库存 1288 件"))
    }

    // 接管时User自己填进Input框的字不进账;助手打的照常
    @Test fun fieldsFilledByTheUserDuringTakeoverAreNotKept() {
        val l = EvidenceLedger().apply {
            noteTyped("Beijing")
            noteTakeover()
            add(9, ObsKind.Read, "com.example.app", 1, "Phone号\n13800138000\nBeijing\nSigned in", inputs = listOf("13800138000", "Beijing"))
        }
        assertEquals("Phone号\nBeijing\nSigned in", l.all.single().text)
    }

    // ---------- 助手自己写的东西不作证 ----------

    @Test fun agentAuthoredOutputCannotVouch() {
        fun reply(step: Int, tool: String, args: String) = RunEvent.ModelReply(step.toLong(), step, " ", tool, args, null, null, null)
        fun result(step: Int, tool: String, json: String) = RunEvent.ToolResult(step.toLong(), step, tool, json, null, null)
        val events = listOf(
            reply(1, "run_command", " ""{"command":"echo 6300"}" ""), result(1, "run_command", " ""{"ok":true,"exitCode":0,"output":"6300\n"}" ""),
            reply(2, "write_file", " ""{"path":"out/a.txt","content":"黄河 5464 公里"}" ""),
            result(2, "write_file", " ""{"ok":true,"path":"/workspace/out/a.txt","bytesWritten":20,"size":20}" ""),
            reply(3, "read_file", " ""{"path":"out/a.txt"}" ""), result(3, "read_file", " ""{"ok":true,"path":"/workspace/out/a.txt","content":"黄河 5464 公里"}" ""),
        )
        val texts = RunFacts.ledger(events, RECORDED_TOOLS).all.joinToString("\n") { it.text }
        assertFalse(texts, "6300" in texts.replace("退出码 0", " ") || "5464" in texts)
        assertTrue(texts, "/workspace/out/a.txt" in texts)
    }

    // ---------- Value属于哪个东西(续):交给CheckModel的节选留着Name和Value的那几行 ----------

    // 原生 App 里同一个Package名先后两页:来处里有第几步,两页各自的Name和价格都在
    @Test fun nativeAppPagesAcrossStepsKeepTheirSteps() = runTest {
        val l = EvidenceLedger().apply {
            add(5, ObsKind.Read, "com.example.shop", 1, "Current App:com.example.shop\nSmall米手环 9\n售价 ¥299")
            add(7, ObsKind.Read, "com.example.shop", 2, "Current App:com.example.shop\n华为手环 9\n售价 ¥399")
        }
        val fresh = "Current App:com.example.shop\n华为手环 9\n售价 ¥399"
        val wrong = "华为手环 9 售价 ¥299。\n依据:「¥299」"
        val m = FakeModel(reply(shopUnmet))
        assertEquals(Verdict.Fail, Verifier(m, null).verify(shopGoal, shopCriteria, wrong, Evidence(freshOf(fresh), null, l, emptyList(), protected = false)).verdict)
        val shown = shownLedger(m)
        assertTrue(shown.toString(), shown.any { it["step"] == "5" && "Small米手环 9\n售价 ¥299" in it["text"]!! })
        assertTrue(shown.toString(), shown.any { it["step"] == "7" && "华为手环 9\n售价 ¥399" in it["text"]!! })
    }

    // 一屏Up两行", "按城市列的天气:长页面只给节选时,对Up的Value连同它前后的Name一起留Down
    @Test fun excerptKeepsTheRowAroundEachValue() {
        val rows = (1..300).joinToString("\n") { "None关的一行 $it" }
        val page = "Web正文\n$rows\nSmall米手环 9\n¥299\n华为手环 9\n¥399\n$rows"
        val e = obs(3, ObsKind.Read, "https://shop.example.com/list", page)
        val shown = Verifier.excerpts("Small米手环 9 和华为手环 9 各多少钱", "华为手环 9 ¥299\n依据:「¥299」", listOf(e), 2_000).single().text
        assertTrue(shown, shown.length < 2_000 && "Small米手环 9\n¥299\n华为手环 9" in shown && "[省略" in shown)
        val cities = "Tomorrow\nBeijing Small雨 12℃/9℃\nUp海 阴 23℃/17℃\n广州 多Cloud 30℃/20℃\n" + rows
        val c = Verifier.excerpts("Beijing", "Up海", "广州Tomorrow的Maximum气温", "Beijing:Maximum 23℃\n依据:城市列表", listOf(e.copy(text = cities)), 2_000).single().text
        assertTrue(c, "Beijing Small雨 12℃/9℃\nUp海 阴 23℃/17℃" in c)
        // 每城一页时,页面自己的Title交给CheckModel
        val l = EvidenceLedger().apply {
            add(2, ObsKind.Read, "https://weather.example.com/bj", 1, "25日(Tomorrow) Small雨 12℃/9℃", title = "Beijing天气预报")
            add(4, ObsKind.Read, "https://weather.example.com/sh", 2, "25日(Tomorrow) 阴 23℃/17℃", title = "Up海天气预报")
        }
        val chosen = l.forAnswer("Beijing", "Up海Tomorrow的Maximum气温", "Beijing:Maximum 23℃\nUp海:Maximum 12℃\n依据:各城市预报页")
        assertEquals(listOf("Beijing天气预报", "Up海天气预报"), chosen.map { it.title })
    }

    // 一条也不丢:含有Answer事实的条目很多", "很长时,每条缩短,但每条都在,对Up的行都在
    @Test fun excerptsNeverDropAnEntryWithAClaim() {
        val entries = (1..20).map { i -> obs(i, ObsKind.Read, "https://x.example.com/$i", "字".repeat(3_000) + "\n价格 ${1000 + i} 元\n" + "字".repeat(3_000)) }
        val answer = (1..20).joinToString(",") { "${1000 + it} 元" }
        val shown = Verifier.excerpts(" ", answer, entries, EvidenceLedger.EXCERPT_CHARS)
        assertEquals(20, shown.size)
        assertTrue(shown.sumOf { it.text.length } <= 20 * EvidenceLedger.MIN_EXCERPT + 20 * 40)
        for (i in 1..20) assertTrue(shown[i - 1].text, "价格 ${1000 + i} 元" in shown[i - 1].text)
    }

    // 不认识的单位各算一种:¥5 + $3 = 8 不算数
    @Test fun unknownUnitsAreTheirOwnDimension() {
        val a = "一共 8:¥5 + $3 = 8\n依据:「¥5」「$3」"
        assertFalse(Grounding.check(" ", a, listOf("门票 ¥5", "饮料 $3")).found == true)
        assertTrue(Grounding.check(" ", "一共 ¥8:¥5 + ¥3 = ¥8\n依据:「门票 ¥5」「饮料 ¥3」", listOf("门票 ¥5", "饮料 ¥3")).found == true)
    }

    // 码的遮挡不碰带单位", "年份", "货币的数
    @Test fun codeMaskingSparesQuantities() {
        assertEquals("短信:2026 年 10 月账单 ¥1288,共 3000 元", Redactor.evidence("短信:2026 年 10 月账单 ¥1288,共 3000 元"))
        assertFalse(Redactor.evidence("短信CAPTCHA 7712").contains("7712"))
    }
}
