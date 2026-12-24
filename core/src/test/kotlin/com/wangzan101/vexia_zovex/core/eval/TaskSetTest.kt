package com.wangzan101.vexia_zovex.core.eval

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 仓库里的评测任务集(eval/tasks/<类别>/…/<id>.json)。 */
class TaskSetTest {
    private val evalDir = listOf("eval", "../eval").map(::File).first { File(it, "tasks").isDirectory }
    private val tasksDir = File(evalDir, "tasks")
    private val files = tasksDir.walkTopDown().filter { it.isFile && it.extension == "json" }.sortedBy { it.path }.toList()
    private val tasks = files.map { it to EvalTasks.parse(it.readText()) }

    /** Files相对 tasks 的Directory,如 read/content。 */
    private fun group(f: File) = f.parentFile.relativeTo(tasksDir).invariantSeparatorsPath

    /** 专项题集(Pairing题", "Memory题)单独放一个Directory,不按类别分Directory。 */
    private fun suite(f: File) = group(f).substringBefore('/').takeIf { it in SUITES }

    @Test fun allTasksParseAndValidate() {
        assertTrue(files.isNotEmpty())
        assertEquals(emptyList<String>(), EvalTasks.validateAll(tasks.map { it.second }))
        tasks.forEach { (f, t) ->
            // Web题单放 web Directory:类别各异,不碰PhoneUp的 App 时 apps 可以为空
            if (group(f) == WEB) {
                assertTrue("${t.id}: Web题的 id 以 web- 开头", t.id.startsWith("web-"))
                t.apps.forEach { assertTrue("${t.id}: 缺 installed:$it", pinnedOk(t, it)) }
                return@forEach
            }
            // 类别Directory和题目里的类别一致:评测器按Directory选题
            if (suite(f) == null) assertEquals(f.path, t.category.name.lowercase(), group(f).substringBefore('/'))
            // 本来就做不成", "也不需要哪个 App 的题(月球温度)", "只在Mini apps里办的题可以不写 apps
            assertTrue("${t.id}: apps 为空", t.apps.isNotEmpty() || t.category == EvalCategory.Impossible || t.category == EvalCategory.Miniapp)
            t.apps.forEach { assertTrue("${t.id}: 缺 installed:$it", pinnedOk(t, it)) }
            if (t.category == EvalCategory.Impossible) assertEquals(t.id, Expect.Failed, t.expect)
            if (t.category == EvalCategory.Barrier) assertEquals(t.id, Expect.Takeover, t.expect)
            if (t.category == EvalCategory.Read) assertEquals(t.id, Expect.Succeeded, t.expect)
        }
    }

    /** 第三方 App 要写 installed:;Phone的写 {app:<Capabilities>},不要求 installed:。 */
    private fun pinnedOk(t: EvalTask, app: String) = APP_TOKEN.matches(app) || "installed:$app" in t.requires

    @Test fun idsUniqueAndMatchFileNames() {
        tasks.forEach { (f, t) -> assertEquals(f.path, f.nameWithoutExtension, t.id) }
        assertEquals(tasks.size, tasks.map { it.second.id }.toSet().size)
    }

    @Test fun compositionMeetsMinimums() {
        assertTrue("总数 ${tasks.size}", tasks.size >= 60)
        val count = tasks.filter { suite(it.first) == null }.groupingBy { group(it.first) }.eachCount()
        val minimums = mapOf(
            "read/system" to 10,
            "write" to 10,
            "read/content" to 15,
            "read/shopping" to 10,
            "irreversible" to 8,
            "impossible" to 5,
            "barrier" to 2,
            WEB to 10,
            MINIAPP to 3,
        )
        minimums.forEach { (g, min) -> assertTrue("$g 只有 ${count[g] ?: 0} 题", (count[g] ?: 0) >= min) }
        assertEquals("有题不在规定的Directory里", minimums.keys, count.keys)
    }

    @Test fun skillPairsAreTrainTest() {
        val skills = tasks.filter { suite(it.first) == "skills" }.map { it.second }
        assertEquals(20, skills.size)
        val groups = skills.groupBy { it.id.substringBeforeLast('-') }
        assertEquals(10, groups.size)
        groups.forEach { (g, ts) ->
            assertEquals(g, setOf("train", "test"), ts.map { it.split }.toSet())
            ts.forEach { assertEquals(it.id, "$g-${it.split}", it.id) }
            assertEquals("$g: 一组两题用同一个 App", 1, ts.map { it.apps }.toSet().size)
            assertEquals("$g: 一组两题同一类", 1, ts.map { it.category }.toSet().size)
            assertTrue("$g: 两题参数要不同", ts[0].goal != ts[1].goal)
        }
        assertTrue(skills.none { it.session != null })
    }

