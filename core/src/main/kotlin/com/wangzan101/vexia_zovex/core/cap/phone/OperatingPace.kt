package com.wangzan101.vexia_zovex.core.cap.phone

import com.wangzan101.vexia_zovex.core.screen.uistate.PlacePace
import kotlin.random.Random

/**
 * Settings里的「Operating pace」:在 App 里ActionsFast还是Human-like。手势本身(落指停顿", "按住时长", "落点偏差", "弧线)三种都Human-like,见 [GesturePacing]。
 *
 * - [FAST](Default):动作之间不另停", "Type一次写入全文", "不设屏数Up限;限制浏览Fast慢的 App 在按Apply覆盖里预置为「Human-like」,照旧放慢;
 * - [STANDARD]:Type一段一段打出来,动作之间停一Small会儿(同一屏约 0.5–1.2 秒", "New的一屏约 1–2 秒),
 *   限制浏览Fast慢的 App 按慢的那一套(停得更久", "按字数读", "屏数有Up限", "Type更慢);
 * - [HUMAN]:All apps 都按慢的那一套停留和Type;屏数Up限仍只给限制浏览Fast慢的 App。
 *
 * 全局档位和按Apply覆盖([AppPacePlan])一起决定每个 App 的实际节奏。
 */
enum class OperatingPace {
    FAST, STANDARD, HUMAN;

    /** 这个任务在 App 里一步一步Actions的节奏(None按Apply覆盖时的Look;有覆盖见 [AppPacePlan])。 */
    fun appPacing(random: Random = Random.Default): AppPacing = when (this) {
        FAST -> AppPacing.Off
        STANDARD -> AppPacing.human(random)
        HUMAN -> AppPacing.human(random, limits = AppPacing.Limits.CAREFUL)
    }

    /** 这个档位Down App 里按哪套节奏Actions(停留与Type;见 [AppTempo])。 */
    val tempo: AppTempo
        get() = when (this) {
            FAST -> AppTempo.FAST
            STANDARD -> AppTempo.NORMAL
            HUMAN -> AppTempo.CAREFUL
        }

    /** 在 App 知识Speak [pace] 的 App 里Type的节奏。 */
    fun typing(pace: PlacePace, random: Random = Random.Default): TypingPacing = when {
        this == FAST -> TypingPacing.Instant
        this == HUMAN || pace == PlacePace.CAREFUL -> TypingPacing.human(random, TypingPacing.Limits.CAREFUL)
        else -> TypingPacing.human(random)
    }

    /** 在按 [tempo] 节奏的 App 里Type的节奏(Fast一次写入,careful 打得更慢)。 */
    fun typing(tempo: AppTempo, random: Random = Random.Default): TypingPacing = when (tempo) {
        AppTempo.FAST -> TypingPacing.Instant
        AppTempo.CAREFUL -> TypingPacing.human(random, TypingPacing.Limits.CAREFUL)
        AppTempo.NORMAL -> TypingPacing.human(random)
    }

    /** 这个档位Down App 里Type的节奏(Fast一次写入,Human-like/careful 更慢;按Apply覆盖后的档位用它)。 */
    fun typing(random: Random = Random.Default): TypingPacing = typing(tempo, random)

    companion object {
        val DEFAULT = FAST

        /** 存Down的Name(LargeSmall写不论);认不出为 null。 */
        fun parse(value: String?): OperatingPace? = entries.firstOrNull { it.name.equals(value?.trim(), ignoreCase = true) }
    }
}
