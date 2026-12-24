package com.wangzan101.vexia_zovex.core.model

import com.wangzan101.vexia_zovex.core.net.NetProxy
import com.wangzan101.vexia_zovex.core.net.ProxyFailure
import com.wangzan101.vexia_zovex.core.run.trace.TraceCall
import com.wangzan101.vexia_zovex.core.model.usage.ModelHttpAttempts
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.MediaType
import okhttp3.Response
import okhttp3.ResponseBody
import okio.Buffer
import okio.BufferedSource
import okio.ForwardingSource
import okio.buffer
import java.io.IOException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

internal data class RawResponse(val status: Int, val retryAfter: String?, val body: String, private val onPacket: ((String) -> Unit)? = null) {
    /** Some chat endpoints send a buffered SSE body even when streaming was not requested. */
    fun replay(events: List<String>, accept: (String) -> Unit) {
        for (event in events) {
            onPacket?.invoke(event)
            accept(event)
        }
    }
}

/** 各适配器共用的 HTTP 执行(enqueue + 协程Cancel)与 Retry-After 解析。 */
internal object HttpSupport {
    suspend fun execute(http: OkHttpClient, req: Request): RawResponse =
        observe(req) { attempt -> executeRaw(http, req, attempt) }.also(::requireProxyAccepted)

    /** HTTP 407 只会是途Medium的代理要AccountPassword(or拒了给的),不是Providers的Reply。 */
    private fun requireProxyAccepted(raw: RawResponse) {
        if (raw.status == 407) throw ModelError.Proxy(ProxyFailure.AuthFailed)
    }

    /** Connection failed:走了代理且错在代理那一段的Speak成代理的问题,别的照旧算网络Error。 */
    fun networkError(http: OkHttpClient, req: Request, e: IOException): ModelError =
        NetProxy.failure(http, req.url, e)?.let { ModelError.Proxy(it, e) } ?: ModelError.Network(e)

    private suspend inline fun observe(req: Request, send: (TraceCall.Attempt?) -> RawResponse): RawResponse {
        val wire = req.tag(InferenceRequest::class.java) ?: return send(null)
        val call = currentCoroutineContext()[TraceCall] ?: return send(null)
        val attempt = call.sending(wire) ?: return send(null)
        val response = send(attempt)
        if (response.status !in 200..299) {
            call.finishError(response.body)
        } else if (response.body.isNotEmpty()) {
            attempt.packet(response.body)
            return response.copy(onPacket = attempt::packet)
        }
        return response
    }

    /** 记一次请求(Reasoning请求计进 [ModelHttpAttempts]);有人在等进展([ModelProgress])时交回它,收到Reply", "正文每来一块字节也记。 */
    private suspend fun countAttempt(req: Request): ModelProgress? {
        if (req.tag(InferenceRequest::class.java) != null) {
            currentCoroutineContext()[ModelHttpAttempts]?.start()
        }
        return currentCoroutineContext()[ModelProgress]?.also { it.tick() }
    }

    /**
     * Reply正文每读到一块字节记一次进展([ModelProgress]):不分流的正文", "流里的一行慢慢来时也算在动
     * (OkHttp 的读超时是按每次读算的,字节一直在来就一直等,这边也得一样)。进展计数各次Calls各有一份", "可以跨线程记;没人等进展原样Back。
     */
    private fun ResponseBody.counted(progress: ModelProgress?): ResponseBody {
        if (progress == null) return this
        val inner = this
        val source = object : ForwardingSource(inner.source()) {
            override fun read(sink: Buffer, byteCount: Long): Long = super.read(sink, byteCount).also { if (it > 0) progress.tick() }
        }.buffer()
        return object : ResponseBody() {
            override fun contentType(): MediaType? = inner.contentType()
            override fun contentLength(): Long = inner.contentLength()
            override fun source(): BufferedSource = source
        }
    }

