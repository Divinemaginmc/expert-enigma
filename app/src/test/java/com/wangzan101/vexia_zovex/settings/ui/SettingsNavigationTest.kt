package com.wangzan101.vexia_zovex.settings.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Settings子页的Up一层:顶栏Back按钮和系统Back键共用 [parent] 这一张表。
 * 以前两处各写一套,Plugins", "清单和工作流在Back时Skipped了Up一层,直接回到Settings首页。
 */
class SettingsNavigationTest {
    /** 从别处直接Open的页(Sidebar的Saved tasks", "修复里的Phone control):Back回到原处,不先退到Settings首页;往里点的Down一层照常一层层回。 */
    @Test
    fun aPageOpenedDirectlyReturnsToWhereItWasOpenedFrom() {
        for (page in listOf(SettingsPage.Recommendations, SettingsPage.PhoneOps)) {
            assertEquals("$page 直接Open时BackLeaveSettings", null, page.backTo(page))
            assertEquals("$page 从Settings首页进来时回首页", SettingsPage.Home, page.backTo(null))
        }
    }

    /** Settings里跨分支Skipped去的页(Phone control › root → Advanced › root),Back回到跳出的那页,不退到 parent 那一支。 */
    @Test
    fun aPageJumpedToReturnsToWhereTheJumpStarted() {
        val jump = SettingsJump(SettingsPage.PhoneOps, SettingsPage.Root)
        assertEquals(SettingsPage.PhoneOps, SettingsPage.Root.backTo(null, jump))
        assertEquals(SettingsPage.Advanced, SettingsPage.Root.backTo(null))
        // 功能页缺Permissions的Notes跳到Permissions页,Back回到功能页
        assertEquals(SettingsPage.Proactive, SettingsPage.Permissions.backTo(null, SettingsJump(SettingsPage.Proactive, SettingsPage.Permissions)))
    }

    @Test
    fun subPagesReturnToThePageTheyCameFrom() {
        assertEquals(SettingsPage.Home, SettingsPage.Home.parent())

        for (page in listOf(
            SettingsPage.Advanced, SettingsPage.PhoneOps,
            SettingsPage.MessagingChannels, SettingsPage.Capsule,
            SettingsPage.Language, SettingsPage.Recommendations,
            SettingsPage.Proactive, SettingsPage.Backup, SettingsPage.Permissions,
        )) assertEquals("$page 应BackSettings首页", SettingsPage.Home, page.parent())

        for (page in listOf(
            SettingsPage.Wechat, SettingsPage.Telegram, SettingsPage.Discord, SettingsPage.Slack,
        )) assertEquals("$page 应BackMessaging channels", SettingsPage.MessagingChannels, page.parent())

        assertEquals(SettingsPage.PhoneOps, SettingsPage.AppPace.parent())
        assertEquals(SettingsPage.Capsule, SettingsPage.CapsuleEntries.parent())

        for (page in listOf(
            SettingsPage.Sandbox, SettingsPage.Plugins,
            SettingsPage.Root, SettingsPage.Developer,
        )) assertEquals("$page 应BackAdvanced", SettingsPage.Advanced, page.parent())
        // ConnectionComputer(Remote)", "MCP servers(Capabilities)都在Settings首页Up,BackSettings首页
        assertEquals(SettingsPage.PhoneOps, SettingsPage.SelfCheck.parent())
        assertEquals(SettingsPage.Home, SettingsPage.ComputerAccess.parent())
        assertEquals(SettingsPage.Home, SettingsPage.McpServers.parent())

        // User平时会找的放回各自的页:Web search在首页,Device folders和App access在Phone control,Environment variables在Plugins
        assertEquals(SettingsPage.Home, SettingsPage.WebSearch.parent())
        assertEquals(SettingsPage.PhoneOps, SettingsPage.DeviceDirectories.parent())
        assertEquals(SettingsPage.PhoneOps, SettingsPage.AppAccess.parent())
        assertEquals(SettingsPage.Plugins, SettingsPage.EnvVars.parent())
        assertEquals(SettingsPage.Developer, SettingsPage.RunStats.parent())
    }

    /** 每一页都能顺着Up一层回到Settings首页,None环,也不会卡在Medium间。 */
    @Test
    fun everyPageReachesHomeWithoutCycles() {
        for (page in SettingsPage.entries) {
            var current = page
            val seen = mutableSetOf<SettingsPage>()
            while (current != SettingsPage.Home) {
                assertTrue("$page 的Back链有环:$seen", seen.add(current))
                current = current.parent()
            }
        }
    }
}
