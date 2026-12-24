package com.wangzan101.vexia_zovex.chat

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/** 系统ShareAttachments的私有副本;[fileName] 只由本 App Generate,不保留外部路径。 */
data class SharedDraftAttachment(val fileName: String, val name: String, val size: Long, val photo: Boolean = true)

/** 一个Conversations里尚未Send的ShareContent。只Save草稿,不Package含任何执行Status。 */
data class SharedDraft(
    val conversationId: String,
    val text: String,
    val attachments: List<SharedDraftAttachment> = emptyList(),
) {
    constructor(conversationId: String, text: String, attachment: SharedDraftAttachment?) :
        this(conversationId, text, listOfNotNull(attachment))

    /** 兼容单AttachmentsRead;NoneAttachments时为 null。 */
    val attachment: SharedDraftAttachment? get() = attachments.firstOrNull()
}

/**
 * 系统Share草稿按ConversationsSave的落盘点。Conversations编号由Conversations页决定;这里只负责让草稿跨进程存Down来。
 * 元Data先写临时Files再Rename chat;Attachments在写入元Data前已完整Copy,外部 URI Grant之后失效也能ResumeEdit和Send。
 */
class SharedDraftStore(private val dir: File) {
    private val metadata: File get() = File(dir, METADATA)
    private val importingAttachments = mutableMapOf<String, Int>()

    @Synchronized
    fun read(): SharedDraft? = readAll().lastOrNull()

    @Synchronized
    fun readAll(): List<SharedDraft> {
        val (drafts, pending) = readState()
        if (drafts.isEmpty() && pending == null && metadata.exists()) metadata.delete()
        return drafts
    }

    @Synchronized
    fun readPending(): SharedDraft? = readState().second

    /** Save待User确认替Use的BackgroundShare草稿;进程在确认弹窗期间被回收重建时可Restore。 */
    @Synchronized
    fun savePending(draft: SharedDraft): Boolean {
        if (!valid(draft)) return false
        val (oldDrafts, oldPending) = readState()
        return write(oldDrafts, draft, oldDrafts, oldPending)
    }

    @Synchronized
    fun clearPending() {
        val (oldDrafts, oldPending) = readState()
        if (oldPending == null) return
        write(oldDrafts, null, oldDrafts, oldPending)
    }

    /** ImportWorkspace期间保留Files副本，即使同会话收到NewShare。 */
    @Synchronized
    fun setImporting(fileName: String?, active: Boolean) {
        if (fileName.isNullOrEmpty()) return
        setImporting(listOf(fileName), active)
    }

    /** ImportWorkspace期间保留多个Files副本，即使同会话收到NewShare。 */
    @Synchronized
    fun setImporting(fileNames: Collection<String>, active: Boolean) {
        for (fileName in fileNames) {
            if (fileName.isEmpty()) continue
            if (active) {
                importingAttachments[fileName] = (importingAttachments[fileName] ?: 0) + 1
            } else {
                val next = (importingAttachments[fileName] ?: 0) - 1
                if (next <= 0) {
                    importingAttachments.remove(fileName)
                    discardFile(fileName)
                } else {
                    importingAttachments[fileName] = next
                }
            }
        }
    }

    /** Save前要求所有Attachments已经是本Directory里的完整普通Files;Error时不Change旧草稿。 */
    @Synchronized
    fun save(draft: SharedDraft): Boolean {
        if (!valid(draft)) return false
        val (old, oldPending) = readState()
        val next = if (old.any { it.conversationId == draft.conversationId }) {
            old.map { if (it.conversationId == draft.conversationId) draft else it }
        } else old + draft
        val nextPending = oldPending?.takeUnless { it.conversationId == draft.conversationId }
        return write(next, nextPending, old, oldPending)
    }

    /** SendorDelete只Clear所属Conversations,Other会话的ShareAttachmentsResumeReady。 */
    @Synchronized
    fun clear(conversationId: String) {
        val (old, oldPending) = readState()
        val next = old.filterNot { it.conversationId == conversationId }
        val nextPending = oldPending?.takeUnless { it.conversationId == conversationId }
        if (next.size == old.size && nextPending == oldPending) return
        write(next, nextPending, old, oldPending)
    }

