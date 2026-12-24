package com.wangzan101.vexia_zovex.core.model

import okhttp3.Request
import java.util.UUID

/**
 * 一段Conversations对外的会话号:同一段Conversations的每个请求(Main model", "View image", "轻量", "起Title", "Check", "意图判断", "Stop后的交代)都用同一个,
 * Providers据此把请求路由到一处", "复用Notes词缓存。由Conversations id 推出(UUID v3,不可逆),不把Conversations id 本身Send去。
 * 不属于任何Conversations的请求(Connection test", "列Model)每次用 [fresh] 的New号。
 */
@JvmInline
value class ModelSession(val id: String) {
    companion object {
        fun of(conversationId: String): ModelSession =
            ModelSession(UUID.nameUUIDFromBytes("vexia_zovex-conversation:$conversationId".toByteArray()).toString())

        fun fresh(): ModelSession = ModelSession(UUID.randomUUID().toString())
    }
}

/** 发给ModelServer的每个请求都带的头;Key 的头由各适配器自己加。 */
object ClientHeaders {
    /**
     * [userAgent] 标明是 Vexia Zovex 哪个Versions(由 App 给,core 不写Versions号);[sessionHeader] 是Providers声明要放会话号的头名,
     * 没声明(null or空)就不发会话号。
     */
    fun of(userAgent: String, sessionHeader: String?, session: ModelSession): Map<String, String> = buildMap {
        put("User-Agent", userAgent)
        if (!sessionHeader.isNullOrBlank()) put(sessionHeader.trim(), session.id)
    }
}
