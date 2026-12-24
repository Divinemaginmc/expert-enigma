package com.wangzan101.vexia_zovex.settings.ui

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.espresso.Espresso
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.wangzan101.vexia_zovex.ChineseUi
import com.wangzan101.vexia_zovex.core.device.shell.BuiltinShellStatus
import com.wangzan101.vexia_zovex.settings.AccessibilityState
import com.wangzan101.vexia_zovex.settings.KeyCipher
import com.wangzan101.vexia_zovex.settings.ProviderStore
import com.wangzan101.vexia_zovex.settings.SystemStatus
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith

/** Settings子页的Back:回到进入时的那一层,而不是直接跳回Settings首页。 */
@RunWith(AndroidJUnit4::class)
class SettingsBackTest {
    @get:Rule(order = Int.MIN_VALUE) val chinese = ChineseUi()

    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule val tmp = TemporaryFolder()

    private val status = SystemStatus(34, BuiltinShellStatus.Running, AccessibilityState.On, notificationsAllowed = true)

    /** [openPage] 是从别处直接Open的子页,比如Sidebar的「Saved tasks」Open [SettingsPage.Recommendations]。 */
    private fun settings(openPage: SettingsPage? = null) {
        val store = ProviderStore(tmp.root, TrivialCipher())
        compose.setContent {
            SettingsScreen(store, status, androidRelease = "14", onFix = {}, onBack = {}, onOpenModels = {}, openPage = openPage)
        }
    }

    /** 点一行:同名的组TitleNoneTap动作,Skipped它。 */
    private fun open(text: String) {
        compose.onNode(hasText(text) and hasClickAction()).performScrollTo().performClick()
    }

    @Test
    fun pluginBackReturnsToAdvanced() {
        settings()
        open("Advanced")
        open("Plugins")
        compose.onNodeWithText("Install plugin").assertIsDisplayed()

        Espresso.pressBack()
        compose.onNodeWithText("Install plugin").assertDoesNotExist()
        compose.onNodeWithText("Advanced").assertIsDisplayed()
    }

    @Test
    fun screenOffSettingsLiveInPhoneOpsOnly() {
        // Screen off and locked(Automatic解锁", "电池", "Exact alarms)在Phone control里
        settings(openPage = SettingsPage.PhoneOps)
        compose.onNodeWithText("Screen off and locked").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Wake and unlock").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("电池用量").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Exact alarms").performScrollTo().assertIsDisplayed()
    }


    private class TrivialCipher : KeyCipher {
        override fun encrypt(plain: ByteArray) = plain
        override fun decrypt(data: ByteArray) = data
    }
}
