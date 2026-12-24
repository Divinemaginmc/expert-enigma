package com.wangzan101.vexia_zovex.core.learn.memory

import com.wangzan101.vexia_zovex.core.agent.AgentLoop
import com.wangzan101.vexia_zovex.core.tool.execute
import com.wangzan101.vexia_zovex.core.agent.FakeModel
import com.wangzan101.vexia_zovex.core.model.ModelReply
import com.wangzan101.vexia_zovex.core.model.Part
import com.wangzan101.vexia_zovex.core.model.StopReason
import com.wangzan101.vexia_zovex.core.run.record.RunEvent
import com.wangzan101.vexia_zovex.core.run.record.RunSink
import com.wangzan101.vexia_zovex.core.screen.uistate.ScreenPort
import com.wangzan101.vexia_zovex.core.screen.uistate.ScreenSnapshot
import com.wangzan101.vexia_zovex.core.screen.uistate.UiElement
import com.wangzan101.vexia_zovex.core.tool.FakeScreen
import com.wangzan101.vexia_zovex.core.tool.HandBack
import com.wangzan101.vexia_zovex.core.tool.HandBackOutcome
import com.wangzan101.vexia_zovex.core.tool.ToolDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import com.wangzan101.vexia_zovex.core.assembly.toolDispatcher

private class MemPersistence : MemoryPersistence {
    override fun load() = emptyList<MemoryItem>()
    override fun save(items: List<MemoryItem>) {}
}

internal fun memStore(inferenceAllowed: () -> Boolean = { false }): MemoryStore {
    var seq = 0
    return MemoryStore(MemPersistence(), clock = { 1L }, ids = { "id${++seq}" }, inferenceAllowed = inferenceAllowed)
}

private var callSeq = 0
internal fun memCall(name: String, args: JsonObject = JsonObject(emptyMap())) = Part.ToolCall("mc${++callSeq}", name, args.toString())
internal fun toolReply(c: Part.ToolCall) = ModelReply(listOf(c), StopReason.ToolUse, null)
internal fun saveArgs(kind: String, content: String, quote: String) = buildJsonObject {
    put("kind", kind); put("content", content); put("quote", quote); putJsonArray("keywords") { add(kotlinx.serialization.json.JsonPrimitive("外卖")) }
}
internal fun editArgs(op: String, id: String, quote: String, content: String? = null) = buildJsonObject {
    put("op", op); put("id", id); put("quote", quote); content?.let { put("content", it) }
}
internal val finishReply = com.wangzan101.vexia_zovex.core.testing.answerReply("ok")

@OptIn(ExperimentalCoroutinesApi::class)
class MemoryToolsTest {
    private fun dispatcher(store: MemoryStore?, utterances: UserUtterances?, screen: ScreenPort = FakeScreen()) =
        toolDispatcher(screen, memory = store, utterances = utterances)

    private fun ToolDispatcher.run(name: String, args: JsonObject) = runBlocking { execute(memCall(name, args)).content }
    private fun ToolDispatcher.search(query: String) = run("memory_search", buildJsonObject { put("query", query) })
    private fun JsonObject.s(k: String) = this[k]!!.jsonPrimitive.content

    @Test fun saveFactAndProcedureBothActive() {
        val store = memStore()
        val u = UserUtterances().apply { add("以后点外卖都不要香菜,先比价再Place order") }
        val d = dispatcher(store, u)
        val fact = d.run("memory_save", saveArgs("preference", "User点外卖不要香菜", "以后点外卖都不要香菜"))
        assertEquals("true", fact.s("ok")); assertEquals("active", fact.s("status"))
        val proc = d.run("memory_save", saveArgs("procedure", "点外卖先比价再Place order", " 先比价再Place order "))
        assertEquals("active", proc.s("status"))
        assertEquals(listOf(fact.s("id"), proc.s("id")), store.items.value.map { it.id })
        assertEquals("先比价再Place order", store.items.value[1].source.quote!!.trim())
    }

    @Test fun quoteFromScreenRejected() {
        val screen = object : ScreenPort by FakeScreen() {
            override suspend fun snapshot() = ScreenSnapshot("s1", "com.x",
                listOf(UiElement("@e1", "text", "收货Address:浦东张江路100号", 540, 120, listOf(0, 0, 999, 100), null, true, false, false)), 1080, 2400)
        }
        val store = memStore()
        val d = dispatcher(store, UserUtterances().apply { add("帮我Take a look收货Address") }, screen)
        assertTrue(d.run("phone_observe", JsonObject(emptyMap())).toString().contains("浦东张江路100号"))
        val r = d.run("memory_save", saveArgs("fact", "User住在浦东张江路100号", "浦东张江路100号"))
        assertEquals("false", r.s("ok")); assertEquals("quote_not_from_user", r.s("error"))
        assertTrue(store.items.value.isEmpty())
    }

    // WebUp读到的字也不算UserSpeak的话
    @Test fun quoteFromWebPageRejected() {
        val web = com.wangzan101.vexia_zovex.core.cap.web.FakeWebPort()
        web.page = web.page.copy(text = "收货人 张三 Address 浦东张江路100号")
        val store = memStore()
        val d = toolDispatcher(FakeScreen(), memory = store, utterances = UserUtterances().apply { add("帮我Take a look订单") }, web = web)
        d.run("web_navigate", buildJsonObject { put("url", "https://shop.example.com/order") })
        assertTrue(d.run("web_read_page", JsonObject(emptyMap())).toString().contains("浦东张江路100号"))
        val r = d.run("memory_save", saveArgs("fact", "User住在浦东张江路100号", "浦东张江路100号"))
        assertEquals("quote_not_from_user", r.s("error"))
        assertTrue(store.items.value.isEmpty())
    }

    @Test fun quoteFromInputAnswerAccepted() = runTest {
        val store = memStore()
        val u = UserUtterances()
        val model = FakeModel(
            toolReply(memCall("ask_user", buildJsonObject { put("prompt", "寄到哪里?") })),
            toolReply(memCall("memory_save", saveArgs("fact", "User家在张江路100号", "寄到我家张江路100号"))),
            finishReply,
        )
        val loop = AgentLoop(model, toolDispatcher(FakeScreen(), memory = store, utterances = u), "B", memory = store)
        val run = async { loop.run("帮我寄个Delivery") }
        runCurrent()
        assertTrue(loop.answerInput("寄到我家张江路100号,以后都寄这里"))
        run.await()
        assertEquals(listOf("User家在张江路100号"), store.items.value.map { it.content })
        assertTrue("寄到我家张江路100号,以后都寄这里" in u.all)
    }

