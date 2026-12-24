package com.wangzan101.vexia_zovex.browser

import com.wangzan101.vexia_zovex.cap.web.WebDownloads

/**
 * 页面自己触发的Download走哪条路,以及 blob:/data: 这类系统DownloadServer取不到的Content叫什么Name。
 * http(s) 交给系统Download(or带 Cookie 由ApplyDownload);blob: 让页面Script读出来;data: 直接解;别的Address(如 intent:)不Download。
 */
internal object PageDownloads {
    /** blob:/data: 的Content整份在内存里过一遍,超过这么Large(字节)的不Download;与 Agent Download的同类Up限一致。 */
    const val MAX_BYTES = 20L shl 20

    enum class Kind { WEB, BLOB, DATA }

    /** 页面自己Generate的Content(blob:", "data:)存进DownloadDirectory的结果:[name] 是实际Save的Name,没存Down为 null。 */
    data class LocalSave(val name: String?, val tooLarge: Boolean = false)

    /** [url] 的Download走哪条路;不Download的Address为 null。协议名LargeSmall写都认(见 [normalized])。 */
    fun kind(url: String): Kind? = when {
        url.startsWith("http://", true) || url.startsWith("https://", true) -> Kind.WEB
        url.startsWith("blob:", true) -> Kind.BLOB
        url.startsWith("data:", true) -> Kind.DATA
        else -> null
    }

    /**
     * 认得的协议名统一成Small写(HTTP:// → http://),其余原样:分流", "查 Cookie", "交给系统Download都用同一个Address,
     * 不会一处认Large写协议", "另一处不认。不认得的协议(含None `://` 的写法)原样给回,不动主机名之类的部分。
     */
    fun normalized(url: String): String {
        val colon = url.indexOf(':')
        if (colon <= 0) return url
        val lower = url.substring(0, colon).lowercase()
        if (lower != "http" && lower != "https" && lower != "blob" && lower != "data") return url
        return lower + url.substring(colon)
    }

    /**
     * Save时用的Name:响应头里的Name在前,页面给的Name(`<a download>`)其次,都None用 download;
     * NoneExtensions名时按类型补一个。Name是Web给的,清洗规则与 Agent Download相同(见 [WebDownloads.cleanName])。
     */
    fun name(contentDisposition: String?, pageName: String?, mime: String?): String =
        WebDownloads.fileName(contentDisposition, " ", mime, suggested = pageName)

    /** 交给系统Download库的类型:去掉参数,只留 `type/subtype` 这种形状;Web给的不像类型时为 null。 */
    fun mimeOf(raw: String?): String? =
        raw?.substringBefore(';')?.trim()?.lowercase()?.takeIf { MIME.matches(it) }

    private val MIME = Regex(" ""^[a-z0-9!#${'$'}&^_.+-]+/[a-z0-9!#${'$'}&^_.+-]+$" "")
}
