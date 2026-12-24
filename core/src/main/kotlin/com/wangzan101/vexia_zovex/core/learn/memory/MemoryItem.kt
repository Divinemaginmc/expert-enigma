package com.wangzan101.vexia_zovex.core.learn.memory

import kotlinx.serialization.Serializable

@Suppress("EnumEntryName")
enum class MemoryKind { fact, preference, procedure }

/** 只有How-tos会处于 pending(待User批准)。 */
@Suppress("EnumEntryName")
enum class MemoryStatus { active, pending }

/**
 * [type]:`user_said`(带User原话 [quote])", "`manual`(User在Settings里手写),or `inferred`——User让 Vexia Zovex 记", "Content却是 Vexia Zovex
 * 自己归纳出来的(里面有User没Speak过的具体Value);这时 [quote] 是User提出要求的那句话,不是Content的出处。只有UserOpen了
 * 「让 Vexia Zovex 自己归纳着记」才会有这一种(见 [MemoryStore.inferenceAllowed]);交给任务和界面时都标明不是UserSpeak的。
 */
@Serializable
data class MemorySource(
    val type: String,
    val quote: String? = null,
    val conversationId: String? = null,
    val atMs: Long,
    val channel: String? = null,
)

/** [replaces]:被这次Update掉的旧Content,只留一版(界面「原来:…」)。 */
@Serializable
data class MemoryItem(
    val id: String,
    val kind: MemoryKind,
    val content: String,
    val keywords: List<String>,
    val source: MemorySource,
    val status: MemoryStatus,
    val pinned: Boolean = false,
    val createdAt: Long,
    val updatedAt: Long,
    val lastUsedAt: Long? = null,
    val useCount: Int = 0,
    val replaces: String? = null,
)
