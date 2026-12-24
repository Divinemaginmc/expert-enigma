package com.wangzan101.vexia_zovex.chat.ui

import com.wangzan101.vexia_zovex.core.agent.QuoteMessage
import com.wangzan101.vexia_zovex.core.agent.AttachedPage
import com.wangzan101.vexia_zovex.R
import com.wangzan101.vexia_zovex.core.miniapp.PageValues
import com.wangzan101.vexia_zovex.i18n.tr
import com.wangzan101.vexia_zovex.i18n.uiLocale
import com.wangzan101.vexia_zovex.i18n.trPlural

/** Conversations页Up按Status算出来的Text;不碰界面,单测直接测。 */
object ChatCopy {
    /** Which wording of a greeting this app launch shows, when a language gives several. */
    private val turn = (System.currentTimeMillis() % 9973).toInt()

    /** 空Conversations的问候,按时段。译文可以用 `|` 分隔几种Speak法,每次启动只Show其Medium一种;见 [greetingVariant]。 */
    fun greeting(hour: Int, turn: Int = this.turn): String = greetingVariant(
        when (hour) {
            in 5..10 -> tr(R.string.chat_greeting_morning)
            in 11..12 -> tr(R.string.chat_greeting_noon)
            in 13..17 -> tr(R.string.chat_greeting_afternoon)
            in 18..22 -> tr(R.string.chat_greeting_evening)
            else -> tr(R.string.chat_greeting_night)
        },
        turn,
    )

    /** Picks one non-blank `|`-separated greeting wording; keeps the text unchanged when there is only one. */
    internal fun greetingVariant(text: String, turn: Int): String {
        val variants = text.split('|').filter { it.isNotBlank() }
        return when {
            variants.isEmpty() -> text
            variants.size == 1 -> variants.single()
            else -> variants[Math.floorMod(turn, variants.size)]
        }
    }

    val EMPTY_PROMPT get() = tr(R.string.chat_empty_prompt)

    /** Built in示例的类型,决定示例前面用哪个图标。 */
    enum class ExampleKind { Web, Follow, GroupChat, Share, Alarm, Schedule }
    data class Example(val kind: ExampleKind, val title: String, val prompt: String)

    /** 界面是不是Chinese。Chinese界面的推广卡用国内 App(Small红书", "WeChat),OtherLanguage用海外的。 */
    private fun chineseUi(): Boolean = uiLocale().language == "zh"

    /**
     * 空Conversations问候Down面排最前的推广,写死在这里,每次按Current界面Language取,点了填进去的也是CurrentLanguage。
     * Chinese:GitHub star", "Small红书关注", "WeChat群总结;OtherLanguage:GitHub star", "X 关注", "把 Vexia Zovex Share给朋友。
     * User自己加的任务不在这里,在Input框加号面板里。
     */
    val promos get() = listOf(
        Example(ExampleKind.Web, tr(R.string.chat_example_github_star_title), tr(R.string.chat_example_github_star)),
        Example(ExampleKind.Follow, tr(R.string.chat_example_follow_title), tr(R.string.chat_example_follow)),
        if (chineseUi()) Example(ExampleKind.GroupChat, tr(R.string.chat_example_group_summary_title), tr(R.string.chat_example_group_summary))
        else Example(ExampleKind.Share, tr(R.string.chat_example_share_title), tr(R.string.chat_example_share)),
    )

    /**
     * Recommended任务(加号面板里那份)第一次初始化用的Content。只在本机None yetSave过时用一次,
     * 之后就是User自己的列表,不会因为UseLanguageor升级被加回来。
     */
    val examples get() = listOf(
        Example(ExampleKind.Alarm, tr(R.string.chat_example_alarms_title), tr(R.string.chat_example_alarms)),
        Example(ExampleKind.Schedule, tr(R.string.chat_example_schedule_title), tr(R.string.chat_example_schedule)),
    )

    fun recommendationSeeds(): List<Pair<String, String>> = examples.map { it.title to it.prompt }

    /**
     * 曾经放进Recommended任务", "Now不放了的示例:PDF 总结,还有挪到顶部推广卡写死的那三条。
     * 升级时把User没动过的从Recommended列表里清掉;Change过的留着——那已经是User自己的任务了。
     * 当初是按那时的界面Language存的,所以每种Language的原文都比一遍。
     */
    fun retiredRecommendationSeeds(context: android.content.Context): List<Pair<String, String>> {
        val ids = listOf(
            R.string.chat_example_pdf_title to R.string.chat_example_pdf,
            R.string.chat_example_github_star_title to R.string.chat_example_github_star,
            R.string.chat_example_follow_title to R.string.chat_example_follow,
            R.string.chat_example_group_summary_title to R.string.chat_example_group_summary,
        )
        return com.wangzan101.vexia_zovex.i18n.AppLanguage.entries.mapNotNull { it.tag }.flatMap { tag ->
            val config = android.content.res.Configuration(context.resources.configuration)
            config.setLocale(java.util.Locale.forLanguageTag(tag))
            val res = context.createConfigurationContext(config).resources
            ids.mapNotNull { (t, p) -> runCatching { res.getString(t) to res.getString(p) }.getOrNull() }
        }.distinct()
    }

    /** Conversations页顶栏的Title:固定是 App 名;副TitleSpeak此刻在做什么。 */
    const val APP_TITLE = "Vexia Zovex"

