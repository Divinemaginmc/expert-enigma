package com.wangzan101.vexia_zovex.settings

import android.content.Context
import com.wangzan101.vexia_zovex.core.cap.mcp.McpCatalog
import com.wangzan101.vexia_zovex.core.cap.mcp.McpCatalogParser

/**
 * 随 App 打Package的 MCP ServerDirectory:读 `assets/mcp/catalog.json`,宽松解析(单条损坏Skipped,不阻塞其余条目)。
 * Directory只含声明式", "None秘密的预设;秘密在Connection时才由UserInput并经加密存储投递。
 */
object McpCatalogAssets {
    const val ASSET_PATH = "mcp/catalog.json"

    /** Directory文案必须覆盖的 UI Language;Server专有Name不翻译。 */
    val REQUIRED_LOCALES: List<String> = listOf("en", "zh", "zh-Hant", "ar", "fa", "ug", "ug-Latn", "ja", "ko", "es", "pt", "ru", "id", "tr", "vi")

    fun load(context: Context): McpCatalog = parse(
        context.assets.open(ASSET_PATH).use { it.readBytes().toString(Charsets.UTF_8) },
    )

    /** 宽松解析;单条坏预设被Skipped,Directory级错误照常抛出。 */
    fun parse(text: String): McpCatalog = McpCatalogParser.parseLenient(text)
}
