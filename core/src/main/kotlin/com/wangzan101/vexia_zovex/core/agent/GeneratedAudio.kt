package com.wangzan101.vexia_zovex.core.agent

/**
 * 一轮Conversations里 Vexia Zovex Generate并留在Workspace的一段Audio。路径是Sandbox路径 `/workspace/out/audio/…`；
 * [durationMs] 读不出来时为 null；[text] 是当时合成的稿子（只给界面看）；[atMs] 是Generate时刻。
 * 只记路径，不把Audio字节存进ConversationsFiles。
 */
@kotlinx.serialization.Serializable
data class GeneratedAudio(
    val path: String,
    val durationMs: Long? = null,
    val text: String? = null,
    val atMs: Long? = null,
)
