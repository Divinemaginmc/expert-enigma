package com.wangzan101.vexia_zovex.core.model

import kotlinx.coroutines.CancellationException

/**
 * Up游拒了这把密钥:HTTP Status(429 限流;401/403 None效or被封)和它建议的冷却。
 * [record] 为假时只在这次请求里UseDown一把没试过的,不在池里记账(不冷却", "不标耗尽):这把对别的Model可能还OK用。
 */
data class KeyRejection(val status: Int, val retryAfterMs: Long?, val record: Boolean = true)

/**
 * 一次请求里每把密钥用Down来的结果交给密钥池记账,所有轮Use入口(见 [withKeyRotation]", "[withKeyRotationOnFailure])都经这里报:
 * 被Up游拒了报 [rejected](429 冷却", "401/403 耗尽),用OK了报 [accepted](之前被标成Rejected/冷却的这把Restore成Ready)。
 * 池只靠Error记账", "不ListenOK时,一把被标耗尽的密钥哪怕后来落回它并用OK了也一直挂着「Rejected」。
 */
fun interface KeyLedger {
    fun rejected(key: String, retryAfterMs: Long?, status: Int)
    fun accepted(key: String) {}
}

/**
 * 一次逻辑请求按密钥池轮Use:[send] 的结果经 [rejectionOf] 判为「这把密钥被拒」时,要记账的([KeyRejection.record])先交 [ledger]
 * (接线处按Status码记 429 冷却or 401/403 耗尽),再向 [nextKey] 要Down一把Resend;每把密钥最多试一次,
 * 池里None别的Ready密钥就把Last一次的结果原样交回。[succeeded] 判为OK的结果把这把记成用OK了([KeyLedger.accepted])。
 * 预算", "Cancel与网络错误不在这里处理。
 */
suspend fun <T> withKeyRotation(
    nextKey: () -> String?,
    ledger: KeyLedger?,
    rejectionOf: (T) -> KeyRejection?,
    succeeded: (T) -> Boolean,
    send: suspend (String?) -> T,
): T {
    var key = nextKey()
    val attempted = mutableSetOf(key)
    while (true) {
        val result = send(key)
        val rejection = rejectionOf(result)
        if (rejection == null) {
            if (key != null && succeeded(result)) ledger?.accepted(key)
            return result
        }
        if (key == null || ledger == null) return result
        if (rejection.record) ledger.rejected(key, rejection.retryAfterMs, rejection.status)
        val next = nextKey()
        if (next.isNullOrBlank() || !attempted.add(next)) return result
        key = next
    }
}

/**
 * Conversations适配器那条路:先把 HTTP 错误按适配器自己的Speak法映射成 [ModelError]([mapError]),再交 [keyRejectionOf] 判这把密钥是不是被拒。
 * 被拒且不是冷却(429)的,记账带Up游原样的Status码。
 */
internal suspend fun requestWithKeyRotation(
    nextKey: () -> String?,
    ledger: KeyLedger?,
    mapError: (status: Int, retryAfter: String?, body: String) -> ModelError,
    send: suspend (String?) -> RawResponse,
): RawResponse = withKeyRotation(nextKey, ledger, { response ->
    if (response.status in 200..299) null
    else keyRejectionOf(mapError(response.status, response.retryAfter, response.body))
        ?.let { if (it.status == 429) it else it.copy(status = response.status) }
}, { it.status in 200..299 }, send)

/**
 * 「这把密钥被拒", "该UseDown一把」的唯一判定,所有轮Use入口(Conversations适配器", "Images/Read aloud/Video/决策/转写", "Search接地)都经这里。
 * 沿 cause 链找 [ModelError]:Voice层会把它Package一层再抛。
 * - 鉴权Error [ModelError.Auth](含 Gemini 对失效密钥回的 400 + API_KEY_INVALID)→ 401,池里标耗尽;
 * - 限流 [ModelError.RateLimited]", "额度/余额用完 [ModelError.QuotaExceeded]", "这个Account在该ModelUp额度为零
 *   (429 的 [ModelError.ModelNotAvailable])→ 429,池里冷却:限流和额度都按Account算,Use一把可能就OK,过一阵也可能Restore;
 * - 这个Account没开通or没Permissions用这个Model(403 的 [ModelError.ModelNotAvailable])→ 这次请求UseDown一把没试过的(可能是别的Account),
 *   池里不记账:这把对别的Model照样能用;
 * - 各家映射认不出", "原样留着Status的 401/403/429([ModelError.Server])照Status记。
 * Model不存在(404)", "请求Invalid arguments(400)", "网络和Server端故障都不是这把密钥的问题,不Use。
 */
fun keyRejectionOf(error: Throwable): KeyRejection? = generateSequence(error) { it.cause }
    .take(MAX_CAUSE_DEPTH)
    .firstNotNullOfOrNull { cause ->
        when (cause) {
            is ModelError.Auth -> KeyRejection(401, null)
            is ModelError.RateLimited -> KeyRejection(429, cause.retryAfterMs)
            is ModelError.QuotaExceeded -> KeyRejection(429, null)
            is ModelError.ModelNotAvailable -> when (cause.status) {
                429 -> KeyRejection(429, null)
                403 -> KeyRejection(403, null, record = false)
                else -> null
            }
            is ModelError.Server -> cause.status.takeIf { it in REJECTED_KEY_STATUSES }?.let { KeyRejection(it, null) }
            else -> null
        }
    }

private val REJECTED_KEY_STATUSES = setOf(401, 403, 429)
private const val MAX_CAUSE_DEPTH = 8

/**
 * 不经 [RawResponse]", "直接把Error抛出来的Calls(Images", "Read aloud", "决策", "Video等)按密钥池轮Use:
 * [send] 抛出的异常经 [keyRejectionOf] 判为「这把密钥被拒」时,先交 [ledger] 记账,再向 [nextKey] 要Down一把Resend;
 * [send] WorksBack就把这把记成用OK了([KeyLedger.accepted]);
 * 每把密钥最多试一次,池里None别的Ready密钥就把Last一次的异常原样抛回。别的异常(预算", "Cancel", "网络", "参数)照常抛。
 * [mayRetry] 为假时(比如流式Read aloud已经交出了Sound)不再Use密钥Resend,异常原样抛出。
 */
suspend fun <T> withKeyRotationOnFailure(
    nextKey: () -> String?,
    ledger: KeyLedger?,
    mayRetry: () -> Boolean = { true },
    send: suspend (String?) -> T,
): T {
    var key = nextKey()
    val attempted = mutableSetOf(key)
    while (true) {
        val failure = try {
            val result = send(key)
            key?.let { ledger?.accepted(it) }
            return result
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            e
        }
        val rejection = keyRejectionOf(failure)
        if (rejection == null || key == null || ledger == null || !mayRetry()) throw failure
        if (rejection.record) ledger.rejected(key, rejection.retryAfterMs, rejection.status)
        val next = nextKey()
        if (next.isNullOrBlank() || !attempted.add(next)) throw failure
        key = next
    }
}
