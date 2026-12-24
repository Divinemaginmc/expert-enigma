package com.wangzan101.vexia_zovex.mcp.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.wangzan101.vexia_zovex.R
import androidx.compose.ui.graphics.Color
import com.wangzan101.vexia_zovex.settings.McpHealth
import com.wangzan101.vexia_zovex.settings.McpServerConfig
import com.wangzan101.vexia_zovex.ui.components.GroupLabel
import com.wangzan101.vexia_zovex.ui.components.VexiaZovexSwitch
import com.wangzan101.vexia_zovex.ui.components.PageIntro
import com.wangzan101.vexia_zovex.core.cap.mcp.McpCatalog
import com.wangzan101.vexia_zovex.core.cap.mcp.McpPreset
import com.wangzan101.vexia_zovex.i18n.AppLanguage
import com.wangzan101.vexia_zovex.ui.components.GroupCard
import com.wangzan101.vexia_zovex.ui.components.KeyboardDismissArea
import com.wangzan101.vexia_zovex.ui.components.ListRow
import com.wangzan101.vexia_zovex.ui.components.LocalPlainList
import com.wangzan101.vexia_zovex.ui.components.PageBackground
import com.wangzan101.vexia_zovex.ui.components.RowChevron
import com.wangzan101.vexia_zovex.ui.components.RowValue
import com.wangzan101.vexia_zovex.ui.components.SearchField
import com.wangzan101.vexia_zovex.ui.components.SelectChip
import com.wangzan101.vexia_zovex.ui.components.TileTone
import com.wangzan101.vexia_zovex.ui.components.TopBar
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexIcons
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexRadius
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexTheme
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexType

/**
 * Directory的粗分类:25 个细分 key 归并成约 10 个粗类,stdio(Runs on this device)单独一类。
 * 粗类只决定「Server放哪个分类页」;细分 key 仍留在DirectoryData里,不影响Connection。
 */
internal object McpCategory {
    const val ALL = "all"
    const val AI = "ai"
    const val DATA = "data"
    const val DEV = "dev"
    const val COMM = "comm"
    const val PROD = "prod"
    const val DESIGN = "design"
    const val CLOUD = "cloud"
    const val WEB = "web"
    const val MAPS = "maps"
    const val LOCAL = "local"

    /** 分类胶囊顺序(不含「All」,它固定在最前)。 */
    val order = listOf(AI, DATA, DEV, COMM, PROD, DESIGN, CLOUD, WEB, MAPS, LOCAL)

    private val fineToCoarse = mapOf(
        "llm" to AI, "vector" to AI, "memory" to AI,
        "database" to DATA, "analytics" to DATA, "files" to DATA,
        "code" to DEV, "git" to DEV, "ci" to DEV, "security" to DEV,
        "chat" to COMM, "email" to COMM, "crm" to COMM,
        "tasks" to PROD, "docs" to PROD, "calendar" to PROD, "time" to PROD, "payments" to PROD,
        "design" to DESIGN, "media" to DESIGN,
        "cloud" to CLOUD,
        "search" to WEB, "browser" to WEB, "web" to WEB,
        "maps" to MAPS,
    )

    fun of(preset: McpPreset): String =
        if (preset.transport == "stdio") LOCAL else (fineToCoarse[preset.category] ?: PROD)

    fun icon(category: String): ImageVector = when (category) {
        AI -> VexiaZovexIcons.Spark
        DATA -> VexiaZovexIcons.Chart
        DEV -> VexiaZovexIcons.Code
        COMM -> VexiaZovexIcons.Chats
        PROD -> VexiaZovexIcons.ListChecks
        DESIGN -> VexiaZovexIcons.Photo
        CLOUD -> VexiaZovexIcons.Globe
        WEB -> VexiaZovexIcons.Search
        MAPS -> VexiaZovexIcons.Route
        LOCAL -> VexiaZovexIcons.Terminal
        else -> VexiaZovexIcons.Link
    }

