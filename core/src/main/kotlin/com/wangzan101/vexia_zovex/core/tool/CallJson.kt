package com.wangzan101.vexia_zovex.core.tool

import com.wangzan101.vexia_zovex.core.net.UrlHost
import com.wangzan101.vexia_zovex.core.screen.observation.Place
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/** Calls参数;不是 JSON 对象时按空参数处理(由Tools层去拒)。 */
internal fun parseArgs(json: String): JsonObject = try {
    Json.parseToJsonElement(json.ifBlank { "{}" }) as? JsonObject ?: JsonObject(emptyMap())
} catch (e: SerializationException) {
    JsonObject(emptyMap())
}

/** 结果里报的「在哪」:PhoneUp是前台 App,WebUp是站点(动作自带的 screen 里报的也算);都没报为 null。 */
internal fun placeOf(content: JsonObject): Place? {
    val screen = content["screen"] as? JsonObject
    fun f(o: JsonObject?, k: String) = (o?.get(k) as? JsonPrimitive)?.contentOrNull
    (f(content, "currentApp") ?: f(screen, "currentApp"))?.let { return Place.app(it) }
    return (f(content, "currentSite") ?: f(screen, "currentSite"))?.let(Place::site)
}

/** 结果里带着站点的动作(Reading the screen的 currentSite", "Open web page与读页的URL)。 */
private val SITE_RESULT_VERBS = setOf(Verb.Observe, Verb.ListElements, Verb.Navigate, Verb.ReadPage)

/**
 * 这次Calls之后任务在哪;结果没Speak为 null(沿用之前的)。「在哪」分Phone App 与网站:Use到Web", "Use了站点都算Use了地方。
 * Open web page", "读页的结果只带URL:按URL的主机算到了哪个站点(和Reading the screen报的 currentSite 同一算法)。
 */
internal fun placeAfter(verb: Verb?, content: JsonObject): Place? =
    placeOf(content) ?: if (verb in SITE_RESULT_VERBS && content["ok"] == JsonPrimitive(true))
        (content["url"] as? JsonPrimitive)?.contentOrNull?.let(UrlHost::of)?.let(Place::site) else null
