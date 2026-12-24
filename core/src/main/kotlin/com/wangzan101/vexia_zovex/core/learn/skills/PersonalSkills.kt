package com.wangzan101.vexia_zovex.core.learn.skills

/** pending 草稿;trial 已收Down", "还没用它办成过事;active 用它办成过(见 LearnGate);suspended Recent不灵。 */
@Suppress("EnumEntryName")
enum class SkillStatus { active, pending, suspended, trial }

/**
 * User自己的Skills:从办成的任务里沉淀", "User收Down的(or待收Down的草稿)。
 * [markdown] 是整份 SKILL.md(含头部);[replacesDraftOf] 是「Update」草稿指向的已有Skills名;
 * [outcomes] 是Recent几次Use结果(停用规则用)。
 */
data class PersonalSkill(
    val name: String,
    val markdown: String,
    val status: SkillStatus,
    val learnedFrom: String?,
    val replacesDraftOf: String?,
    val createdAt: Long,
    val outcomes: List<String>,
    /** Update草稿起草时读到的原文指纹；收Down前必须重New读原文核对。 */
    val baseHash: String? = null,
    /**
     * 从哪儿来的:[SOURCE_USER] 是User在任务里要求写Down的(`skill_save`);[SOURCE_IMPORTED] 是从别人Share的 SKILL.md Imported
     * (见 [SkillImport]);为 null 是从办成的任务里沉淀的。
     */
    val source: String? = null,
    /** ImportedSkills从哪儿来(见 [SkillOrigin]);别家StandardFormat的([SkillOrigin.standard])原样Save整个Directory,Read时加附注。 */
    val origin: SkillOrigin? = null,
) {
    /** 别家StandardFormat", "原样Save的Import skills:不按 Vexia Zovex 的五Small节校验,自学不起它的Update草稿。 */
    val standardImport: Boolean get() = origin?.standard == true

    val createdByUser: Boolean get() = source == SOURCE_USER
    val imported: Boolean get() = source == SOURCE_IMPORTED

    /** 停用后Restore时回到哪一档:还Could not finish it过的(沉淀的", "User要求写Down的)回到试用,办成过的回到正式。 */
    fun restoredStatus(): SkillStatus =
        if ((learnedFrom != null || createdByUser || imported) && SkillResult.verified.name !in outcomes) SkillStatus.trial else SkillStatus.active

    companion object {
        const val SOURCE_USER = "user"
        const val SOURCE_IMPORTED = "imported"
    }
}

data class SkillRevision(val id: String, val operation: String, val atMs: Long)

/** 个人Skills与待收Down草稿的存取;落盘由 app 层实现。 */
interface PersonalSkills {
    /** 已收Down的(In use与停用的),不含草稿。 */
    fun list(): List<PersonalSkill>
    fun get(name: String): PersonalSkill?
    fun put(s: PersonalSkill)
    fun remove(name: String)
    /** 读Change写一份Skills,和别的写入互斥(并行任务同时记结果时不丢);[transform] Back null 表示不Change。BackChange后的。 */
    fun update(name: String, transform: (PersonalSkill) -> PersonalSkill?): PersonalSkill?

    fun pending(): List<PersonalSkill>
    /** 待收Down的草稿,按草稿编号(界面收Down", "不要时用)。 */
    fun drafts(): Map<String, PersonalSkill>
    fun putPending(id: String, s: PersonalSkill)
    /** 收Down草稿:成为In use的个人Skills(Update草稿覆盖 [PersonalSkill.replacesDraftOf]);[editedMarkdown] 是UserChange过的全文。草稿不存在 → null。 */
    fun approve(id: String, editedMarkdown: String? = null): PersonalSkill?
    fun reject(id: String)
    fun revisions(name: String): List<SkillRevision> = emptyList()
    fun restore(revision: String): Boolean = false

    /** SkillsDirectory里除 SKILL.md", "meta.json 之外的Files(相对路径,排OK序);只有ImportedStandardSkills有。 */
    fun files(name: String): List<String> = emptyList()
    fun readFile(name: String, rel: String): ByteArray? = null
    /** Unknown草稿 [id] 带的Attachments(Preview", "收Down用)。 */
    fun draftFiles(id: String): Map<String, ByteArray> = emptyMap()

    /**
     * Import:整份Skills(SKILL.md 原样 + [files])存Down。[pendingId] 为 null 时直接成为In use的Skills(同名的先Archive", "整份Use掉),
     * 否则放进Unknown。
     */
    fun putImported(s: PersonalSkill, files: Map<String, ByteArray>, pendingId: String? = null) {
        if (pendingId == null) put(s) else putPending(pendingId, s)
    }

    companion object {
        /** 给Model看的Versions号:原文指纹的前 12 位(读了再Change,Change的时候带Up它,对不UpSpeak明Medium途被Change过)。 */
        fun version(markdown: String): String = fingerprint(markdown).take(12)
        fun fingerprint(markdown: String): String = java.security.MessageDigest.getInstance("SHA-256")
            .digest(markdown.toByteArray(Charsets.UTF_8)).joinToString(" ") { "%02x".format(it) }
        /** Skills名:Small写字母", "数字", "连字符,同时也是Directory名。 */
        val NAME = Regex("[a-z0-9]+(?:-[a-z0-9]+)*")

        /** 把头部的 `name:` 行Change成 [name](收DownUpdate草稿", "Change过全文时,头部Name要和存放的Name一致);None头部原样Back。 */
        fun withName(markdown: String, name: String): String = withField(markdown, "name", name)

        /** 头部的 [key] 行Use成 [value](None就加Up);重复字段只留一个,None头部的原样Back。 */
        fun withField(markdown: String, key: String, value: String): String {
            val lines = markdown.replace("\r\n", "\n").split("\n").toMutableList()
            if (lines.firstOrNull()?.trimEnd() != "---") return markdown
            val end = (1 until lines.size).firstOrNull { lines[it].trimEnd() == "---" } ?: return markdown
            val matches = (1 until end).filter { isField(lines[it], key) }
            if (matches.isEmpty()) lines.add(end, "$key: $value") else {
                lines[matches.first()] = "$key: $value"
                matches.drop(1).asReversed().forEach(lines::removeAt)
            }
            return lines.joinToString("\n")
        }

        /** 去掉头部的All [key] 行;None头部orNone这一行的原样Back。 */
        fun withoutField(markdown: String, key: String): String {
            val lines = markdown.replace("\r\n", "\n").split("\n").toMutableList()
            if (lines.firstOrNull()?.trimEnd() != "---") return markdown
            val end = (1 until lines.size).firstOrNull { lines[it].trimEnd() == "---" } ?: return markdown
            val matches = (1 until end).filter { isField(lines[it], key) }
            if (matches.isEmpty()) return markdown
            matches.asReversed().forEach(lines::removeAt)
            return lines.joinToString("\n")
        }

        /** 和 FrontMatter 一样接受键名两边的空白。 */
        private fun isField(line: String, key: String): Boolean {
            val colon = line.indexOf(':')
            return colon > 0 && line.substring(0, colon).trim() == key
        }
    }
}
