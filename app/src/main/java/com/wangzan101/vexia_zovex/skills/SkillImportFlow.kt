package com.wangzan101.vexia_zovex.skills

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import com.wangzan101.vexia_zovex.core.learn.skills.ImportCandidate
import com.wangzan101.vexia_zovex.core.learn.skills.PersonalSkill
import com.wangzan101.vexia_zovex.core.learn.skills.PersonalSkills
import com.wangzan101.vexia_zovex.core.learn.skills.SkillDeps
import com.wangzan101.vexia_zovex.core.learn.skills.SkillDiscovery
import com.wangzan101.vexia_zovex.core.learn.skills.SkillFetch
import com.wangzan101.vexia_zovex.core.learn.skills.SkillImport
import com.wangzan101.vexia_zovex.core.learn.skills.SkillImporter
import com.wangzan101.vexia_zovex.core.learn.skills.SkillOrigin
import com.wangzan101.vexia_zovex.core.learn.skills.SkillStatus
import com.wangzan101.vexia_zovex.core.learn.skills.SkillTree
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * 「Import skills」页背后的那条流程:各种Source → Files树([SkillFetch])→ 找Skills([SkillDiscovery])→ 原样Add and try([SkillImporter])。
 * Skills市场", "系统Share来的SkillsFiles走的也是这一条。查Up游Update", "把ImportedSkillsExport成StandardDirectory zip 也在这里。
 */
