package com.wangzan101.vexia_zovex.core.learn.memory

import java.text.Normalizer

/**
 * User本人Speak的话:这次任务里开局", "插话和追问的Answer里他自己的话(带的屏幕", "Browser页的页面Speak明", "引的 Vexia Zovex 的Answer和Attachments行不算,
 * 引的他自己Speak过的话算)", "接管交回时的备注;再加Up同一个Conversations之前几轮里他自己的话([addEarlier])。
 * Memory", "Skills的 `quote` 和具体Value必须出自其Medium(全半角统一", "去首尾空白后比较)——屏幕", "Web", "Tools结果里的字不算。
 */
class UserUtterances {
    private val texts = mutableListOf<String>()
    /** 同一个Conversations之前几轮里User自己的话:「记住刚才的Address」时可以引;不进 [all],Automatic提取和任务摘要不重复收。 */
    private val earlier = mutableListOf<String>()
    /** 唯一可跨轮Quoted的原话:Up一轮User明确确认了再Up一轮助手的建议/提问。 */
    private var previousConfirmation: String? = null

    @Synchronized fun add(text: String) {
        if (text.isNotBlank()) texts += text
    }

    @Synchronized fun addEarlier(text: String) {
        if (text.isNotBlank()) earlier += text
    }

    private fun said(): List<String> = texts + earlier

    /** 本轮User的话;Automatic提取也只用它,不把之前几轮和Up一轮确认当成这轮又Speak了一遍。 */
    val all: List<String> @Synchronized get() = texts.toList()

    /**
     * 登记仅有的跨轮例外。[confirmation] 是Up一轮User自己的话,[proposal] 是紧挨着它之前那轮助手的Answer。
     * 建议/提问与明确肯定都要由原文看出来(各界面Language的Speak法见 [MemoryConfirmations]);否定", "纠错", "普通陈述和Earlier轮次一律不登记。
     */
    @Synchronized fun addPreviousConfirmation(confirmation: String, proposal: String, proposalStatus: String) {
        previousConfirmation = null
        if (proposalStatus != "succeeded" && proposalStatus != "unverified") return
        if (!MemoryConfirmations.isProposal(proposal)) return
        val text = confirmation.trim()
        if (text.isEmpty() || MemoryConfirmations.negates(text) || !MemoryConfirmations.confirms(text)) return
        previousConfirmation = text
    }

    /** 每次任务FromClear:Previous match任务里Speak的话不算这次的,跨轮确认也必须按本次Up文重New登记。 */
    @Synchronized fun clear() {
        texts.clear()
        earlier.clear()
        previousConfirmation = null
    }

    /**
     * [content] 里的具体Value在 [quote] 和User本次Speak的话里都找不到的那些:Model转述时从屏幕Up抄来的Value。
     * 具体Value = 引号内的Content", "数字(Chinese数字", "分隔开的数字先统一成一串阿拉伯数字)", "3 个字母以Up的英文/编号", "
     * Address片段(地名标志字连同前两个字,如「张江路」「一品苑」;只取两个字,Model多补一个区名不至于误拒)。
     * 标志字里单个字的那些(道", "里", "园", "市", "号…)也是很多普通词的结尾or开头:「知道」「公园」「城市」不是Address,
     * 转述时Use个Speak法带出它们不算补了具体Value([ordinaryWord])。
     * 比较前两边都去掉「User(的)」「我(的)」,免得第三人称转述本身造成误拒。
     *
     * 局限:没加引号的Chinese人名", "None标志字的地名认不出来(「发给王Small明」);这类靠Notes词和结果卡片UpUser过目。
     */
    @Synchronized fun unsupportedSpecifics(content: String, quote: String): List<String> =
        unsupportedSpecifics(content, quote, said())

    /**
     * Change一条Memory时用:同 [unsupportedSpecifics],另外把 [known](那一条原来的Content和关键词)里有的也算数——
     * 原样带过来的具体Value不是New补的。「把那条Change得简洁一点」时User不会把里面的Address", "数字再Speak一遍。
     */
    @Synchronized fun unsupportedEditSpecifics(content: String, quote: String, known: List<String>): List<String> =
        unsupportedSpecifics(content, quote, said() + known)

    /** memory_save 只有引文本身FromUp一轮确认时才让那段话参与具体Value核对;其余按UserSpeak过的话核对。 */
    @Synchronized fun unsupportedMemorySpecifics(content: String, quote: String): List<String> {
        val base = said()
        val sources = if (matches(quote, base)) base else base + listOfNotNull(previousConfirmation)
        return unsupportedSpecifics(content, quote, sources)
    }

    private fun unsupportedSpecifics(content: String, quote: String, sources: List<String>): List<String> {
        val c = comparable(content)
        val said = (sources + quote).map(::comparable)
        val specifics = QUOTED.findAll(c).map { it.groupValues[1] } + DIGITS.findAll(c).map { it.value } +
            LATIN.findAll(c).map { it.value } + PLACE.findAll(c).filterNot { ordinaryWord(c, it) }.map { it.value }
        return specifics.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
            .filter { v -> said.none { it.contains(v, ignoreCase = true) } }.toList()
    }

    private fun comparable(s: String) = PERSON.replace(NumberText.collapse(s), " ")

    /**
     * [PLACE] 命Medium的这一段其实是个普通词,不是Address:以单个标志字结尾的常用词(「知道」「公园」「Phone号」),
     * or者标志字其实是后面那个词的开头(「城市」里的「城」", "「里面」里的「里」)。
     * Name正OK以这些词结尾的地方(「朝阳公园」)因此认不出来;Address里通常还带着路名", "门牌号,那些照查。
     */
    private fun ordinaryWord(text: String, m: MatchResult): Boolean {
        val v = m.value
        if (v.length != 3) return false
        if (v.substring(1) in ORDINARY_ENDINGS || v in ORDINARY_ENDINGS) return true
        val next = text.getOrNull(m.range.last + 1) ?: return false
        return "${v[2]}$next" in ORDINARY_STARTS
    }

