package com.wangzan101.vexia_zovex.core.frontdesk

import com.wangzan101.vexia_zovex.core.agent.FailKind
import com.wangzan101.vexia_zovex.core.agent.TaskState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import kotlinx.serialization.json.jsonArray
import org.junit.Test

class DeskToolExecutorTest {
    /** 假的任务Port:Remember收到的Calls,派出去的任务按顺序编号 t1", "t2…;[queueAt] 非空时派单结果是Queue。 */
    private class FakePort : DeskTaskPort {
        data class Dispatch(val words: String, val note: String, val parent: String, val resultOf: String? = null)

        val dispatched = mutableListOf<Dispatch>()
        val steered = mutableListOf<Pair<String, String>>()
        val answered = mutableListOf<Pair<String, String>>()
        val cancelled = mutableListOf<String>()
        val states = HashMap<String, MutableStateFlow<TaskState>>()
        val positions = HashMap<String, Int>()
        var queueAt: Int? = null
        var accept = true

        override fun dispatch(words: String, note: String, parentConversation: String, resultOf: String?): DispatchOutcome {
            dispatched += Dispatch(words, note, parentConversation, resultOf)
            val id = "t${dispatched.size}"
            states[id] = MutableStateFlow(TaskState.Idle)
            return queueAt?.let { DispatchOutcome.Queued(id, it) } ?: DispatchOutcome.Started(id)
        }

        /** 带Files派的:子会话编号 f1", "f2…,[prepare] 给出的原话记在 [withFiles]。 */
        val withFiles = mutableListOf<Pair<String, String>>()

        override suspend fun dispatchWithFiles(parentConversation: String, prepare: suspend (child: String) -> String?): DispatchOutcome {
            val id = "f${withFiles.size + 1}"
            val words = prepare(id) ?: return DispatchOutcome.Failed("files_not_ready")
            withFiles += id to words
            states[id] = MutableStateFlow(TaskState.Idle)
            return queueAt?.let { DispatchOutcome.Queued(id, it) } ?: DispatchOutcome.Started(id)
        }

        override fun state(taskId: String): StateFlow<TaskState>? = states[taskId]
        override fun queuePosition(taskId: String): Int? = positions[taskId]
        override fun steer(taskId: String, words: String): Boolean = accept.also { steered += taskId to words }
        override fun answer(taskId: String, words: String): Boolean = accept.also { answered += taskId to words }
        override fun cancel(taskId: String): Boolean = accept.also { cancelled += taskId }

        /** 任务交给User的Files(任务编号到Files)。 */
        val documents = HashMap<String, List<DeskDocument>>()
        override fun documents(taskId: String): List<DeskDocument> = documents[taskId].orEmpty()

        /** 派单时Remember的Name(任务编号到Name)。 */
        val names = HashMap<String, String>()
        override fun named(taskId: String, title: String) { names[taskId] = title }
    }

    private var now = 1_000_000L
    private val port = FakePort()
    private val ledger = DeskLedger()
    private val notified = mutableListOf<DeskTaskEntry>()
    /** 核对User原话:[said] 给派单", "补话", "Answer,[saidNow] 给Cancel;Default认Model给的那段本身。 */
    private var said: (String) -> String? = { it }
    private var saidNow: (String) -> String? = { it }
    private val words = object : DeskWords {
        override fun said(fragment: String) = this@DeskToolExecutorTest.said(fragment)
        override fun saidNow(fragment: String) = this@DeskToolExecutorTest.saidNow(fragment)
    }

    private fun executor(words: DeskWords = this.words) = DeskToolExecutor(
        tasks = port, ledger = ledger, words = words, clock = { now },
        conversationId = "c1", onDispatched = { notified += it },
    )

    private fun args(vararg pairs: Pair<String, String>): JsonObject = buildJsonObject { pairs.forEach { (k, v) -> put(k, v) } }

    private fun run(name: String, vararg pairs: Pair<String, String>) =
        runBlocking { executor().execute(name, args(*pairs)) }

    private fun JsonObject.str(key: String) = get(key)?.jsonPrimitive?.content

    private fun dispatch(words: String = "帮我订Tomorrow的会议室") =
        run(DeskTools.DISPATCH, "words" to words, "note" to "Up午十点LeftRight", "title" to "订会议室")