class SkillImportFlow(
    private val store: PersonalSkills,
    private val builtinNames: Set<String>,
    private val toolNames: Set<String>,
    private val scriptTool: String?,
    private val runnableScripts: Set<String>,
    private val fetch: SkillFetch = SkillSources.fetch,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    data class Loaded(val origin: SkillOrigin, val candidates: List<ImportCandidate>)

    /** 一份已Import skills的Up游比对:[changed] 是 SKILL.md Change了的行,[files] 是增删Change了的Attachments。 */
    data class Update(val candidate: ImportCandidate, val origin: SkillOrigin, val changed: List<String>, val files: List<String>)

    /** Input框里的Content:像链接(or owner/repo)就Download,否则当一份Skills全文。 */
    fun load(input: String, kind: String? = null): Loaded {
        val s = input.trim()
        val link = s.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList().singleOrNull()
            ?.takeIf { SkillFetch.github(it) != null || it.startsWith("https://") || it.startsWith("http://") }
        val fetched = if (link != null) fetch.fetch(link, clock(), kind) else fetch.fromText(s, clock())
        return Loaded(fetched.origin, SkillDiscovery.discover(fetched.tree, fetched.focus))
    }

    fun loadBytes(name: String, bytes: ByteArray, kind: String): Loaded {
        val fetched = fetch.fromBytes(name, bytes, clock(), kind)
        return Loaded(fetched.origin, SkillDiscovery.discover(fetched.tree, fetched.focus))
    }

    fun loadFolder(name: String, files: Map<String, ByteArray>): Loaded {
        val fetched = fetch.fromFolder(name, files, clock())
        return Loaded(fetched.origin, SkillDiscovery.discover(fetched.tree, fetched.focus))
    }

    /** 加入并直接试用;Back存Down的Name(重名的已Rename chat,同一Source同一路径的算Update)。 */
    fun add(candidates: List<ImportCandidate>, origin: SkillOrigin): List<String> {
        val reserved = mutableSetOf<String>()
        return candidates.filter { it.blocked == null }.map { c ->
            val place = SkillImporter.place(c, origin, store, builtinNames, reserved)
            reserved += place.name
            val vexia_zovex = SkillImporter.isVexiaZovexFormat(c, toolNames, scriptTool, runnableScripts)
            val (skill, files) = SkillImporter.build(c, origin, place.name, SkillStatus.trial, clock(), vexia_zovex)
            store.putImported(skill, files)
            place.name
        }
    }

    /** 首次运行时要装的东西(给人看的Name)。 */
    fun installs(c: ImportCandidate): List<String> =
        SkillDeps.manifest(c.markdown, c.files).flatMap { it.needs }.map(SkillDeps::display).distinct()

    /** 只有从链接Imported能查;Up游的Skills没变(指纹一样)为 null。 */
    fun checkUpdate(skill: PersonalSkill): Update? {
        val origin = skill.origin ?: throw IllegalArgumentException("not imported")
        val url = origin.url?.takeIf { it.startsWith("https://") || it.startsWith("http://") } ?: throw IllegalArgumentException("no link")
        val source = if (origin.kind == SkillOrigin.KIND_GITHUB || SkillFetch.github(url) != null) {
            // 跟Default分支(orImport时指定的标签)走,不钉在Import时的 commit Up
            SkillFetch.github(url)!!.let { g -> "${g.owner}/${g.repo}" + (origin.ref?.let { "@$it" } ?: " ") }
        } else url
        val fetched = fetch.fetch(source, clock(), origin.kind)
        val found = SkillDiscovery.discover(fetched.tree, fetched.focus)
        val path = origin.path
        val c = if (path == null) {
            found.singleOrNull()
        } else {
            found.firstOrNull { it.path == path } ?: path.takeIf(String::isNotEmpty)?.let {
                // 仓库根的Skills可能遮住了直接从子DirectoryImportedSkills，回到原路径查一次。
                SkillDiscovery.discover(fetched.tree, it).firstOrNull { candidate -> candidate.path == path }
            }
        } ?: throw IOException("skill not found upstream")
        val mine = store.files(skill.name).associateWith { store.readFile(skill.name, it) ?: ByteArray(0) }
        val current = SkillTree.hash(mine + (ImportCandidate.SKILL_FILE to skill.markdown.toByteArray(Charsets.UTF_8)))
        if (c.treeHash == origin.treeHash && c.treeHash == current) return null
        val files = (c.files.keys + mine.keys).filter { k -> !(c.files[k]?.contentEquals(mine[k]) ?: false) }.sorted()
        return Update(c, fetched.origin.copy(kind = origin.kind), changedLines(skill.markdown, c.markdown), files)
    }

    /** 用Up游那份整份Use掉(旧版Archive,「Restore previous version」可回退);Status和结果Records不变。 */
    fun applyUpdate(skill: PersonalSkill, u: Update) {
        val (next, files) = SkillImporter.build(u.candidate, u.origin, skill.name, skill.status, clock(), vexia_zovexFormat = skill.origin?.standard == false)
        store.putImported(next.copy(createdAt = skill.createdAt, outcomes = skill.outcomes), files)
    }

    /**
     * Share出去的 zip:一个以Skills名命名的Directory,里面是 SKILL.md 和Attachments,Claude", "Codex 这类都能直接装。
     * Vexia Zovex 自己的Skills把 Vexia Zovex 才有的头部字段挪进 `metadata`。
     */
    fun exportZip(skill: PersonalSkill): ByteArray {
        val md = if (skill.standardImport) skill.markdown else SkillImport.standardMarkdown(SkillImport.shareable(skill.markdown))
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { z ->
            fun put(rel: String, bytes: ByteArray) { z.putNextEntry(ZipEntry("${skill.name}/$rel")); z.write(bytes); z.closeEntry() }
            put(ImportCandidate.SKILL_FILE, md.toByteArray(Charsets.UTF_8))
            for (rel in store.files(skill.name)) store.readFile(skill.name, rel)?.let { put(rel, it) }
        }
        return out.toByteArray()
    }

    companion object {
        fun changedLines(old: String, new: String): List<String> {
            val before = old.lines().map { it.trimEnd() }.filter { it.isNotBlank() }
            val after = new.lines().map { it.trimEnd() }.filter { it.isNotBlank() }
            return after.filter { it !in before }.map { "+ $it" } + before.filter { it !in after }.map { "- $it" }
        }

        /** 系统FilesChoose器选的单个Files。 */
        fun readUri(context: Context, uri: Uri): Pair<String, ByteArray> {
            val name = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            } ?: uri.lastPathSegment?.substringAfterLast('/') ?: "SKILL.md"
            val bytes = context.contentResolver.openInputStream(uri)?.use { input ->
                val buf = ByteArrayOutputStream()
                val chunk = ByteArray(64 * 1024)
                while (true) {
                    val n = input.read(chunk)
                    if (n < 0) break
                    buf.write(chunk, 0, n)
                    if (buf.size() > SkillFetch.MAX_DOWNLOAD) throw IOException("too large")
                }
                buf.toByteArray()
            } ?: throw IOException("cannot read")
            return name to bytes
        }

        /** 系统FilesChoose器选的Device folders:相对路径 → Content(Skipped node_modules", ".git)。 */
        fun readTree(context: Context, tree: Uri): Pair<String, Map<String, ByteArray>> {
            val resolver = context.contentResolver
            val rootId = DocumentsContract.getTreeDocumentId(tree)
            val out = LinkedHashMap<String, ByteArray>()
            var total = 0L
            var rootName = "skill"
            fun walk(docId: String, prefix: String) {
                val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, docId)
                resolver.query(children, arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                    DocumentsContract.Document.COLUMN_MIME_TYPE), null, null, null)?.use { c ->
                    while (c.moveToNext()) {
                        val id = c.getString(0); val name = c.getString(1); val mime = c.getString(2)
                        if (name in setOf("node_modules", ".git", "__pycache__", ".venv")) continue
                        val rel = prefix + name
                        if (mime == DocumentsContract.Document.MIME_TYPE_DIR) walk(id, "$rel/")
                        else {
                            val bytes = resolver.openInputStream(DocumentsContract.buildDocumentUriUsingTree(tree, id))?.use { it.readBytes() } ?: continue
                            total += bytes.size
                            if (total > SkillFetch.MAX_UNPACKED || out.size > SkillFetch.MAX_ENTRIES) throw IOException("too large")
                            out[rel] = bytes
                        }
                    }
                }
            }
            resolver.query(DocumentsContract.buildDocumentUriUsingTree(tree, rootId), arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)
                ?.use { c -> if (c.moveToFirst()) rootName = c.getString(0) }
            walk(rootId, " ")
            // 选的就是SkillsDirectory本身:套一层Directory名,Name取自Device folders
            return rootName to (if (out.keys.any { it.equals(ImportCandidate.SKILL_FILE, true) }) out.mapKeys { "$rootName/${it.key}" } else out)
        }

        /** Share来的", "像是Skills的Files:SKILL.md", "`.skill`,or里面有 SKILL.md 的 zip。 */
        fun looksLikeSkill(name: String, bytes: ByteArray): Boolean {
            val lower = name.lowercase()
            if (lower == "skill.md" || lower.endsWith(".skill")) return true
            if (!lower.endsWith(".zip")) return false
            return runCatching { SkillFetch.unpack(bytes)?.keys?.any { it.substringAfterLast('/').equals(ImportCandidate.SKILL_FILE, true) } }.getOrNull() == true
        }
    }
}
