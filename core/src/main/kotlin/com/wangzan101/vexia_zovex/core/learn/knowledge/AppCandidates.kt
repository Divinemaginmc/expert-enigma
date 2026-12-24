package com.wangzan101.vexia_zovex.core.learn.knowledge

/**
 * User常按「种类」Speak的 App(计算器", "备忘录", "Camera……)。各厂商自带的那一个叫法和Package名各不相同,
 * 所以这里只记种类和人们怎么Speak它;This phoneUp是哪个,问系统([AppKindLookup])or比对PhoneUp的 App Name。
 */
enum class AppKind(val words: List<String>) {
    CALCULATOR(listOf("计算器", "計算機", "calculator")),
    CALENDAR(listOf("日历", "日曆", "行事曆", "calendar")),
    CAMERA(listOf("Camera", "相機", "camera")),
    CLOCK(listOf("闹钟", "鬧鐘", "时钟", "時鐘", "秒表", "alarm clock", "stopwatch")),
    GALLERY(listOf("Photos", "相簿", "图库", "圖庫", "gallery")),
    CONTACTS(listOf("Contacts", "通訊錄", "联系人", "聯絡人", "contacts")),
    DIALER(listOf("拨号", "撥號", "打Phone", "打電話", "dialer")),
    MESSAGES(listOf("短信", "簡訊", "sms")),
    EMAIL(listOf("邮件", "郵件", "邮箱", "電子郵件", "email")),
    BROWSER(listOf("Browser", "瀏覽器", "browser")),
    MAPS(listOf("Maps", "地圖")),
    MUSIC(listOf("音乐", "音樂", "music")),
    FILES(listOf("Files管理", "檔案管理", "file manager")),
    NOTES(listOf("备忘录", "備忘錄", "记事本", "記事本", "便签", "便簽", "笔记", "筆記", "memo", "notes")),
    WEATHER(listOf("天气", "天氣", "weather")),
    RECORDER(listOf("录音", "錄音", "voice recorder")),
}

/** This phoneUp系统登记的", "负责某一类的 App Package名(DefaultApply", "角色", "能接这类动作的);查不到为空。 */
fun interface AppKindLookup {
    suspend fun holders(kind: AppKind): List<String>
}

/**
 * 开局时找出User这句话可能指的", "This phoneUp装着的 App,作为候选交给Model(省掉先列出All apps 的那一轮)。
 * 只给候选", "不替Model决定", "不Open;都对不Upor太多时不给,Model照旧自己列。
 *
 * 两层,共用一套「这段字算不算在Speak一个 App」的规矩:
 * 1. 话里出现了某个已装 App 的完整Show名;
 * 2. 话里出现了某一类的Speak法([AppKind]):系统登记的这一类 App,加UpShow名本身就是这一类Speak法的 App(如Speak「备忘录」,PhoneUp叫「笔记」)。
 *
 * 规矩:长的Name优先(「WeChat读书」里的「WeChat」不算);种类Speak法紧跟在某个 App Name后面(Medium间至多夹「里的」这类字)的不算(「Small红书笔记」Speak的是Small红书);
 * 英文词要单词边界;过于泛的Show名(「Settings」「Camera」这类)不按Show名算,交给种类那一层。
 */
object AppCandidates {
    data class Candidate(val label: String, val pkg: String, val kind: AppKind?)

    /** 一类里候选多于这个数就当Speak不准,不给。 */
    internal const val MAX_PER_KIND = 3
    internal const val MAX_TOTAL = 5
    private const val HEADER = "Installed apps the request may refer to (matched from this phone's app names and the system's default apps; " +
        "launch one directly, or list apps if none fits): "

    private data class Span(val start: Int, val end: Int, val label: String?, val pkg: String?, val kind: AppKind?)

