package com.wangzan101.vexia_zovex.settings

import com.wangzan101.vexia_zovex.core.model.Capabilities
import com.wangzan101.vexia_zovex.core.model.ListedModel
import com.wangzan101.vexia_zovex.core.model.ModelFacts
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * 列表里的一个可选Model。[capabilities] 是合并后的Capabilities:API type给了的照用,没给的沿用预设的初Value;
 * [toolCallsKnown]", "[visionKnown] Remember哪些是API type明确Speak的(界面Up据此标「未确认」)。
 * [chat] 是API typeSpeak没Speak它是ConversationsModel(见 [ListedModel.chat]),没Speak为 null。
 * [typed] 为真是不在列出的Model里", "UserTyped in的(界面Up标「Typed in」)。
 * [visionByUser] 是UserSpeak的能不Can see images(见 [Provider.visionOverrides]),没Speak为 null;Speak了的已算进 [capabilities]。
 */
data class ModelOption(
    val id: String,
    val capabilities: Capabilities,
    val toolCallsKnown: Boolean,
    val visionKnown: Boolean,
    val contextKnown: Boolean,
    val displayName: String = " ",
    val chat: Boolean? = null,
    val typed: Boolean = false,
    val visionByUser: Boolean? = null,
) {
    /** 供参考的CapabilitiesMark;User选Model时不按它们过滤。 */
    val canBeMain: Boolean get() = capabilities.toolCalls
}

object ModelOptions {
    /**
     * 把列出的Model和预设Capabilities合并。可当Main model的排前面,其余保持Providers给的顺序。
     * 只写了 Vexia Zovex 不会Speak的API type协议的Model(见 [ListedModel.usable])ConversationsCalls必然Error,Default不列;
     * [includeUnsupported] 为真时也列(ProvidersDetails", "Voice model要看完整Directory)。
     */
    fun merge(listed: List<ListedModel>, base: Capabilities, includeUnsupported: Boolean = false): List<ModelOption> =
        listed.filter { includeUnsupported || it.usable }.map { m ->
            ModelOption(
                id = m.id,
                capabilities = base.copy(
                    toolCalls = m.toolCalls ?: base.toolCalls,
                    vision = m.vision ?: base.vision,
                    contextTokens = m.contextTokens ?: base.contextTokens,
                    reasoning = m.reasoning ?: base.reasoning,
                    // View image定位准不准要实测过才算,New连的一律Unverified
                    groundingVerified = false,
                ),
                toolCallsKnown = m.toolCalls != null,
                visionKnown = m.vision != null,
                contextKnown = m.contextTokens != null,
                displayName = m.displayName,
                chat = m.chat,
            )
        }.sortedBy { if (it.canBeMain) 0 else 1 }

    /**
     * 拿来当Main model", "试Calls的先后:只要可当Main model", "又不像别的Roles的(见 [looksNonChat]);
     * 先自家的(Model nameorShow名里有 [familyTokens] 里的词,见 [ProviderPreset.familyTokens]),
     * 再API type明确Speak能CallsTools的;自家的同一档里按Model name里的VersionsNew的在前(见 [ModelVersion]:
     * 同Versions正式版在前,读不出Versions的排在读得出的后面),其余照列表的顺序。
     * Providers列表的顺序常常是老Model在前,老Model可能已Down线;别家的Model各有各的Versions号,不放在一起比。
     */
    fun candidates(options: List<ModelOption>, familyTokens: List<String> = emptyList()): List<String> =
        options.filter { it.canBeMain && !looksNonChat(it) }
            .map { Triple(it, inFamily(it, familyTokens), ModelVersion.of(it.id)) }
            .sortedWith(
                compareBy<Triple<ModelOption, Boolean, ModelVersion>>({ if (it.second) 0 else 1 }, { if (it.first.toolCallsKnown) 0 else 1 })
                    .thenComparator { a, b -> if (a.second) ModelVersion.NEWEST_FIRST.compare(a.third, b.third) else 0 },
            )
            .map { it.first.id }

    /** Default选的Main model:[candidates] 的第一个;一个都None就挑第一个可当Main model的。 */
    fun defaultMain(options: List<ModelOption>, familyTokens: List<String> = emptyList()): String? =
        candidates(options, familyTokens).firstOrNull() ?: options.firstOrNull { it.canBeMain }?.id

    /** Address对得Up的预设的自家Model词;认不出Address为空。 */
    fun familyOf(baseUrl: String): List<String> = ProviderPresets.forBaseUrl(baseUrl.trim())?.familyTokens.orEmpty()

    private fun inFamily(o: ModelOption, tokens: List<String>): Boolean =
        tokens.any { t -> o.id.contains(t, ignoreCase = true) || o.displayName.contains(t, ignoreCase = true) }

