package com.wangzan101.vexia_zovex.ui

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.test.platform.app.InstrumentationRegistry
import com.wangzan101.vexia_zovex.R
import com.wangzan101.vexia_zovex.i18n.AppLanguage

/**
 * 界面Test的几个步骤,不依赖前一个Test留Down的Status:每个Test的活动是New开的,但Previous matchTest的窗口(活动", "弹窗)
 * 退场需要Time。点之前先等这一个Test要点的东西真的出Now屏Up", "只有一个,点的就不会是旧窗口里的or还没摆OK。
 */
internal fun ComposeContentTestRule.awaitOne(text: String, inDialog: Boolean = false, timeoutMs: Long = 5_000): SemanticsNodeInteraction {
    val matcher = if (inDialog) hasText(text) and hasAnyAncestor(isDialog()) else hasText(text)
    waitUntil(timeoutMs) { onAllNodes(matcher, useUnmergedTree = true).fetchSemanticsNodes().size == 1 }
    return onNode(matcher, useUnmergedTree = true)
}

/** 弹窗里的按钮:等弹窗出现再点。 */
internal fun ComposeContentTestRule.clickInDialog(text: String) {
    awaitOne(text, inDialog = true).performClick()
    waitForIdle()
}

/**
 * 在Conversations页Input框里写Down [text] 再点Send。Send走按钮自己的Tap动作,不按屏幕坐标点:写字时Input框拿到焦点", "Input法From弹起,
 * Input栏跟着键盘往Up走;按坐标点的那一Down取的是动画途Medium的Location,常落在Input栏外面——没点到Send,
 * 还被当成「在Input区外点了一Down」Collapse了键盘,字留在框里,任务没From。按钮名按 App Current的界面Language取。
 */
internal fun ComposeContentTestRule.typeAndSend(text: String) {
    onNode(hasSetTextAction()).performTextInput(text)
    onNodeWithContentDescription(appString(R.string.chat_send)).performSemanticsAction(SemanticsActions.OnClick)
    waitForIdle()
}

/** 按 App Current界面Language取的Text。 */
internal fun appString(id: Int): String =
    AppLanguage.resources(InstrumentationRegistry.getInstrumentation().targetContext).getString(id)