    /** Name按 ModelName 收:像Name的照用并存Down;不像Name(在Answer", "解释)的不收,退回User原话,不截一段凑数。 */
    @Test
    fun dispatchKeepsAGoodNameAndRefusesAReplyAsAName() {
        run(DeskTools.DISPATCH, "words" to "OpenSettingsTake a look电池", "title" to "View电池")
        run(DeskTools.DISPATCH, "words" to "OpenSettingsTake a look存储", "title" to "抱歉，我None法直接Open您DeviceUp的Settings，但可以告诉You怎么在Settings里View")
        assertEquals(listOf("View电池", "OpenSettingsTake a look存储"), ledger.all().map { it.title })
        assertEquals(mapOf("t1" to "View电池", "t2" to "OpenSettingsTake a look存储"), port.names)
    }

    @Test
    fun dispatchRejectsUnverifiedWords() {
        said = { null }
        val result = dispatch()
        assertEquals(buildJsonObject { put("status", "rejected"); put("reason", "words_not_verified") }, result)
        assertTrue(port.dispatched.isEmpty())
        assertTrue(ledger.all().isEmpty())
    }

    @Test
    fun dispatchPassesWordsAndNoteSeparately() {
        val result = dispatch()
        assertEquals(buildJsonObject { put("status", "started"); put("task_id", "t1") }, result)
        assertEquals(listOf(FakePort.Dispatch("帮我订Tomorrow的会议室", "Up午十点LeftRight", "c1")), port.dispatched)
        val entry = DeskTaskEntry("t1", "订会议室", "帮我订Tomorrow的会议室", now)
        assertEquals(listOf(entry), ledger.all())
        assertEquals(listOf(entry), notified)
    }

    @Test
    fun dispatchQueuedReportsPosition() {
        port.queueAt = 2
        val result = dispatch()
        assertEquals(buildJsonObject { put("status", "queued"); put("task_id", "t1"); put("position", 2) }, result)
        assertEquals(1, ledger.all().size)
    }

    @Test
    fun dispatchFailureIsNotRecorded() {
        val failing = object : DeskTaskPort by port {
            override fun dispatch(words: String, note: String, parentConversation: String, resultOf: String?) = DispatchOutcome.Failed("no_model")
        }
        val result = runBlocking {
            DeskToolExecutor(failing, ledger, words, { now }, "c1", { notified += it })
                .execute(DeskTools.DISPATCH, args("words" to "查天气", "title" to "天气"))
        }
        assertEquals(buildJsonObject { put("status", "failed"); put("reason", "no_model") }, result)
        assertTrue(ledger.all().isEmpty())
        assertTrue(notified.isEmpty())
    }

    @Test
    fun dispatchSameWordsTwiceReturnsExistingTask() {
        dispatch()
        now += DISPATCH_DEDUPE_MS - 1
        val again = dispatch()
        assertEquals(buildJsonObject { put("status", "already_dispatched"); put("task_id", "t1") }, again)
        assertEquals(1, port.dispatched.size)

        now += 2
        val later = dispatch()
        assertEquals("started", later.str("status"))
        assertEquals("t2", later.str("task_id"))
        assertEquals(2, port.dispatched.size)
    }

    @Test
    fun answerAndAddRequireVerifiedWords() {
        dispatch()
        said = { null }
        val rejected = buildJsonObject { put("status", "rejected"); put("reason", "words_not_verified") }
        assertEquals(rejected, run(DeskTools.ANSWER, "task_id" to "t1", "words" to "选第二个"))
        assertEquals(rejected, run(DeskTools.ADD, "task_id" to "t1", "words" to "顺便订午饭"))
        assertTrue(port.answered.isEmpty())
        assertTrue(port.steered.isEmpty())

        said = { it }
        val ok = buildJsonObject { put("status", "ok") }
        assertEquals(ok, run(DeskTools.ANSWER, "task_id" to "t1", "words" to "选第二个"))
        assertEquals(ok, run(DeskTools.ADD, "task_id" to "t1", "words" to "顺便订午饭"))
        assertEquals(listOf("t1" to "选第二个"), port.answered)
        assertEquals(listOf("t1" to "顺便订午饭"), port.steered)
    }

