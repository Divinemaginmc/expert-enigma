package com.wangzan101.vexia_zovex.task

import com.wangzan101.vexia_zovex.about.Diagnostics
import com.wangzan101.vexia_zovex.core.remote.RunExportRecord
import com.wangzan101.vexia_zovex.core.remote.RunRecordExport
import com.wangzan101.vexia_zovex.core.run.record.RunEvent
import com.wangzan101.vexia_zovex.core.run.record.RunSummary
import com.wangzan101.vexia_zovex.record.RunRecordStore
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * 「See how it went」里的「Export this run record」:先用 [RunRecordStore.copyTo] 取一份Fast照(任务还在跑也不读到写了一半的Directory),
 * 再按Computer拉取Run records那一套([RunRecordExport])脱敏,和 Vexia Zovex 自己的日志", "崩溃Records(按Diagnostics那一套脱敏)一起打成 zip。
 * Don’t sendScreenshot。
 */
object RunRecordZip {
    const val RECORD = "run.jsonl"

    /**
     * 写进 [out]。[staging] 是临时Directory,用完删掉;[logs] 是要一起带Up的日志Files", "[crashes] 是崩溃Records,
     * 在 zip 里分别放在 logs/", "crash/ Down。Records不在了抛 [IOException]。
     */
    fun write(store: RunRecordStore, runId: String, staging: File, out: OutputStream, logs: List<File> = emptyList(), crashes: List<File> = emptyList()) {
        staging.deleteRecursively()
        try {
            if (!store.copyTo(runId, staging)) throw IOException("Run is unavailable")
            val summary = runCatching {
                RunEvent.json.decodeFromString(RunSummary.serializer(), File(staging, RunRecordStore.RUN_JSON).readText())
            }.getOrNull()
            val eventsFile = File(staging, RunRecordStore.EVENTS)
            val events = if (eventsFile.isFile) eventsFile.readLines().filter { it.isNotBlank() }
                .mapNotNull { runCatching { RunEvent.decode(it) }.getOrNull() } else emptyList()
            val payload = RunRecordExport.of(RunExportRecord(null, null, summary?.let { runId }, summary, events))
            ZipOutputStream(out).use { zip ->
                zip.text(RECORD, payload.jsonl)
                logs.filter { it.isFile }.forEach { zip.text("logs/${it.name}", Diagnostics.sanitize(it.readText())) }
                crashes.filter { it.isFile }.forEach { zip.text("crash/${it.name}", Diagnostics.sanitize(it.readText())) }
            }
        } finally {
            staging.deleteRecursively()
        }
    }

    private fun ZipOutputStream.text(name: String, text: String) {
        putNextEntry(ZipEntry(name))
        write(text.toByteArray(Charsets.UTF_8))
        closeEntry()
    }
}
