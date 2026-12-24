package com.wangzan101.vexia_zovex.browser

import com.wangzan101.vexia_zovex.core.cap.web.WebUrlPolicy
import com.wangzan101.vexia_zovex.core.model.takeWhole
import com.wangzan101.vexia_zovex.core.workspace.AtomicFiles
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import java.io.File

/**
 * 一个网站在Browser页Up的Look:Name([name],读不到为 null)和它的来历([rank],见 [SiteNames]),
 * 网站图标存Down的Time([iconAtMs],None图标为 null;界面按它判断要不要重读图标Files)。
 */
data class SiteLook(val name: String?, val rank: Int, val iconAtMs: Long?)

/** 界面Up画一个网站要的All:Name", "Name的第一个字", "底色(None图标时用)", "图标Files和它的Versions。 */
data class SiteFace(val host: String, val name: String, val initial: String, val color: Long, val icon: File?, val iconAtMs: Long)

/**
 * 网站的Name和图标:User在Browser页里Open web page时Remember(Name取自页面,图标取自 WebView 收到的网站图标),给「Favorites」「Recently opened」用。
 * 按主机名记;同时记到可注册域名Up(那边None yet更OK时),同一网站别的子域名的页面也认得。
 * Name存在 App 私有Directory的一个 JSON Files里,图标是旁边 icons Directory里的 PNG;Files坏了就从空表重NewFrom。
 */
class SiteLooks(dir: File, private val clock: () -> Long = System::currentTimeMillis) {
    private val file = File(dir, FILE)
    private val iconDir = File(dir, ICONS)
    private val _entries = MutableStateFlow(load())

    /** 主机名 → Look。 */
    val entries: StateFlow<Map<String, SiteLook>> = _entries.asStateFlow()

    /** Remember页面给出的Name:来历不比已有的差才Use。 */
    @Synchronized
    fun named(host: String, name: String, rank: Int) {
        val n = name.trim().takeIf { it.isNotEmpty() } ?: return
        var map = _entries.value
        keys(host).forEachIndexed { i, h ->
            val cur = map[h]
            // 主机名本身:同样可靠的NewName也Use;可注册域名:只在更可靠时Use(别的子域名的页面不抢首页的Name)
            val replace = cur?.name == null || (if (i == 0) rank >= cur.rank else rank > cur.rank)
            if (replace && cur?.name != n) map = map + (h to SiteLook(n, rank, cur?.iconAtMs))
        }
        if (map != _entries.value) save(map)
    }

    /**
     * 图标写进 [iconFile] 之前先问这里:要存到哪些主机名Up。主机名本身None图标", "or存了超过 [ICON_REFRESH_MS] 时存;
     * 可注册域名None yet图标时也存一份。每Open一页都会收到图标,这样不会每次都重写。
     */
    @Synchronized
    fun iconTargets(host: String): List<String> = keys(host).filterIndexed { i, h ->
        val at = _entries.value[h]?.iconAtMs
        at == null || (i == 0 && clock() - at >= ICON_REFRESH_MS)
    }

    /** 这个主机名的图标Files(可能还不存在)。 */
    fun iconFile(host: String): File = File(iconDir, "${host.lowercase()}.png")

    /** 图标已经写进 [iconFile]。 */
    @Synchronized
    fun iconSaved(host: String) {
        val h = host.lowercase()
        val cur = _entries.value[h]
        save(_entries.value + (h to SiteLook(cur?.name, cur?.rank ?: 0, clock())))
    }

    /** 画这个网站要的Look:先找主机名本身,再找可注册域名;都None时Name", "底色按主机名推。 */
    fun face(host: String): SiteFace = faceOf(host, _entries.value, ::iconFile)

    @Synchronized
    fun clear() {
        iconDir.listFiles()?.forEach { it.delete() }
        save(emptyMap())
    }

    private fun load(): Map<String, SiteLook> {
        if (!file.isFile) return emptyMap()
        return try {
            (Json.parseToJsonElement(file.readText()) as? JsonObject)?.mapNotNull { (h, e) ->
                val o = e as? JsonObject ?: return@mapNotNull null
                val rank = (o["rank"] as? JsonPrimitive)?.intOrNull ?: 0
                // 早先按别的页面的Title起的Name可能是错的(见 SiteNames):丢掉,等首页or声明的网站名重New起
                val name = (o["name"] as? JsonPrimitive)?.takeIf { it.isString }?.content?.takeIf { rank >= SiteNames.RANK_HOME_TITLE }
                h to SiteLook(name, if (name == null) 0 else rank, (o["iconAt"] as? JsonPrimitive)?.longOrNull)
            }?.toMap().orEmpty()
        } catch (e: SerializationException) {
            emptyMap()
        }
    }

    private fun save(map: Map<String, SiteLook>) {
        _entries.value = map
        file.parentFile?.mkdirs()
        val json = JsonObject(map.mapValues { (_, l) ->
            buildJsonObject {
                l.name?.let { put("name", it) }
                put("rank", l.rank)
                l.iconAtMs?.let { put("iconAt", it) }
            }
        }).toString()
        // 先写临时Files再Rename chat,写到一半被杀不会留Down半个Files
        AtomicFiles.write(file, json, durable = false, move = AtomicFiles.Move.Rename, fallback = AtomicFiles.Fallback.WriteDirect)
    }

