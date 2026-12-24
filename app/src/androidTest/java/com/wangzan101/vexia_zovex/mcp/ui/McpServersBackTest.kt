package com.wangzan101.vexia_zovex.mcp.ui

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.espresso.Espresso
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.wangzan101.vexia_zovex.ChineseUi
import com.wangzan101.vexia_zovex.core.cap.mcp.McpCatalog
import com.wangzan101.vexia_zovex.settings.KeyCipher
import com.wangzan101.vexia_zovex.settings.McpServerStore
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith

/** MCP servers页的Back:页内逐级回Up一层,到了Server列表才Leave这一页(以前系统Back键直接退出整页)。 */
@RunWith(AndroidJUnit4::class)
class McpServersBackTest {
    @get:Rule(order = Int.MIN_VALUE) val chinese = ChineseUi()

    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule val tmp = TemporaryFolder()

    @Test
    fun systemBackReturnsOneLevelInsideTheMcpPageThenLeaves() {
        val store = McpServerStore(tmp.root, TrivialCipher(), OkHttpClient(), catalog = McpCatalog.Empty)
        var left = 0
        compose.setContent { McpServersScreen(store, onBack = { left++ }) }

        compose.onNodeWithText("MCP servers").assertIsDisplayed()
        compose.onNodeWithText("浏览ServerDirectory").performClick()
        compose.onNodeWithText("MCP Server").assertIsDisplayed()

        Espresso.pressBack()
        compose.onNodeWithText("MCP servers").assertIsDisplayed()
        assertEquals(0, left)

        Espresso.pressBack()
        assertEquals(1, left)
    }

    private class TrivialCipher : KeyCipher {
        override fun encrypt(plain: ByteArray) = plain
        override fun decrypt(data: ByteArray) = data
    }
}