    @Test
    fun portRefusalIsNotAccepted() {
        dispatch()
        port.accept = false
        val refused = buildJsonObject { put("status", "not_accepted") }
        assertEquals(refused, run(DeskTools.ANSWER, "task_id" to "t1", "words" to "OK"))
        assertEquals(refused, run(DeskTools.CANCEL, "task_id" to "t1", "words" to "别订了"))
    }

    @Test
    fun cancelGoesToPort() {
        dispatch()
        assertEquals(buildJsonObject { put("status", "ok") }, run(DeskTools.CANCEL, "task_id" to "t1", "words" to "别订了"))
        assertEquals(listOf("t1"), port.cancelled)
    }

    @Test
    fun unknownTaskIdIsRejected() {
        dispatch()
        val unknown = buildJsonObject { put("status", "unknown_task") }
        assertEquals(unknown, run(DeskTools.ADD, "task_id" to "t9", "words" to "顺便订午饭"))
        assertEquals(unknown, run(DeskTools.ANSWER, "task_id" to "t9", "words" to "OK"))
        assertEquals(unknown, run(DeskTools.CANCEL, "task_id" to "t9"))
        assertEquals(unknown, run(DeskTools.CANCEL))
        assertTrue(port.steered.isEmpty() && port.answered.isEmpty() && port.cancelled.isEmpty())
    }

    @Test
    fun askOwnerIsNotHandledHere() {
        assertEquals(buildJsonObject { put("status", "unsupported") }, run(DeskTools.ASK_OWNER, "question" to "可以吗"))
        assertEquals(buildJsonObject { put("status", "unsupported") }, run("tap"))
    }

    @Test
    fun toolSetsCarryOnlyHandoffTools() {
        fun names(set: DeskToolSet) = DeskTools.specs(set).map { LlmBrain.toolSpec(it).name }.toSet()
        assertEquals(setOf("dispatch_task", "add_to_task", "answer_task", "cancel_task", "read_task_result"), names(DeskToolSet.User))
        assertEquals(setOf("ask_owner"), names(DeskToolSet.Phone))
        val dispatchSpec = LlmBrain.toolSpec(DeskTools.specs(DeskToolSet.User).first { LlmBrain.toolSpec(it).name == DeskTools.DISPATCH })
        assertFalse(dispatchSpec.description.startsWith("\" "))
    }

    /** 派单Speak明写明派出去的工作What it can do:前台手UpNone的Tools(Command line", "Download……)不等于做不了(#1131)。 */
    @Test
    fun dispatchDescriptionNamesWhatTheWorkCanDo() {
        val description = LlmBrain.toolSpec(DeskTools.specs(DeskToolSet.User).first { LlmBrain.toolSpec(it).name == DeskTools.DISPATCH }).description
        for (can in listOf("shell", "curl", "Python", "download", "files", "code", "apps", "web")) assertTrue("missing $can", can in description)
        assertTrue("never means it cannot be done" in description)
    }

    /** 办完的结果和它交给User的文档整篇给,不分段:Text文档带全文,别的只有Name。 */
    @Test
    fun readTaskResultGivesTheWholeResultAndItsDocuments() {
        run(DeskTools.DISPATCH, "words" to "列清单", "title" to "清单")
        val full = (1..400).joinToString("\n") { "第${it}条 \"引号\" 😀" }
        port.states.getValue("t1").value = TaskState.Succeeded("  $full\n")
        val doc = "| 车次 | 出发 |\n" + (1..2_000).joinToString("\n") { "| G$it | 07:00 |" }
        port.documents["t1"] = listOf(DeskDocument("对比.md", doc), DeskDocument("Screenshot.png", null))
        val read = run(DeskTools.READ_RESULT, "task_id" to "t1")
        assertEquals("ok", read.str("status"))
        assertEquals(full, read.str("text"))
        val docs = read["documents"]!!.jsonArray.map { it.jsonObject }
        assertEquals(listOf("对比.md", "Screenshot.png"), docs.map { it["name"]!!.jsonPrimitive.content })
        assertEquals(doc, docs[0]["text"]!!.jsonPrimitive.content)
        assertNull(docs[1]["text"])
    }