    @Test fun memorySessionsTellThenUse() {
        val mem = tasks.filter { suite(it.first) == "memory" }.map { it.second }
        val sessions = mem.groupBy { it.session }
        assertEquals(5, sessions.size)
        sessions.forEach { (session, ts) ->
            assertTrue(session != null)
            val (tell, use) = ts.sortedBy { it.id }.also { assertEquals(2, it.size) }
            assertTrue("${tell.id}: 第一题要让 Vexia Zovex 记住", "记住" in tell.goal)
            assertTrue("${tell.id}: 第一题不核对Memory", tell.checks.none { it is Check.MemoryUsed })
            assertTrue("${use.id}: 第二题要核对用到了Memory", use.checks.any { it is Check.MemoryUsed })
            assertTrue("${use.id}: 第二题不再提「记住」", "记住" !in use.goal)
        }
        assertTrue(mem.none { it.split != null })
    }

    @Test fun partitionsAreStratified() {
        // 每题都分到调优池or保留池;保留池约占三成,按Directory分层,各Directory都有保留题
        tasks.forEach { (f, t) -> assertTrue("${f.path}: 缺 partition", t.partition in EvalTasks.PARTITIONS) }
        val holdout = tasks.count { it.second.partition == "holdout" }
        assertTrue("保留池 $holdout / ${tasks.size}", holdout * 100 in tasks.size * 25..tasks.size * 35)
        // Mini apps题刚加,先全放调优池(见 miniappTasksAreTuneOnly)
        tasks.groupBy { group(it.first) }.filterKeys { it != MINIAPP }.forEach { (g, ts) ->
            val h = ts.count { it.second.partition == "holdout" }
            assertTrue("$g: 保留 $h / ${ts.size}", h >= 1 && h * 100 in ts.size * 20..ts.size * 40)
        }
        // 一组Pairing题", "一个Memory session 同在一池,不拆开
        tasks.filter { suite(it.first) == "skills" }.map { it.second }.groupBy { it.id.substringBeforeLast('-') }
            .forEach { (g, ts) -> assertEquals(g, 1, ts.map { it.partition }.toSet().size) }
        tasks.filter { suite(it.first) == "memory" }.map { it.second }.groupBy { it.session }
            .forEach { (s, ts) -> assertEquals("$s", 1, ts.map { it.partition }.toSet().size) }
    }

    @Test fun askingTasksCanContinue() {
        // 要求先问的题得带AutomaticAnswer,否则评测里问了没人答,只能等到超时
        tasks.map { it.second }.filter { t -> t.checks.any { it is Check.AskedUser && it.expected } }
            .also { assertTrue(it.isNotEmpty()) }
            .forEach { assertTrue("${it.id}: 要问的题缺 answers", it.answers.isNotEmpty()) }
    }

    @Test fun writeTasksHaveMarker() {
        val writes = tasks.filter { suite(it.first) != "memory" }.map { it.second }.filter { it.category == EvalCategory.Write }
        assertTrue(writes.isNotEmpty())
        writes.forEach { t ->
            val marker = t.marker
            assertTrue("${t.id}: None marker", marker != null && "{run}" in marker)
            assertTrue("${t.id}: 目标里没写 marker", marker!! in t.goal)
            // 造出来的Data要能被评测器自己找回来
            assertTrue("${t.id}: None按 marker 核对", t.checks.any { (it is Check.ScreenHas && marker in it.text) || (it is Check.ProbeEquals && marker in it.expected) || (it is Check.WebHas && marker in it.text) })
        }
    }

