package com.wangzan101.vexia_zovex.backup.ui

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.espresso.Espresso
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.wangzan101.vexia_zovex.ChineseUi
import com.wangzan101.vexia_zovex.backup.BackupEntryInfo
import com.wangzan101.vexia_zovex.backup.BackupManifest
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 备份RestoreDone后的弹窗:只有「Turn off Vexia Zovex」一个出口。
 * Back键不该把它关掉——进程里还是Import前的Providers", "Conversations和Project,放User回到界面,
 * 之后写的东西就落在刚Restore回来的FilesUp。
 */
@RunWith(AndroidJUnit4::class)
class BackupRestoredDialogTest {
    @get:Rule(order = Int.MIN_VALUE) val chinese = ChineseUi()

    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val manifest = BackupManifest(
        appVersionName = "0.1.55", appVersionCode = 56, exportedAtEpochMs = 0,
        entries = List(3) { BackupEntryInfo("files/f$it.json", encrypted = false) },
    )

    private fun dialog(onCloseApp: () -> Unit = {}) {
        compose.setContent { VexiaZovexTheme { BackupRestoredDialog(manifest, onCloseApp) } }
        compose.onNodeWithText("Backup restored").assertIsDisplayed()
        compose.onNodeWithText("已Restore 3 个Files。").assertIsDisplayed()
    }

    @Test
    fun backPressLeavesTheDialogInPlace() {
        dialog()
        Espresso.pressBack()
        compose.onNodeWithText("Backup restored").assertIsDisplayed()
    }

    @Test
    fun thereIsNoCancelButton() {
        dialog()
        compose.onNodeWithText("Cancel").assertDoesNotExist()
    }

    @Test
    fun closeVexiaZovexIsTheActionAndStillWorksAfterABackPress() {
        var closed = 0
        dialog(onCloseApp = { closed++ })
        Espresso.pressBack()
        compose.onNodeWithText("Turn off Vexia Zovex").performClick()
        compose.runOnIdle { assertEquals(1, closed) }
    }
}
