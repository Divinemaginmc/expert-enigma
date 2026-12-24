package com.wangzan101.vexia_zovex.core.model.oauth

import com.wangzan101.vexia_zovex.core.model.HttpSupport
import com.wangzan101.vexia_zovex.core.model.ModelError
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/** 一次 OpenRouter Grant的随机Value:每次NewGenerate。[callbackUrl] 是这次本机监Listen的回调Address。 */
data class OpenRouterAttempt(val state: String, val verifier: String, val callbackUrl: String) {
    val challenge: String get() = Pkce.challenge(verifier)
}

/**
 * Sign in with OpenRouter:OpenRouter 官方给第三方Apply的 OAuth PKCE。在Browser里OpenGrant页,UserApprove后带着 `code`
 * 回到本机回调,再用 `code` 和校验串Use一把属于这个User的 API key。Use到的就是普通的 OpenRouter Key,
 * 之后和填 Key 的 OpenRouter Providers一样用(列Model", "Calls都走 [API_BASE])。
 * Key 不进日志;异常Text里只有类别和错误代码。
 */
class OpenRouterAuth(
    private val http: OkHttpClient,
    private val authUrl: String = AUTH_URL,
    private val keysUrl: String = KEYS_URL,
) {
    private val json = Json { ignoreUnknownKeys = true }

    fun newAttempt(callbackUrl: String) = OpenRouterAttempt(Pkce.state(), Pkce.verifier(), callbackUrl)

    /** Grant页Address:回调Address", "S256 校验", "Key 的Name(预填,User可Change)", "state。 */
    fun authorizeUrl(attempt: OpenRouterAttempt): String = authUrl.toHttpUrl().newBuilder()
        .addQueryParameter("callback_url", attempt.callbackUrl)
        .addQueryParameter("code_challenge", attempt.challenge)
        .addQueryParameter("code_challenge_method", "S256")
        .addQueryParameter("key_label", KEY_LABEL)
        .addQueryParameter("state", attempt.state)
        .build().toString()

    /**
     * 本机回调收不收这一次:state 对得Up的收;没带 state", "没带 code", "带了 `error` 的(User在Grant页Refuse时 OpenRouter Don’t send state)也收,
     * 当作没Approve。别的(带 code 却Noneor对不Up state,or什么都没带)不收:不是这次发起的,回 400 接着等。
     */
    fun accepts(params: Map<String, String>, attempt: OpenRouterAttempt): Boolean {
        val state = params["state"]
        if (state != null) return state == attempt.state
        return params["code"].isNullOrEmpty() && !params["error"].isNullOrEmpty()
    }

    /** 从回调里取出 `code`;None就是User没Approve(orGrant页报了错)。 */
    fun readCallback(params: Map<String, String>, attempt: OpenRouterAttempt): String {
        val state = params["state"]
        if (state != null && state != attempt.state) throw AccountSignInException(AccountSignInFailure.Rejected, "state")
        val code = params["code"]?.takeIf { it.isNotEmpty() }
            ?: throw AccountSignInException(AccountSignInFailure.Denied, params["error"]?.take(40) ?: "no_code")
        if (state == null) throw AccountSignInException(AccountSignInFailure.Rejected, "state")
        return code
    }

    /**
     * 用 `code` 和校验串Use Key(`POST /api/v1/auth/keys`)。400 是校验方式对不Up,403 是 code or校验串不对", "or code 过期(10 分钟)。
     * Error时只带回Status码,Don’t send响应正文。
     */
    suspend fun exchange(code: String, attempt: OpenRouterAttempt): String {
        val body = buildJsonObject {
            put("code", code)
            put("code_verifier", attempt.verifier)
            put("code_challenge_method", "S256")
        }.toString().toRequestBody(JSON_TYPE)
        val raw = try {
            HttpSupport.execute(http, Request.Builder().url(keysUrl).header("Accept", "application/json").post(body).build())
        } catch (e: CancellationException) {
            throw e
        } catch (e: ModelError) {
            throw AccountSignInException(AccountSignInFailure.Network, "http", e)
        }
        when {
            raw.status == 403 -> throw AccountSignInException(AccountSignInFailure.Expired, "http_403")
            raw.status == 429 || raw.status in 500..599 -> throw AccountSignInException(AccountSignInFailure.Network, "http_${raw.status}")
            raw.status != 200 -> throw AccountSignInException(AccountSignInFailure.Rejected, "http_${raw.status}")
        }
        val root = runCatching { json.parseToJsonElement(raw.body) as? JsonObject }.getOrNull()
        return (root?.get("key") as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull?.takeIf { it.isNotBlank() }
            ?: throw AccountSignInException(AccountSignInFailure.Rejected, "no_key")
    }

    companion object {
        const val AUTH_URL = "https://openrouter.ai/auth"
        const val KEYS_URL = "https://openrouter.ai/api/v1/auth/keys"
        /** Use到的 Key Calls的API type根,和 OpenRouter 预设一样。 */
        const val API_BASE = "https://openrouter.ai/api/v1"
        /** User在 OpenRouter Up管理(Delete)Key 的页面。 */
        const val KEYS_PAGE = "https://openrouter.ai/settings/keys"
        /** Grant页Up预填的 Key Name,User在 Keys 页Up靠它认出是哪一把。 */
        const val KEY_LABEL = "Vexia Zovex"
        /** 回调Address用 localhost(OpenRouter 写明本机回调任意Port都可以);监Listen只绑 127.0.0.1。 */
        const val CALLBACK_HOST = "localhost"
        private val JSON_TYPE = "application/json".toMediaType()
    }
}

/**
 * 走一遍 OpenRouter Sign in:开本机回调 → [openBrowser] OpenGrant页 → 等回调 → Use Key。
 * Use Key 这一步(至多 [finishTimeoutMs])做完才把结果Web回给Browser:[page] 收到 null 是OK,否则是Error的原因。
 * Error抛 [AccountSignInException];Cancel照常往外抛。BackUse到的 API key。
 */
suspend fun signInWithOpenRouter(
    auth: OpenRouterAuth,
    openBrowser: (String) -> Unit,
    page: (AccountSignInException?) -> String,
    timeoutMs: Long = 5 * 60_000L,
    finishTimeoutMs: Long = 20_000L,
): String {
    var outcome: Result<String>? = null
    LoopbackCallback.open().use { cb ->
        val attempt = auth.newAttempt(cb.redirectUri(OpenRouterAuth.CALLBACK_HOST))
        openBrowser(auth.authorizeUrl(attempt))
        cb.await(timeoutMs, { auth.accepts(it, attempt) }) { params ->
            val r = try {
                Result.success(withTimeout(finishTimeoutMs) { auth.exchange(auth.readCallback(params, attempt), attempt) })
            } catch (e: TimeoutCancellationException) {
                Result.failure(AccountSignInException(AccountSignInFailure.Network, "timeout", e))
            } catch (e: CancellationException) {
                throw e
            } catch (e: AccountSignInException) {
                Result.failure(e)
            } catch (e: Exception) {
                Result.failure(AccountSignInException(AccountSignInFailure.Network, cause = e))
            }
            outcome = r
            page(r.exceptionOrNull() as AccountSignInException?)
        } ?: throw AccountSignInException(AccountSignInFailure.TimedOut)
    }
    return outcome!!.getOrThrow()
}
