package com.wangzan101.vexia_zovex.core.prompt

import com.wangzan101.vexia_zovex.core.model.ToolSpec
import java.security.MessageDigest

/** 本任务Notes词的Versions:系统Notes词加Tools定义的摘要,写进Run records;对比评测时据此区分Notes词Versions。 */
object PromptVersion {
    fun of(system: String, tools: List<ToolSpec>): String {
        val text = system + tools.joinToString(" ") { "\n\n" + it.name + "\n" + it.description + "\n" + it.parametersJsonSchema }
        return MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8)).take(6).joinToString(" ") { "%02x".format(it) }
    }
}