    fun labelRes(category: String): Int = when (category) {
        AI -> R.string.mcp_category_ai
        DATA -> R.string.mcp_category_data
        DEV -> R.string.mcp_category_dev
        COMM -> R.string.mcp_category_comm
        PROD -> R.string.mcp_category_prod
        DESIGN -> R.string.mcp_category_design
        CLOUD -> R.string.mcp_category_cloud
        WEB -> R.string.mcp_category_web
        MAPS -> R.string.mcp_category_maps
        LOCAL -> R.string.mcp_category_local
        else -> R.string.mcp_category_all
    }
}

/**
 * Settings › MCP servers:一页Speak完。从Up到Down:一句Speak明 → Custom MCP server → Added(加过才出现,每行开关和Status,点进去管理)
 * → ServerDirectory(Search", "按粗分类筛选,点一条进Steer式Connection)。[testing] 为 true 时开着的Server器那一行写「正在Test」。
 */
@Composable
fun McpServerListScreen(
    catalog: McpCatalog,
    onOpenPreset: (String) -> Unit,
    onCustomServer: () -> Unit,
    onBack: () -> Unit,
    servers: List<McpServerConfig> = emptyList(),
    health: Map<String, McpHealth> = emptyMap(),
    testing: Boolean = false,
    onToggle: (McpServerConfig, Boolean) -> Unit = { _, _ -> },
    onEdit: (McpServerConfig) -> Unit = {},
) {
    val context = LocalContext.current
    val langTag = remember(context) { AppLanguage.resolved(context).tag ?: "en" }
    val logos = remember(context) { McpLogos.load(context) }
    var query by rememberSaveable { mutableStateOf(" ") }
    var category by rememberSaveable { mutableStateOf(McpCategory.ALL) }
    val c = VexiaZovexTheme.colors
    val addedPresetIds = servers.mapNotNull { it.presetId }.toSet()

    val availableCategories = remember(catalog) {
        val cats = catalog.presets.map { McpCategory.of(it) }.toSet()
        McpCategory.order.filter { it in cats }
    }
    val q = query.trim()
    val filtered = remember(catalog, q, category, langTag) {
        catalog.presets.filter { p ->
            val cat = McpCategory.of(p)
            (category == McpCategory.ALL || cat == category) &&
                (q.isEmpty() || p.name.contains(q, ignoreCase = true) ||
                    p.summary.resolve(langTag).contains(q, ignoreCase = true))
        }
    }

    KeyboardDismissArea {
        PageBackground {
            Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.navigationBars).imePadding()) {
                TopBar(stringResource(R.string.mcp_servers_title), VexiaZovexIcons.Back, onBack, stringResource(R.string.back))
                LazyColumn(
                    Modifier.weight(1f).fillMaxWidth(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp),
                ) {
                    item(key = "intro") { PageIntro(stringResource(R.string.mcp_servers_empty_sub)) }
                    item(key = "custom") {
                        GroupCard {
                            ListRow(
                                VexiaZovexIcons.Link,
                                stringResource(R.string.mcp_catalog_custom),
                                first = true,
                                titleColor = c.ink,
                                tone = TileTone.Accent,
                                onClick = onCustomServer,
                                modifier = Modifier.testTag("mcp-catalog-custom"),
                            ) { RowChevron() }
                        }
                    }
                    if (servers.isNotEmpty()) {
                        item(key = "added-label") {
                            GroupLabel(stringResource(R.string.mcp_servers_added, servers.size), Modifier.padding(top = 12.dp))
                        }
                        item(key = "added") {
                            GroupCard {
                                servers.forEachIndexed { i, server ->
                                    val state = health[server.id]
                                    val address = if (server.transport == "stdio") server.command else server.url
                                    val (icon, brandTile) = mcpServerIcon(server, logos)
                                    val (detail, detailColor) = when {
                                        testing && server.enabled -> stringResource(R.string.mcp_servers_testing) to c.ink3
                                        state != null && !state.ok -> stringResource(R.string.mcp_servers_status_fail, state.message.orEmpty()) to c.bad
                                        !server.enabled -> stringResource(R.string.state_off) to c.ink3
                                        state?.ok == true -> stringResource(R.string.mcp_servers_status_ok, state.tools.size) to c.ok
                                        else -> null to Color.Unspecified
                                    }
                                    ListRow(
                                        icon = icon,
                                        title = server.name,
                                        subtitle = address.ifBlank { null },
                                        first = i == 0,
                                        brandTile = brandTile,
                                        detail = detail,
                                        detailColor = detailColor,
                                        onClick = { onEdit(server) },
                                        titleMaxLines = 1,
                                        modifier = Modifier.testTag("mcp-server-${server.id}"),
                                    ) {
                                        VexiaZovexSwitch(server.enabled, { on -> onToggle(server, on) })
                                        RowChevron()
                                    }
                                }
                            }
                        }
                    }
                    item(key = "catalog-label") {
                        GroupLabel(stringResource(R.string.mcp_catalog_section, catalog.presets.size), Modifier.padding(top = 12.dp))
                    }
                    item(key = "search") {
                        SearchField(
                            query,
                            { query = it },
                            stringResource(R.string.mcp_catalog_search_hint),
                            Modifier.testTag("mcp-catalog-search"),
                            onClear = { query = " " },
                        )
                    }
                    item(key = "chips") { CategoryChips(availableCategories, category) { category = it } }
                    if (filtered.isEmpty()) {
                        item(key = "empty") {
                            Column(
                                Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 28.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                Text(
                                    stringResource(R.string.mcp_catalog_no_results),
                                    style = VexiaZovexType.Body,
                                    color = c.ink3,
                                    textAlign = TextAlign.Center,
                                )
                                Text(
                                    stringResource(R.string.mcp_catalog_no_results_sub),
                                    Modifier.padding(top = 6.dp),
                                    style = VexiaZovexType.Hint,
                                    color = c.ink3,
                                    textAlign = TextAlign.Center,
                                )
                            }
                        }
                    } else {
                        itemsIndexed(filtered, key = { _, p -> p.id }) { i, p ->
                            val logo = logos.logo(p.id)
                            Box(
                                Modifier.fillMaxWidth().clip(rowShape(i, filtered.size)).background(c.surface),
                            ) {
                                ListRow(
                                    logo ?: McpCategory.icon(McpCategory.of(p)),
                                    p.name,
                                    subtitle = p.summary.resolve(langTag),
                                    first = i == 0,
                                    brandTile = logos.tile(p.id),
                                    onClick = { onOpenPreset(p.id) },
                                    modifier = Modifier.testTag("mcp-preset-${p.id}"),
                                    titleMaxLines = 1,
                                ) {
                                    if (p.id in addedPresetIds) {
                                        RowValue(stringResource(R.string.mcp_catalog_added))
                                    }
                                    RowChevron()
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CategoryChips(categories: List<String>, selected: String, onSelect: (String) -> Unit) {
    LazyRow(
        Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item(key = McpCategory.ALL) {
            SelectChip(
                stringResource(R.string.mcp_category_all),
                selected == McpCategory.ALL,
                { onSelect(McpCategory.ALL) },
                small = true,
            )
        }
        items(categories, key = { it }) { cat ->
            SelectChip(
                stringResource(McpCategory.labelRes(cat)),
                selected == cat,
                { onSelect(cat) },
                small = true,
            )
        }
    }
}

/** 一张卡拆成懒加载的行时,每行的圆角:首行Up圆", "末行Down圆。 */
@Composable
private fun rowShape(i: Int, n: Int): RoundedCornerShape {
    val r = if (LocalPlainList.current) 22.dp else VexiaZovexRadius.Card
    return RoundedCornerShape(
        topStart = if (i == 0) r else 0.dp,
        topEnd = if (i == 0) r else 0.dp,
        bottomStart = if (i == n - 1) r else 0.dp,
        bottomEnd = if (i == n - 1) r else 0.dp,
    )
}