    /** Remove某个Attachments([fileName] 非空)or该Conversations的All共享Attachments([fileName] 为空)。 */
    @Synchronized
    fun removeAttachment(conversationId: String, fileName: String? = null) {
        val old = readState().first.firstOrNull { it.conversationId == conversationId } ?: return
        if (old.attachments.isEmpty()) return
        val remaining = if (fileName == null) emptyList() else old.attachments.filterNot { it.fileName == fileName }
        if (remaining.size == old.attachments.size) return
        if (remaining.isEmpty() && old.text.isBlank()) clear(conversationId) else save(old.copy(attachments = remaining))
    }

    /** 尚未绑到Conversations的副本Cancel时Delete;已经SaveOK的同一Files不能删。 */
    @Synchronized
    fun discard(attachment: SharedDraftAttachment?) {
        attachment?.let { discardFile(it.fileName) }
    }

    /** 批量Clear尚未绑到Conversations的Attachments副本;SavedorImportMedium的Files不动。 */
    @Synchronized
    fun discard(attachments: Collection<SharedDraftAttachment>) {
        attachments.forEach { discardFile(it.fileName) }
    }

    private fun discardFile(fileName: String) {
        val (drafts, pending) = readState()
        if (fileName in importingAttachments ||
            drafts.any { d -> d.attachments.any { it.fileName == fileName } } ||
            pending?.attachments?.any { it.fileName == fileName } == true
        ) return
        attachmentFile(fileName)?.delete()
    }

    /** 清掉CopyInterrupt的临时Files", "没来得及绑到Conversations的副本和损坏的元Data。 */
    @Synchronized
    fun cleanup() {
        val (drafts, pending) = readState()
        if (drafts.isEmpty() && pending == null && metadata.exists()) metadata.delete()
        val retained = retainedFiles(drafts, pending)
        dir.listFiles()?.forEach { f ->
            if (f.name == METADATA || f.name in retained) return@forEach
            if (f.isFile) f.delete()
        }
    }

    private fun retainedFiles(drafts: List<SharedDraft>, pending: SharedDraft?): Set<String> =
        (drafts.flatMap { d -> d.attachments.map(SharedDraftAttachment::fileName) } +
            pending?.attachments.orEmpty().map(SharedDraftAttachment::fileName) +
            importingAttachments.keys).toSet()

    private fun encodeAttachment(attachment: SharedDraftAttachment): JsonObject = buildJsonObject {
        put("file", attachment.fileName)
        put("name", attachment.name)
        put("size", attachment.size)
        put("photo", attachment.photo)
    }

    private fun encodeDraft(draft: SharedDraft): JsonObject = buildJsonObject {
        put("conversation", draft.conversationId)
        put("text", draft.text)
        if (draft.attachments.isNotEmpty()) {
            put("attachments", JsonArray(draft.attachments.map(::encodeAttachment)))
        }
    }

    private fun write(
        drafts: List<SharedDraft>,
        pending: SharedDraft?,
        oldDrafts: List<SharedDraft>,
        oldPending: SharedDraft?,
    ): Boolean {
        dir.mkdirs()
        if (drafts.isEmpty() && pending == null) {
            if (metadata.exists() && !metadata.delete()) return false
        } else {
            val json = buildJsonObject {
                put("drafts", JsonArray(drafts.map(::encodeDraft)))
                pending?.let { put("pending", encodeDraft(it)) }
            }.toString()
            val tmp = File(dir, "$METADATA.tmp")
            val written = runCatching {
                tmp.writeText(json)
                Files.move(tmp.toPath(), metadata.toPath(), StandardCopyOption.REPLACE_EXISTING)
                metadata.isFile && metadata.readText() == json
            }.getOrDefault(false)
            if (!written) {
                tmp.delete()
                return false
            }
        }
        val retained = retainedFiles(drafts, pending)
        (oldDrafts.flatMap { d -> d.attachments.map(SharedDraftAttachment::fileName) } +
            oldPending?.attachments.orEmpty().map(SharedDraftAttachment::fileName))
            .filterNot { it in retained }
            .forEach { attachmentFile(it)?.delete() }
        return true
    }