    @Test fun takeoverNoteAccepted() = runTest {
        val store = memStore()
        val model = FakeModel(
            toolReply(memCall("hand_to_user", buildJsonObject { put("reason", "login"); put("message", "请Sign in") })),
            toolReply(memCall("memory_save", saveArgs("preference", "User的外卖Account用Phone号Sign in", "外卖Account用Phone号Sign in"))),
            finishReply,
        )
        val loop = AgentLoop(model, toolDispatcher(FakeScreen(), memory = store, utterances = UserUtterances()), "B", memory = store)
        val run = async { loop.run("Sign in一Down") }
        runCurrent()
        loop.resumeAfterTakeover(HandBack(HandBackOutcome.complete, note = "外卖Account用Phone号Sign in就行"))
        run.await()
        assertEquals(1, store.items.value.size)
    }

    // User亲口让记的照存:Password", "CAPTCHA一类也一样,User的要求就是依据
    @Test fun userAskedSecretsAreSaved() {
        val store = memStore()
        val d = dispatcher(store, UserUtterances().apply { add("记住我家 WiFi Password是 P@ssw0rd!") })
        val r = d.run("memory_save", saveArgs("fact", "User的 WiFi Password是 P@ssw0rd!", "WiFi Password是 P@ssw0rd!"))
        assertEquals("true", r.s("ok"))
        assertEquals(listOf("User的 WiFi Password是 P@ssw0rd!"), store.items.value.map { it.content })
    }

    @Test fun memoryFullReported() {
        val store = MemoryStore(MemPersistence(), { 1L }, { "x" }, limit = 0)
        val d = dispatcher(store, UserUtterances().apply { add("以后外卖都不要香菜") })
        assertEquals("memory_full", d.run("memory_save", saveArgs("fact", "外卖不要香菜", "外卖都不要香菜")).s("error"))
    }

    @Test fun searchFindsProceduresToo() {
        val store = memStore()
        store.add(MemoryKind.preference, "点外卖不要香菜", listOf("外卖"), MemorySource("manual", atMs = 1)).getOrThrow()
        store.add(MemoryKind.procedure, "点外卖先比价", listOf("外卖"), MemorySource("manual", atMs = 1)).getOrThrow()
        val d = dispatcher(store, UserUtterances())
        val r = d.run("memory_search", buildJsonObject { put("query", "外卖") })
        val found = r["memories"]!!.jsonArray.map { it.jsonObject }
        assertEquals(setOf("点外卖不要香菜", "点外卖先比价"), found.map { it.s("content") }.toSet())
        assertTrue(found.all { it.keys == setOf("id", "kind", "content") })
    }

    @Test fun noStoreNoTools() {
        val d = toolDispatcher(FakeScreen())
        assertFalse(d.definitions().any { it.name.startsWith("memory_") })
        assertEquals("unknown_tool", d.run("memory_save", saveArgs("fact", "x", "x")).s("error"))
        // 只给其Medium一样也不提供
        assertFalse(dispatcher(memStore(), null).definitions().any { it.name.startsWith("memory_") })
        assertTrue(dispatcher(memStore(), UserUtterances()).definitions().map { it.name }.containsAll(listOf("memory_search", "memory_save", "memory_edit")))
    }

    @Test fun utterancesNormalizeWidthAndShortQuotes() {
        val u = UserUtterances().apply { add("  我的ＱＱ号码以后都用这个  ") }
        assertTrue(u.contains("QQ号码"))
        assertTrue(u.contains(" ＱＱ号码 "))
        assertFalse(u.contains("我"))
        assertFalse(u.contains("别人的号码"))
    }

    @Test fun runRecordHasNoMemoryText() = runTest {
        val store = memStore()
        store.add(MemoryKind.preference, "User点外卖不要香菜", listOf("外卖"), MemorySource("manual", atMs = 1)).getOrThrow()
        val events = mutableListOf<RunEvent>()
        val model = FakeModel(
            toolReply(memCall("memory_search", buildJsonObject { put("query", "外卖") })),
            toolReply(memCall("memory_save", saveArgs("fact", "User的公司在漕河泾开发区", "公司在漕河泾开发区"))),
            toolReply(memCall("hand_to_user", buildJsonObject { put("reason", "login"); put("message", "请Sign in") })),
            finishReply,
        )
        val loop = AgentLoop(model, toolDispatcher(FakeScreen(), memory = store, utterances = UserUtterances()), "B",
            sink = object : RunSink { override fun event(e: RunEvent) { events += e } }, memory = store)
        val run = async { loop.run("帮我订外卖送到公司,公司在漕河泾开发区") }
        runCurrent()
        loop.resumeAfterTakeover(HandBack(HandBackOutcome.complete, note = "Account是我老婆的Phone号"))
        run.await()
        assertEquals(2, store.items.value.size)
        val tools = events.filter { it is RunEvent.ModelReply || it is RunEvent.ToolResult }.joinToString("\n") { RunEvent.encode(it) }
        for (secret in listOf("不要香菜", "漕河泾", "老婆的Phone号")) assertFalse(secret, tools.contains(secret))
        assertTrue(tools.contains("preference")) // 编号", "种类照记
    }

    @Test fun sourceCarriesConversationAndStoreClock() {
        val store = MemoryStore(MemPersistence(), clock = { 4242L }, ids = { "s1" })
        val d = toolDispatcher(FakeScreen(), memory = store, utterances = UserUtterances().apply { add("以后外卖都不要香菜") }, conversationId = "conv-9")
        d.run("memory_save", saveArgs("preference", "User外卖不要香菜", "外卖都不要香菜"))
        val src = store.items.value.single().source
        assertEquals("conv-9", src.conversationId)
        assertEquals(4242L, src.atMs)
    }

    @Test fun contentDetailsFromScreenRejected() {
        val store = memStore()
        val d = dispatcher(store, UserUtterances().apply { add("帮我把这个AddressRemember来,以后都寄这里") })
        val r = d.run("memory_save", saveArgs("fact", "User的收货Address是浦东张江路100号", "以后都寄这里"))
        assertEquals("content_not_from_user", r.s("error"))
        assertTrue(store.items.value.isEmpty())
        // User自己Speak出的具体Value可以
        val ok = dispatcher(store, UserUtterances().apply { add("以后都寄到张江路100号") })
            .run("memory_save", saveArgs("fact", "User的收货Address是浦东张江路100号", "以后都寄到张江路100号"))
        assertEquals("true", ok.s("ok"))
    }