    @Test
    fun readTaskResultNeedsAKnownFinishedTask() {
        assertEquals("unknown_task", run(DeskTools.READ_RESULT, "task_id" to "t9").str("status"))
        run(DeskTools.DISPATCH, "words" to "列清单", "title" to "清单")
        port.states.getValue("t1").value = TaskState.Running(step = 1, note = "x")
        assertEquals("no_result", run(DeskTools.READ_RESULT, "task_id" to "t1").str("status"))
    }

    /** New的活接着一件办完的做:那件的完整结果(不截)引在原话前面交过去,原话和账本里记的还是UserSpeak的。 */
    @Test
    fun resultOfPassesTheFullResultOnWhenDispatchingAndAdding() {
        run(DeskTools.DISPATCH, "words" to "查一Down价格", "title" to "查价")
        val full = "价".repeat(20_000) + "结尾"
        port.states.getValue("t1").value = TaskState.Succeeded(full)

        val second = run(DeskTools.DISPATCH, "words" to "按这个做表", "title" to "做表", DeskTools.RESULT_OF to "t1")
        assertEquals("attached", second.str(DeskTools.RESULT_OF))
        val sent = port.dispatched.last().words
        assertTrue(sent.startsWith(com.wangzan101.vexia_zovex.core.agent.QuoteMessage.From.Vexia Zovex.header))
        assertTrue(sent.endsWith("\n\n按这个做表"))
        assertEquals(full, com.wangzan101.vexia_zovex.core.agent.QuoteMessage.parse(sent).quote!!.text)
        assertEquals("按这个做表", ledger.get("t2")!!.words)
        // 那件交给User的Files也放进New任务:Port收到是接着哪一件
        assertEquals("t1", port.dispatched.last().resultOf)

        port.states.getValue("t2").value = TaskState.Running(step = 1, note = "x")
        val added = run(DeskTools.ADD, "task_id" to "t2", "words" to "再加一列", DeskTools.RESULT_OF to "t1")
        assertEquals("ok", added.str("status"))
        assertEquals(full, com.wangzan101.vexia_zovex.core.agent.QuoteMessage.parse(port.steered.last().second).quote!!.text)
    }

    /** 引的那件不认识", "还没结果时照常只交原话,并Speak明没带Up。 */
    @Test
    fun resultOfFallsBackToTheWordsAlone() {
        val result = run(DeskTools.DISPATCH, "words" to "做表", "title" to "做表", DeskTools.RESULT_OF to "t9")
        assertEquals("started", result.str("status"))
        assertEquals("not_found", result.str(DeskTools.RESULT_OF))
        assertEquals("做表", port.dispatched.last().words)
        assertNull(port.dispatched.last().resultOf)
    }

    @Test
    fun wordsDescriptionIsVerbatimRule() {
        val withWords = DeskTools.specs(DeskToolSet.User).filter { it.getValue("parameters").jsonObject.getValue("properties").jsonObject.containsKey("words") }
        assertEquals(setOf(DeskTools.DISPATCH, DeskTools.ADD, DeskTools.ANSWER, DeskTools.CANCEL), withWords.map { it.str("name") }.toSet())
        withWords.forEach {
            val words = it.getValue("parameters").jsonObject.getValue("properties").jsonObject.getValue("words").jsonObject
            assertEquals("UserSpeak过的原话，逐字照抄，不要Change写", words.str("description"))
        }
    }

    @Test
    fun lookupNamesAreUnsupported() {
        val unsupported = buildJsonObject { put("status", "unsupported") }
        assertEquals(unsupported, run("check_tasks"))
        assertEquals(unsupported, run("web_search", "query" to "Tomorrow天气"))
        assertEquals(unsupported, run("recall_memory", "query" to "座位"))
        assertTrue(port.dispatched.isEmpty() && port.steered.isEmpty() && port.answered.isEmpty() && port.cancelled.isEmpty())
    }