    /** Conversations的Name:第一句话(只取第一行,Attachments那几行不算;只发了屏幕时是「Your screen right now」);空Conversations为空。Sidebar里用它NicknameConversations。 */
    fun title(exchanges: List<Exchange>): String =
        exchanges.firstOrNull { it.goal.isNotBlank() }?.goal?.let(::plainTitle).orEmpty()

    /**
     * 一句User的话当Title怎么写:去掉WebSpeak明([AttachedPage])", "Quoted([QuoteMessage])", "Attachments那几行(只发了Attachments时是「Photo」「合同.pdf」之类)和屏幕那一行(只发了屏幕时是「Your screen right now」),
     * 只取第一行。
     */
    fun plainTitle(text: String): String =
        ScreenCopy.plain(AttachmentMessage.plain(QuoteMessage.words(AttachedPage.words(PageValues.plain(text))))).lineSequence().firstOrNull { it.isNotBlank() }?.trim().orEmpty()

    /**
     * 分支的Title:源Title(or第一句话)后面加本地化后缀,总长不超过 [max] 字。
     * 截的是源Title,后缀留着;按码点截,不会把 emoji 截成半个。
     */
    fun branchTitle(base: String, suffix: String, max: Int = 24): String {
        val room = (max - suffix.length).coerceAtLeast(0)
        var end = 0
        var taken = 0
        while (end < base.length && taken < room) {
            end += Character.charCount(base.codePointAt(end))
            taken++
        }
        return base.substring(0, end).trimEnd() + suffix
    }

    enum class Tone { Accent, Warn, Ok }

    /** 顶栏副Title:这个Conversations留着一页在Background运行(None任务在跑时)。 */
    val KEPT_PAGE: String get() = tr(R.string.kept_chat_sub)

    /** 顶栏副Title:正在做什么(Accent color)or等You(橙色);None任务在跑时为 null。[place] 是正在Actions的 App or网站。 */
    fun subtitle(ex: Exchange?, place: String?): Pair<String, Tone>? = when (ex?.status) {
        null -> null
        ExchangeStatus.Working -> (if (place.isNullOrBlank()) tr(R.string.chat_working) else tr(R.string.chat_working_on, place)) to Tone.Accent
        ExchangeStatus.WaitingUnlock -> tr(R.string.chat_wait_unlock) to Tone.Warn
        is ExchangeStatus.Queued -> tr(R.string.chat_queued) to Tone.Accent
        is ExchangeStatus.NeedsTakeover, is ExchangeStatus.NeedsInput,
        is ExchangeStatus.NeedsConfirmation, is ExchangeStatus.Paused -> tr(R.string.chat_waiting_for_you) to Tone.Warn
        else -> null
    }

    /** 进度行Right边的Time taken:「0:24」「12:05」「1:02:03」。 */
    fun clock(ms: Long): String {
        val s = (ms / 1000).coerceAtLeast(0)
        val h = s / 3600
        val m = s % 3600 / 60
        val sec = s % 60
        return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%d:%02d".format(m, sec)
    }

    /**
     * 一个动作的结果(Records里的 effect 代号 → 给人看的一句话)。错误码只对开发有意义,
     * 给人看的一律Speak「Failed」;按规矩没收的那几种除外([declinedLabel])。How it went页用的是同一份Speak法。
     */
    fun effectLabel(effect: String?): String = when (effect) {
        "changed", "done", "place_changed" -> tr(R.string.result_effective)
        "small_change" -> tr(R.string.effect_small_change)
        "unchanged", "no_effect" -> tr(R.string.result_unchanged)
        "completed" -> tr(R.string.result_completed)
        null, " " -> " "
        else -> declinedLabel(effect) ?: tr(R.string.step_failed)
    }

    /**
     * 写Memory", "存Skills", "Change资料时按规矩没收(不是User亲口Speak的", "敏感", "没明确要Change删):这不是出了故障,
     * 写「Failed」会让人以为坏了。Speak清没收和原因;别的错误码Back null。
     */
    fun declinedLabel(code: String?): String? = when (code) {
        "quote_not_from_user", "content_not_from_user" -> tr(R.string.step_declined_not_said)
        "inference_not_requested" -> tr(R.string.step_declined_not_requested)
        "sensitive" -> tr(R.string.step_declined_sensitive)
        "edit_not_requested" -> tr(R.string.step_declined_not_asked)
        else -> null
    }

    fun placeholder(mode: ComposerMode, hasHistory: Boolean): String = when (mode) {
        ComposerMode.Busy -> tr(R.string.chat_placeholder_busy)
        ComposerMode.Answer -> tr(R.string.chat_placeholder_answer)
        ComposerMode.Idle -> if (hasHistory) tr(R.string.chat_placeholder_more) else EMPTY_PROMPT
    }

    /** 能Hold to talk时的居Medium灰字:告诉人能按住Speak", "TappingType;任务在跑时Speak的就是补充Messages。 */
    fun voicePlaceholder(mode: ComposerMode): String = when (mode) {
        ComposerMode.Busy -> tr(R.string.voice_placeholder_busy)
        ComposerMode.Answer -> tr(R.string.voice_placeholder_answer)
        ComposerMode.Idle -> tr(R.string.voice_placeholder_idle)
    }
}
