package com.wangzan101.vexia_zovex.download

import com.wangzan101.vexia_zovex.about.DownloadPhase
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import kotlin.coroutines.coroutineContext

/**
 * 任务里的一个Files:按 [sources] 的顺序Down到 [target],每个SourceDown完都先过 [verify](LargeSmall", "摘要等),
 * 不Pass就当这个SourceError。[size] 是事先知道的字节数(清单里写着),用来算整个任务的进度;不知道为 -1。
 */
data class DownloadFile(
    val target: File,
    val sources: List<String>,
    val verify: (File) -> Unit,
    val size: Long = -1,
)

/** 一个任务的进度。[totalBytes] 不知道时为 -1;[error] 是 [DownloadPhase.Failed] 时Last一次的Error原因。 */
data class DownloadProgress(
    val phase: DownloadPhase,
    val doneBytes: Long,
    val totalBytes: Long,
    val error: Throwable? = null,
)

/**
 * 通用的带校验Download器,App Update(`about/`)和Offline voice packs(`voice/`)共用,所以单独成一个顶层Package。
 *
 * - 一个任务按顺序Down一组Files;每个Files各自按Source顺序尝试,不要求整组从同一个SourceDown完。
 * - 每个Files先写到 `<目标>.part`,Down完整才Rename chat成目标,**然后**才过校验;From时目标已在且校验Pass的Files直接Skipped。
 * - 目标Files以最终Name存在**不等于**校验过:校验Running", "校验没过还没来得及删", "Up次被打断时都可能是这样。
 *   Calls方(比如Voice packs安装)只能在 [start] 的 `onComplete` 里", "or自己重New校验之后Use这些Files。
 * - 某个Files所有Source都Error(or `onComplete` Error),整个任务Error,这个任务的目标Files一个都不留,
 *   Package括From时因为已经校验Pass而Skipped的那些。Cancel只清掉正在Down的那个Files,已校验的留着,Retry时Skipped。
 * - 任务按 key 区分:同一个 key 同时只有一个任务,不同 key 互不Cancel。
 * - 进程被杀后没Down完的算Error,UserRetry即可。Download只在Calls方(User点按)要求时From。
 */