    /**
     * 看着不是ConversationsModel(向量", "重排", "Voice", "画图", "审核…):API typeSpeak了的照API type,没Speak看Model name按标点", "斜杠切开的各段,
     * 有一段以 [NON_CHAT_WORDS] 里的词开头就算。
     */
    fun looksNonChat(o: ModelOption): Boolean =
        o.chat?.not() ?: o.id.lowercase().split(Regex("[^a-z0-9]+")).any { part -> NON_CHAT_WORDS.any { part.startsWith(it) } }

    private val NON_CHAT_WORDS = listOf(
        "embed", "rerank", "tts", "whisper", "transcribe", "speech", "audio", "realtime", "image", "dall", "moderation", "ocr", "asr",
    )

    /** Context长度的短写:64K", "1M。 */
    fun contextLabel(tokens: Int): String = when {
        tokens >= 1_000_000 && tokens % 1_000_000 < 50_000 -> "${tokens / 1_000_000}M"
        tokens >= 1_000_000 -> String.format("%.1fM", tokens / 1_000_000.0)
        tokens >= 1000 -> if (tokens % 1024 == 0) "${tokens / 1024}K" else "${(tokens + 500) / 1000}K"
        else -> "$tokens"
    }

    /**
     * 一个Model办事时算不算Can see images:User在这个ModelUpSpeak过的([userSaid])为准;没Speak过的,View image也用它([usedForVision]:
     * 选它当Vision model,orView image「Use main model」)就是UserSpeak了它能看;都None才按 [stored](列表写明的,没写的是预设初Value)。
     */
    fun seesImages(stored: Boolean, userSaid: Boolean?, usedForVision: Boolean): Boolean = userSaid ?: (usedForVision || stored)

    /** Providers的Capabilities初Value:Address对得Up预设的用预设的,否则用「Custom」的。 */
    fun baseOf(p: Provider): Capabilities = (ProviderPresets.forBaseUrl(p.baseUrl) ?: ProviderPresets.custom).capabilities

    /**
     * 一个Providers可选的AllModel:记住的列表(合并Capabilities初Value;已有Configuring的用Configuring里的Capabilities),
     * 再加Up已有Configuring", "但列表里None的Model(例如手动填的),和Typed in过", "None yetConfiguring的([Provider.typedModels])。
     * [includeTts] 为真时也列列表里写明 Vexia Zovex 不会Speak的API type协议的Model(ProvidersDetails要看完整Directory)。
     * UserSpeak过能不Can see images的([Provider.visionOverrides])按UserSpeak的。
     */
    fun ofProvider(p: Provider, configs: List<ProviderConfig>, includeTts: Boolean = false): List<ModelOption> =
        listedOf(p, configs, includeTts).mapNotNull { o ->
            val said = p.visionOverrides[o.id] ?: return@mapNotNull o
            o.copy(capabilities = o.capabilities.copy(vision = said), visionByUser = said)
        }

    private fun listedOf(p: Provider, configs: List<ProviderConfig>, includeTts: Boolean): List<ModelOption> {
        val saved = configs.filter { it.providerId == p.id }
        val byModel = saved.associateBy { it.model }
        val base = baseOf(p)
        // 列表没给的Capabilities先用Built inModel资料补,再落到预设初Value
        val listed = merge(p.models.orEmpty().map { ModelFacts.fill(p.baseUrl, it) }, base, includeUnsupported = includeTts).map { o -> byModel[o.id]?.let { o.copy(capabilities = it.capabilities) } ?: o }
        val rest = saved.filter { c -> listed.none { it.id == c.model } }.map {
            // 列不出Model的那家,Model都是Typed in的;有列表的,列表后来没了的那个不算Typed in
            val typed = it.model in p.typedModels || p.models?.isEmpty() == true
            ModelOption(it.model, it.capabilities, toolCallsKnown = false, visionKnown = false, contextKnown = false, typed = typed)
        }
        val options = listed + rest
        val knownIds = options.mapTo(mutableSetOf()) { it.id }
        // Typed in过", "还没用在哪个RolesUp的(NoneConfiguring):照样列出来,Capabilities按这家的初Value
        val typed = p.typedModels.filter { it !in knownIds }.sorted().map {
            ModelOption(it, base, toolCallsKnown = false, visionKnown = false, contextKnown = false, typed = true)
        }
        return options + typed
    }
}

/**
 * 从Model name里读出的Versions,只用来给同一家的Model排先后,不评哪一档(flash", "pro", "lite…)更OK。
 * Model name按 `-` `_` `:` `/` 等切成段(Small写,保留Small数点):
 * - [numbers] 是第一个像Versions号的段:1–2 位数字,可带Small数(`2.5`", "`3.1`)", "前面可带字母(`qwen3`", "`v3.2`", "`k2`", "`x4`)", "
 *   后面可带一个字母(`4o`", "`1v`);以 b / k / m 结尾的是参数量orContext长度(`72b`", "`8k`),不算。
 *   紧跟着的 1–2 位纯数字段接成SmallVersions(`claude-3-5` → 3.5", "`seed-1-6` → 1.6)。
 * - [date] 是其余的纯数字段拼成的DateorFast照号:有 4 位年份的按年月日(`-2025-08-07`", "`-09-2025`),
 *   否则照写的数(`-0827`", "`-20241022`", "`-001`;6 位的当作年份两位的Date);None为 null。
 * - [stage]:0 正式版;1 `latest` 这类会变的别名;2 Preview", "试验(`preview`", "`exp`", "`beta`", "`alpha`", "`rc`…)。
 * Versions号和Date都None的读不出([parsed] 为假)。
 */