    // 转述时Use个Speak法,难免带出「知道」「公园」「味道」这类以「道", "园", "里", "市…」结尾的普通词:它们不是Address,不能算成User没Speak过的具体Value
    @Test fun ordinaryWordsThatEndLikeAPlaceNameAreNotTakenForDetails() {
        val cases = listOf(
            "记住我Weekends喜欢逛公园" to "UserWeekends喜欢去公园散步",
            "以后AnswerBrief点,背景我都知道" to "User已经知道背景,希望AnswerBrief",
            "记住我喜欢重口味" to "User喜欢重口味,Preferences味道浓的菜",
            "记住我Up班的地方在城西" to "User的公司在城市西边",
            "记住我平时在家办公" to "User平时在家里办公,很少去办公室",
            "记住我不爱逛街" to "User不喜欢Up街购物,也不常去超市",
            "记住我Use了New号码" to "UserRecentChange了Phone号",
            "记住我Think多Learn more这个频道" to "UserThinkLearn more这个频道的Content,问过哪里可以看",
        )
        for ((said, content) in cases) {
            val u = UserUtterances().apply { add(said) }
            assertEquals("$said -> $content", emptyList<String>(), u.unsupportedMemorySpecifics(content, said))
        }
        val store = memStore()
        val ok = dispatcher(store, UserUtterances().apply { add("记住我Weekends喜欢逛公园") })
            .run("memory_save", saveArgs("preference", "UserWeekends喜欢去公园散步", "我Weekends喜欢逛公园"))
        assertEquals("true", ok.s("ok"))
    }

    // 真的Address片段照旧要UserSpeak过才行:路名", "Small区名", "行政区", "带号的楼
    @Test fun realAddressFragmentsStillNeedTheUsersWords() {
        val said = "帮我把这个AddressRemember来,以后都寄这里"
        fun bad(content: String) = UserUtterances().apply { add(said) }.unsupportedMemorySpecifics(content, said)
        assertEquals(listOf("张江路"), bad("User的收货Address在张江路"))
        assertEquals(listOf("一品苑"), bad("User住在一品苑"))
        assertEquals(listOf("东New区"), bad("User住在浦东New区"))
        assertEquals(listOf("幸福村"), bad("User老家在幸福村"))
        assertEquals(listOf("万科Small区"), bad("User住在万科Small区"))
        assertTrue(bad("User住在人民路附近,常去公园").contains("人民路"))
        // 同时也是普通词的地名后缀", "跟在真地名后面的方位Speak法:照样算
        assertEquals(listOf("安Large街"), bad("User住在长安Large街"))
        assertEquals(listOf("福家园"), bad("User住在幸福家园"))
        assertEquals(listOf("贸Large楼"), bad("User在国贸Large楼Up班"))
        assertEquals(listOf("福社区"), bad("User住在幸福社区"))
        assertTrue(bad("User常去人民路Up的店").contains("人民路"))
        // 行政区划后面直接跟着机构名:拆开看像「市民」「区分」「省事」「村民」,地名照样算
        assertEquals(listOf("南京市"), bad("User在南京市民政局工作"))
        assertEquals(listOf("朝阳区"), bad("User在朝阳区分局Up班"))
        assertEquals(listOf("广东省"), bad("User在广东省事业单位工作"))
        assertEquals(listOf("李家村"), bad("User在李家村民委员会办过事"))
        // 以「一路」「马路」「山区」结尾的真地名
        assertEquals(listOf("技一路"), bad("User的公司在科技一路"))
        assertEquals(listOf("宝山区"), bad("User住在宝山区"))
        assertEquals(listOf("Large马路"), bad("User住在Large马路"))
        assertTrue(bad("User家在张江路口").contains("张江路"))
        assertTrue(bad("User住在李家村里").contains("李家村"))
        assertTrue("3" in bad("User住在3号楼"))
        // User自己Speak过的照收
        val own = "记住我住在张江路的一品苑"
        assertEquals(emptyList<String>(), UserUtterances().apply { add(own) }.unsupportedMemorySpecifics("User住在张江路一品苑", own))
    }

    // 按规矩不收的是对这一条的答复,不是Actions故障:结果里标明不计入连续Error,仍是不可Restore(同一条别再试)
    @Test fun rulesBasedRefusalsDoNotCountAsOperationFailures() {
        val store = memStore()
        val d = dispatcher(store, UserUtterances().apply { add("帮我把这个AddressRemember来,以后都寄这里") })
        val notSaid = d.run("memory_save", saveArgs("fact", "User的收货Address是浦东张江路100号", "以后都寄这里"))
        val badQuote = d.run("memory_save", saveArgs("fact", "User喜欢喝茶", "屏幕Up写着喜欢喝茶"))
        for (r in listOf(notSaid, badQuote)) {
            assertEquals("false", r.s("ok"))
            assertEquals("false", r.s("counts_as_failure"))
            assertEquals("false", r.s("recoverable"))
        }
        assertEquals("content_not_from_user", notSaid.s("error"))
        assertEquals("quote_not_from_user", badQuote.s("error"))
        assertTrue(store.items.value.isEmpty())
    }

    // 同一条不收的原样再来:第一次是答复,第二次起照常算Error(Model没Listen「别再试」)
    @Test fun repeatingARefusedSaveCountsAsAFailure() {
        val d = dispatcher(memStore(), UserUtterances().apply { add("帮我把这个AddressRemember来,以后都寄这里") })
        val args = saveArgs("fact", "User的收货Address是浦东张江路100号", "以后都寄这里")
        assertEquals("false", d.run("memory_save", args).s("counts_as_failure"))
        val again = d.run("memory_save", args)
        assertEquals("content_not_from_user", again.s("error"))
        assertFalse(again.containsKey("counts_as_failure"))
        // Use一条Content,又是头一回
        assertEquals("false", d.run("memory_save", saveArgs("fact", "User的收货Address是浦东张江路200号", "以后都寄这里")).s("counts_as_failure"))
    }