    @Test
    fun dedupeIgnoresFinishedTask() {
        val finished = listOf(TaskState.Succeeded("订OK了"), TaskState.Failed("满了", FailKind.GaveUp), TaskState.Cancelled)
        var latest = dispatch().str("task_id")!!
        finished.forEachIndexed { i, state ->
            // Up一件同话任务已经Until:30 秒内再Speak同一句,当New任务派。
            port.states.getValue(latest).value = state
            now += 1_000
            val again = dispatch()
            assertEquals("started", again.str("status"))
            assertEquals("t${i + 2}", again.str("task_id"))
            latest = again.str("task_id")!!
        }
        // Last派出的那件还在跑:同一句话仍然认成重复。
        port.states.getValue("t4").value = TaskState.Running(step = 1, note = "tap")
        now += 1_000
        assertEquals(buildJsonObject { put("status", "already_dispatched"); put("task_id", "t4") }, dispatch())
    }

    @Test
    fun dispatchThrowingPortGivesFailed() {
        val throwing = object : DeskTaskPort by port {
            override fun dispatch(words: String, note: String, parentConversation: String, resultOf: String?): DispatchOutcome = error("service gone")
        }
        val result = runBlocking {
            DeskToolExecutor(throwing, ledger, words, { now }, "c1", { notified += it })
                .execute(DeskTools.DISPATCH, args("words" to "查天气", "title" to "天气"))
        }
        assertEquals(buildJsonObject { put("status", "failed"); put("reason", "service gone") }, result)
        assertTrue(ledger.all().isEmpty())
        assertTrue(notified.isEmpty())
    }

    @Test
    fun ledgerFindMatchesWordsWithinWindow() {
        ledger.add(DeskTaskEntry("a", "A", "查天气", 100))
        ledger.add(DeskTaskEntry("b", "B", "查天气", 200))
        assertEquals("b", ledger.find("查天气", since = 150)?.taskId)
        assertEquals("b", ledger.find(" 查天气 ", since = 0)?.taskId)
        assertNull(ledger.find("查天气", since = 201))
        assertNull(ledger.find("订机票", since = 0))
    }
    // 带Files的一句:User打的话照样要核对;派成一件New任务,登记进账本", "交给前台跟进,和 dispatch_task 同形
    @Test
    fun dispatchWithFilesChecksWordsAndRecordsTheTask() {
        val result = runBlocking { executor().dispatchWithFiles("Take a look这份合同", "看合同") { child -> "Take a look这份合同\nAttachments:$child/a.pdf" } }
        assertEquals(buildJsonObject { put("status", "started"); put("task_id", "f1") }, result)
        assertEquals(listOf("f1" to "Take a look这份合同\nAttachments:f1/a.pdf"), port.withFiles)
        val entry = DeskTaskEntry("f1", "看合同", "Take a look这份合同", now)
        assertEquals(listOf(entry), ledger.all())
        assertEquals(listOf(entry), notified)
        assertTrue(port.dispatched.isEmpty())

        said = { null }
        val rejected = runBlocking { executor().dispatchWithFiles("不是UserSpeak的", "x") { "不是UserSpeak的" } }
        assertEquals("rejected", rejected.str("status"))
        assertEquals(1, port.withFiles.size)
    }

    // 只发了Files", "没写话:None要核对的原话,照样派;Files没放进去时回 failed,不登记
    @Test
    fun dispatchWithFilesWithoutWordsAndFailedPrepare() {
        said = { null }
        val onlyFiles = runBlocking { executor().dispatchWithFiles(" ", "a.pdf") { "Attachments:a.pdf" } }
        assertEquals("started", onlyFiles.str("status"))
        assertEquals("a.pdf", ledger.all().single().title)
        val failed = runBlocking { executor().dispatchWithFiles(" ", "b.pdf") { null } }
        assertEquals(buildJsonObject { put("status", "failed"); put("reason", "files_not_ready") }, failed)
        assertEquals(1, ledger.all().size)
    }

    // 交给Background的是片段所在的整句:摘掉否定词Change不了User的意思
    @Test
    fun dispatchHandsOverTheWholeSentence() {
        val sentence = "不要Delete那些Photo，先帮我Take a look有多少张"
        said = { f -> sentence.takeIf { f in it } }
        assertEquals("started", dispatch("Delete那些Photo").str("status"))
        assertEquals(sentence, port.dispatched.single().words)
        assertEquals(sentence, ledger.all().single().words)
    }