    companion object {
        private const val FILE = "browser_sites.json"
        private const val ICONS = "browser_icons"
        /** 同一主机名的图标隔这么久才重存一次(网站Use了图标时跟Up)。 */
        const val ICON_REFRESH_MS = 24L * 60 * 60 * 1000

        /** 主机名本身,再加Up它的可注册域名(不同时)。 */
        fun keys(host: String): List<String> {
            val h = host.trim().lowercase().removePrefix("www.")
            if (h.isEmpty()) return emptyList()
            val site = WebUrlPolicy.registrable(h)
            return if (site == null || site == h) listOf(h) else listOf(h, site)
        }

        fun faceOf(host: String, looks: Map<String, SiteLook>, iconFile: (String) -> File?): SiteFace {
            val found = keys(host).mapNotNull { looks[it] }
            val name = found.firstNotNullOfOrNull { it.name } ?: SiteNames.fallback(host)
            val iconKey = keys(host).firstOrNull { looks[it]?.iconAtMs != null }
            return SiteFace(
                host, name, SiteNames.initial(name), SiteTiles.color(host),
                iconKey?.let(iconFile), iconKey?.let { looks[it]?.iconAtMs } ?: 0L,
            )
        }
    }
}

/**
 * 网站的Name从哪来,越可靠 [rank] 越Large:页面声明的网站名(og:site_name", "application-name)最可靠;
 * 首页的Title次之(多半以网站名开头)。别的页面的Title不拿来起名:里面哪一段是网站名Speak不准,Sign in", "Error这类页面的Title
 * 末段常是「统一Sign in」之类的页面名,会把网站Change错名。都None时用主机名推一个。
 */
object SiteNames {
    const val RANK_DECLARED = 3
    /** 来历Low于它的Name(早先按别的页面的TitleRemember的)不再用,读进来时丢掉(见 [SiteLooks])。 */
    const val RANK_HOME_TITLE = 2
    /** Name太长时截到这么多字(网格里一格放不DownMore)。 */
    const val MAX_LEN = 12

    /** Title里网站名和页面名之间常用的分隔:两边带空格的横线", "冒号,or竖线", "Down划线", "Interval号。 */
    private val SEPARATORS = Regex(" ""\s+[-–—:：]\s+|\s*[|｜_·•]\s*" "")

    /** 从页面Up读到的东西ChooseName和它的来历:声明的网站名,or首页Title的第一段;选不出为 null。 */
    fun pick(declared: String?, title: String?, homePage: Boolean): Pair<String, Int>? {
        clean(declared)?.let { return it to RANK_DECLARED }
        if (!homePage) return null
        val first = title?.split(SEPARATORS)?.firstNotNullOfOrNull(::clean) ?: return null
        return first to RANK_HOME_TITLE
    }

    /** 在页面主框架里读网站名和Title的Read onlyScript,结果是 {site, title} 的 JSON(经 evaluateJavascript 再Package一层字符串)。 */
    val SCRIPT = " ""(function(){try{function m(s){var e=document.querySelector(s);return e&&e.content?String(e.content):'';}
return JSON.stringify({site:m('meta[property="og:site_name"]')||m('meta[name="application-name"]')||m('meta[name="apple-mobile-web-app-title"]'),title:String(document.title||'')});}catch(x){return null;}})()" ""

    /** 解析 [SCRIPT] 的结果:(声明的网站名, Title);读不出为 null。 */
    fun parse(raw: String?): Pair<String?, String?>? {
        val inner = runCatching { (Json.parseToJsonElement(raw ?: return null) as? JsonPrimitive)?.takeIf { it.isString }?.content }.getOrNull() ?: return null
        val o = runCatching { Json.parseToJsonElement(inner) as? JsonObject }.getOrNull() ?: return null
        fun str(k: String) = (o[k] as? JsonPrimitive)?.takeIf { it.isString }?.content?.takeIf { it.isNotBlank() }
        return str("site") to str("title")
    }

    /** 路径是空or / 时算首页。 */
    fun isHomePage(url: String): Boolean {
        val path = runCatching { java.net.URI(url.trim()).rawPath }.getOrNull().orEmpty()
        return path.isEmpty() || path == "/"
    }

    /** None读到Name时:可注册域名去掉后缀(shop.example.com → example);IP 等原样。 */
    fun fallback(host: String): String {
        val h = host.trim().lowercase().removePrefix("www.")
        if ('.' !in h || h.startsWith("[") || h.all { it.isDigit() || it == '.' }) return h
        WebUrlPolicy.registrable(h)?.let { return it.substringBefore('.') }
        return h.substringBeforeLast('.')
    }

    /** Name的第一个字(西文Large写)。 */
    fun initial(name: String): String {
        val cp = name.trim().codePointAt0() ?: return "?"
        return String(Character.toChars(cp)).uppercase()
    }

    private fun String.codePointAt0(): Int? = if (isEmpty()) null else codePointAt(0)

    private fun clean(s: String?): String? {
        val t = s?.replace(Regex("\\s+"), " ")?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        return if (t.length > MAX_LEN) t.takeWhole(MAX_LEN).trimEnd() else t
    }
}

/** None图标时网站方块的底色:按主机名(不计 www)固定Choose,同一网站每次都一样。 */
object SiteTiles {
    /** 深浅色Down都压得住白字的几种颜色(ARGB)。 */
    val PALETTE = listOf(
        0xFFE5533D, 0xFFF08A24, 0xFFC9A100, 0xFF2E9E5B, 0xFF16A0A0,
        0xFF2F7DE1, 0xFF5B5BD6, 0xFF9A4FD0, 0xFFD6457F, 0xFF6B7280,
    )

    fun color(host: String): Long {
        val key = host.trim().lowercase().removePrefix("www.")
        // FNV-1a:相近的主机名也分得开,每次运行结果一样
        var h = 0x811C9DC5.toInt()
        for (ch in key) h = (h xor ch.code) * 0x01000193
        return PALETTE[Math.floorMod(h, PALETTE.size)]
    }
}
