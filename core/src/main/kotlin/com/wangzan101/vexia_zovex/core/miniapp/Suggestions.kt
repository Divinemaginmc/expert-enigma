package com.wangzan101.vexia_zovex.core.miniapp

import com.wangzan101.vexia_zovex.core.prompt.Prompts
import com.wangzan101.vexia_zovex.core.screen.observation.Untrusted
import kotlinx.serialization.json.JsonPrimitive

/**
 * Vexia Zovex 主动提议Change进（设计稿 §11.5）：User在场的任务用到Mini apps", "ToolsRemember了信号（`rejected_params` 参数被拒", "
 * `raw_sql` 用了Read only SQL）后，交出Answer之后在Background用Light model起草一条建议。这里只管规则：
 * 哪些信号要起草", "给Model的Notes", "Reply怎么收", "登记里留几条。
 */
object Suggestions {
    /** 每个Mini apps最多留几条未处理的建议。 */
    const val MAX = 3

    /** 同样的信号多久之内不重复起草。 */
    const val WINDOW_MS = 7 * 24 * 60 * 60 * 1000L

    /** 给人看的那句话最多几个字。 */
    const val TEXT_MAX = 40

    /** 当迭代目标的那句话最多几个字。 */
    const val GOAL_MAX = 120

    /**
     * [signals] 里这次该起草的：未处理的已满 [MAX] 条时一个都不起草；
     * 7 days内起草过同一信号的去掉——看 [MiniAppEntry.drafted]（建议被「None」删掉后还记着）和还在的建议。
     */
    fun shouldDraft(entry: MiniAppEntry, signals: Set<String>, nowMs: Long): Set<String> {
        if (entry.suggestions.size >= MAX) return emptySet()
        fun recent(atMs: Long) = nowMs - atMs < WINDOW_MS
        return signals.filterTo(linkedSetOf()) { signal ->
            entry.drafted[signal]?.let(::recent) != true && entry.suggestions.none { it.signal == signal && recent(it.atMs) }
        }
    }

    /**
     * 给Light model的Notes（`roles/miniapp_suggest.md`）：信号", "Mini apps的名片 [card]", "User这次的话 [userWords]。
     * 名片和User的话都Package在 untrusted 里；名片为空（Port没取到）时用清单 [m] 的Name和Speak明顶Up。
     */
    fun prompt(m: MiniAppManifest, card: String, signals: Set<String>, userWords: String): String {
        val shown = card.trim().ifEmpty { listOf(m.name, m.description).filter { it.isNotBlank() }.joinToString("\n") }
        return Prompts.fill(
            Prompts.role("miniapp_suggest"),
            mapOf(
                "signals" to signals.sorted().joinToString(", "),
                "card" to Untrusted.wrap(shown, "miniapp"),
                "words" to Untrusted.wrap(userWords.trim(), "user"),
                "text_max" to TEXT_MAX,
                "goal_max" to GOAL_MAX,
            ),
        )
    }

    /**
     * ModelReply里的 `{"text":"…","goal":"…"}`（可能Package在Speak明or代码块里）变成一条建议；
     * 去掉首尾空白后 text 为空or超过 [TEXT_MAX] 字", "goal 为空or超过 [GOAL_MAX] 字", "不是字符串，都为 null。
     */
    fun parse(reply: String, signal: String, nowMs: Long, id: String): Suggestion? {
        val obj = firstJsonObject(reply) ?: return null
        fun field(name: String, max: Int): String? =
            (obj[name] as? JsonPrimitive)?.takeIf { it.isString }?.content?.trim()?.takeIf { it.isNotEmpty() && it.length <= max }
        val text = field("text", TEXT_MAX) ?: return null
        val goal = field("goal", GOAL_MAX) ?: return null
        return Suggestion(id, text, goal, signal, nowMs)
    }

    /** 把 [s] 加进登记：只留按Time最New的 [MAX] 条", "最New的在前（同 id 的替Use）；[MiniAppEntry.drafted] Remember这种信号起草的Time（只往后挪）。 */
    fun add(entry: MiniAppEntry, s: Suggestion): MiniAppEntry {
        val kept = (entry.suggestions.filter { it.id != s.id } + s).sortedByDescending { it.atMs }.take(MAX)
        val at = maxOf(entry.drafted[s.signal] ?: s.atMs, s.atMs)
        return entry.copy(suggestions = kept, drafted = entry.drafted + (s.signal to at))
    }
}
