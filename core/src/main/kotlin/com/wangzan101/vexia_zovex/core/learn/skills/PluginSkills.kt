package com.wangzan101.vexia_zovex.core.learn.skills

import com.wangzan101.vexia_zovex.core.learn.knowledge.GuideInfo

/** PluginsSkills的 kind;Name是 `<plugin-id>/<skill-name>`,Read only,随Plugins启用/停用出现or消失。 */
const val PLUGIN_KIND = "plugin"

/** EnabledPlugins提供的Read onlySkills;实现由 app 层提供,按Current注册表现读。 */
interface PluginSkills {
    /** 只BackEnabledPlugins的Skills;kind = [PLUGIN_KIND],name = `<pluginId>/<skillName>`。 */
    fun entries(): List<GuideInfo>

    /** 读某个Files的正文(SKILL.md orAttachments,去掉头部);读不到Back null。 */
    fun read(info: GuideInfo, file: String): String?
}
