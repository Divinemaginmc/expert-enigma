package com.wangzan101.vexia_zovex.core.agent

/**
 * 一轮Conversations里 Vexia Zovex Generate并留在Workspace的一段Video。路径是Sandbox路径 `/workspace/out/video/…`；
 * [durationMs]/[width]/[height] 从成品里读，读不出来时为 null / 0；[prompt] 是当时的描述（只给界面看）；
 * [atMs] 是Generate时刻。只记路径，不把Video字节存进ConversationsFiles。
 */
@kotlinx.serialization.Serializable
data class GeneratedVideo(
    val path: String,
    val durationMs: Long? = null,
    val width: Int = 0,
    val height: Int = 0,
    val prompt: String? = null,
    val atMs: Long? = null,
)