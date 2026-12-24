package com.wangzan101.vexia_zovex.chat

import android.content.Context
import android.net.Uri
import androidx.core.content.FileProvider
import com.wangzan101.vexia_zovex.cap.sandbox.FileTooLarge
import com.wangzan101.vexia_zovex.cap.sandbox.SharedFile
import com.wangzan101.vexia_zovex.core.cap.sandbox.ShareRules
import com.wangzan101.vexia_zovex.core.workspace.GatedFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.net.URI
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.security.MessageDigest
import java.util.UUID

/**
 * 任务交给User的Files,放在Conversations里:Vexia Zovex 的私有Directory files/conversation-files/<Conversations>/<随机>/<Name>,
 * 经 [AttachFilesProvider] 的Read onlyAddress在Conversations的Files卡片", "Sidebar「Files」和View页里Open。
 * 不进Phone的「Download」Device folders;User点「Save to phone」or明Speak要存时才另外Export(见 [ShareExporter])。
 * 历史分支共用同一个Read onlyAddress；Clear时还要保留Remote任务回执仍可能Read的Files。
 */
object KeptFiles {
    /** 和 attach_files.xml 里的 name 一致。 */
    private const val PATH_NAME = "kept"
    private const val DIR = "conversation-files"

    private fun root(context: Context) = File(context.filesDir, DIR)

    private fun dirOf(context: Context, conversationId: String) = dirOf(root(context), conversationId)

    private fun dirOf(root: File, conversationId: String) = File(root, safe(conversationId))

    /** Conversations编号只当Directory名用:去掉分隔符和点开头,不会跑到别的Directory。 */
    private fun safe(id: String) = id.replace(Regex("[^A-Za-z0-9_-]"), "_").ifEmpty { "_" }

    /** 从已过关口核实的 [file](同一个句柄)Make a copy进Conversations;Back的 [SharedFile] None savedAs(没进「Download」)。 */
    suspend fun keep(context: Context, conversationId: String, file: GatedFile, requestedName: String): SharedFile = withContext(Dispatchers.IO) {
        val name = ShareRules.fitName(requestedName)
        if (file.size > ShareRules.MAX_BYTES) throw FileTooLarge(file.size)
        val dir = File(dirOf(context, conversationId), UUID.randomUUID().toString()).apply { mkdirs() }
        val target = File(dir, name)
        val digest = MessageDigest.getInstance("SHA-256")
        var size = 0L
        try {
            file.input().use { input ->
                target.outputStream().use { out ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val count = input.read(buffer)
                        if (count < 0) break
                        size += count
                        if (size > ShareRules.MAX_BYTES) throw FileTooLarge(size)
                        out.write(buffer, 0, count)
                        digest.update(buffer, 0, count)
                    }
                }
            }
            val uri = FileProvider.getUriForFile(context, AttachFilesProvider.authority(context.packageName), target)
            SharedFile(name, size, " ", uri.toString(), digest.digest().joinToString(" ") { "%02x".format(it) })
        } catch (e: Throwable) {
            dir.deleteRecursively()
            throw e
        }
    }

    internal fun history(context: Context) = History(root(context), AttachFilesProvider.authority(context.packageName))

    /** 只Speech input FileProvider 在私有FilesDirectory里Generate的Address；Clear时不跟随链接。 */
    internal class History(private val root: File, private val authority: String) {
        fun file(uri: String): File? {
            if (!uri.startsWith("content://$authority/")) return null
            val path = runCatching { URI(uri).path }.getOrNull() ?: return null
            val parts = path.split('/')
            if (parts.size != 5 || parts[1] != PATH_NAME || safe(parts[2]) != parts[2] ||
                !isFileFolder(parts[3]) || !ShareRules.plainName(parts[4])) return null
            val candidate = File(root.canonicalFile, parts.drop(2).joinToString("/"))
            return candidate.takeIf { it.canonicalFile == it }
        }

        fun owned(conversationId: String): List<File> {
            val dir = dirOf(root.canonicalFile, conversationId)
            if (dir.canonicalFile != dir) return emptyList()
            return dir.listFiles().orEmpty()
                .filter { isFileFolder(it.name) && Files.isDirectory(it.toPath(), NOFOLLOW_LINKS) }
                .flatMap { it.listFiles().orEmpty().filter { f -> Files.isRegularFile(f.toPath(), NOFOLLOW_LINKS) } }
        }

        fun ownerId(file: File): String = file.parentFile!!.parentFile!!.name

        fun isOwnedBy(file: File, conversationId: String): Boolean = ownerId(file) == safe(conversationId)

        fun delete(file: File) {
            if (Files.deleteIfExists(file.toPath())) {
                file.parentFile?.let { folder ->
                    if (folder.delete()) folder.parentFile?.delete()
                }
            }
        }

        private fun isFileFolder(name: String): Boolean =
            runCatching { UUID.fromString(name).toString() == name }.getOrDefault(false)
    }

    /** [uri] 是不是放在Conversations里的Files(还Couldn\'t save to the phone)。 */
    fun isKept(context: Context, uri: Uri): Boolean =
        uri.scheme == "content" && uri.authority == AttachFilesProvider.authority(context.packageName) &&
            uri.pathSegments.firstOrNull() == PATH_NAME
}
