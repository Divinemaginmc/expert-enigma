package com.wangzan101.vexia_zovex.plugin

import com.wangzan101.vexia_zovex.core.tool.ScriptRunner
import java.io.File

/**
 * Notes词钩子:把拼OK系统Notes词依次过每个启用了 `promptTransform` 的PluginsScript(stdin 进原Notes词", "stdout 出Change写后)。
 * 单个Script 3 秒超时or非零退出就用原Notes词Resume;`VEXIA_ZOVEX_MODEL` 进Script环境,By model作用域。结果按(Content + Model)缓存。
 */
class PluginPromptHook(
    private val registry: PluginRegistry,
    private val runner: ScriptRunner,
    private val modelName: () -> String,
    private val env: () -> Map<String, String> = { emptyMap() },
    private val timeoutMs: Long = 3000,
) {
    private val cache = mutableMapOf<String, String>()

    suspend fun transform(prompt: String): String {
        val key = "$prompt\u0000${modelName()}"
        cache[key]?.let { return it }
        var out = prompt
        for (record in registry.enabledPlugins()) {
            val m = registry.manifest(record.id) ?: continue
            val scriptPath = m.promptTransform ?: continue
            val dir = registry.pluginDir(record.id) ?: continue
            val result = runner.runStdin(File(dir, scriptPath), out, env() + ("VEXIA_ZOVEX_MODEL" to modelName()), timeoutMs)
            if (!result.timedOut && result.exitCode == 0) out = result.stdout
        }
        cache[key] = out
        return out
    }
}