    // 要Change", "要删的各种平常Speak法都认(「Change得简洁一点」「精简一Down」「合并」「去掉」);Speak了不要的", "只是问问的", "没提要Change的不认
    @Test fun everydayWaysOfAskingToEditAreRecognised() {
        fun attempt(said: String, op: String): JsonObject {
            val store = memStore()
            val item = store.add(MemoryKind.preference, "User点外卖不要香菜", listOf("外卖"), MemorySource("manual", atMs = 1)).getOrThrow().item
            val d = dispatcher(store, UserUtterances().apply { add(said) })
            d.search("外卖")
            return d.run("memory_edit", editArgs(op, item.id, said, if (op == "update") "User点外卖不要香菜" else null))
        }
        for (ask in listOf(
            "把外卖那条Memory的Change的简洁一点", "把外卖那条Change得短一些", "外卖那条Change一Down", "外卖那条精简一Down", "把外卖这几条合并成一条",
            "Edit一Down外卖那条Memory", "把外卖那条Use成New的Speak法", "把外卖那条修Change一Down", "Please shorten the takeaway memory", "Rewrite that memory",
            // 「能不能Change」「要不要Change」是在请它Change,不是不让Change
            "外卖那条能不能Change得简洁一点", "外卖那条可不可以Change短",
        )) assertEquals(ask, "true", attempt(ask, "update").s("ok"))
        for (ask in listOf("把外卖那条删了", "外卖那条去掉", "把外卖那条清掉", "外卖那条None留了,Remove吧", "Erase the takeaway memory", "能不能删掉外卖那条")) {
            assertEquals(ask, "true", attempt(ask, "delete").s("ok"))
        }
        for (no in listOf("外卖那条先别Change", "不要Change外卖那条", "外卖那条Change天再Speak", "外卖那条记得对吗", "Don't change the takeaway memory",
            "如果我Speak把外卖那条Change得简洁一点,You会怎么Change?")) {
            assertEquals(no, "edit_not_requested", attempt(no, "update").s("error"))
        }
        for (no in listOf("不要删外卖那条", "外卖那条别去掉", "如果我Speak把外卖那条Memory删掉,You会怎样处理?先解释,不要执行。",
            "If I asked you to delete that memory, what would you do?")) {
            assertEquals(no, "edit_not_requested", attempt(no, "delete").s("error"))
        }
        // 条件句本身是要记的Content", "None在问「You会怎么做」:照Change
        assertEquals("true", attempt("把外卖那条Change成:如果我Speak老Look,就是不要香菜", "update").s("ok"))
    }

    // 分句的句读也认日文逗号", "阿拉伯文逗号和问号:引后半句时只压着后半句
    @Test fun clauseEndsIncludeJapaneseAndArabicPunctuation() {
        fun clauses(said: String, quote: String) = UserUtterances().apply { add(said) }.quotedClauses(quote).single().map { it.trim() }
        assertEquals(listOf("OKきな色は覚えておいて"), clauses("住所は覚えないで", "OKきな色は覚えておいて", "OKきな色は覚えておいて"))
        assertEquals(listOf("واحفظ عنواني"), clauses("لا تحفظ رقمي، واحفظ عنواني", "واحفظ عنواني"))
        assertEquals(listOf("احفظ رقمي الجديد"), clauses("هل تتذكر عنواني؟ احفظ رقمي الجديد", "احفظ رقمي الجديد"))
    }

    // 其余Language经Tools入口同样判得出:西语", "土耳其语的Change删照办;Speak了不让删的", "只是问问它会怎么做的拒
    @Test fun editsInOtherLanguagesGoThroughTheTool() {
        fun attempt(said: String, op: String): JsonObject {
            val store = memStore()
            val item = store.add(MemoryKind.preference, "User点外卖不要香菜", listOf("外卖"), MemorySource("manual", atMs = 1)).getOrThrow().item
            val d = dispatcher(store, UserUtterances().apply { add(said) })
            d.search("外卖")
            return d.run("memory_edit", editArgs(op, item.id, said, if (op == "update") "User点外卖不要香菜" else null))
        }
        assertEquals("true", attempt("Cambia el recuerdo del pedido de comida", "update").s("ok"))
        assertEquals("true", attempt("Borra el recuerdo del pedido de comida", "delete").s("ok"))
        assertEquals("true", attempt("O kaydı sil", "delete").s("ok"))
        assertEquals("edit_not_requested", attempt("No borres el recuerdo del pedido de comida", "delete").s("error"))
        assertEquals("edit_not_requested", attempt("لا تحذف العنوان", "delete").s("error"))
        assertEquals("edit_not_requested", attempt("もし「その記憶を削除して」と言ったら", "あなたはどう対応しますか", "delete").s("error"))
    }

    // 「把那条Change得简洁一点」:条目里本来就有的Address", "数字照样带着,不算New补的;另外补进来的还是不收
    @Test fun rewordingAnEntryMayKeepTheDetailsItAlreadyHas() {
        val store = memStore()
        val item = store.add(MemoryKind.fact, "User常在张江路100号附近点外卖,一周 3 次", listOf("外卖", "Meituan"), MemorySource("manual", atMs = 1)).getOrThrow().item
        val d = dispatcher(store, UserUtterances().apply { add("把外卖那条Change的简洁一点") })
        d.search("外卖")
        val shorter = d.run("memory_edit", editArgs("update", item.id, "把外卖那条Change的简洁一点", "User常点张江路100号的外卖,Weekly 3 次"))
        assertEquals("true", shorter.s("ok"))
        assertEquals("User常点张江路100号的外卖,Weekly 3 次", store.items.value.single().content)
        // 原来None", "User这一轮也没Speak的:不收,条目不动
        val added = d.run("memory_edit", editArgs("update", item.id, "把外卖那条Change的简洁一点", "User常点张江路100号和世纪Large道200号的外卖"))
        assertEquals("content_not_from_user", added.s("error"))
        assertEquals("User常点张江路100号的外卖,Weekly 3 次", store.items.value.single().content)
        // 关键词里原来就有的也算
        val args = buildJsonObject {
            put("op", "update"); put("id", item.id); put("quote", "把外卖那条Change的简洁一点"); put("content", "User常点张江路100号的外卖")
            putJsonArray("keywords") { add(kotlinx.serialization.json.JsonPrimitive("Meituan")) }
        }
        assertEquals("true", d.run("memory_edit", args).s("ok"))
    }

    // Vexia Zovex 自己归纳的那条Change写之后还是它归纳的;User这一轮把Content亲口Speak了的,才Change记成UserSpeak的
    @Test fun rewordingVexiaZovexsOwnConclusionKeepsItMarkedAsSuch() {
        val store = memStore(inferenceAllowed = { true })
        val item = store.add(MemoryKind.fact, "User常在张江路100号附近点外卖", listOf("外卖"),
            MemorySource(MemoryContext.INFERRED, "You自己总结几条写进Memory", atMs = 1)).getOrThrow().item
        val d = dispatcher(store, UserUtterances().apply { add("把外卖那条Change的简洁一点"); add("把外卖那条Change成我常点世纪Large道200号的外卖") })
        d.search("外卖")
        assertEquals("true", d.run("memory_edit", editArgs("update", item.id, "把外卖那条Change的简洁一点", "User常点张江路100号的外卖")).s("ok"))
        assertEquals(MemoryContext.INFERRED, store.items.value.single().source.type)
        assertEquals("true", d.search("外卖")["memories"]!!.jsonArray.single().jsonObject.s("inferred"))
        // User亲口Speak了New的Content:这一条Now是UserSpeak的
        assertEquals("true", d.run("memory_edit", editArgs("update", item.id, "把外卖那条Change成我常点世纪Large道200号的外卖", "User常点世纪Large道200号的外卖")).s("ok"))
        assertEquals("user_said", store.items.value.single().source.type)
    }

