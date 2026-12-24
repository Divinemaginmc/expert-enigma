package com.wangzan101.vexia_zovex.core.model

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.UnknownHostException
import java.util.Base64

/**
 * 火山方舟 Seedance 适配器(API type见方舟文档「创建 / 查询 / CancelorDeleteVideoGenerate任务」):
 * POST `/contents/generations/tasks` Submit(参数放在 body 里,强校验);GET `.../tasks/{id}` 轮询,
 * Status queued / running / succeeded / failed / cancelled / expired;OK后 `content.video_url` 是 24 hours内有效的DownloadAddress,交给Calls方立即Download。
 *
 * 计费安全:
 * - Submit不AutomaticResend(关掉 OkHttp 的Connection failedRetry);请求Send后Connection断了抛 [VideoModelError.Unconfirmed],不让Up层当作没Submit。
 * - 请求里带 `execution_expires_after`(文档Allow的最SmallValue 1 Small时):本地Discard了的任务,Queue太久会被Providers自己终止,不会隔几天才跑。
 * - 轮询有总时限 [timeoutMs];偶发的网络 / 5xx / 限流容忍 [MAX_POLL_ERRORS] 次,不因一次抖动丢Down已在计费的任务。
 * - Submit之后因Cancel", "超时orError不再等时,尽力发一次 DELETE:文档写明只有 queued 的任务能Cancel(不再计费),
 *   running 的Cancel不了", "Providers那边会跑完;终态任务的 DELETE 只删Records。DELETE Error不影响原来的结果。
 */
