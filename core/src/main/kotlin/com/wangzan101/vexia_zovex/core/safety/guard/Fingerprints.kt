package com.wangzan101.vexia_zovex.core.safety.guard

import com.wangzan101.vexia_zovex.core.tool.Verb
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject

/** Reading the screen", "View image", "诊断屏幕一类:守卫按Tools计重复,不按参数。 */
internal val DIAGNOSTIC_VERBS = setOf(Verb.Observe, Verb.ListElements, Verb.Screenshot, Verb.Describe, Verb.Diagnose, Verb.ViewPastScreens)
/** Read only不动的看页面一类:页面没变时反复用它们读,由 [OperationGuards.read] 管。 */
internal val PAGE_READ_VERBS = DIAGNOSTIC_VERBS + setOf(Verb.ReadPage, Verb.EvaluateJs, Verb.SiteCommand)

/** Tools结果的指纹(不含每次都Use的Reading the screen编号)。 */
internal fun resultFingerprint(content: JsonObject): Long {
    val text = JsonObject(content - "snapshotId" - "guard" - "advice").toString()
    var h = -0x340d631b7bdddcdbL
    for (b in text.toByteArray(Charsets.UTF_8)) h = (h xor (b.toLong() and 0xff)) * 0x100000001b3L
    return h
}

/** 画面指纹:元素列表文本的 64 位 FNV-1a。Plain textModelNoneScreenshot,也能判断「画面没变」。 */
internal fun elementsHash(elements: JsonArray?): Long? {
    elements ?: return null
    // 不含编号:稳定编号开着时同一屏里重复的同名元素每次读都UseNew编号,不该被当成Use了一屏
    val text = JsonArray(elements.map { e -> (e as? JsonObject)?.let { JsonObject(it - "ref") } ?: e }).toString()
    var h = -0x340d631b7bdddcdbL
    for (b in text.toByteArray(Charsets.UTF_8)) {
        h = (h xor (b.toLong() and 0xff)) * 0x100000001b3L
    }
    return h
}