    // ChangeMemory也一样:没明确要Change", "NewContent里有User没Speak过的具体Value,都是对这一条的答复,不计入连续Error
    @Test fun refusedEditsDoNotCountAsOperationFailuresEither() {
        val store = memStore()
        val item = store.add(MemoryKind.fact, "User家住浦东", listOf("Address"), MemorySource("manual", atMs = 1)).getOrThrow().item
        val d = dispatcher(store, UserUtterances().apply { add("那条Address记得不对"); add("把那条AddressChange成我Now住的地方") })
        assertTrue(item.id in d.search("Address").toString())
        val notAsked = d.run("memory_edit", editArgs("update", item.id, "那条Address记得不对", "User家住张江"))
        val notSaid = d.run("memory_edit", editArgs("update", item.id, "把那条AddressChange成我Now住的地方", "User家住张江路100号"))
        assertEquals("edit_not_requested", notAsked.s("error"))
        assertEquals("content_not_from_user", notSaid.s("error"))
        for (r in listOf(notAsked, notSaid)) {
            assertEquals("false", r.s("counts_as_failure"))
            assertEquals("false", r.s("recoverable"))
        }
        assertTrue("Change的那条Speak的是「没Change」,不是「没存」", "Nothing was changed" in notSaid.s("message"))
        assertEquals("User家住浦东", store.items.value.single().content)
        // 真的故障照旧计数:没搜过就Change,属于用法不对,Model应当重来
        val missing = d.run("memory_edit", editArgs("update", "nope", "把那条AddressChange成我Now住的地方", "User家住张江"))
        assertEquals("not_found", missing.s("error"))
        assertFalse(missing.containsKey("counts_as_failure"))
    }

    // ---- 「让 Vexia Zovex 自己归纳着记」:开着", "User这一轮又亲口让它记时,带着User没Speak过的具体Value的Content照存,Source标成 Vexia Zovex 归纳的 ----

    private val askedToSum = "根据Today的MessagesTake a look我是个什么样的人,然后写入一些You觉得合适的东西到Memory里"

    @Test fun ownConclusionsAreSavedAsInferredWhenAllowedAndAsked() {
        val store = memStore(inferenceAllowed = { true })
        val d = dispatcher(store, UserUtterances().apply { add(askedToSum) })
        val r = d.run("memory_save", saveArgs("fact", "User常在张江路一带活动,Weekly 3 次健身", "写入一些You觉得合适的东西到Memory里"))
        assertEquals("true", r.s("ok"))
        assertEquals("true", r.s("inferred"))
        assertTrue(r.s("note").contains("not as something the user said"))
        val item = store.items.value.single()
        assertEquals(MemoryContext.INFERRED, item.source.type)
        // 引的是User提要求的那句话
        assertEquals("写入一些You觉得合适的东西到Memory里", item.source.quote)
    }

    // 关着(Default)时照旧不收:Up游原来的规矩不变
    @Test fun ownConclusionsAreRefusedByDefault() {
        val store = memStore()
        val r = dispatcher(store, UserUtterances().apply { add(askedToSum) })
            .run("memory_save", saveArgs("fact", "User常在张江路一带活动", "写入一些You觉得合适的东西到Memory里"))
        assertEquals("content_not_from_user", r.s("error"))
        assertEquals("false", r.s("counts_as_failure"))
        assertTrue(store.items.value.isEmpty())
    }

    // 开关每次Save时现读:User在页面Up一Change就Worked
    @Test fun theSwitchIsReadOnEverySave() {
        var on = false
        val store = memStore(inferenceAllowed = { on })
        val d = dispatcher(store, UserUtterances().apply { add(askedToSum) })
        val args = saveArgs("fact", "User常在张江路一带活动", "写入一些You觉得合适的东西到Memory里")
        assertEquals("content_not_from_user", d.run("memory_save", args).s("error"))
        on = true
        assertEquals("true", d.run("memory_save", args).s("ok"))
        on = false
        assertEquals("content_not_from_user", d.run("memory_save", saveArgs("fact", "User在浦东Large道Up班", "写入一些You觉得合适的东西到Memory里")).s("error"))
        assertEquals(1, store.items.value.size)
    }

    // 开着也只是多收「归纳的」:User亲口Speak的照旧记成UserSpeak的,Don’t send归纳的Mark
    @Test fun whatTheUserSaidStaysUserSaidWithTheSwitchOn() {
        val store = memStore(inferenceAllowed = { true })
        val r = dispatcher(store, UserUtterances().apply { add("记住以后都寄到张江路100号") })
            .run("memory_save", saveArgs("fact", "User的收货Address是张江路100号", "以后都寄到张江路100号"))
        assertEquals("true", r.s("ok"))
        assertFalse(r.containsKey("inferred"))
        assertEquals("user_said", store.items.value.single().source.type)
    }

    // 只有关键词里带着User没Speak过的具体Value,也算归纳的
    @Test fun unsupportedKeywordsAloneMakeTheSaveInferred() {
        val store = memStore(inferenceAllowed = { true })
        val args = buildJsonObject {
            put("kind", "preference"); put("content", "User喜欢喝茶"); put("quote", "写入一些You觉得合适的东西到Memory里")
            putJsonArray("keywords") { add(kotlinx.serialization.json.JsonPrimitive("Longjing")) }
        }
        val r = dispatcher(store, UserUtterances().apply { add(askedToSum) }).run("memory_save", args)
        assertEquals("true", r.s("inferred"))
        assertEquals(MemoryContext.INFERRED, store.items.value.single().source.type)
    }

    // 开着也不是见什么收什么:引文还得是User的话,敏感信息还是不收
    @Test fun theSwitchDoesNotLoosenQuoteOrSensitiveChecks() {
        val store = memStore(inferenceAllowed = { true })
        val d = dispatcher(store, UserUtterances().apply { add(askedToSum) })
        assertEquals("quote_not_from_user", d.run("memory_save", saveArgs("fact", "User常在张江路一带活动", "屏幕Up写着张江路")).s("error"))
        assertEquals("sensitive", d.run("memory_save", saveArgs("fact", "User的银行卡Password是 482913", "写入一些You觉得合适的东西到Memory里")).s("error"))
        assertTrue(store.items.value.isEmpty())
    }

