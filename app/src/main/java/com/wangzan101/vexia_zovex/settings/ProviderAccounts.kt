package com.wangzan101.vexia_zovex.settings

import com.wangzan101.vexia_zovex.core.model.chatgpt.ChatGptAuth
import com.wangzan101.vexia_zovex.core.model.chatgpt.ChatGptSession
import com.wangzan101.vexia_zovex.core.model.chatgpt.ChatGptTokens
import com.wangzan101.vexia_zovex.core.model.oauth.AccountSession
import com.wangzan101.vexia_zovex.core.model.oauth.AccountTokens
import com.wangzan101.vexia_zovex.core.model.oauth.OauthTokenResult
import com.wangzan101.vexia_zovex.core.model.oauth.OpenRouterAuth
import com.wangzan101.vexia_zovex.core.model.oauth.XaiAuth
import com.wangzan101.vexia_zovex.core.model.ListedModel
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import com.wangzan101.vexia_zovex.settings.ProviderStore.Companion.CHATGPT_NAME
import com.wangzan101.vexia_zovex.settings.ProviderStore.Companion.XAI_NAME
import com.wangzan101.vexia_zovex.settings.ProviderStore.Companion.OPENROUTER_NAME
import com.wangzan101.vexia_zovex.settings.ProviderStore.Companion.OPENROUTER_SIGN_IN
import com.wangzan101.vexia_zovex.settings.ProviderStore.Companion.XAI_ACCOUNT
import com.wangzan101.vexia_zovex.settings.ProviderStore.Companion.get

// Providers存储:ChatGPT", "xAI", "OpenRouter AccountSign in与令牌Refresh
/** ChatGPT Providers的Sign in(和 API key 存在同一处", "同样加密);Noneor解不开为 null。 */
fun ProviderStore.chatGptSession(providerId: String): ChatGptSession? = ChatGptSession.fromJson(providerKey(providerId))

/** Connected的 ChatGPT Providers(只有一家)。 */
fun ProviderStore.chatGptProvider(): Provider? = _providers.value.firstOrNull { it.kind == ProviderConfig.Kind.ChatGpt }

/** Sign inOK:存DownSign in和列出的Model;已有 ChatGPT Providers就Update那一家。 */
fun ProviderStore.connectChatGpt(session: ChatGptSession, models: List<ListedModel>): Provider = synchronized(this) {
    connect(CHATGPT_NAME, ProviderConfig.Kind.ChatGpt, ChatGptAuth.API_BASE, session.toJson(), models) }

/**
 * Sign out:先在Server端注销Refresh令牌(确认不了也照样清),再清掉本机的令牌,并忘掉注册到的 client_id。
 * client_id 绑定注册时的Account和Workspace(个人空间", "某个 Business Workspace),沿用它就Use不了;忘掉后Down次Sign in重New注册,
 * Grant页会重New让人选Account和Workspace。BackServer端是否确认了注销。Providers和它的Model", "Roles都不动。
 */
suspend fun ProviderStore.signOutChatGpt(providerId: String): Boolean {
    val s = chatGptSession(providerId) ?: return true
    val revoked = s.refreshToken.isEmpty() || chatGptAuth.revoke(s.clientId, s.refreshToken)
    saveChatGptSession(providerId, s.signedOut())
    forgetChatGptClient()
    return revoked
}

/**
 * 这台Device在 ChatGPT 那边的本机标识和注册到的 client_id。标识第一次Time takenGenerate,之后一直不变;client_id 注册后Remember,
 * Sign in失效后再Sign in沿用(同一个Account和Workspace),Sign outor删掉 ChatGPT Providers时忘掉。两者都不是密钥,明文存。
 */
fun ProviderStore.chatGptRegistration(): Pair<String, String?> {
    return synchronized(this) {
        val saved = runCatching { json.parseToJsonElement(chatGptHostFile.readText()).jsonObject }.getOrNull()
        val host = saved?.get("hostId")?.jsonPrimitive?.content?.takeIf { it.isNotBlank() }
        val client = saved?.get("clientId")?.jsonPrimitive?.content?.takeIf { it.isNotBlank() }
        if (host != null) return host to client
        val fresh = ChatGptAuth.newHostId()
        writeAtomically(chatGptHostFile, buildJsonObject { put("hostId", fresh) }.toString())
        return fresh to null
    }
}

/** 忘掉注册到的 client_id,本机标识留着:Down次Sign in重New注册,可以UseAccountorWorkspace。 */
fun ProviderStore.forgetChatGptClient() {
    synchronized(this) {
        writeAtomically(chatGptHostFile, buildJsonObject { put("hostId", chatGptRegistration().first) }.toString())
    }
}

/** Remember注册到的 client_id(Use令牌前就记,UseError了Down次也None重New注册)。 */
fun ProviderStore.rememberChatGptClient(clientId: String) {
    synchronized(this) {
        val host = chatGptRegistration().first
        writeAtomically(chatGptHostFile, buildJsonObject { put("hostId", host); put("clientId", clientId) }.toString())
    }
}

