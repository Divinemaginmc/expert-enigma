package com.wangzan101.vexia_zovex.settings.ui

/** Settings里能进入的子页面;[Home] 是Settings首页,[Advanced] 只放Extensions和排查", "调试用的入口。 */
enum class SettingsPage { Home, Advanced, AppAccess, PhoneOps, MessagingChannels, Wechat, Telegram, Discord, Slack, AppPace, Capsule, CapsuleEntries, Language, Recommendations, Sandbox, Plugins, EnvVars, SelfCheck, ComputerAccess, McpServers, Root, Developer, DeviceDirectories, RunStats, Proactive, ProactiveDiag, Backup, WebSearch, Permissions }

/**
 * 子页的Up一层。顶栏Back按钮和系统Back键都按这张表走,不要在各子页各记一遍——
 * 两处各写一套就会漏,Back时直接跳回Settings首页。[Home] NoneUp一层,Back自己。
 */
internal fun SettingsPage.parent(): SettingsPage = when (this) {
    SettingsPage.Home -> SettingsPage.Home
    SettingsPage.Advanced, SettingsPage.PhoneOps,
    SettingsPage.MessagingChannels, SettingsPage.Capsule,
    SettingsPage.Language, SettingsPage.Recommendations,
    SettingsPage.Proactive, SettingsPage.Backup, SettingsPage.WebSearch,
    SettingsPage.ComputerAccess, SettingsPage.McpServers, SettingsPage.Permissions -> SettingsPage.Home
    SettingsPage.Wechat, SettingsPage.Telegram, SettingsPage.Discord, SettingsPage.Slack -> SettingsPage.MessagingChannels
    SettingsPage.CapsuleEntries -> SettingsPage.Capsule
    SettingsPage.Sandbox, SettingsPage.Plugins,
    SettingsPage.Root, SettingsPage.Developer -> SettingsPage.Advanced
    SettingsPage.EnvVars -> SettingsPage.Plugins
    SettingsPage.DeviceDirectories, SettingsPage.AppAccess, SettingsPage.SelfCheck, SettingsPage.AppPace -> SettingsPage.PhoneOps
    SettingsPage.RunStats, SettingsPage.ProactiveDiag -> SettingsPage.Developer
}

/**
 * 在这一页按Back去哪:[entry] 是从别处直接Open的那一页(见 SettingsScreen 的 openPage),在它Up面Back就LeaveSettings(null),
 * 回到Open它的地方;[jump] 是Settings里跨分支Skipped来的那一页,Back回到跳出的那页;其余的页照 [parent] 一层层回去。
 */
internal fun SettingsPage.backTo(entry: SettingsPage?, jump: SettingsJump? = null): SettingsPage? = when {
    this == entry -> null
    jump != null && jump.to == this -> jump.from
    else -> parent()
}

/**
 * Settings里从一页跳到另一棵子树里的页(比如 Phone control › Built-in helper 里点 root 去 Advanced › root):
 * 在 [to] UpBack回到 [from],不按 [parent] 退到别的分支。
 */
internal data class SettingsJump(val from: SettingsPage, val to: SettingsPage)

/** Depth in the settings hierarchy for directional NavSlide transitions. */
internal fun SettingsPage.depth(): Int = when (this) {
    SettingsPage.Home -> 0
    else -> 1 + parent().depth()
}
