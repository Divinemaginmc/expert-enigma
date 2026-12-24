package com.wangzan101.vexia_zovex.core.agent

import com.wangzan101.vexia_zovex.core.model.takeWhole
import com.wangzan101.vexia_zovex.core.learn.knowledge.KNOWLEDGE_KINDS
import com.wangzan101.vexia_zovex.core.learn.knowledge.KnowledgeIndex
import com.wangzan101.vexia_zovex.core.learn.knowledge.PERSONAL_KIND
import com.wangzan101.vexia_zovex.core.learn.knowledge.RECOMMEND_MIN_SCORE
import com.wangzan101.vexia_zovex.core.learn.knowledge.SKILL_KINDS
import com.wangzan101.vexia_zovex.core.learn.knowledge.GuideCatalog
import com.wangzan101.vexia_zovex.core.learn.knowledge.GuideInfo
import com.wangzan101.vexia_zovex.core.learn.skills.PLUGIN_KIND
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import com.wangzan101.vexia_zovex.core.tool.Verb

internal const val SKILL_INDEX_HEADER = "All skills you have, one line each (when one fits this task, read its full text with skill_read before acting on it):"
internal const val KNOWLEDGE_INDEX_HEADER = "App and website knowledge you can refer to (read the full text with knowledge_read when needed):"
private const val RECOMMEND_COUNT = 3
/** 索引里每份Skills的描述先截到这么长;完整描述 skill_search", "skill_read 照样用。 */
internal const val INDEX_DESCRIPTION_CHARS = 200
/** 不知道Context多Large时Skills索引的预算(字)。 */
internal const val INDEX_DEFAULT_BUDGET = 8000
private const val INDEX_MIN_DESCRIPTION = 60

/**
 * 任务From时的索引(开局Context里写一次,Medium途不Change):
 * App/站点知识按任务Text检索,沿用原来的取法(与Skills一起取前 3 条,只留知识);
 * Skills不挑,按预算列出——Built in在前", "Vexia Zovex 自己的个人Skills其次", "PluginsSkills", "ImportedSkillsLast,各按Name排,每份一行(id", "Show名", "描述),
 * 用None", "用哪份由Model按描述判断,要Time taken自己用 skill_read 读全文。
 * 预算([budget])只管这第一层:描述先截到 [INDEX_DESCRIPTION_CHARS] 字;超了再按比例截短;还超就按Up面的次序留,
 * 末尾写一句还有几份没列", "用 skill_search 找。原文标了只能手动Calls的Import skills不进索引。
 */
internal object GuideRecommender {
    fun id(info: GuideInfo) = "${info.kind}:${info.name}"
    fun line(info: GuideInfo) = "- ${id(info)}(${info.display}):${info.description}"

    /** 知识与Skills各列在自己的TitleDown;两样都None为 null。个人Skills只有In use和试用的(见 [GuideCatalog.items])。 */
    fun index(catalog: GuideCatalog, task: String, contextTokens: Int? = null): String? {
        val knowledge = catalog.find(task, limit = RECOMMEND_COUNT, minScore = RECOMMEND_MIN_SCORE).filter { it.kind in KNOWLEDGE_KINDS }
        val skills = catalog.items.filter { it.kind in SKILL_KINDS && it.indexed }.sortedWith(compareBy({ rank(it) }, { it.name }))
        val parts = listOfNotNull(
            knowledge.takeIf { it.isNotEmpty() }?.let { KNOWLEDGE_INDEX_HEADER + "\n" + it.joinToString("\n", transform = ::line) },
            skills.takeIf { it.isNotEmpty() }?.let { SKILL_INDEX_HEADER + "\n" + skillLines(it, budget(contextTokens)) },
        )
        return parts.takeIf { it.isNotEmpty() }?.joinToString("\n")
    }

    /** Skills索引的预算(字):Context的约 2%(按一个 token 约 3 个字算),不知道Context时 [INDEX_DEFAULT_BUDGET]。 */
    fun budget(contextTokens: Int?): Int =
        contextTokens?.takeIf { it > 0 }?.let { (it * 0.02 * 3).toInt().coerceAtLeast(4000) } ?: INDEX_DEFAULT_BUDGET

    /** Built in > Vexia Zovex 自己的个人Skills > PluginsSkills > ImportedSkills。 */
    private fun rank(info: GuideInfo): Int = when {
        info.kind == KnowledgeIndex.SKILL -> 0
        info.kind == PERSONAL_KIND && !info.imported -> 1
        info.kind == PLUGIN_KIND -> 2
        else -> 3
    }

    internal fun skillLines(skills: List<GuideInfo>, budget: Int): String {
        fun render(limit: Int) = skills.map { line(it, limit) }
        var lines = render(INDEX_DESCRIPTION_CHARS)
        val total = lines.sumOf { it.length + 1 }
        if (total > budget) lines = render((INDEX_DESCRIPTION_CHARS * budget / total).coerceAtLeast(INDEX_MIN_DESCRIPTION))
        if (lines.sumOf { it.length + 1 } <= budget) return lines.joinToString("\n")
        val kept = mutableListOf<String>()
        var used = 0
        for (l in lines) {
            if (used + l.length + 1 > budget) break
            kept += l; used += l.length + 1
        }
        val more = lines.size - kept.size
        return (kept + "($more more skills are not listed here; find them with skill_search by what the task needs.)").joinToString("\n")
    }

    private fun line(info: GuideInfo, limit: Int): String {
        val d = info.description.replace(Regex("\\s+"), " ").trim()
        return "- ${id(info)}(${info.display}):" + if (d.length > limit) d.takeWhole(limit - 1) + "…" else d
    }

    /** skill_read OK读了个人Skills时给出Skills名。 */
    fun viewedPersonal(verb: Verb?, content: JsonObject): String? {
        if (verb != Verb.SkillRead || content["ok"] != JsonPrimitive(true)) return null
        if ((content["kind"] as? JsonPrimitive)?.contentOrNull != PERSONAL_KIND) return null
        return (content["name"] as? JsonPrimitive)?.contentOrNull
    }
}