    /**
     * [installed] 是(Package名, Show名);[covered] 是已经由别处(App 知识的渠道行)给过Package名的,不重复给。
     */
    suspend fun resolve(
        text: String, installed: List<Pair<String, String>>, lookup: AppKindLookup?, covered: Set<String> = emptySet(),
        otherNames: List<String> = emptyList(),
    ): List<Candidate> {
        val t = text.lowercase()
        val labels = installed.filter { it.second.trim().length >= 2 }
        // 太泛的Show名不当Name用,那段字留给种类那一层(「New一条笔记」按「笔记」这一类找)
        val named = labels.filter { it.second.trim().lowercase() !in GENERIC_LABELS }
        // 所有可能算数的片段:已装 App 的Name", "别处(知识条目)认得的Name", "种类Speak法
        val raw = mutableListOf<Span>()
        // 片段的长度按转Small写后的写法算(个别字母转Small写后变长,如土耳其语的 İ)
        named.forEach { (pkg, label) ->
            val term = label.trim().lowercase()
            occurrences(t, term).forEach { raw += Span(it, it + term.length, label.trim(), pkg, null) }
        }
        otherNames.map { it.trim().lowercase() }.filter { it.length >= 2 }.distinct()
            .forEach { n -> occurrences(t, n).forEach { raw += Span(it, it + n.length, null, null, null) } }
        AppKind.entries.forEach { k -> k.words.forEach { w -> w.lowercase().let { term -> occurrences(t, term).forEach { raw += Span(it, it + term.length, null, null, k) } } } }
        // 长的优先;同长时具体的 App Name先于种类Speak法
        val accepted = mutableListOf<Span>()
        for (s in raw.sortedWith(compareBy({ -(it.end - it.start) }, { it.pkg == null }, { it.start }))) {
            if (accepted.any { it.start < s.end && s.start < it.end }) continue
            accepted += s
        }
        // 种类Speak法紧跟在一个 App Name后面(「Small红书笔记」「Small红书里的笔记」)Speak的是那个 App 里的东西;
        // 两个 App Name挨着(「淘宝京东比价」)各算各的
        val kept = accepted.filter { s ->
            s.kind == null || accepted.none { it.kind == null && it.end <= s.start && t.substring(it.end, s.start).let { gap -> gap.length <= 2 && gap.all { c -> c in INSIDE } } }
        }

        val out = LinkedHashMap<String, Candidate>()
        kept.filter { it.pkg != null }.sortedBy { it.start }
            .forEach { out.putIfAbsent(it.pkg!!, Candidate(it.label!!, it.pkg, null)) }
        val byPkg = installed.toMap()
        for (kind in kept.mapNotNull { it.kind }.distinct()) {
            val system = try {
                lookup?.holders(kind).orEmpty()
            } catch (e: kotlin.coroutines.cancellation.CancellationException) {
                throw e
            } catch (e: Exception) {
                emptyList()
            }.filter { it in byPkg }
            val byName = labels.filter { (_, l) -> kind.words.any { w -> l.trim().lowercase().contains(w.lowercase()) } }.map { it.first }
            val pkgs = (system + byName).distinct()
            if (pkgs.isEmpty() || pkgs.size > MAX_PER_KIND) continue
            pkgs.forEach { out.putIfAbsent(it, Candidate(byPkg.getValue(it), it, kind)) }
        }
        return out.values.filter { it.pkg !in covered }.take(MAX_TOTAL)
    }

    /** 给Model的一行;None候选为 null。 */
    fun line(candidates: List<Candidate>): String? {
        if (candidates.isEmpty()) return null
        return HEADER + candidates.joinToString(" | ") { c ->
            "${c.label} (${c.pkg}" + (c.kind?.let { ", ${it.name.lowercase().replace('_', ' ')}" } ?: " ") + ")"
        }
    }

    private fun occurrences(text: String, term: String): List<Int> {
        if (term.isEmpty()) return emptyList()
        val out = mutableListOf<Int>()
        var from = 0
        while (true) {
            val i = text.indexOf(term, from)
            if (i < 0) return out
            val before = text.getOrNull(i - 1)
            val after = text.getOrNull(i + term.length)
            val leftOk = !term.first().isAsciiAlnum() || before == null || !before.isAsciiAlnum()
            val rightOk = !term.last().isAsciiAlnum() || after == null || !after.isAsciiAlnum()
            if (leftOk && rightOk) out += i
            from = i + 1
        }
    }

    /** 「某 App 里的」那几个字:夹在 App Name和种类Speak法Medium间时,种类Speak法仍是那个 App 里的东西。 */
    private const val INSIDE = "里的Medium内Up"

    private fun Char.isAsciiAlnum() = this in 'a'..'z' || this in '0'..'9'

    /** 太泛", "常在话里当普通词用的Show名:不按Show名算(「Settings一个闹钟」不是要开Settings)。 */
    private val GENERIC_LABELS = setOf(
        "Settings", "設定", "settings", "Camera", "相機", "camera", "Phone", "電話", "phone", "信息", "訊息", "messages", "Files", "檔案", "files",
        "Phone", "手機", "音乐", "音樂", "music", "Video", "影片", "videos", "主题", "主題", "themes", "Tools", "tools", "健康", "health",
        "日历", "日曆", "calendar", "时钟", "時鐘", "clock", "天气", "天氣", "weather", "笔记", "筆記", "notes", "Photos", "相簿", "gallery",
        "邮件", "郵件", "email", "Maps", "地圖", "maps", "计算器", "計算機", "calculator", "录音机", "Browser", "瀏覽器", "browser",
        "联系人", "聯絡人", "contacts", "Contacts", "短信", "store", "Apply市场", "Apply商店", "钱Package", "wallet", "Search", "search",
    )
}