    @Test
    fun addAndAnswerHandOverTheWholeSentence() {
        dispatch()
        val sentence = "不是这家，Use成楼Down那家"
        said = { f -> sentence.takeIf { f in it } }
        run(DeskTools.ADD, "task_id" to "t1", "words" to "Use成楼Down那家")
        run(DeskTools.ANSWER, "task_id" to "t1", "words" to "楼Down那家")
        assertEquals(listOf("t1" to sentence), port.steered)
        assertEquals(listOf("t1" to sentence), port.answered)
    }

    // 一句话里有几件事只派一件:Background拿到的是整句,会把每件都办了;前台再拿同一句的另一段", "Use个Title和备注派,
    // 回已On it的那一件,不另派一件把整句重做一遍
    @Test
    fun oneSentenceStartsOneTask() {
        val sentence = "记住我的车牌号是沪A12345，然后把媒体音量调Large两格"
        said = { f -> sentence.takeIf { DeskWords.matches(it, f) } }
        val first = run(DeskTools.DISPATCH, "words" to "记住我的车牌号是沪A12345", "title" to "记住车牌号", "note" to "存进Memory")
        val second = run(DeskTools.DISPATCH, "words" to "把媒体音量调Large两格", "title" to "调High媒体音量", "note" to "加两格")
        assertEquals("started", first.str("status"))
        assertEquals(buildJsonObject { put("status", "already_dispatched"); put("task_id", "t1") }, second)
        assertEquals(listOf(sentence), port.dispatched.map { it.words })
        assertEquals(1, ledger.all().size)
    }

    // 不同的话照样各派一件;同一句的那件办完了,再Speak一遍是New的一件
    @Test
    fun differentSentencesStartTheirOwnTasks() {
        assertEquals("t1", run(DeskTools.DISPATCH, "words" to "帮我订日料", "title" to "订日料").str("task_id"))
        assertEquals("t2", run(DeskTools.DISPATCH, "words" to "查一Down汇率", "title" to "查汇率").str("task_id"))
        port.states.getValue("t1").value = TaskState.Succeeded("订OK了")
        assertEquals("t3", run(DeskTools.DISPATCH, "words" to "帮我订日料", "title" to "再订一次").str("task_id"))
        assertEquals(listOf("帮我订日料", "查一Down汇率", "帮我订日料"), port.dispatched.map { it.words })
    }

    // Cancel也要User这一轮的原话:没带", "or只是之前Speak过的,都不停
    @Test
    fun cancelNeedsTheCurrentTurnsWords() {
        dispatch()
        val rejected = buildJsonObject { put("status", "rejected"); put("reason", "words_not_verified") }
        assertEquals(rejected, run(DeskTools.CANCEL, "task_id" to "t1"))
        saidNow = { null }
        assertEquals(rejected, run(DeskTools.CANCEL, "task_id" to "t1", "words" to "别订了"))
        assertTrue(port.cancelled.isEmpty())
        saidNow = { it }
        assertEquals(buildJsonObject { put("status", "ok") }, run(DeskTools.CANCEL, "task_id" to "t1", "words" to "别订了"))
        assertEquals(listOf("t1"), port.cancelled)
    }

    // 不是User开口的一轮(汇报):什么原话都不认,四个Tools都不动Background
    @Test
    fun noWordsAreAcceptedOnAReportTurn() {
        dispatch()
        val none = executor(DeskWords.None)
        val rejected = buildJsonObject { put("status", "rejected"); put("reason", "words_not_verified") }
        runBlocking {
            assertEquals(rejected, none.execute(DeskTools.DISPATCH, args("words" to "帮我订Tomorrow的会议室", "title" to "x")))
            assertEquals(rejected, none.execute(DeskTools.ADD, args("task_id" to "t1", "words" to "顺便订午饭")))
            assertEquals(rejected, none.execute(DeskTools.ANSWER, args("task_id" to "t1", "words" to "计算器")))
            assertEquals(rejected, none.execute(DeskTools.CANCEL, args("task_id" to "t1", "words" to "别订了")))
            assertEquals(rejected, none.dispatchWithFiles("Take a look这份合同", "x") { "Take a look这份合同" })
        }
        assertEquals(1, port.dispatched.size)
        assertTrue(port.steered.isEmpty() && port.answered.isEmpty() && port.cancelled.isEmpty() && port.withFiles.isEmpty())
    }
}
