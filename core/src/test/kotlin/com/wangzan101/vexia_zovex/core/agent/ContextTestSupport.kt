package com.wangzan101.vexia_zovex.core.agent

import com.wangzan101.vexia_zovex.core.model.Message
import com.wangzan101.vexia_zovex.core.model.Part

/** 一次请求里去掉每步接在末尾的运行时Status,便于按旧的Location看Tools结果与Notes。 */
internal fun List<Message>.withoutRuntime(): List<Message> = map(ContextBuilder::withoutRuntimeState).filter { it.parts.isNotEmpty() }

/** Messages的Text(不含运行时Status):Context拆掉外壳只留正文,其余原样。 */
internal fun Message.plainText(): String = ContextBuilder.withoutRuntimeState(this).let { m ->
    ContextBuilder.bodyOf(m) ?: m.parts.filterIsInstance<Part.Text>().joinToString(" ") { it.text }
}

/** 某种Context的正文,按出现顺序。 */
internal fun List<Message>.contextBodies(vararg kinds: ContextKind): List<String> =
    withoutRuntime().filter { ContextBuilder.kindOf(it) in kinds }.mapNotNull { ContextBuilder.bodyOf(it) }

/** 一次请求里的运行时Status正文,按出现顺序。 */
internal fun List<Message>.runtimeStates(): List<String> = flatMap { it.parts }.filterIsInstance<Part.Text>()
    .filter { ContextBuilder.kindOf(it.text) == ContextKind.RuntimeState }
    .map { ContextBuilder.bodyOf(com.wangzan101.vexia_zovex.core.model.Message(com.wangzan101.vexia_zovex.core.model.Role.User, listOf(it), com.wangzan101.vexia_zovex.core.model.Author.Vexia Zovex))!! }
