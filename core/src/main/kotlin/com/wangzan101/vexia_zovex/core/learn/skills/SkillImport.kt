package com.wangzan101.vexia_zovex.core.learn.skills

import com.wangzan101.vexia_zovex.core.learn.knowledge.FrontMatter

/**
 * 别人Share来的一份 SKILL.md 变成待收Down的草稿(#165)。不经过Model,也不直接进试用:要User在「Unknown」里看过", "收Down才用。
 * 出处由代码写成Import([PersonalSkill.SOURCE_IMPORTED]),自学用的几行去掉;Format", "LargeSmall", "敏感Content过和自学草稿同一道校验
 * ([SkillDrafter.validate])。Built inSkills的Name不能用;同名的个人Skills已有时成为它的Update草稿,收Down前能看到Change了哪几行。
 */
object SkillImport {
    sealed interface Result {
        /** 放进待收Down时用的编号和草稿。 */
        data class Ready(val id: String, val skill: PersonalSkill) : Result
        /** 不收:[problem] 是 [SkillDrafter.validate] 的码,or `builtin_name`", "`draft_pending`。 */
        data class Rejected(val problem: String) : Result
    }

    /** 本机才有意义的几行(出处", "学自哪次运行", "Update指向);Share出去时去掉,Import时由代码重写。 */
    private val LOCAL_FIELDS = listOf("updates", "learned_from", "source")

    /** Share出去的全文:去掉 [LOCAL_FIELDS],其余原样。 */
    fun shareable(markdown: String): String =
        LOCAL_FIELDS.fold(markdown.replace("\r\n", "\n")) { m, k -> PersonalSkills.withoutField(m, k) }

    /** Standard SKILL.md 头部认的字段;Vexia Zovex 多出来的(display", "aliases……)Export时挪进 `metadata`。 */
    private val STANDARD_FIELDS = setOf("name", "description", "license", "compatibility", "allowed-tools", "metadata")

    /** Export给别家用的全文:Vexia Zovex 自己的头部字段挪进 `metadata`,正文原样。 */
    fun standardMarkdown(markdown: String): String {
        val p = SkillYaml.parse(markdown)
        if (!p.hadHeader) return markdown
        val extra = p.fields.filterKeys { it !in STANDARD_FIELDS }
        if (extra.isEmpty()) return markdown
        val metadata = LinkedHashMap(SkillYaml.map(p.fields, "metadata")).apply { putAll(extra) }
        val fields = LinkedHashMap(p.fields.filterKeys { it in STANDARD_FIELDS }).apply { put("metadata", metadata) }
        return SkillYaml.render(fields, p.body)
    }

    fun prepare(
        raw: String, store: PersonalSkills, builtinNames: Set<String>,
        toolNames: Set<String>, scriptTool: String?, runnableScripts: Set<String> = emptySet(),
        id: String, now: Long,
    ): Result {
        if (raw.length > SkillDrafter.MAX_CHARS * 2) return Result.Rejected("too_long")
        val md = PersonalSkills.withField(shareable(SkillDrafter.stripFence(raw)), "source", PersonalSkill.SOURCE_IMPORTED)
        SkillDrafter.validate(md, toolNames, scriptTool, runnableScripts)?.let { return Result.Rejected(it) }
        val name = FrontMatter.parse(md).first["name"] as String
        if (name in builtinNames) return Result.Rejected("builtin_name")
        if (store.pending().any { it.name == name || it.replacesDraftOf == name }) return Result.Rejected("draft_pending")
        val existing = store.get(name)
        return Result.Ready(id, PersonalSkill(
            name = name, markdown = md, status = SkillStatus.pending,
            learnedFrom = null, replacesDraftOf = existing?.name,
            createdAt = now, outcomes = emptyList(),
            baseHash = existing?.let { PersonalSkills.fingerprint(it.markdown) },
            source = PersonalSkill.SOURCE_IMPORTED,
        ))
    }
}

/**
 * Import找到的Skills([SkillDiscovery])变成要存的个人Skills:别家StandardFormat的原样存整个Directory(SKILL.md 一个字不Change),
 * Source和Import时的修正写进 [SkillOrigin];本来就是 Vexia Zovex Format的(过得了 [SkillDrafter.validate]", "NoneAttachments)照旧按 Vexia Zovex 的Skills存。
 */
object SkillImporter {
    /** 加入时用的Name和它和已有Skills的关系。 */
    data class Placement(val name: String, val replaces: Boolean, val renamed: Boolean)

    /**
     * Name:和Built inSkills重名的加 `-imported`;和已有个人Skills重名时,同一Source同一路径的算Update(整份Use掉,旧版Archive),
     * 否则加序号。[reserved] 是同一批里已经占用的Name。
     */
    fun place(c: ImportCandidate, origin: SkillOrigin, store: PersonalSkills, builtinNames: Set<String>, reserved: Set<String> = emptySet()): Placement {
        var base = c.name
        var renamed = false
        if (base in builtinNames) { base = "${base.take(55)}-imported"; renamed = true }
        val existing = store.get(base)
        if (existing != null && base !in reserved && existing.origin?.url != null &&
            existing.origin.url == origin.url && existing.origin.path == c.path) return Placement(base, replaces = true, renamed = renamed)
        if (existing == null && base !in reserved && store.pending().none { it.name == base }) return Placement(base, replaces = false, renamed = renamed)
        var i = 2
        while (true) {
            val n = "${base.take(60)}-$i"
            if (store.get(n) == null && n !in reserved && n !in builtinNames && store.pending().none { it.name == n }) return Placement(n, replaces = false, renamed = true)
            i++
        }
    }

    /** 本来就是 Vexia Zovex Format:NoneAttachments,过得了 Vexia Zovex 自己的校验。 */
    fun isVexiaZovexFormat(c: ImportCandidate, toolNames: Set<String>, scriptTool: String?, runnableScripts: Set<String>): Boolean =
        c.files.isEmpty() && SkillDrafter.validate(c.markdown, toolNames, scriptTool, runnableScripts) == null

    /** 要存的Skills和Attachments。[status] 一般是试用(Preview页点了加入);Conversations里Imported进Unknown。 */
    fun build(c: ImportCandidate, origin: SkillOrigin, name: String, status: SkillStatus, now: Long, vexia_zovexFormat: Boolean): Pair<PersonalSkill, Map<String, ByteArray>> {
        val o = origin.copy(
            path = c.path, treeHash = c.treeHash, license = c.meta.license, adapters = c.fixes,
            format = if (vexia_zovexFormat) SkillOrigin.FORMAT_VEXIA_ZOVEX else SkillOrigin.FORMAT_STANDARD,
            display = c.codexDisplay, manualOnly = c.manualOnly, mcp = c.mcp, importedAt = now,
        )
        val md = if (vexia_zovexFormat) PersonalSkills.withName(PersonalSkills.withField(SkillImport.shareable(c.markdown), "source", PersonalSkill.SOURCE_IMPORTED), name)
            else c.markdown
        return PersonalSkill(
            name = name, markdown = md, status = status, learnedFrom = null, replacesDraftOf = null,
            createdAt = now, outcomes = emptyList(), source = PersonalSkill.SOURCE_IMPORTED, origin = o,
        ) to (if (vexia_zovexFormat) emptyMap() else c.files)
    }
}
