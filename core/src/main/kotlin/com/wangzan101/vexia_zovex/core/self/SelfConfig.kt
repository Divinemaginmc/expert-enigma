package com.wangzan101.vexia_zovex.core.self

import com.wangzan101.vexia_zovex.core.prompt.Prompts
import com.wangzan101.vexia_zovex.core.tool.AgentTool
import com.wangzan101.vexia_zovex.core.tool.Args
import com.wangzan101.vexia_zovex.core.tool.Concurrency
import com.wangzan101.vexia_zovex.core.tool.Risk
import com.wangzan101.vexia_zovex.core.tool.ToolContext
import com.wangzan101.vexia_zovex.core.tool.ToolDef
import com.wangzan101.vexia_zovex.core.tool.ToolExecution
import com.wangzan101.vexia_zovex.core.tool.Verb
import com.wangzan101.vexia_zovex.core.tool.fail
import com.wangzan101.vexia_zovex.core.tool.ok
import com.wangzan101.vexia_zovex.core.tool.str
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

/**
 * ModelChange Vexia Zovex 自己Settings的唯一入口(App 实现,核心只认这几个键)。
 *
 * 能Change什么由 App 定:**Model与 Key", "DeleteData一律不给**——前者等于让ModelUse掉自己的脑子", "花User的钱,
 * 后者不可逆。给的都是可逆的Preferences项。
 */
interface SelfConfig {
    /** Now能Change哪些项", "各自是什么Value。 */
    fun options(): List<Option>

    /** Change一项;[value] 必须在 [Option.choices] 里。OKBack null,否则是一句原因。 */
    fun set(key: String, value: String): String?

    /** 一项Settings;[label] 是给人看的Name,[value] 是Now的Value,[choices] 是可选的几个Value(空的表示自由文本)。 */
    data class Option(val key: String, val label: String, val value: String, val choices: List<String> = emptyList())
}

const val SETTINGS_LIST = "settings_list"
const val SETTINGS_SET = "settings_set"

private fun port(ctx: ToolContext): SelfConfig =
    ctx.config.selfConfig ?: error("settings tools are not offered in this run")

/** 列出 Vexia Zovex 自己能Change的Settings:键", "给人看的Name", "Now的Value", "可选Value。Read only。 */
internal object SettingsList : AgentTool {
    override val verb = Verb.SettingsList
    override val label = "Read settings"
    override val risk = Risk.Read
    override val concurrency = Concurrency.ParallelSafe

    override fun available(ctx: ToolContext) = ctx.config.selfConfig != null

    override val def = ToolDef(SETTINGS_LIST, Prompts.tool(SETTINGS_LIST), emptyMap(), emptyList())

    override suspend fun execute(a: Args, ctx: ToolContext): ToolExecution = ok {
        putJsonArray("settings") {
            port(ctx).options().forEach { o ->
                addJsonObject {
                    put("key", o.key); put("label", o.label); put("value", o.value)
                    if (o.choices.isNotEmpty()) putJsonArray("choices") { o.choices.forEach { add(it) } }
                }
            }
        }
    }
}

/** Change Vexia Zovex 自己的一项Settings;键和Value都得From [SettingsList]。 */
internal object SettingsSet : AgentTool {
    override val verb = Verb.SettingsSet
    override val label = "Change a setting"
    override val risk = Risk.Write
    /** 不动屏幕:Change的是 Vexia Zovex 自己的Settings,和Current任务的屏None关。 */
    override val offScreen = true

    override fun available(ctx: ToolContext) = ctx.config.selfConfig != null

    override val def = ToolDef(SETTINGS_SET, Prompts.tool(SETTINGS_SET), mapOf(
        "key" to str("The setting key from settings_list."),
        "value" to str("The new value, one of that setting's choices."),
    ), listOf("key", "value"))

    override suspend fun execute(a: Args, ctx: ToolContext): ToolExecution {
        val key = a.str("key") ?: return fail("missing_key", "Give the setting key from settings_list.")
        val value = a.str("value") ?: return fail("missing_value", "Give the new value.")
        val problem = port(ctx).set(key, value)
        if (problem != null) return fail("bad_value", problem)
        return ok {
            put("key", key)
            put("value", port(ctx).options().firstOrNull { it.key == key }?.value ?: value)
        }.committing()
    }
}
