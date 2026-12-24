package com.wangzan101.vexia_zovex.core.run.record

import com.wangzan101.vexia_zovex.core.net.scalar
import com.wangzan101.vexia_zovex.core.screen.observation.ObsKind
import com.wangzan101.vexia_zovex.core.screen.observation.PlaceKind
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put

/**
 * 旧Run records里Change了名的事件,Read前Use成Now的写法(只在读的时候Use,Files不动):
 * - screen_text(Reading the screen交给Model的元素Text)→ observed:一条读到的观察,地方是那时的站点or App,编号为 0;
 * - screen_saved(存Down一帧Reading the screen画面)→ media。
 */
internal object LegacyEvents {
    fun upgrade(e: JsonElement): JsonElement {
        val o = e as? JsonObject ?: return e
        return when ((o["type"] as? JsonPrimitive)?.contentOrNull) {
            "screen_text" -> buildJsonObject {
                put("type", "observed")
                o["atMs"]?.let { put("atMs", it) }
                o["step"]?.let { put("step", it) }
                put("kind", ObsKind.Read.wire)
                val site = o.scalar("site")
                val app = o.scalar("app")
                // 那时WebUp报站点,PhoneUp报 App
                (site?.let { PlaceKind.Site to it } ?: app?.let { PlaceKind.App to it })?.let { (k, n) ->
                    put("place", buildJsonObject { put("kind", k.wire); put("name", n) })
                    put("source", if (k == PlaceKind.Site) "web" else "phone")
                }
                put("text", (o["names"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.orEmpty().joinToString("\n"))
                o["inputs"]?.let { put("inputs", it) }
                o["focused"]?.let { put("focused", it) }
            }
            "screen_saved" -> buildJsonObject {
                put("type", "media")
                o["atMs"]?.let { put("atMs", it) }
                o["screenshotId"]?.let { put("mediaId", it) }
                o["step"]?.let { put("step", it) }
                o["app"]?.let { put("place", it) }
            }
            else -> o
        }
    }
}
