package com.wangzan101.vexia_zovex.task.ui

import com.wangzan101.vexia_zovex.ChineseUi
import com.wangzan101.vexia_zovex.DeviceTaskState
import android.content.Context
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.wangzan101.vexia_zovex.VexiaZovexApp
import com.wangzan101.vexia_zovex.cap.phone.a11y.DeviceSupport
import com.wangzan101.vexia_zovex.cap.phone.a11y.DeviceSupport.SETTINGS
import com.wangzan101.vexia_zovex.cap.phone.a11y.DeviceSupport.pollUntil
import com.wangzan101.vexia_zovex.core.agent.TaskState
import com.wangzan101.vexia_zovex.settings.Prerequisites
import com.wangzan101.vexia_zovex.task.ScriptedModel
import com.wangzan101.vexia_zovex.task.TaskService
import org.junit.After
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import com.wangzan101.vexia_zovex.task.testTasks
import com.wangzan101.vexia_zovex.task.TaskEnvironment
import com.wangzan101.vexia_zovex.ui.MainActivity

/**
 * 真机:ScriptModel跑一个 3 步任务(OpenSettings", "Look at screen", "交结果),在结果卡片Up点「See how it went」,
 * Time线Up应有 3 行,点有画面的那行能看到当时的缩略图。需要Built-in helper在运行", "Vexia Zovex Accessibility serviceOn。
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class RunTimelineDeviceTest {
    @get:Rule(order = Int.MIN_VALUE) val chinese = ChineseUi()

    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    private val context: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private val model = ScriptedModel()
    private val vm get() = (context.applicationContext as VexiaZovexApp).chat

    @Before
    fun setUp() {
        DeviceSupport.shell()
        DeviceSupport.service()
        testTasks.modelFactory = { _, _ -> model }
        testTasks.lightModelFactory = { _, _ -> null }
        testTasks.visionModelFactory = { _, _ -> null }
        compose.runOnUiThread { vm.newConversation() }
    }

    @After
    fun tearDown() {
        TaskService.cancel(context)
        pollUntil(10_000) { DeviceTaskState.state.value.takeIf { it is TaskState.Succeeded || it is TaskState.Failed || it == TaskState.Cancelled || it == TaskState.Idle } }
        testTasks.modelFactory = TaskEnvironment.defaultModelFactory
        testTasks.lightModelFactory = TaskEnvironment.defaultLightModelFactory
        testTasks.visionModelFactory = TaskEnvironment.defaultVisionModelFactory
    }

    @Test
    fun opensFromTaskCard() {
        compose.runOnUiThread { assertTrue(vm.send("Settings首页有什么", Prerequisites.Check(emptyList()))) }
        model.awaitCall()
        model.feed("phone_launch_app", " ""{"package":"$SETTINGS"}" "", say = "先Open系统Settings")
        model.awaitCall()
        model.feed("phone_observe", say = "Take a lookSettings首页")
        model.awaitCall()
        model.answer("Script演示:Settings首页有网络", "电池等。")
        assertNotNull(pollUntil(15_000) { DeviceTaskState.state.value as? TaskState.Succeeded })
        assertNotNull(pollUntil(15_000) { DeviceTaskState.busy.value.takeIf { !it } })

        compose.waitUntil(10_000) { compose.onAllNodesWithContentDescription("See how it went").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithContentDescription("See how it went").performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithText("第 1 步").fetchSemanticsNodes().isNotEmpty() }

        compose.onNodeWithText("共 3 步").assertExists()
        for (n in 1..3) compose.onNodeWithText("第 $n 步").assertExists()
        compose.onNodeWithText("第 4 步").assertDoesNotExist()
        compose.onNodeWithText("Done").assertExists()

        // 当时的画面跟在步骤里:点开「Take a lookSettings首页」那一步就Show,再点Collapse
        val shots = hasContentDescription("的画面", substring = true)
        compose.onAllNodes(shots).fetchSemanticsNodes().let { assertTrue(it.isEmpty()) }
        compose.onNodeWithText("第 2 步").performClick()
        compose.waitUntil(10_000) { compose.onAllNodes(shots).fetchSemanticsNodes().size == 1 }
        compose.onNodeWithText("第 2 步").performClick()
        compose.waitUntil(10_000) { compose.onAllNodes(shots).fetchSemanticsNodes().isEmpty() }
    }
}