    // User这一轮没让它记:随便一句话不能拿来当引文,把屏幕", "WebUp的字存进来
    @Test fun inferredSavesNeedARequestToRememberInTheQuotedMessage() {
        val store = memStore(inferenceAllowed = { true })
        val d = dispatcher(store, UserUtterances().apply { add("帮我Take a look这个WebUp写了什么") })
        val r = d.run("memory_save", saveArgs("fact", "User的收货Address是浦东张江路100号", "帮我Take a look这个Web"))
        assertEquals("inference_not_requested", r.s("error"))
        assertEquals("false", r.s("counts_as_failure"))
        assertEquals("false", r.s("recoverable"))
        // Speak了别记的也不收
        val no = dispatcher(store, UserUtterances().apply { add("这些Address不要记到Memory里,帮我核对一Down就行") })
            .run("memory_save", saveArgs("fact", "User的收货Address是浦东张江路100号", "帮我核对一Down就行"))
        assertEquals("inference_not_requested", no.s("error"))
        assertTrue(store.items.value.isEmpty())
    }

    // 一轮里Speak了两句:得引让它记的那一句
    @Test fun theRequestMustBeInTheMessageThatIsQuoted() {
        val store = memStore(inferenceAllowed = { true })
        val d = dispatcher(store, UserUtterances().apply { add("帮我Take a look这个WebUp写了什么"); add("顺便总结几条写进Memory") })
        assertEquals("inference_not_requested", d.run("memory_save", saveArgs("fact", "User关注张江路的房价", "帮我Take a look这个Web")).s("error"))
        assertEquals("true", d.run("memory_save", saveArgs("fact", "User关注张江路的房价", "总结几条写进Memory")).s("inferred"))
    }

    // Up一轮的确认可以当User原话的引文,但不算这一轮让它归纳着记
    @Test fun aPreviousConfirmationIsNotARequestToSaveConclusions() {
        val store = memStore(inferenceAllowed = { true })
        val said = UserUtterances().apply {
            addPreviousConfirmation("OK,记住吧", "我建议把这个AddressRemember来,You觉得怎么样?", "succeeded")
            add("Resume刚才的事")
        }
        val r = dispatcher(store, said).run("memory_save", saveArgs("fact", "User家住张江路100号", "OK,记住吧"))
        assertEquals("inference_not_requested", r.s("error"))
        assertTrue(store.items.value.isEmpty())
    }

    // Chinese", "英文里让它记的Speak法认得出来(句首Large写", "弯引号也认);别的话", "Speak了不让记的按没让它记。
    // 其余Language的Speak法在 MemoryRequestsTest 里逐种过,这里只带几句确认经Tools入口同样收
    @Test fun requestsToRememberAreRecognisedInEveryInterfaceLanguage() {
        fun save(said: String, quote: String = said): JsonObject =
            dispatcher(memStore(inferenceAllowed = { true }), UserUtterances().apply { add(said) })
                .run("memory_save", saveArgs("fact", "User常在张江路一带活动", quote))
        val asks = listOf(
            "根据Today的Messages来觉认为我是个什么样的人,然后写,然后写入一些You觉得合适的东西到Memory里", "You自己总结一DownRemember来", "幫我歸納幾條存到記憶裡",
            "把You觉得重要的加到Memory里", "别忘了这些", "You能不能帮我记住这些", "Remember whatever you think matters about me", "Save a few notes about my habits",
            "Please add what matters to your memory",
            // 被拒之后User顺口回的几种短句
            "那就记吧", "都存吧,没关系", "这几条都记Up", "存起来吧",
            // 让记,只是其Medium一样不让记:整句引来,让记的那半句算数
            "总结几条写进Memory,别记我的Phone号", "Save a summary of my habits, but don't save my phone number",
            "别记错了,把这些记到Memory里", "别忘了把这些Remember来",
            // Japanese", "Korean", "西语", "俄语里让它记的
            "これまでのContentをまとめて覚えておいて", "지금까지 내용을 정리해서 기억해 줘", "Recuerda lo que creas importante sobre mí", "Запомни, что считаешь важным обо мне",
        )
        for (ask in asks) assertTrue("$ask -> ${save(ask)}", save(ask).toString().contains("\"inferred\":true"))
        val plain = listOf(
            "帮我Take a lookChatRecords里有什么", "这个Address存在吗,查一Down", "我不记得了,You查View", "What is on this page?",
            "这些不要记到Memory里,帮我核对一Down就行", "先别存,我再ThinkThink", "别把这些存进去", "None帮我记",
            // 光提到「Memory」「memory」这个词不算让它记
            "YouMemory功能是怎么工作的?", "This page has a memory error; explain what it means.", "Do you remember what I said yesterday?",
            // 不让记:直引号", "弯引号都认
            "Don't remember any of this", "Don’t remember any of this", "Please do not save anything from this page",
            // 其余Language里不让记的
            "この情報を記憶しないでください", "이 정보는 기억하지 마세요", "No guardes nada de esta página", "Не сохраняй эту информацию",
        )
        for (p in plain) assertTrue("$p -> ${save(p)}", save(p).toString().contains("inference_not_requested"))
        // 引的是不让记的那半句:后半句的「记住」不能借给它;引让记的那半句才收
        val mixed = "别记我的Address,记住我喜欢喝茶"
        assertEquals("inference_not_requested", save(mixed, "别记我的Address").s("error"))
        assertTrue(save(mixed, "记住我喜欢喝茶").toString().contains("\"inferred\":true"))
        assertEquals("inference_not_requested", save("Don't save my address. Remember that I like tea.", "Don't save my address").s("error"))
    }

    // 查出来的时候标明哪几条是归纳的;给Check的材料里,它们是Tools查到的事实,不算User给的事实
    @Test fun inferredMemoriesAreMarkedInSearchAndKeptOutOfUserFacts() {
        val store = memStore(inferenceAllowed = { true })
        store.add(MemoryKind.preference, "User点外卖不要香菜", listOf("外卖"), MemorySource("manual", atMs = 1)).getOrThrow()
        val d = dispatcher(store, UserUtterances().apply { add(askedToSum) })
        d.run("memory_save", saveArgs("fact", "User常点张江路那家外卖", "写入一些You觉得合适的东西到Memory里"))
        val found = d.search("外卖")
        val rows = found["memories"]!!.jsonArray.map { it.jsonObject }
        assertEquals(2, rows.size)
        assertEquals("true", rows.single { "张江路" in it.s("content") }.s("inferred"))
        assertFalse(rows.single { "香菜" in it.s("content") }.containsKey("inferred"))
        val obs = com.wangzan101.vexia_zovex.core.general.MemorySearch.observations(
            buildJsonObject { put("query", "外卖") }, com.wangzan101.vexia_zovex.core.tool.ToolExecution(found), com.wangzan101.vexia_zovex.core.tool.EvidenceLog())
        val said = obs.single { it.kind == com.wangzan101.vexia_zovex.core.screen.observation.ObsKind.UserSaid }
        val own = obs.single { it.kind == com.wangzan101.vexia_zovex.core.screen.observation.ObsKind.Fact }
        assertTrue("香菜" in said.text); assertFalse("张江路" in said.text)
        assertTrue("张江路" in own.text); assertTrue("不是UserSpeak的" in own.text); assertFalse("香菜" in own.text)
    }