class ArkSeedanceModel(
    baseUrl: String,
    private val apiKey: String,
    private val model: String,
    override val capabilities: VideoCapabilities,
    private val http: OkHttpClient,
    private val headers: Map<String, String> = emptyMap(),
    private val pollMs: Long = 5_000,
    private val timeoutMs: Long = 30 * 60_000,
    private val keySupplier: (() -> String?)? = null,
    /** 每把密钥的结果交给密钥池记账:被拒(429/401/403)带Up HTTP Status码,用OK了报一声(见 [KeyLedger])。 */
    private val keyLedger: KeyLedger? = null,
) : VideoModel {
    override val name: String get() = model
    private val root = baseUrl.trimEnd('/')
    private val json = Json { ignoreUnknownKeys = true }
    private val jsonType = "application/json".toMediaType()

    private fun resolveKey(): String = keySupplier?.invoke()?.takeIf { it.isNotBlank() } ?: apiKey

    /** Submit用的客户端:Connection failed不由 OkHttp 悄悄Resend,免得一次Generate建出两个付费任务。 */
    private val submitHttp = http.newBuilder().retryOnConnectionFailure(false).build()

    override suspend fun generate(request: VideoRequest, onProgress: suspend (VideoJobStage) -> Unit): VideoOutput {
        check(request)
        // 任务建OK之后查询", "Cancel都用Submit时那把密钥:Use一把去查,Providers认的不是同一个任务
        val submitted = submit(request)
        val jobId = submitted.jobId
        val outcome = try {
            onProgress(VideoJobStage.Submitted)
            withTimeoutOrNull(timeoutMs) { poll(jobId, submitted.key, onProgress) }
        } catch (e: CancellationException) {
            abandon(jobId, submitted.key)
            throw e
        } catch (e: Exception) {
            if (!e.isTerminal()) abandon(jobId, submitted.key)
            throw e
        }
        if (outcome == null) {
            abandon(jobId, submitted.key)
            throw VideoModelError.Timeout("video job did not finish within ${timeoutMs / 60_000} minutes")
        }
        return VideoOutput(
            url = outcome.url, jobId = jobId,
            durationMs = (outcome.durationSec ?: request.durationSec).toLong() * 1000L,
        )
    }

    /** 按文档的 body 形状建Submit请求;单测直接核对它。 */
    internal fun submitBody(request: VideoRequest): JsonObject = buildJsonObject {
        put("model", model)
        putJsonArray("content") {
            add(buildJsonObject { put("type", "text"); put("text", request.prompt) })
            request.firstFrame?.let { bytes ->
                add(buildJsonObject {
                    put("type", "image_url")
                    putJsonObject("image_url") {
                        val mime = (request.firstFrameMime ?: "image/jpeg").lowercase()
                        put("url", "data:$mime;base64,${Base64.getEncoder().encodeToString(bytes)}")
                    }
                    put("role", "first_frame")
                })
            }
        }
        put("ratio", if (request.firstFrame != null && capabilities.firstFrameKeepsAspect) ADAPTIVE else request.aspect)
        put("duration", request.durationSec)
        put("resolution", request.resolution)
        if (capabilities.supportsAudio) put("generate_audio", true)
        put("execution_expires_after", EXPIRES_AFTER_SEC)
    }

    /**
     * Submit:密钥池里的一把被拒(429/401/403)时记账并UseDown一把Resend;网络断开", "Submit结果不Confirm([VideoModelError.Unconfirmed])
     * 不是密钥的事,照旧抛,不让Up层当作没Submit而Resend。
     */
    private suspend fun submit(request: VideoRequest): Submitted = withKeyRotationOnFailure(::resolveKey, keyLedger) { key ->
        val req = Request.Builder().url("$root/contents/generations/tasks")
            .post(submitBody(request).toString().toRequestBody(jsonType))
            .build().withHeaders(headers, key)
        val submitted = try {
            HttpSupport.execute(submitHttp, req)
        } catch (e: ModelError.Network) {
            // 连不Up(域名", "RefuseConnection", "None路由)Speak明请求没Send去;别的断开(超时", "读到一半)不知道Providers建没建任务
            if (e.cause.isNotSent()) throw e
            throw VideoModelError.Unconfirmed(e)
        }
        if (submitted.status !in 200..299) throw ModelHttp.openAiError(submitted.status, submitted.retryAfter, submitted.body, model)
        Submitted(parseJobId(submitted.body), key.orEmpty())
    }

    /** 建OK任务和建它用的那把密钥。 */
    private class Submitted(val jobId: String, val key: String)

    private class Done(val url: String, val durationSec: Int?)

    private suspend fun poll(jobId: String, key: String, onProgress: suspend (VideoJobStage) -> Unit): Done {
        var last: VideoJobStage = VideoJobStage.Submitted
        var errors = 0
        while (true) {
            delay(pollMs)
            val r = try {
                HttpSupport.execute(http, task(jobId).get().build().withHeaders(headers, key))
            } catch (e: ModelError) {
                if (e.isTransient() && ++errors <= MAX_POLL_ERRORS) continue
                throw e
            }
            if (r.status !in 200..299) {
                val error = ModelHttp.openAiError(r.status, r.retryAfter, r.body, model)
                if (error.isTransient() && ++errors <= MAX_POLL_ERRORS) continue
                throw error
            }
            errors = 0
            val task = parseTask(r.body)
            when (val status = (task["status"] as? JsonPrimitive)?.contentOrNull) {
                "succeeded" -> {
                    val url = ((task["content"] as? JsonObject)?.get("video_url") as? JsonPrimitive)?.contentOrNull
                        ?: throw VideoModelError.BadResponse("no content.video_url")
                    return Done(url, (task["duration"] as? JsonPrimitive)?.intOrNull?.takeIf { it > 0 })
                }
                "failed" -> throw VideoModelError.Failed(parseError(task))
                "cancelled" -> throw VideoModelError.Failed("video task was cancelled")
                "expired" -> throw VideoModelError.Timeout("video task expired")
                else -> {
                    val stage = status?.let(::stageOf)
                    if (stage != null && stage != last) {
                        last = stage
                        onProgress(stage)
                    }
                }
            }
        }
    }

    /** 尽力Cancel:不等太久", "不被Cancel打断", "Error也不抛。 */
    private suspend fun abandon(jobId: String, key: String) {
        withContext(NonCancellable) {
            withTimeoutOrNull(CANCEL_TIMEOUT_MS) { runCatching { HttpSupport.execute(http, task(jobId).delete().build().withHeaders(headers, key)) } }
        }
    }

    private fun task(jobId: String): Request.Builder = Request.Builder().url("$root/contents/generations/tasks/$jobId")

    private fun check(request: VideoRequest) {
        if (request.prompt.isBlank()) throw VideoModelError.Unsupported("prompt is empty")
        if (request.durationSec !in capabilities.durations) throw VideoModelError.Unsupported("duration ${request.durationSec}s is not supported")
        if (request.aspect !in capabilities.aspects) throw VideoModelError.Unsupported("aspect ${request.aspect} is not supported")
        if (request.resolution !in capabilities.resolutions) throw VideoModelError.Unsupported("resolution ${request.resolution} is not supported")
        if (request.firstFrame != null && !capabilities.supportsFirstFrame) throw VideoModelError.Unsupported("this model does not support a first frame")
    }

    private fun parseJobId(body: String): String {
        val root = runCatching { json.parseToJsonElement(body).jsonObject }.getOrElse { throw VideoModelError.BadResponse("bad submit response") }
        return (root["id"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() } ?: throw VideoModelError.BadResponse("no task id")
    }

    private fun parseTask(body: String): JsonObject =
        runCatching { json.parseToJsonElement(body).jsonObject }.getOrElse { throw VideoModelError.BadResponse("bad poll response") }

    private fun parseError(task: JsonObject): String {
        val error = task["error"] as? JsonObject
        val message = (error?.get("message") as? JsonPrimitive)?.contentOrNull
        val code = (error?.get("code") as? JsonPrimitive)?.contentOrNull
        return listOfNotNull(code, message).joinToString(": ").take(300).ifBlank { "video task failed" }
    }

    companion object {
        private const val CANCEL_TIMEOUT_MS = 5_000L
        private const val MAX_POLL_ERRORS = 5
        private const val ADAPTIVE = "adaptive"

        /** `execution_expires_after` 的取Value范围是 [3600, 259200] 秒(Default 48 Small时);取最SmallValue。 */
        internal const val EXPIRES_AFTER_SEC = 3_600

        /** 方舟任务Status → 进度;终态和不认识的Status为 null。 */
        internal fun stageOf(status: String): VideoJobStage? = when (status) {
            "queued" -> VideoJobStage.Queued
            "running" -> VideoJobStage.Running
            else -> null
        }

        private fun Throwable?.isNotSent(): Boolean =
            this is UnknownHostException || this is ConnectException || this is NoRouteToHostException

        /** Providers已给出终态:任务不会再跑,NoneCancel。 */
        private fun Exception.isTerminal(): Boolean = this is VideoModelError.Failed || this is VideoModelError.Timeout

        private fun ModelError.isTransient(): Boolean =
            this is ModelError.Network || this is ModelError.RateLimited || (this is ModelError.Server && status >= 500)
    }
}