class VerifiedDownload(
    private val http: OkHttpClient,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
) {
    private class Run(val files: List<DownloadFile>) {
        lateinit var job: Job
        @Volatile var call: Call? = null
        @Volatile var current: File? = null
        /** 任务Error的原因;为空且任务没WorksUntil就是被Cancel。 */
        @Volatile var failure: Throwable? = null
        /** 每个Files的已Down字节和总字节;总字节先取 [DownloadFile.size],Downloading拿到响应长度", "Down完拿到实际长度时Update。 */
        val done = LongArray(files.size)
        val sizes = LongArray(files.size) { files[it].size }
    }

    private val runs = mutableMapOf<String, Run>()
    /** 每个 key Recent的一个任务;同 key 的New任务等它彻底Until(Connection断开", "半截Files清掉)才From。 */
    private val last = mutableMapOf<String, Job>()
    private val flows = mutableMapOf<String, MutableStateFlow<DownloadProgress>>()

    /**
     * FromDownload [files];[key] 已经有任务在跑时什么都不做,Back false。
     * [client] 为空时用构造时给的 [http](走Apply代理);All checks passed后先跑 [onComplete](比如把Files挪到安装Location),
     * 它也OK才算 [DownloadPhase.Ready],它抛错算Error。
     *
     * [prepare] 在任务里", "Down第一个Files之前跑(比如在Background线程Up建空的目标Directory),抛错算Error。
     * [onEnd] 在任务彻底Until后调一次,不论OK", "Error", "Cancel,也不论 scope 在任务开跑前就Cancelled;
     * 它先于进度变成最终Status,Calls方在里面Clear自己的东西(Discard staging", "放开锁)。它不该抛错,抛了也只吞掉。
     */
    @Synchronized
    fun start(
        key: String,
        files: List<DownloadFile>,
        client: OkHttpClient? = null,
        prepare: suspend () -> Unit = {},
        onEnd: () -> Unit = {},
        onComplete: suspend () -> Unit = {},
    ): Boolean {
        require(files.isNotEmpty()) { "nothing to download" }
        require(files.all { it.sources.isNotEmpty() }) { "no download source" }
        if (key in runs) return false
        val run = Run(files)
        val previous = last[key]
        runs[key] = run
        flow(key).value = progress(run, DownloadPhase.Downloading)
        val job = scope.launch(start = CoroutineStart.LAZY) {
            previous?.join()
            try {
                prepare()
                download(key, run, client ?: http)
                onComplete()
            } catch (e: Throwable) {
                // 真正的Cancel(任务本身已不在跑)按Cancel处理;别的一律算Error,Package括 Error,
                // 以及任务还在跑时 verify/onComplete 里冒出来的 CancellationException(比如超时)。
                if (e is CancellationException && !isActive) throw e
                run.failure = e
                files.forEach { it.target.delete() }
                // 内存耗尽这类虚拟机错误Clear后照样抛出,不当成普通Error吞掉;其余Error只记在进度里。
                if (e is VirtualMachineError) throw e
            }
        }
        run.job = job
        last[key] = job
        // 收尾放在Done回调里:scope 在任务开跑前就被Cancel时任务体一行都不会执行,也要把 key 放出来。
        job.invokeOnCompletion { cause ->
            try {
                runCatching(onEnd)
            } finally {
                finish(key, run, cause)
            }
        }
        job.start()
        return true
    }

    @Synchronized
    private fun finish(key: String, run: Run, cause: Throwable?) {
        if (last[key] === run.job) last.remove(key)
        // 被 [cancel] 停掉时已经摘掉", "发过 Idle 了。
        if (runs[key] !== run) return
        runs.remove(key)
        val failure = run.failure
        flow(key).value = when {
            failure != null -> progress(run, DownloadPhase.Failed, failure)
            cause == null -> progress(run, DownloadPhase.Ready)
            else -> DownloadProgress(DownloadPhase.Idle, 0, -1)
        }
    }

    @Synchronized
    fun progress(key: String): StateFlow<DownloadProgress> = flow(key).asStateFlow()

    /**
     * 等 [key] Recent的任务彻底Until(Package括 [cancel] 之后Connection断开", "半截Files清掉", "`onComplete` 跑完);None就立刻Back。
     * Calls方要在任务Until后Clear自己的东西(比如Voice packs的 staging)时用它,不能只See progress:Cancel时进度立刻回到 Idle,任务可能还没停。
     */
    suspend fun join(key: String) {
        val job = synchronized(this) { last[key] }
        job?.join()
    }

    /** 停掉 [key] 的任务:连带掐断Connection,不等读完这一块;正在Down的半截Files删掉,进度回到 [DownloadPhase.Idle]。 */
    @Synchronized
    fun cancel(key: String) {
        val run = runs.remove(key) ?: return
        run.job.cancel()
        run.call?.cancel()
        run.call = null
        run.current?.let { File(it.path + PART).delete() }
        flow(key).value = DownloadProgress(DownloadPhase.Idle, 0, -1)
    }

    private suspend fun download(key: String, run: Run, client: OkHttpClient) {
        for ((index, file) in run.files.withIndex()) {
            coroutineContext.ensureActive()
            if (alreadyVerified(file)) {
                update(key, run) { run.sizes[index] = file.target.length(); run.done[index] = run.sizes[index] }
                continue
            }
            run.current = file.target
            var failure: Exception? = null
            for (url in file.sources) {
                coroutineContext.ensureActive()
                // UseSource时这个Files从头算。
                update(key, run) { run.done[index] = 0; run.sizes[index] = file.size }
                try {
                    fetch(client, url, file.target, onCall = { next ->
                        synchronized(this) {
                            if (runs[key] === run && run.job.isActive) run.call = next else next.cancel()
                        }
                    }) { done, size ->
                        update(key, run) {
                            run.done[index] = done
                            if (file.size < 0) run.sizes[index] = size
                        }
                    }
                    coroutineContext.ensureActive()
                    file.verify(file.target)
                    coroutineContext.ensureActive()
                    failure = null
                    break
                } catch (e: CancellationException) {
                    file.target.delete()
                    throw e
                } catch (e: Exception) {
                    // Cancel导致的Error不能触发Next matchSource。
                    file.target.delete()
                    coroutineContext.ensureActive()
                    failure = e
                }
            }
            failure?.let { throw it }
            update(key, run) { run.sizes[index] = file.target.length(); run.done[index] = run.sizes[index] }
        }
        run.current = null
    }

    private fun alreadyVerified(file: DownloadFile): Boolean {
        if (!file.target.isFile) return false
        return try {
            file.verify(file.target)
            true
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            file.target.delete()
            false
        }
    }

    /** 只Change还在跑的这个任务的进度;被CancelorUse掉后迟到的回调不覆盖NewStatus。 */
    private inline fun update(key: String, run: Run, change: () -> Unit) {
        synchronized(this) {
            if (runs[key] !== run) return
            change()
            flow(key).value = progress(run, DownloadPhase.Downloading)
        }
    }

    private fun progress(run: Run, phase: DownloadPhase, error: Throwable? = null) = DownloadProgress(
        phase,
        run.done.sum(),
        if (run.sizes.any { it < 0 }) -1 else run.sizes.sum(),
        error,
    )

    private fun flow(key: String) = flows.getOrPut(key) { MutableStateFlow(DownloadProgress(DownloadPhase.Idle, 0, -1)) }

    companion object {
        private const val PART = ".part"

        /** 把 [url] Down到 [file]:边Down边报进度(已Down", "总共,不知道总共为 -1);不是 2xx", "or没Down完整就抛错,不留目标Files。 */
        suspend fun fetch(http: OkHttpClient, url: String, file: File, onCall: (Call) -> Unit = {}, progress: (Long, Long) -> Unit) {
            val part = File(file.path + PART)
            try {
                val call = http.newCall(Request.Builder().url(url).build())
                onCall(call)
                coroutineContext.ensureActive()
                call.execute().use { resp ->
                    if (!resp.isSuccessful) throw IOException("HTTP ${resp.code}")
                    val body = resp.body ?: throw IOException("empty body")
                    val size = body.contentLength()
                    var done = 0L
                    progress(0, size)
                    body.byteStream().use { input ->
                        part.outputStream().use { out ->
                            val buf = ByteArray(64 * 1024)
                            while (true) {
                                coroutineContext.ensureActive()
                                val n = input.read(buf)
                                if (n < 0) break
                                out.write(buf, 0, n)
                                done += n
                                progress(done, size)
                            }
                        }
                    }
                    if (size >= 0 && done != size) throw IOException("incomplete download")
                }
                coroutineContext.ensureActive()
                if (!part.renameTo(file)) throw IOException("cannot move download")
            } finally {
                part.delete()
            }
        }
    }
}