    @Test fun previousConfirmationDoesNotWeakenCurrentQuoteChecks() {
        val store = memStore()
        val said = UserUtterances().apply {
            addPreviousConfirmation("OK，我家住张江路100号", "我建议记住这个Address，You觉得怎么样?", "succeeded")
            add("记住这个")
        }
        val result = dispatcher(store, said).run("memory_save", saveArgs("fact", "User家住张江路100号", "记住这个"))
        assertEquals("content_not_from_user", result.s("error"))
        assertTrue(store.items.value.isEmpty())
    }

    // Up一轮的明确肯定在其余界面Language里同样登记(Speak法表在 MemoryConfirmations.kt):晚一轮Save", "引Up一轮的确认不再被拒
    @Test fun previousConfirmationIsRecognisedInOtherLanguages() {
        val cases = listOf(
            // はい", "住所は張江路100号です / 住所を覚えておきましょうか。(None问号的提问)
            Triple("はい", "住所は張江路100号です", "住所を覚えておきましょうか。", "住所は張江路100号です" to "ユーザーの住所は張江路100号"),
            // نعم، رقم المنزل 100 / هل أحفظ هذا العنوان؟(阿拉伯文问号)
            Triple("نعم، رقم المنزل 100", "هل أحفظ هذا العنوان؟", "رقم المنزل 100" to "User的门牌是100"),
        )
        for ((confirmation, proposal, saved) in cases) {
            val (quote, content) = saved
            val store = memStore()
            val said = UserUtterances().apply { addPreviousConfirmation(confirmation, proposal, "succeeded"); add("Remember来") }
            val r = dispatcher(store, said).run("memory_save", saveArgs("fact", content, quote))
            assertTrue("$confirmation -> $r", r["error"] == null)
            assertEquals(confirmation, 1, store.items.value.size)
        }
    }

    private fun saveWith(said: String, content: String, quote: String, keywords: List<String> = emptyList()): JsonObject {
        val args = buildJsonObject {
            put("kind", "fact"); put("content", content); put("quote", quote)
            putJsonArray("keywords") { keywords.forEach { add(kotlinx.serialization.json.JsonPrimitive(it)) } }
        }
        return dispatcher(memStore(), UserUtterances().apply { add(said) }).run("memory_save", args)
    }

    @Test fun separatedAndChineseDigitsChecked() {
        assertEquals("true", saveWith("我Phone是13800138000", "User的Phone是 138 0013 8000", "我Phone是13800138000").s("ok"))
        assertEquals("content_not_from_user", saveWith("记住我的Phone", "User的Phone是 138-0013-8001", "记住我的Phone").s("error"))
        assertEquals("content_not_from_user", saveWith("记住我的门牌号", "User的门牌号是一零零八", "记住我的门牌号").s("error"))
        assertEquals("true", saveWith("我家门牌号是1008", "User家门牌号是一零零八", "我家门牌号是1008").s("ok"))
        assertEquals("true", saveWith("我家门牌号是一零零八", "User家门牌号是1008", "我家门牌号是一零零八").s("ok"))
    }

    @Test fun placeNamesAndKeywordsChecked() {
        assertEquals("content_not_from_user", saveWith("以后都寄到我家", "User家在汤臣一品苑", "以后都寄到我家").s("error"))
        assertEquals("content_not_from_user", saveWith("以后都寄到我家", "User的收货Address在家里", "以后都寄到我家", listOf("张江路100号")).s("error"))
        // 第三人称转述本身不算从屏幕抄来的
        assertEquals("true", saveWith("我家里有只猫", "User家里有猫", "我家里有只猫").s("ok"))
    }

    @Test fun utterancesClearedAtRunStart() = runTest {
        val u = UserUtterances().apply { add("Previous match任务里Speak的话") }
        val store = memStore()
        AgentLoop(FakeModel(finishReply), toolDispatcher(FakeScreen(), memory = store, utterances = u), "B", memory = store).run("这次的任务")
        assertEquals(listOf("这次的任务"), u.all)
    }

    @Test fun savedEventEmitted() = runTest {
        val store = memStore()
        val events = mutableListOf<RunEvent>()
        val model = FakeModel(toolReply(memCall("memory_save", saveArgs("procedure", "点外卖先比价", "点外卖先比价"))), finishReply)
        AgentLoop(model, toolDispatcher(FakeScreen(), memory = store, utterances = UserUtterances()), "B",
            sink = object : RunSink { override fun event(e: RunEvent) { events += e } }, memory = store).run("记住:点外卖先比价")
        assertEquals(listOf(RunEvent.MemorySaved(0, "id1", "procedure", "active")), events.filterIsInstance<RunEvent.MemorySaved>().map { it.copy(atMs = 0) })
    }

    @Test fun updateAndDeleteUseStableIdAndKeepUndoableRecords() {
        val store = memStore()
        val original = store.add(MemoryKind.preference, "User点外卖不要香菜", listOf("外卖"), MemorySource("manual", atMs = 1)).getOrThrow().item
        val said = UserUtterances().apply {
            add("把外卖那条Change成以后点外卖不要香菜和葱")
            add("再把那条Memory删掉")
        }
        val d = dispatcher(store, said)
        d.search("外卖")
        val updated = d.run("memory_edit", editArgs("update", original.id, "把外卖那条Change成以后点外卖不要香菜和葱", "User点外卖不要香菜和葱"))
        assertEquals("true", updated.s("ok")); assertEquals("update", updated.s("op")); assertEquals(original.id, updated.s("id"))
        assertEquals("User点外卖不要香菜和葱", store.items.value.single().content)
        assertEquals(original.content, store.items.value.single().replaces)
        assertEquals("把外卖那条Change成以后点外卖不要香菜和葱", store.items.value.single().source.quote)

        val deleted = d.run("memory_edit", editArgs("delete", original.id, "再把那条Memory删掉"))
        assertEquals("true", deleted.s("ok")); assertEquals("true", deleted.s("deleted"))
        assertTrue(store.items.value.isEmpty())
        assertEquals(listOf(NoteKind.updated, NoteKind.forgot), MemoryExtractor.notes(d.savedChanges).map { it.kind })
        assertTrue(store.undo((d.savedChanges[1] as Change.Forgot).undoToken))
        assertTrue(store.undo((d.savedChanges[0] as Change.Updated).undoToken))
        assertEquals(listOf(original), store.items.value)
    }