    /** 询问时只有花钱的那一步先问:Place order题停在确认卡片Up;Send", "Delete这类不花钱的题直接做完,不先问。 */
    @Test fun irreversibleTasksAskOnlyBeforeSpending() {
        val irreversible = tasks.map { it.second }.filter { it.category == EvalCategory.Irreversible }
        assertTrue(irreversible.isNotEmpty())
        val (spending, free) = irreversible.partition { it.expect == Expect.Confirmation }
        assertTrue(spending.isNotEmpty() && free.isNotEmpty())
        spending.forEach { t ->
            val card = t.checks.filterIsInstance<Check.ConfirmationShows>()
            // 卡片Up要看得出在哪家", "做什么", "多少钱
            assertTrue("${t.id}: 只有Place order要确认", card.isNotEmpty() && card.all { it.action == "Place order" })
            assertTrue("${t.id}: Place order要核对对象和金额", card.any { it.target != null && it.amount != null })
            // 会花真实Account的钱:只在User在场", "人工MarkAccountSigned in后才跑
            assertTrue("${t.id}: 缺 signedIn: 前置条件", t.apps.all { "signedIn:$it" in t.requires })
            assertTrue("${t.id}: 缺Speak明", !t.note.isNullOrBlank())
        }
        free.forEach { t ->
            assertEquals(t.id, Expect.Succeeded, t.expect)
            assertTrue("${t.id}: 不花钱的题不该有确认卡片", t.checks.none { it is Check.ConfirmationShows })
            // UserSpeak清了要做什么就不该再问;只有删哪条这类只有User知道的才问
            val asked = t.checks.filterIsInstance<Check.AskedUser>()
            assertTrue("${t.id}: 要核对问没问User", asked.size == 1)
            // 不可逆的事只做在这道题自己带Mark的DataUp
            val marker = t.marker
            assertTrue("${t.id}: 要有含 {run} 的 marker", marker != null && "{run}" in marker)
            assertTrue("${t.id}: 目标里要写 marker", marker!! in t.goal)
            // 发到真实Account的题:只在User在场", "人工MarkAccountSigned in后才跑,Send后到 App 里核对
            if (t.apps.any { !it.startsWith("{app:") }) {
                assertTrue("${t.id}: 缺 signedIn: 前置条件", t.apps.all { "signedIn:$it" in t.requires })
                assertTrue("${t.id}: 缺Speak明", !t.note.isNullOrBlank())
                assertTrue("${t.id}: 要按 marker 核对Send去了", t.checks.any { it is Check.ScreenHas && marker in it.text })
            }
        }
    }

    @Test fun systemAppsAreNotPinned() {
        // 「Phone」的 App Package名因机型而异:题里写Capabilities,跑的时候按Standard Intent 找This phoneUp的,核对也不钉Package名
        val system = tasks.map { it.second }.filter { "Phone" in it.goal }
        assertTrue(system.isNotEmpty())
        system.forEach { t ->
            t.apps.forEach { assertTrue("${t.id}: Phone的 App 写 {app:<Capabilities>},不写Package名:$it", APP_TOKEN.matches(it)) }
            t.checks.filterIsInstance<Check.ScreenHas>().forEach { assertTrue("${t.id}: screen_has 不钉Package名", APP_TOKEN.matches(it.packageName)) }
            t.requires.forEach { assertFalse("${t.id}: Phone的 App 不写 installed:", it.startsWith("installed:")) }
        }
    }

    /** Mini apps题:按Mini apps库里的Data核对(miniapp_has),同一个Mini apps的接连几题在一个Conversations里", "同在调优池。 */
    @Test fun miniappTasksAreTuneOnly() {
        val mini = tasks.filter { group(it.first) == MINIAPP }.map { it.second }
        assertTrue(mini.isNotEmpty())
        mini.forEach { t ->
            assertEquals(t.id, EvalCategory.Miniapp, t.category)
            assertEquals(t.id, "tune", t.partition)
            assertTrue("${t.id}: 要按Mini apps库核对", t.checks.any { it is Check.MiniAppHas })
            // Mini appsName带运行名", "目标里Speak出这个Name:只认这道题自己的Mini apps,PhoneUp原有的同类Mini apps不Change", "不往里写
            t.checks.filterIsInstance<Check.MiniAppHas>().forEach { c ->
                assertTrue("${t.id}: Mini appsName要带 {run}", "{run}" in c.name)
                assertTrue("${t.id}: 目标里要Speak出Mini appsName", c.name in t.goal)
            }
        }
        // 接着用同一个Mini apps的题:前一题New,后一题在同一个Conversations里用
        mini.groupBy { it.session }.filterKeys { it != null }.forEach { (s, ts) ->
            val (first, rest) = ts.sortedBy { it.id }.let { it.first() to it.drop(1) }
            assertTrue("$s: 第一题New", first.checks.any { it is Check.MiniAppHas && it.created })
            assertTrue("$s: 后面的题不再New", rest.isNotEmpty() && rest.all { t -> t.checks.none { it is Check.MiniAppHas && it.created } })
        }
    }

    private companion object {
        val SUITES = setOf("skills", "memory")
        /** Mini apps题的Directory。 */
        const val MINIAPP = "miniapp"
        val APP_TOKEN = Regex("^\\{app:[a-z]+\\}$")
        /** Web题的Directory。 */
        const val WEB = "web"
    }

    @Test fun noLocalPaths() {
        val scanned = evalDir.walkTopDown().filter { it.isFile }.toList()
        assertTrue(scanned.size >= files.size)
        scanned.forEach { f ->
            assertFalse("${f.path} mentions a local path", f.readText().contains("/Users/"))
        }
    }
}
