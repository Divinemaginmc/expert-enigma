package com.wangzan101.vexia_zovex.core.screen.uistate

import com.wangzan101.vexia_zovex.core.assembly.toolDispatcher
import com.wangzan101.vexia_zovex.core.model.Part
import com.wangzan101.vexia_zovex.core.prompt.Feedback
import com.wangzan101.vexia_zovex.core.tool.FakeScreen
import com.wangzan101.vexia_zovex.core.tool.execute
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LaunchChooserTest {
    private fun el(i: Int, name: String, clickable: Boolean = true) =
        UiElement("@e$i", "LinearLayout", name, 0, 0, listOf(100, 300 + i * 100, 900, 380 + i * 100), null, clickable, false, false)

    @Test fun optionsNamingTheAppAreAChoiceAndTheCloneIsMarked() {
        val window = listOf(el(1, "Choose要Open的Apply", clickable = false), el(2, "Chat"), el(3, "Chat (分身Apply)"), el(4, "Cancel"))
        val options = LaunchChooser.options("Chat", window, profiles = listOf("分身Apply"))!!
        assertEquals(listOf(ChoiceOption("Chat", clone = false), ChoiceOption("Chat (分身Apply)", clone = true)), options)
        // 不知道另一份User叫什么:Name正OK是 App 名的是本来那份,其余看不出
        assertEquals(listOf(false, null), LaunchChooser.options("Chat", window, emptyList())!!.map { it.clone })
        // 两项Name一模一样(只靠角标区分):都列出来,不Speak哪个是本来那份
        assertEquals(listOf(null, null), LaunchChooser.options("Chat", listOf(el(1, "Chat"), el(2, "Chat")), listOf("分身Apply"))!!.map { it.clone })
    }

    @Test fun windowsThatOnlyMentionTheAppAreNotAChoice() {
        // Permissions框的Speak明Text提到 App 名,按钮Don’t send:不是在问Open哪一个
        val permission = listOf(el(1, "要Allow Chat SendNotifications吗?", clickable = false), el(2, "Allow"), el(3, "不Allow"))
        assertNull(LaunchChooser.options("Chat", permission, emptyList()))
        assertNull(LaunchChooser.options(" ", listOf(el(1, "Chat")), emptyList()))
    }

    @Test fun parsesUsersAndPackages() {
        val users = AppProfiles.parseUsers("Users:\n\tUserInfo{0:机主:c13} running\n\tUserInfo{128:分身Apply:1030} running\n\tUserInfo{10:Guest:404}\n")
        assertEquals(listOf(UserProfile(0, "机主", true), UserProfile(128, "分身Apply", true), UserProfile(10, "Guest", false)), users)
        assertEquals(setOf("com.example.chat", "com.example.pay"), AppProfiles.parsePackages("package:com.example.chat\npackage:com.example.pay\r\n\nWARNING: x\n"))
        val clone = users[1]
        assertEquals(mapOf("com.example.chat" to listOf("分身Apply")),
            AppProfiles.alsoIn(mapOf(clone to setOf("com.example.chat"))))
        assertEquals(listOf("user 11"), AppProfiles.alsoIn(mapOf(UserProfile(11, " ", true) to setOf("a.b")))["a.b"])
    }

    @Test fun launchWithChooserIsSuccessWithTheChoice() = runTest {
        val choice = LaunchChoice("android", listOf(ChoiceOption("Chat", false), ChoiceOption("Chat (分身Apply)", true)))
        val screen = object : ScreenPort by FakeScreen() {
            override suspend fun openApp(packageName: String, cold: Boolean) = ActionResult.Ok(chooser = choice)
        }
        val r = toolDispatcher(screen).execute(Part.ToolCall("l", "phone_launch_app", " ""{"package":"com.example.chat"}" ""))
        assertEquals("true", r.content["ok"]!!.jsonPrimitive.content)
        val c = r.content["chooser"]!!.jsonObject
        assertEquals("android", c["package"]!!.jsonPrimitive.content)
        val options = c["options"]!!.jsonArray.map { it.jsonObject }
        assertEquals(listOf("Chat", "Chat (分身Apply)"), options.map { it["label"]!!.jsonPrimitive.content })
        assertEquals(listOf("false", "true"), options.map { it["clone"]!!.jsonPrimitive.content })
        val hint = r.content["hint"]!!.jsonPrimitive.content
        assertTrue(hint, Feedback.format("launch.chooser", "pkg" to choice.packageName) in hint)
        assertFalse("app_switched" in r.content)
    }
}