internal data class ModelVersion(val numbers: List<Int>, val stage: Int, val date: Long?) {
    val parsed: Boolean get() = numbers.isNotEmpty() || date != null

    companion object {
        /** 读得出的在前;VersionsLarge的在前;同Versions正式版", "别名", "Preview依次;没写Date的(多半指向最New的Fast照)在前,再按DateNew的在前。 */
        val NEWEST_FIRST: Comparator<ModelVersion> = Comparator { a, b ->
            when {
                a.parsed != b.parsed -> if (a.parsed) -1 else 1
                !a.parsed -> 0
                else -> compareNumbers(b.numbers, a.numbers).takeIf { it != 0 }
                    ?: a.stage.compareTo(b.stage).takeIf { it != 0 }
                    ?: compareValues(b.date ?: Long.MAX_VALUE, a.date ?: Long.MAX_VALUE)
            }
        }

        fun of(id: String): ModelVersion {
            val parts = id.lowercase().split(Regex("[^a-z0-9.]+")).filter { it.isNotEmpty() }
            var numbers = emptyList<Int>()
            var at = -1
            for ((i, p) in parts.withIndex()) {
                val m = VERSION.matchEntire(p) ?: continue
                if (m.groupValues[3] in SIZE_SUFFIXES) continue
                numbers = m.groupValues[2].split('.').map { it.toInt() }
                at = i
                break
            }
            var end = at + 1
            if (at >= 0 && numbers.size == 1) {
                // 用横线分开的SmallVersions:claude-3-5", "seed-1-6
                while (end < parts.size && numbers.size < 3 && MINOR.matches(parts[end])) numbers = numbers + parts[end++].toInt()
            }
            val rest = parts.filterIndexed { i, _ -> i < at || i >= end }
            val stage = when {
                rest.any { p -> PRE_RELEASE.any { p.startsWith(it) } } -> 2
                "latest" in rest -> 1
                else -> 0
            }
            return ModelVersion(numbers, stage, dateOf(rest.filter { p -> p.all { it.isDigit() } }))
        }

        private fun dateOf(digits: List<String>): Long? {
            if (digits.isEmpty()) return null
            val year = digits.firstOrNull { it.length == 4 && it.toInt() in 1990..2099 }
            if (year != null) {
                val md = (digits - year).take(2).map { it.take(2).toLong() }
                return year.toLong() * 10_000 + (md.getOrNull(0) ?: 0) * 100 + (md.getOrNull(1) ?: 0)
            }
            val joined = digits.joinToString(" ").take(14)
            return if (digits.size == 1 && joined.length == 6) 20_000_000 + joined.toLong() else joined.toLong()
        }

        private fun compareNumbers(a: List<Int>, b: List<Int>): Int {
            for (i in 0 until maxOf(a.size, b.size)) {
                val c = (a.getOrNull(i) ?: 0).compareTo(b.getOrNull(i) ?: 0)
                if (c != 0) return c
            }
            return 0
        }

        private val VERSION = Regex("([a-z]*)((?:0|[1-9]\\d?)(?:\\.\\d{1,3})*)([a-z]?)")
        private val MINOR = Regex("[1-9]?\\d")
        private val SIZE_SUFFIXES = setOf("b", "k", "m")
        private val PRE_RELEASE = listOf("preview", "exp", "beta", "alpha", "rc", "dev", "test")
    }
}

/** Providers的归组规则和Show名:同一API type类型", "同一Address", "同一Name算同一个Providers。 */
object ProviderConnection {
    fun keyOf(kind: ProviderConfig.Kind, baseUrl: String, name: String) = "${kind.name}|${normalizeUrl(baseUrl)}|${name.trim()}"

    /** 没起Name的用Address的主机名。 */
    fun displayName(c: ProviderConfig): String = c.name.ifBlank { nameForUrl(c.baseUrl) }

    fun nameForUrl(baseUrl: String): String =
        ProviderPresets.forBaseUrl(baseUrl)?.label ?: baseUrl.trim().toHttpUrlOrNull()?.host ?: baseUrl.trim()

    fun normalizeUrl(url: String): String {
        val trimmed = url.trim()
        return Provider.cleanBaseUrl(trimmed) ?: trimmed.toHttpUrlOrNull()?.toString()?.trimEnd('/') ?: trimmed.trimEnd('/')
    }
}
