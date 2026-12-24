package com.wangzan101.vexia_zovex.core.learn.skills

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * ImportedSkills从哪儿来(存在 meta.json 的 `origin` 里):SourceAddress", "分支or标签", "commit", "Skills在Source里的路径", "
 * Import时的整棵Directory指纹([SkillTree.hash])", "License", "Import时做过的修正。以后查Up游Update", "在界面Up写明Source都靠它。
 */
@Serializable
data class SkillOrigin(
    /** [KIND_GITHUB]", "[KIND_URL]", "[KIND_FILE]", "[KIND_FOLDER]", "[KIND_PASTE]", "[KIND_SHARE]", "[KIND_MARKET]", "[KIND_CHAT]。 */
    val kind: String,
    /** SourceAddress:GitHub 仓库Address", "Download链接", "Files名。 */
    val url: String? = null,
    val ref: String? = null,
    val commit: String? = null,
    /** SkillsDirectory在Source里的路径(根Directory为空)。 */
    val path: String? = null,
    val importedAt: Long = 0,
    val treeHash: String? = null,
    val license: String? = null,
    /** Import时做过的修正([SkillDiscovery] 的修正码)。 */
    val adapters: List<String> = emptyList(),
    /** [FORMAT_STANDARD]:别家的StandardSkills,原样Save", "Read时加附注;[FORMAT_VEXIA_ZOVEX]:本来就是 Vexia Zovex 的Format。 */
    val format: String = FORMAT_STANDARD,
    /** Import后User在Edited on this phone。 */
    val edited: Boolean = false,
    /** Source里另写的Show名(Codex `agents/openai.yaml` 的 interface.display_name)。 */
    val display: String? = null,
    /** 原文标了只能手动Calls(Claude `disable-model-invocation`", "Codex `allow_implicit_invocation: false`):不进开局索引。 */
    val manualOnly: Boolean = false,
    /** 声明要用的 MCP servers。 */
    val mcp: List<String> = emptyList(),
) {
    val standard: Boolean get() = format == FORMAT_STANDARD

    /** 给人看的一行Source,如 `github.com/anthropics/skills · skills/pdf`。 */
    fun label(): String {
        val where = url?.removePrefix("https://")?.removePrefix("http://")?.removeSuffix(".git")?.trimEnd('/') ?: kind
        return listOfNotNull(where, path?.takeIf { it.isNotEmpty() }).joinToString(" · ")
    }

    fun encode(): String = json.encodeToString(serializer(), this)

    companion object {
        const val KIND_GITHUB = "github"
        const val KIND_URL = "url"
        const val KIND_FILE = "file"
        const val KIND_FOLDER = "folder"
        const val KIND_PASTE = "paste"
        const val KIND_SHARE = "share"
        const val KIND_MARKET = "market"
        const val KIND_CHAT = "chat"
        const val FORMAT_STANDARD = "standard"
        const val FORMAT_VEXIA_ZOVEX = "vexia_zovex"
        private val json = Json { ignoreUnknownKeys = true; encodeDefaults = false }

        fun decode(text: String): SkillOrigin? = runCatching { json.decodeFromString(serializer(), text) }.getOrNull()
    }
}
