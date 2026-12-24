package com.wangzan101.vexia_zovex.core.agent

/**
 * 一轮Conversations里 Vexia Zovex Generate并留在Workspace的一张图。路径是Sandbox路径 `/workspace/out/images/…`；
 * [width]/[height] 读不出来时为 0；[prompt] 是当时给Model的Notes词（只给界面看）；[atMs] 是Generate时刻。
 * 只记路径，不把Images字节存进ConversationsFiles。
 */
@kotlinx.serialization.Serializable
data class GeneratedPhoto(
    val path: String,
    val width: Int = 0,
    val height: Int = 0,
    val prompt: String? = null,
    val atMs: Long? = null,
)