internal fun ProviderStore.saveChatGptSession(providerId: String, session: ChatGptSession) {
    synchronized(this) {
        if (provider(providerId) != null) setKey(providerId, session.toJson())
    }
}

internal fun ProviderStore.tokensFor(providerId: String): ChatGptTokens = synchronized(chatGptTokens) {
    chatGptTokens.getOrPut(providerId) {
        ChatGptTokens(chatGptAuth, { chatGptSession(providerId) }, { saveChatGptSession(providerId, it) })
    }
}

/** 订阅Account的Sign in(和 API key 存在同一处", "同样加密);Noneor解不开为 null。 */
fun ProviderStore.accountSession(providerId: String): AccountSession? = AccountSession.fromJson(providerKey(providerId))

fun ProviderStore.xaiProvider(): Provider? = _providers.value.firstOrNull { it.kind == ProviderConfig.Kind.Xai }

/**
 * Sign inOK:存DownSign in和列出的Model。同一家AccountSign in只有一个Providers,再Sign in就Update它。
 */
fun ProviderStore.connectAccount(session: AccountSession, models: List<ListedModel>): Provider {
    return synchronized(this) {
        val (name, kind, base) = when (session.provider) {
            XaiAuth.PROVIDER -> Triple(XAI_NAME, ProviderConfig.Kind.Xai, XaiAuth.API_BASE)
            else -> throw IllegalArgumentException("unknown account provider")
        }
        val existing = _providers.value.firstOrNull { it.kind == kind }
        if (existing == null) return connect(name, kind, base, session.toJson(), models)
        val p = existing.copy(name = name, baseUrl = base, models = models)
        _providers.value = _providers.value.map { if (it.id == p.id) p else it }
        _configs.value = _configs.value.map { if (it.providerId == p.id) it.copy(baseUrl = base, name = name) else it }
        setKey(p.id, session.toJson())
        writeConfig()
        return p
    }
}

/** Sign out:只清This phoneUp的令牌。xAI Account里的Grant要到 xAI 的Settings里自己断开。 */
fun ProviderStore.signOutAccount(providerId: String) {
    synchronized(this) {
        val s = accountSession(providerId) ?: return
        saveAccount(providerId, s.signedOut())
    }
}

internal fun ProviderStore.saveAccount(providerId: String, session: AccountSession) {
    synchronized(this) {
        if (provider(providerId) == null) return
        setKey(providerId, session.toJson())
        val base = session.apiBase
        if (base.isNotBlank() && provider(providerId)?.baseUrl != base) {
            _providers.value = _providers.value.map { if (it.id == providerId) it.copy(baseUrl = base) else it }
            _configs.value = _configs.value.map { if (it.providerId == providerId) it.copy(baseUrl = base) else it }
            writeConfig()
        }
    }
}

/** 用 OpenRouter AccountGrant连Up的那一家;None为 null。 */
fun ProviderStore.openRouterAccount(): Provider? = _providers.value.firstOrNull { it.signIn == OPENROUTER_SIGN_IN }

/**
 * GrantUse到了 Key:按 OpenRouter 预设存成一家普通的 OpenAI-compatible service商(Key 照常加密),标Up是Grant来的。
 * 已经有Grant来的那一家就Update它;User自己填 Key 的 OpenRouter 不动,两家并存。
 */
fun ProviderStore.connectOpenRouter(apiKey: String, models: List<ListedModel>): Provider = synchronized(this) {
    connect(OPENROUTER_NAME, ProviderConfig.Kind.OpenAiCompat, OpenRouterAuth.API_BASE, apiKey, models, signIn = OPENROUTER_SIGN_IN) }

/** 退出 OpenRouter Sign in:删掉This phoneUp的 Key;Providers", "Model和Roles留着。OpenRouter 那边的 Key 要User到 Keys 页面删。 */
fun ProviderStore.signOutOpenRouter(providerId: String) {
    synchronized(this) {
        if (provider(providerId)?.signIn == OPENROUTER_SIGN_IN && providerId in keys) setKey(providerId, " ")
    }
}

/**
 * RefreshUse到的令牌写回去,前提是这期间存着的Sign in没变:Use令牌要等网络,User可能已经退出orSign in again,
 * 那样旧的Refresh结果不能盖掉(否则退出了又被悄悄Sign in回来,orNewSign in被旧令牌顶掉)。
 */
internal fun ProviderStore.saveRefreshed(providerId: String, before: AccountSession, after: AccountSession) {
    synchronized(this) {
        val now = accountSession(providerId) ?: return
        if (now.refreshToken != before.refreshToken || now.accessToken != before.accessToken) return
        saveAccount(providerId, after)
    }
}

internal fun ProviderStore.accountTokensFor(providerId: String): AccountTokens = synchronized(accountTokens) {
    accountTokens.getOrPut(providerId) {
        AccountTokens(
            account = XAI_ACCOUNT,
            refresh = { session ->
                when (session.provider) {
                    XaiAuth.PROVIDER -> xaiAuth.refresh(session)
                    else -> OauthTokenResult.Rejected("unknown", terminal = true)
                }
            },
            load = { accountSession(providerId) },
            save = { before, after -> saveRefreshed(providerId, before, after) },
        )
    }
}