    fun attachmentFile(fileName: String): File? {
        if (!fileName.matches(FILE)) return null
        val f = File(dir, fileName)
        return f.takeIf { runCatching { it.canonicalFile.parentFile == dir.canonicalFile }.getOrDefault(false) }
    }

    private fun decodeAttachment(fields: JsonObject, requirePhoto: Boolean): SharedDraftAttachment? {
        fun string(obj: JsonObject, key: String) = (obj[key] as? JsonPrimitive)?.contentOrNull
        val photo = if (requirePhoto) {
            string(fields, "photo")?.toBooleanStrictOrNull() ?: return null
        } else true
        return SharedDraftAttachment(
            string(fields, "file") ?: return null,
            string(fields, "name") ?: return null,
            string(fields, "size")?.toLongOrNull() ?: return null,
            photo,
        )
    }

    private fun decodeDraft(o: JsonObject): SharedDraft? {
        fun string(obj: JsonObject, key: String) = (obj[key] as? JsonPrimitive)?.contentOrNull
        val attachments = when {
            "attachments" in o -> {
                val arr = o["attachments"] as? JsonArray ?: return null
                arr.map { element ->
                    val fields = element as? JsonObject ?: return null
                    decodeAttachment(fields, requirePhoto = true) ?: return null
                }
            }
            // 兼容旧版单AttachmentsFormat(attachment)及Earlier的单ImagesFormat(image,None photo Mark)。
            "attachment" in o || "image" in o -> {
                val encoded = o["attachment"] ?: o["image"]
                val fields = encoded as? JsonObject ?: return null
                listOf(decodeAttachment(fields, requirePhoto = "attachment" in o) ?: return null)
            }
            else -> emptyList()
        }
        return SharedDraft(
            string(o, "conversation") ?: return null,
            string(o, "text") ?: return null,
            attachments,
        ).takeIf(::valid)
    }

    private fun readState(): Pair<List<SharedDraft>, SharedDraft?> = runCatching {
        val root = Json.parseToJsonElement(metadata.readText()) as? JsonObject ?: return emptyList<SharedDraft>() to null
        // 兼容原来只有一份Share草稿的Files。
        val entries = (root["drafts"] as? JsonArray)?.toList() ?: listOf(root)
        val drafts = entries.mapNotNull { (it as? JsonObject)?.let(::decodeDraft) }
        val pending = (root["pending"] as? JsonObject)?.let(::decodeDraft)
        drafts to pending
    }.getOrDefault(emptyList<SharedDraft>() to null)

    private fun valid(draft: SharedDraft): Boolean {
        if (!draft.conversationId.matches(ID) || draft.text.length > MAX_TEXT_CHARS) return false
        if (draft.text.isBlank() && draft.attachments.isEmpty()) return false
        if (draft.attachments.size > MAX_ATTACHMENTS) return false
        val seen = mutableSetOf<String>()
        return draft.attachments.all { attachment ->
            if (!seen.add(attachment.fileName)) return@all false
            val file = attachmentFile(attachment.fileName)?.takeIf { it.isFile } ?: return@all false
            attachment.name.isNotBlank() && attachment.name.length <= 240 && attachment.size >= 0 &&
                attachment.size <= MAX_ATTACHMENT_BYTES && file.length() == attachment.size
        }
    }

    companion object {
        // NewImport按CurrentUp限检查;Saved草稿按以前Settings里能选的Maximum一档(2048 MB)校验,以前调High时存Down的Attachments也不丢。
        private const val MAX_ATTACHMENT_BYTES = 2048L shl 20
        const val MAX_TEXT_CHARS = 100_000
        const val MAX_ATTACHMENTS = 9
        private const val METADATA = "draft.json"
        private val ID = Regex("[A-Za-z0-9_-]{1,80}")
        private val FILE = Regex("[A-Za-z0-9][A-Za-z0-9._-]{0,159}")
    }
}
