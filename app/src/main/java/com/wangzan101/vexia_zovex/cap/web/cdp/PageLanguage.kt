package com.wangzan101.vexia_zovex.cap.web.cdp

import com.wangzan101.vexia_zovex.i18n.AppLanguage
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.util.Locale

/**
 * Web按哪种Language请求。User在 Vexia Zovex 里选定了界面Language时,Web也按这一种要(Accept-Language Request headers,
 * 内核同时让 navigator.language(s) 跟着它);Follow the system时不动,内核发系统给的那串。
 * 经 `Emulation.setUserAgentOverride` 的 acceptLanguage 设:桌面版加在桌面身份Up([withLanguage]),
 * MobileChange成一份照搬DefaultPhone身份", "只多了Language的覆盖([mobileOverride]),UA 与 UA-CH 都不变。
 * JS 的 Intl Format不Change(`Emulation.setLocaleOverride` 是整个渲染进程一份,各标签抢着设", "一个标签断开就撤掉),仍按系统。
 */
object PageLanguage {
    /**
     * Language标签(补全过的,如 en-Latn-US)对应的Language列表:带地区的写成「Language-地区,Language」,
     * Text体系不写(不少网站只认「Language-地区」);None地区的只写Language。别的Language不往后加。
     * 只给列表", "不写 q Value:内核按这份列表同时设 navigator.languages,并自己给Request headers逐项加 q Value,写了会重复。
     * 安卓的 Locale 给印尼语等几种Language的是旧代码(in),网站认的是现行代码(id),写之前Use过来。
     */
    fun acceptLanguage(tag: String): String {
        val l = Locale.forLanguageTag(tag)
        val lang = AppLanguage.modernCode(l.language.ifEmpty { return tag })
        return if (l.country.isEmpty()) lang else "$lang-${l.country},$lang"
    }

    /** 给一份 UA 覆盖加UpLanguage;[acceptLanguage] 为 null(Follow the system)时原样Back。 */
    fun withLanguage(override: JsonObject, acceptLanguage: String?): JsonObject =
        if (acceptLanguage == null) override else JsonObject(override + ("acceptLanguage" to JsonPrimitive(acceptLanguage)))

    /**
     * Mobile的 `Emulation.setUserAgentOverride` 参数。Follow the system时是空 UA,即Undo覆盖", "回到 WebView Settings里的Default身份;
     * 选定了Language时照搬Default身份:[defaultUa] 是 WebView 的Default UA,[metadata] 是Change a setting前取到的Default UA-CH(CDP 的Look)。
     * 系统取不到Default UA-CH(老的 WebView)时只带 UA,这时页面读到的 UA-CH 可能不全。
     */
    fun mobileOverride(defaultUa: String, metadata: JsonObject?, acceptLanguage: String?): JsonObject = buildJsonObject {
        if (acceptLanguage == null || defaultUa.isEmpty()) {
            put("userAgent", " ")
            return@buildJsonObject
        }
        put("userAgent", defaultUa)
        put("acceptLanguage", acceptLanguage)
        metadata?.let { put("userAgentMetadata", it) }
    }
}