    /** 不足 2 个字的引文不算数:一两个字在哪句话里都找得到。普通写入只认本轮。 */
    @Synchronized fun contains(quote: String): Boolean = matches(quote, said())

    /** Change删Memory时用完整原话检查引文的Context，例如引文前的否定。 */
    @Synchronized internal fun matchingCurrentMessages(quote: String): List<String> =
        matchingMessages(quote, texts).toList()

    /**
     * 引文落在本轮哪句话里", "压着其Medium哪几个分句(按句读切开):每句话一组;本轮None哪句含着引文时为空。
     * 「别记我的Address,记住我喜欢喝茶」里引「别记我的Address」只压着前半句——后半句的「记住」不能借给它。
     */
    @Synchronized internal fun quotedClauses(quote: String): List<List<String>> {
        val q = norm(quote)
        if (q.length < MIN_QUOTE) return emptyList()
        return said().map(::norm).mapNotNull { m ->
            val hits = generateSequence(m.indexOf(q)) { at -> m.indexOf(q, at + 1) }.takeWhile { it >= 0 }.toList()
            if (hits.isEmpty()) null
            else clauses(m).filter { c -> hits.any { at -> c.first < at + q.length && at <= c.last } }.map { m.substring(it.first, it.last + 1) }
        }
    }

    private fun clauses(m: String): List<IntRange> {
        val out = mutableListOf<IntRange>()
        var start = 0
        for (end in CLAUSE_END.findAll(m)) {
            if (end.range.first > start) out += start until end.range.first
            start = end.range.last + 1
        }
        if (start < m.length) out += start until m.length
        return out
    }

    /** memory_save 另认已登记的Up一轮明确确认;助手建议本身永远不是可Quoted的User原话。 */
    @Synchronized fun containsMemoryQuote(quote: String): Boolean =
        matches(quote, said() + listOfNotNull(previousConfirmation))

    private fun matches(quote: String, sources: List<String>): Boolean = matchingMessages(quote, sources).any()

    private fun matchingMessages(quote: String, sources: List<String>): Sequence<String> {
        val q = norm(quote)
        if (q.length < MIN_QUOTE) return emptySequence()
        return sources.asSequence().map(::norm).filter { it.contains(q) }
    }

    private fun norm(s: String) = Normalizer.normalize(s, Normalizer.Form.NFKC).trim()

    private companion object {
        const val MIN_QUOTE = 2
        // 句读(含日文逗号", "阿拉伯文逗号和问号);英文句号只在后面是空白or结尾时算(3.5", "example.com 里的点不算)
        val CLAUSE_END = Regex("[,،", "。;；!！?？؟\\n]|\\.(?=\\s|$)")
        val QUOTED = Regex("[「『“\"]([^「」『』“”\"\n]+)[」』”\"]")
        val DIGITS = Regex("\\d+")
        val LATIN = Regex("[A-Za-z][A-Za-z0-9._-]{2,}")
        val PLACE = Regex("\\p{IsHan}{2}(?:Small区|Large厦|广场|公寓|花园|单元|路|街|巷|弄|镇|村|号|楼|栋|室|区|县|市|省|园|苑|城|道|里|湾)")
        val PERSON = Regex("User的|User|我的|我")
        // 以 [PLACE] 里单个标志字结尾", "却不是地名的常用词。只收标志字明显属于这个词本身的:「Large街」「家园」「Large楼」「社区」
        // 这类同时也是真地名后缀的(长安Large街", "幸福家园)不收,宁可偶尔多拒一次。「一路」「马路」「山区」也不收:
        // 「科技一路」「二马路」「宝山区」都是真地名
        val ORDINARY_ENDINGS = setOf(
            "知道", "味道", "频道", "渠道", "通道", "地道", "报道", "难道", "道路", "思路", "套路", "出路", "销路",
            "这里", "那里", "哪里", "家里", "心里", "手里", "夜里", "屋里", "城里", "公里",
            "城市", "超市", "都市", "Up市", "门市", "夜市", "公园", "校园", "乐园", "果园",
            "Account", "帐号", "型号", "编号", "信号", "符号", "称号", "问号", "外号", "口号", "Phone号", "WeChat号", "公众号", "订单号",
            "地区", "市区", "郊区", "Up楼", "Down楼", "节省", "反省",
            "教室", "卧室", "浴室", "办公室", "会议室", "Experiments室", "休息室", "Up街", "逛街", "乡村", "农村", "城镇", "乡镇",
        )
        // 标志字打头的常用词:前面两个字加Up它被 [PLACE] 当成了地名。「路Up」「路口」「街Up」「村里」这类跟在真地名后面的
        // 方位Speak法不收(「人民路Up的店」里的「人民路」是真的)。
        // 省", "市", "区", "县", "镇", "村打头的一个也不收:行政区划后面常直接跟着机构名,「南京市民政局」「朝阳区分局」
        // 「广东省事业单位」「李家村民委员会」拆开看正OK是「市民」「区分」「省事」「村民」,真地名会被当成普通词漏掉
        val ORDINARY_STARTS = setOf(
            "城市", "道理", "道歉", "道具", "道德", "里面", "里边", "里头",
            "号码", "号称", "号召", "楼梯", "室内", "室外", "栋梁",
        )
    }
}