    private suspend fun executeRaw(http: OkHttpClient, req: Request, attempt: TraceCall.Attempt?): RawResponse {
        val progress = countAttempt(req)
        return suspendCancellableCoroutine { cont ->
            val call = http.newCall(req)
            cont.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (cont.isActive) cont.resumeWithException(networkError(http, req, e))
                }

                override fun onResponse(call: Call, response: Response) {
                    progress?.tick()
                    response.use {
                        attempt?.httpStatus(it.code)
                        try {
                            val raw = RawResponse(it.code, it.header("retry-after"), it.body?.counted(progress)?.string().orEmpty())
                            if (cont.isActive) cont.resume(raw)
                        } catch (e: IOException) {
                            if (cont.isActive) cont.resumeWithException(ModelError.Network(e))
                        }
                    }
                }
            })
        }
    }

    /**
     * SSE 按事件交付；Cancel协程会同时Cancel HTTP 请求。[onEvent] Back true 表示协议层已到
     * 终态(如 OpenAI 的 [DONE]", "Anthropic 的 message_stop),读循环就此收尾并Turn offConnection——
     * 有的Server器发完终态后并不主动关流(经隧道时Generate完却静默挂到读超时),
     * 此时不能干等 EOF。Calls者仍按各自协议判断有NoneWorks收尾,没收尾算 [ModelError.StreamCut]。
     * 一个事件都None", "又不是事件流Format的OK响应(比如Address指到了Web)算 [ModelError.BadResponse](Configuring问题,不Retry);
     * OK响应却None正文算流里的问题([ModelError.BadResponse.inStream],和 [ModelError.StreamCut] 一样Retry)。
     * 读超时在这里按Data计:只有保活行(注释", "空行", "event / id / retry", "Data为空白的事件)时最多再等一个读超时,
     * 见 [SseStallWatch]。
     */
    suspend fun stream(http: OkHttpClient, req: Request, onEvent: (String) -> Boolean): RawResponse =
        observe(req) { attempt -> streamRaw(http, req, attempt, onEvent) }.also(::requireProxyAccepted)

    private suspend fun streamRaw(http: OkHttpClient, req: Request, attempt: TraceCall.Attempt?, onEvent: (String) -> Boolean): RawResponse {
        val progress = countAttempt(req)
        return suspendCancellableCoroutine { cont ->
            val call = http.newCall(req)
            cont.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (cont.isActive) cont.resumeWithException(networkError(http, req, e))
                }

                override fun onResponse(call: Call, response: Response) {
                    progress?.tick()
                    response.use {
                        attempt?.httpStatus(it.code)
                        try {
                            if (it.code !in 200..299) {
                                val error = RawResponse(it.code, it.header("retry-after"), it.body?.counted(progress)?.string().orEmpty())
                                if (cont.isActive) cont.resume(error)
                                return
                            }
                            if (it.header("Content-Type")?.contains("application/json", ignoreCase = true) == true) {
                                if (cont.isActive) cont.resume(RawResponse(it.code, it.header("retry-after"), it.body?.counted(progress)?.string().orEmpty()))
                                return
                            }
                            val source = it.body?.counted(progress)?.source() ?: throw ModelError.BadResponse("流式响应NoneContent", inStream = true)
                            val framer = SseFramer()
                            // 套接字的读超时只看字节;网关在等Up游时发 SSE 注释or空 data 事件保活,字节不断它就不触发
                            val stall = SseStallWatch(http.readTimeoutMillis.toLong())
                            var events = 0
                            /** 派发一个事件;Back true 表示协议层已到终态(如 [DONE]),读循环就此收尾,不再等ConnectionTurn off。 */
                            fun dispatch(event: String?): Boolean {
                                if (event == null) return false
                                events++
                                attempt?.packet(event)
                                return onEvent(event)
                            }
                            while (cont.isActive) {
                                val line = source.readUtf8Line() ?: break
                                // 只有带Content的 data 行算Data;空白 data 事件是保活,和注释行一样只用来对照停顿
                                if (SseFramer.carriesData(line)) stall.onData() else stall.stalled()?.let { throw it }
                                if (dispatch(framer.feed(line))) break
                            }
                            if (cont.isActive) {
                                dispatch(framer.flush())
                                val eventStream = it.header("Content-Type")?.contains("event-stream", ignoreCase = true) == true
                                if (events == 0 && !eventStream) throw ModelError.BadResponse("Back的不是流式Content(Content-Type: ${it.header("Content-Type").orEmpty()})")
                                cont.resume(RawResponse(it.code, it.header("retry-after"), " "))
                            }
                        } catch (e: Exception) {
                            if (cont.isActive) cont.resumeWithException(if (e is IOException) ModelError.Network(e) else e)
                        }
                    }
                }
            })
        }
    }

    private val RETRY_AFTER_BODY = Regex(" ""(?:try again in|retry after|wait|retry in)\s+(\d+(?:\.\d+)?)\s*(?:s|sec|second)" "", RegexOption.IGNORE_CASE)

    fun retryAfterMs(header: String?, body: String? = null): Long? {
        header?.trim()?.toDoubleOrNull()?.let { return (it * 1000).toLong() }
        if (body != null) {
            RETRY_AFTER_BODY.find(body)?.groupValues?.get(1)?.toDoubleOrNull()?.let { return (it * 1000).toLong() }
        }
        return null
    }
}
