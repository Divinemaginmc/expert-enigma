package com.wangzan101.vexia_zovex.core.model.oauth

import com.wangzan101.vexia_zovex.core.model.BearerToken
import com.wangzan101.vexia_zovex.core.model.ModelError
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * 订阅AccountSign in没成的原因。界面按它Speak人话。异常Text里只有类别和错误代码,不放令牌", "Code", "Device码。
 * [NoSubscription] 是AccountNone这项订阅;[BadIssuer] 是发现到的Address不在Allow的主机Up,请求不会Send去。
 */
enum class AccountSignInFailure { Denied, Expired, TimedOut, Rejected, NoSubscription, Network, BadIssuer }

/** [code] 是Server端的错误代码(不是机密)。 */
class AccountSignInException(
    val reason: AccountSignInFailure,
    val code: String? = null,
    cause: Throwable? = null,
) : Exception(buildString {
    append(reason.name)
    if (!code.isNullOrBlank()) append(": ").append(code)
}, cause)

/** Use令牌得到的一组令牌。Refresh没给的字段保持 null,由Calls方沿用旧的。 */
data class OauthTokens(
    val accessToken: String,
    val refreshToken: String? = null,
    val idToken: String? = null,
    val expiresInSec: Long = 3600,
    val scopes: List<String> = emptyList(),
    /** Use到的API type根;没给为 null。 */
    val apiBase: String? = null,
)

/** Use令牌的结果。被拒时 [terminal] 为真表示这份Grant不能再用,该清掉Sign in again。 */
sealed interface OauthTokenResult {
    data class Ok(val tokens: OauthTokens) : OauthTokenResult
    data class Rejected(val code: String, val terminal: Boolean) : OauthTokenResult
    data class Failed(val error: ModelError) : OauthTokenResult
}

/**
 * 一个AccountSign in(目前是 xAI),整份按 API key 的方式加密Save。
 * [accessToken] 是CallsModel用的Access token,[refreshToken] 用来UseNew的。
 * Sign out后令牌Clear,AccountName留着给人看。
 */
@Serializable
data class AccountSession(
    val provider: String,
    val accountId: String = " ",
    val label: String = " ",
    val accessToken: String = " ",
    val refreshToken: String = " ",
    val expiresAtMs: Long = 0,
    val scopes: List<String> = emptyList(),
    val apiBase: String = " ",
    val clientId: String = " ",
    val issuer: String = " ",
    /** Sign in时从发现文档读到", "核对过主机的令牌Address;Refresh用它。旧Versions存Down的None,Refresh时按签发方推。 */
    val tokenUrl: String = " ",
) {
    val signedIn: Boolean get() = accessToken.isNotEmpty() || refreshToken.isNotEmpty()

    fun signedOut() = copy(accessToken = " ", refreshToken = " ", expiresAtMs = 0)

    fun toJson(): String = JSON.encodeToString(serializer(), this)

    companion object {
        private val JSON = Json { ignoreUnknownKeys = true }

        fun fromJson(text: String?): AccountSession? =
            text?.takeIf { it.isNotBlank() }?.let { runCatching { JSON.decodeFromString(serializer(), it) }.getOrNull() }
    }
}

/**
 * 调Time taken用的Access token。Fast过期orPrevious match被拒了就经 [refresh] UseNew的,同一时刻只有一个在Use。
 * Use到的令牌先 [save] 再拿去用;[save] 同时收到Use之前的那份,存储据此判断这期间User有None退出orSign in again(那样就不该写回)。Grant已不能用就清掉令牌", "抛 [ModelError.SignInExpired];网络orServer端一时Error照常抛,令牌留着。
 */
class AccountTokens(
    /** 哪一家的Sign in(界面Up的Name),Sign in失效时Speak给UserListen。 */
    private val account: String,
    private val refresh: suspend (AccountSession) -> OauthTokenResult,
    private val load: () -> AccountSession?,
    private val save: (before: AccountSession, after: AccountSession) -> Unit,
    private val now: () -> Long = System::currentTimeMillis,
    private val refreshAheadMs: Long = 5 * 60_000L,
) : BearerToken {
    private val lock = Mutex()
    override val refreshable: Boolean get() = true

    override suspend fun get(fresh: Boolean): String = lock.withLock {
        val s = load()?.takeIf { it.signedIn } ?: throw ModelError.SignInExpired(account)
        if (!fresh && s.accessToken.isNotEmpty() && now() < s.expiresAtMs - refreshAheadMs) return@withLock s.accessToken
        when (val r = refresh(s)) {
            is OauthTokenResult.Ok -> {
                val t = r.tokens
                val next = s.copy(
                    accessToken = t.accessToken,
                    refreshToken = t.refreshToken ?: s.refreshToken,
                    expiresAtMs = now() + t.expiresInSec * 1000,
                    scopes = t.scopes.ifEmpty { s.scopes },
                    apiBase = t.apiBase ?: s.apiBase,
                )
                save(s, next)
                next.accessToken
            }
            is OauthTokenResult.Rejected -> {
                if (r.terminal) {
                    save(s, s.signedOut())
                    throw ModelError.SignInExpired(account)
                }
                throw ModelError.Auth()
            }
            is OauthTokenResult.Failed -> throw r.error
        }
    }
}
