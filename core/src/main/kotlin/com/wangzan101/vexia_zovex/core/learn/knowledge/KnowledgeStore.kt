package com.wangzan101.vexia_zovex.core.learn.knowledge

import com.wangzan101.vexia_zovex.core.prompt.Feedback

private val GENERIC = setOf("app", "apps", "web", "www", "site", "browser")

// 太泛的Chinese词:只有 “Open/进入/去”+词 这种明确点名时才算命Medium(“Settings一个闹钟”不算)
private val GENERIC_ZH = setOf(
    "Settings", "Browser", "Search", "Maps", "Camera", "Photos", "日历", "时钟", "天气", "音乐",
    "Video", "Files", "短信", "Phone", "邮件", "商城", "Apply", "Phone",
)
private val NAMING_PREFIXES = listOf("Open", "进入", "去")

// 常见的系统类 App 名。品牌词后面紧跟着它(「某牌Apply市场」)时,Speak的是这个 App,不是品牌自己的商城等条目
private val APP_KINDS = listOf(
    "Apply市场", "Apply商店", "Browser", "钱Package", "日历", "时钟", "Camera", "图库", "Files管理", "主题", "Cloud空间",
    "运动健康", "计算器", "便签", "备忘录", "录音机", "游戏Medium心", "Phone管家", "天气",
)

/**
 * Built in知识 + [learnedNotes]:Vexia Zovex 自学的 App 知识补充,按条目名附在对应条目正文后面并标明试用Medium还是已核实。
 * 匹配是Confirm性的字符串匹配,不CallsModel。
 */
class KnowledgeStore(private val bundled: List<KnowledgeEntry>, learnedNotes: Map<String, LearnedNote> = emptyMap()) {
    private val entries: List<KnowledgeEntry> = bundled.map { e ->
        val learned = learnedNotes[e.name] ?: return@map e
        e.copy(body = listOfNotNull(e.body,
            Feedback.format(if (learned.trial) "knowledge.learned_trial" else "knowledge.learned", "notes" to learned.text)).joinToString("\n\n"),
            trial = learned.trial)
    }

    /** 条目 [name] 的Built in正文本身(Don’t send自学补充);起草自学补充时拿它当「现有的Speak明」。 */
    fun builtIn(name: String): String? = bundled.firstOrNull { it.name == name && it.body != null }?.body

    private fun pick(c: List<KnowledgeEntry>): KnowledgeEntry? = c.firstOrNull { it.body != null } ?: c.firstOrNull()

    fun byPackage(pkg: String): KnowledgeEntry? = pick(entries.filter { pkg in it.packages })

    /** 主机名对Up的站点知识(最具体的域名优先,见 [SiteMatch])。 */
    fun byDomain(host: String): KnowledgeEntry? = pick(SiteMatch.best(host, entries) { it.domains })

    /**
     * 命Medium任务Text的条目。Installed App 的条目排最前,其次有正文的,再按命Medium词长度(越长越具体)。
     * [installed] 是Installed App(Package名, Show名):命Medium词后面紧跟着某个Installed App 的Name时,
     * Speak的是那个 App(如「某牌」+「Apply市场」),不算命Medium。
     */
    fun matchTask(text: String, limit: Int = 2, installed: List<Pair<String, String>> = emptyList()): List<KnowledgeEntry> {
        val t = text.lowercase()
        val packages = installed.map { it.first }.toSet()
        val followers = (APP_KINDS + installed.map { it.second.trim().lowercase() }.filter { it.length >= 2 }).distinct()
        return entries.mapNotNull { e -> score(e, t, followers)?.let { e to it } }
            .sortedWith(compareBy({ it.first.packages.none(packages::contains) }, { it.first.body == null }, { -it.second }))
            .map { it.first }
            .distinctBy { it.service } // 同一Server的 App 与站点只给排序靠前的那份;另一份进入该 App/站点时再按Package名/域名给
            .take(limit)
    }

    private fun score(e: KnowledgeEntry, text: String, followers: List<String>): Int? {
        var best = -1
        val terms = (listOf(e.display, e.name) + e.aliases).map { it.trim().lowercase() }
        // 条目自己的Name(如「某牌商城」)不算「另一个 App」
        val others = followers.filter { f -> terms.none { it.endsWith(f) } }
        for (x in terms) {
            if (x.length < 2 || x in GENERIC || (x.all { it.isDigit() } && x.length < 3)) continue
            val hit = if (x in GENERIC_ZH) NAMING_PREFIXES.any { text.contains(it + x) } else containsTerm(text, x, others)
            if (hit) best = maxOf(best, x.length)
        }
        for (d in e.domains) {
            val x = d.trim().lowercase()
            // 域名也是英文词,一样要边界:否则 x.com 会命Medium xx.com", "zhihu.com 会命Medium nzhihu.com
            if (x.length >= 3 && containsTerm(text, x)) best = maxOf(best, x.length)
        }
        return best.takeIf { it >= 0 }
    }

    // 英文/数字词要求单词边界,免得 "mm" 命Medium "command";Chinese直接子串
    // [others] 是别的 App 的Name:命Medium词后面紧跟着它时,命Medium词只是那个 App Name的一部分
    private fun containsTerm(text: String, term: String, others: List<String> = emptyList()): Boolean {
        var from = 0
        while (true) {
            val i = text.indexOf(term, from)
            if (i < 0) return false
            val before = text.getOrNull(i - 1)
            val after = text.getOrNull(i + term.length)
            val leftOk = !term.first().isAsciiAlnum() || before == null || !before.isAsciiAlnum()
            val rightOk = !term.last().isAsciiAlnum() || after == null || !after.isAsciiAlnum()
            val namesOther = others.any { text.startsWith(it, i + term.length) }
            if (leftOk && rightOk && !namesOther) return true
            from = i + 1
        }
    }

    private fun Char.isAsciiAlnum() = this in 'a'..'z' || this in '0'..'9'

    companion object {
        /**
         * 读构建时Generate的索引里的 App(APP.md,安卓)与站点(SITE.md,Web)知识;正文取主Files去掉头部,
         * App 与站点Pass [KnowledgeEntry.related] 互相关联。
         */
        fun loadBundled(loader: ClassLoader = KnowledgeStore::class.java.classLoader): List<KnowledgeEntry> {
            val catalog = GuideCatalog.loadBundled(loader)
            val infos = catalog.items.associateBy { it.kind to it.name }
            val siteDomains = catalog.rows.filter { it.kind == KnowledgeIndex.SITE }.associate { it.name to it.domains }
            return catalog.rows.filter { it.kind == KnowledgeIndex.APP || it.kind == KnowledgeIndex.SITE }.map { e ->
                val app = e.kind == KnowledgeIndex.APP
                KnowledgeEntry(
                    name = e.name, display = e.display, surface = if (app) Surface.Android else Surface.Web,
                    packages = e.packages, domains = e.domains, aliases = e.aliases,
                    open = e.open, description = e.description,
                    body = catalog.fullText(infos.getValue(e.kind to e.name))?.trim()?.ifEmpty { null },
                    packageAliases = e.packageAliases,
                    links = e.links.map { raw -> raw.split('|').map(String::trim).let { Link(it[0], it[1], it.getOrNull(2)) } },
                    related = if (app) e.sites else e.apps,
                    webDomains = if (app) e.sites.flatMap { siteDomains[it].orEmpty() }.distinct() else emptyList(),
                    commands = e.commands,
                )
            }
        }
    }
}
