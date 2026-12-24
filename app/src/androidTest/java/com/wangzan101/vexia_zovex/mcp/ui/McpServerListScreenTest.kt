package com.wangzan101.vexia_zovex.mcp.ui

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.wangzan101.vexia_zovex.core.cap.mcp.McpCatalog
import com.wangzan101.vexia_zovex.core.cap.mcp.McpCopy
import com.wangzan101.vexia_zovex.core.cap.mcp.McpPackageSpec
import com.wangzan101.vexia_zovex.core.cap.mcp.McpPreset
import com.wangzan101.vexia_zovex.core.cap.mcp.McpPresetField
import com.wangzan101.vexia_zovex.settings.KeyCipher
import com.wangzan101.vexia_zovex.settings.McpServerConfig
import com.wangzan101.vexia_zovex.settings.McpServerStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith

/** MCP servers首页(Directory在这页)与Steer式Connection页面的 UI 冒烟:条目渲染", "Search过滤", "Custom入口", "Added一组", "预设页只呈现声明字段。 */
@RunWith(AndroidJUnit4::class)
class McpServerListScreenTest {
    @get:Rule(order = Int.MIN_VALUE) val chinese = com.wangzan101.vexia_zovex.ChineseUi()
    @get:Rule val compose = createComposeRule()
    @get:Rule val tmp = TemporaryFolder()

    private fun preset(
        id: String,
        name: String,
        category: String,
        transport: String = "streamable-http",
        auth: String = "none",
        fields: List<McpPresetField> = emptyList(),
        packageSpec: McpPackageSpec? = null,
    ) = McpPreset(
        id = id, name = name, summary = McpCopy(mapOf("en" to "$name summary")),
        category = category, transport = transport, auth = auth,
        endpoint = if (transport == "stdio") " " else "https://example.com/mcp",
        command = if (transport == "stdio") listOf("mcp-$id") else emptyList(),
        fields = fields, packageSpec = packageSpec, officialSource = "https://example.com/docs",
    )

    private fun catalog() = McpCatalog(
        1,
        listOf(
            preset("acme", "Acme", "llm"),
            preset("northwind", "Northwind", "database"),
            preset(
                "fs", "Filesystem", "files", transport = "stdio",
                packageSpec = McpPackageSpec("npm", "server-filesystem", "1.0.0", "https://registry.npmjs.org/package/server-filesystem"),
            ),
        ),
    )

    @Test fun catalogShowsPresetsAndCustomEntryAndOpensPreset() {
        val opened = mutableListOf<String>()
        compose.setContent { McpServerListScreen(catalog(), onOpenPreset = { opened += it }, onCustomServer = {}, onBack = {}) }
        compose.onNodeWithText("Acme").assertIsDisplayed()
        compose.onNodeWithText("Northwind").assertIsDisplayed()
        compose.onNodeWithTag("mcp-catalog-custom").assertIsDisplayed()
        compose.onNodeWithTag("mcp-preset-acme").performClick()
        assertEquals(listOf("acme"), opened)
    }

    /** 加过的Server器排在DirectoryUp面一组,开关和点进去都交给Calls方;Directory里加过的那一条写「Added」。 */
    @Test fun addedServersSitAboveTheDirectory() {
        val toggled = mutableListOf<Boolean>()
        val edited = mutableListOf<String>()
        val server = McpServerConfig(id = "s1", name = "Acme server", url = "https://example.com/mcp", presetId = "acme")
        compose.setContent {
            McpServerListScreen(
                catalog(), onOpenPreset = {}, onCustomServer = {}, onBack = {},
                servers = listOf(server), onToggle = { _, on -> toggled += on }, onEdit = { edited += it.id },
            )
        }
        compose.onNodeWithText("Added · 1").assertIsDisplayed()
        compose.onNodeWithText("ServerDirectory · 3").assertIsDisplayed()
        compose.onNodeWithTag("mcp-server-s1").performClick()
        assertEquals(listOf("s1"), edited)
        compose.onAllNodesWithText("Added").assertCountEquals(1)
        compose.onAllNodesWithText("浏览ServerDirectory").assertCountEquals(0)
        compose.onAllNodesWithText("TestAll").assertCountEquals(0)
    }

    @Test fun catalogSearchFiltersByName() {
        compose.setContent { McpServerListScreen(catalog(), onOpenPreset = {}, onCustomServer = {}, onBack = {}) }
        compose.onNode(hasSetTextAction()).performTextInput("Acme")
        compose.onNodeWithTag("mcp-preset-acme").assertIsDisplayed()
        compose.onAllNodesWithText("Northwind").assertCountEquals(0)
    }

    @Test fun connectFormShowsDeclaredFieldsWithoutUrlOrTransport() {
        val fieldsPreset = preset(
            "acme", "Acme", "data", transport = "streamable-http", auth = "fields",
            fields = listOf(
                McpPresetField("tenant", McpCopy(mapOf("en" to "Tenant")), secret = false, required = true, target = "url"),
                McpPresetField("token", McpCopy(mapOf("en" to "Token")), secret = true, required = true, target = "bearer"),
            ),
        )
        val cat = McpCatalog(1, listOf(fieldsPreset))
        val store = McpServerStore(tmp.root, TrivialCipher(), OkHttpClient(), catalog = cat)
        val connector = McpConnectorState(store, cat, CoroutineScope(Dispatchers.Unconfined))
        connector.openPreset("acme")
        compose.setContent { McpConnectScreen(connector, onDone = {}, onBack = {}) }
        compose.onNodeWithText("Tenant").assertIsDisplayed()
        compose.onNodeWithText("Token").assertIsDisplayed()
        // 预设页不展示端点/transport,也不自行拼 URL。
        compose.onAllNodesWithText("https://example.com/mcp").assertCountEquals(0)
        compose.onNodeWithTag("mcp-connect-action").assertIsDisplayed()
    }

    private class TrivialCipher : KeyCipher {
        override fun encrypt(plain: ByteArray) = plain
        override fun decrypt(data: ByteArray) = data
    }
}
