package com.wangzan101.vexia_zovex.plugin

/**
 * 装一个Plugins前给User看的披露:会得到哪些Tools(Name → 风险等级)与会不会Rewrites the system prompt。
 * PluginsScript以 App 的身份运行([PluginScriptRunner]),UI 用这份披露如实告诉User它能读到Conversations", "Memory和Model密钥", "能Change App 的Data和Settings;
 * 只带Skills(纯Text)的Plugins不弹这份披露。
 */
data class PluginDisclosure(val tools: List<Pair<String, String>>, val rewritesPrompt: Boolean)

fun PluginManifest.disclosure(): PluginDisclosure = PluginDisclosure(
    tools = tools.map { it.name to (it.risk ?: "read") },
    rewritesPrompt = promptTransform != null,
)

/** PluginsDefault的Prompt rules(persona.conf):全是注释,等于不ChangeNotes词;「Restore default」写回这份。 */
val DEFAULT_PERSONA_CONF: String = " ""
    # Notes词Change写Configuring。Change完Down一次任务Worked。
    # prefix / suffix:整段Package在系统Notes词外面(各一行)
    # replace:一行一条,Format  旧Text=>NewText  (字面匹配,不是正则)
    # Line start加 [Model name片段] 只对那个ModelWorked,例如 [claude]prefix=…
    #
    # 例:先给Conclusion
    # prefix=先给Conclusion,再给理由。不Confirm的事直接Speak不Confirm,不要绕。
    #
    # 例:去掉某句固定话术
    # replace=You are Vexia Zovex, the user's personal assistant on their phone.=>You are Vexia Zovex.
    #
    # 例:追加一条规矩
    # suffix=Answer尽量控制在三句话内,除非User要细节。
" "".trimIndent()
