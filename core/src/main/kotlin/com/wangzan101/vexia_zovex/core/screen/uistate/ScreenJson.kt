package com.wangzan101.vexia_zovex.core.screen.uistate

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

object ScreenJson {
    /**
     * observe 的元素数组;center Use成与 tap 坐标相同的 0–999(像素只在Port内部用);bounds Use成 size=[宽,High](同一网格,省两个冗余角坐标);Back数组与被截掉的元素数。
     * Status位(states", "editable", "scrollable", "focused", "secret)平时由窗口树([UiTreeJson])带着;Fast照None窗口树时(Web)写在元素Up,
     * 否则Model分不清勾没勾", "能不能点", "哪块能滚。链接目标 href 只有Web有,一直写。
     * 只能Long-pressing的行(#1242 起也建条目", "窗口树里带 ref)自己也留在表里,树里的 ref 才都对得Up;
     * 它没Name也不可点,[UiElement.meaningful] 不算它(效果判定", "质量判定的元素数不变)。
     */
    fun elements(s: ScreenSnapshot, maxElements: Int): Pair<JsonArray, Int> {
        val all = s.elements.filter { it.meaningful || it.longClickable }
        val ownStates = s.windows.isEmpty()
        val arr = buildJsonArray {
            for (e in all.take(maxElements)) add(buildJsonObject {
                put("ref", e.ref)
                put("role", e.role)
                put("name", e.name)
                put("center", buildJsonObject { put("x", normalize(e.centerX, s.width)); put("y", normalize(e.centerY, s.height)) })
                if (e.bounds.size == 4) put("size", JsonArray(listOf(JsonPrimitive(e.bounds[2] - e.bounds[0]), JsonPrimitive(e.bounds[3] - e.bounds[1]))))
                e.resourceId?.let { put("resourceId", it) }
                if (e.hint) put("hint", true)
                if (ownStates) {
                    val states = UiStates.ALL.filter { it in e.states }
                    if (states.isNotEmpty()) put("states", JsonArray(states.map(::JsonPrimitive)))
                    if (e.editable) put("editable", true)
                    if (e.scrollable) put("scrollable", true)
                    if (e.longClickable) put("longClickable", true)
                    if (e.focused) put("focused", true)
                    if (e.secret) put("secret", true)
                }
                e.href?.let { put("href", it) }
            })
        }
        return arr to (all.size - arr.size).coerceAtLeast(0)
    }
}