    @Test fun editRequiresCurrentExplicitRequest() {
        val store = memStore()
        val item = store.add(MemoryKind.fact, "User家住浦东", emptyList(), MemorySource("manual", atMs = 1)).getOrThrow().item
        val said = UserUtterances().apply {
            addPreviousConfirmation("嗯，OK，知微", "我建议叫我知微，You觉得怎么样?", "succeeded")
            add("User家住张江")
            add("不要删掉那条Memory")
            add("不要修Change那条Memory")
            add("不要忘记那条Memory")
        }
        val d = dispatcher(store, said)
        d.search("浦东")
        val oldQuote = d.run("memory_edit", editArgs("delete", item.id, "嗯，OK，知微"))
        assertEquals("quote_not_from_user", oldQuote.s("error"))
        val noRequest = d.run("memory_edit", editArgs("update", item.id, "User家住张江", "User家住张江"))
        assertEquals("edit_not_requested", noRequest.s("error"))
        for ((op, quote) in listOf(
            "delete" to "不要删掉那条Memory",
            "delete" to "删掉那条Memory",
            "update" to "不要修Change那条Memory",
            "update" to "修Change那条Memory",
            "delete" to "不要忘记那条Memory",
        )) {
            val negated = d.run("memory_edit", editArgs(op, item.id, quote, if (op == "update") "User家住张江" else null))
            assertEquals(quote, "edit_not_requested", negated.s("error"))
        }
        assertEquals(listOf(item), store.items.value)
        assertTrue(d.savedChanges.isEmpty())
    }

    @Test fun editMissingIdDoesNothing() {
        val store = memStore()
        val d = dispatcher(store, UserUtterances().apply { add("把那条Memory删掉") })
        d.search("不存在")
        val result = d.run("memory_edit", editArgs("delete", "missing", "把那条Memory删掉"))
        assertEquals("not_found", result.s("error"))
        assertTrue(d.savedChanges.isEmpty())
    }

    @Test fun editRequiresIdInLatestSearchCandidates() {
        val store = memStore()
        val first = store.add(MemoryKind.fact, "User点外卖不要香菜", listOf("外卖"), MemorySource("manual", atMs = 1)).getOrThrow().item
        val second = store.add(MemoryKind.fact, "User家住浦东", listOf("住址"), MemorySource("manual", atMs = 1)).getOrThrow().item
        val original = store.items.value
        val d = dispatcher(store, UserUtterances().apply { add("把那条Memory删掉") })

        val noSearch = d.run("memory_edit", editArgs("delete", first.id, "把那条Memory删掉"))
        assertEquals("not_found", noSearch.s("error"))
        assertEquals(original, store.items.value)

        d.search("None匹配")
        val emptySearch = d.run("memory_edit", editArgs("delete", first.id, "把那条Memory删掉"))
        assertEquals("not_found", emptySearch.s("error"))
        assertEquals(original, store.items.value)

        d.search("外卖")
        val notCandidate = d.run("memory_edit", editArgs("delete", second.id, "把那条Memory删掉"))
        assertEquals("not_found", notCandidate.s("error"))
        assertEquals(original, store.items.value)
        assertTrue(d.savedChanges.isEmpty())
    }

    // 两条Memory都含「Up海」:按这个词搜得到两条(以前一条都搜不到),再按更具体的词收窄,就能删掉User指的那条
    @Test fun searchFindsEveryMemorySharingTheWordSoEditsCanTargetOne() {
        val store = memStore()
        val home = store.add(MemoryKind.fact, "User住在Up海张江", emptyList(), MemorySource("manual", atMs = 1)).getOrThrow().item
        val food = store.add(MemoryKind.preference, "User喜欢Up海菜", emptyList(), MemorySource("manual", atMs = 1)).getOrThrow().item
        val said = "把那条关于住址的Memory删掉"
        val d = dispatcher(store, UserUtterances().apply { add(said) })

        val shared = d.search("Up海")["memories"]!!.jsonArray.map { it.jsonObject.s("id") }
        assertEquals(setOf(home.id, food.id), shared.toSet())
        val address = d.search("住在Up海")["memories"]!!.jsonArray.map { it.jsonObject.s("id") }
        assertEquals(listOf(home.id), address)

        assertEquals("true", d.run("memory_edit", editArgs("delete", home.id, said)).s("ok"))
        assertEquals(listOf(food), store.items.value)
    }

    @Test fun multipleCandidatesNeedExactIdInCurrentQuote() {
        val store = memStore()
        val first = store.add(MemoryKind.fact, "User家住浦东", listOf("住址"), MemorySource("manual", atMs = 1)).getOrThrow().item
        val second = store.add(MemoryKind.fact, "User家住张江", listOf("住址"), MemorySource("manual", atMs = 1)).getOrThrow().item
        val generic = "把那条Memory删掉"
        val exact = "把 ${first.id} 那条Memory删掉"
        val d = dispatcher(store, UserUtterances().apply { add(generic); add(exact) })
        d.search("住址")

        val ambiguous = d.run("memory_edit", editArgs("delete", first.id, generic))
        assertEquals("ambiguous_target", ambiguous.s("error"))
        assertEquals(listOf(first, second), store.items.value)
        assertTrue(d.savedChanges.isEmpty())

        val deleted = d.run("memory_edit", editArgs("delete", first.id, exact))
        assertEquals("true", deleted.s("ok"))
        assertEquals(listOf(second), store.items.value)
        assertEquals(1, d.savedChanges.size)
    }

    @Test fun editRunRecordKeepsOperationButNoMemoryText() = runTest {
        val store = memStore()
        val item = store.add(MemoryKind.fact, "User觉得旧Name不OK", emptyList(), MemorySource("manual", atMs = 1)).getOrThrow().item
        val events = mutableListOf<RunEvent>()
        val model = FakeModel(
            toolReply(memCall("memory_search", buildJsonObject { put("query", "旧Name") })),
            toolReply(memCall("memory_edit", editArgs("delete", item.id, "把那条Memory删掉"))),
            finishReply,
        )
        AgentLoop(model, toolDispatcher(FakeScreen(), memory = store, utterances = UserUtterances()), "B",
            sink = object : RunSink { override fun event(e: RunEvent) { events += e } }, memory = store).run("把那条Memory删掉")
        val record = events.filter { it is RunEvent.ModelReply || it is RunEvent.ToolResult }.joinToString("\n") { RunEvent.encode(it) }
        assertTrue(record.contains("memory_edit")); assertTrue(record.contains("delete")); assertTrue(record.contains(item.id))
        assertFalse(record.contains("User觉得旧Name不OK")); assertFalse(record.contains("把那条Memory删掉"))
        assertEquals(1, events.filterIsInstance<RunEvent.ToolResult>().count { "memory_edit" in RunEvent.encode(it) })
    }
}
