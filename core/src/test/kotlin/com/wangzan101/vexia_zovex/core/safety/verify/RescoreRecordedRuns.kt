package com.wangzan101.vexia_zovex.core.safety.verify

import com.wangzan101.vexia_zovex.core.run.record.RunEvent
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.time.ZoneId

/**
 * 离线重算:用Now的 [Grounding] 重New核对录Down来的运行(不调Model)。没设Directory时Skipped。
 *
 *   VEXIA_ZOVEX_RESCORE_DIR=/path/to/runs ./gradlew :core:test --tests '*RescoreRecordedRuns*' --rerun
 *
 * 递归找DirectoryDown所有 events.jsonl;每次Check(verifier 事件)按 [RecordedVerifications] 配Up它核的那次 finish(不论先后)取Answer,
 * 证据用Check之前的AllReading the screenText和Tools结果里的All字符串(不含那次 finish 自己的),相对Date按那次Check的时刻Use算(Time zone取
 * VEXIA_ZOVEX_RESCORE_ZONE,没设用本机的)。结果写到 <Directory>/rescore.tsv:运行", "当时的Conclusion与理由", "Now的兜底Conclusion", "找不到的事实。
 */
class RescoreRecordedRuns {
    @Test fun rescore() {
        val dir = (System.getenv("VEXIA_ZOVEX_RESCORE_DIR") ?: System.getProperty("vexia_zovex.rescore.dir"))?.let(::File)
        assumeTrue("VEXIA_ZOVEX_RESCORE_DIR not set", dir != null && dir.isDirectory)
        val zone = System.getenv("VEXIA_ZOVEX_RESCORE_ZONE")?.let(ZoneId::of) ?: ZoneId.systemDefault()
        val rows = mutableListOf("run\tthen\tthen_reason\tnow\tnot_found")
        dir!!.walk().filter { it.name == "events.jsonl" }.sorted().forEach { f ->
            val events = f.readLines().mapNotNull { runCatching { RunEvent.decode(it) }.getOrNull() }
            val goal = events.filterIsInstance<RunEvent.TaskStarted>().firstOrNull()?.goal.orEmpty()
            for ((i, fi) in RecordedVerifications.pairs(events)) {
                val e = events[i] as RunEvent.Verifier
                val answer = RecordedVerifications.answer(events, fi) ?: continue
                val g = Grounding.check(goal, answer, RecordedVerifications.sources(events, i, fi),
                    java.time.Instant.ofEpochMilli(e.atMs).atZone(zone).toLocalDate())
                val now = when (g.found) { true -> "found"; false -> "not_found"; null -> "nothing_checkable" }
                val thenReason = RecordedVerifications.arg(e.detailJson, "reason").orEmpty()
                rows += listOf(f.parentFile.name, e.verdict, thenReason, now, g.unmatched.joinToString(" | ") { "${it.kind}:${it.text}" })
                    .joinToString("\t") { it.replace('\t', ' ').replace('\n', ' ') }
            }
        }
        File(dir, "rescore.tsv").writeText(rows.joinToString("\n") + "\n")
        println(rows.joinToString("\n"))
    }
}
