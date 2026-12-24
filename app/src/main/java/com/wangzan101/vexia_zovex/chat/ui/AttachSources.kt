package com.wangzan101.vexia_zovex.chat.ui

import com.wangzan101.vexia_zovex.diag.VexiaZovexLog
import android.Manifest
import android.content.ContentResolver
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.util.LruCache
import android.util.Size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import com.wangzan101.vexia_zovex.cap.sandbox.Attachments
import com.wangzan101.vexia_zovex.cap.sandbox.SandboxDirs
import com.wangzan101.vexia_zovex.chat.AttachFilesProvider
import com.wangzan101.vexia_zovex.chat.WorkspaceResolver
import com.wangzan101.vexia_zovex.core.workspace.SandboxPaths
import com.wangzan101.vexia_zovex.ui.viewer.FileViewer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import com.wangzan101.vexia_zovex.settings.ui.models.edit
import com.wangzan101.vexia_zovex.ui.components.PermissionDenial
import com.wangzan101.vexia_zovex.settings.ui.models.use

/** Conversations页Attachments要读的东西:选Chinese件的NameLargeSmall", "Camera落点", "点开已Send的Attachments。读盘的都在Background线程。 */
object AttachFiles {
    /** 选Chinese件(Content URI 字符串)的Name和LargeSmall;读不到Name时用AddressLast一段,NameNoneExtensions名时按类型补Up,读不到LargeSmall为 0。 */
    suspend fun describe(context: Context, uris: List<String>): List<PendingAttachment> = withContext(Dispatchers.IO) {
        uris.map { s ->
            val uri = Uri.parse(s)
            var name: String? = null
            var size = 0L
            runCatching {
                context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
                    if (c.moveToFirst()) {
                        name = c.getString(0)
                        if (!c.isNull(1)) size = c.getLong(1)
                    }
                }
            }
            val shown = name?.takeIf(String::isNotBlank) ?: uri.lastPathSegment ?: "attachment"
            PendingAttachment(s, Attachments.withExtension(shown, Attachments.typeExtension(context, uri)), size)
        }
    }

    /** Camera拍的Photo写到哪儿:缓存里 camera/ Down的NewFiles(一天前的旧Photo顺手删掉),交给系统Camera的Address。 */
    fun newCameraUri(context: Context): Uri {
        val dir = File(context.cacheDir, "attach/camera").apply { mkdirs() }
        val stale = System.currentTimeMillis() - 24 * 3600_000L
        dir.listFiles()?.filter { it.lastModified() < stale }?.forEach { it.delete() }
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.ROOT).format(Date())
        var f = File(dir, "IMG_$stamp.jpg")
        var n = 2
        while (f.exists()) f = File(dir, "IMG_${stamp}_${n++}.jpg")
        return FileProvider.getUriForFile(context, AttachFilesProvider.authority(context.packageName), f)
    }

    /** 拍照没成(Cancel了):把空Files删掉。 */
    fun discardCamera(context: Context, uri: Uri) {
        val name = uri.lastPathSegment ?: return
        File(context.cacheDir, "attach/camera/$name").takeIf { it.name == name }?.delete()
    }

    /** Workspace里的路径(`/workspace/inbox/…`)Use成相对Workspace的路径;不在Workspace里为 null。 */
    fun relative(path: String): String? =
        path.removePrefix(SandboxPaths.WORKSPACE + "/").takeIf { it != path && it.isNotEmpty() }

    /** 把待View的流写进缓存里的 viewing/(先清掉Up一次的),Back可供 [FileViewer] GrantOpen的ContentAddress。 */
    private suspend fun copyToViewing(context: Context, name: String, copyTo: (File) -> Unit): Uri? {
        val safe = Attachments.safeName(name)
        val file = withContext(Dispatchers.IO) {
            runCatching {
                val root = File(context.cacheDir, "attach/viewing")
                root.deleteRecursively()
                File(root, UUID.randomUUID().toString().take(8) + "/" + safe).apply {
                    parentFile?.mkdirs()
                    copyTo(this)
                }
            }.onFailure {
                VexiaZovexLog.w("AttachFiles", "copyToViewing failed name=$safe", it)
            }.getOrNull()
        } ?: return null
        return FileProvider.getUriForFile(context, AttachFilesProvider.authority(context.packageName), file)
    }

    /**
     * 点开已Send的Attachments:从Conversation workspaces(经Files闸门)Make a copy到缓存里的 viewing/(先清掉Up一次的),
     * 交给 App 里的View页;看不了的类型交给系统里能Open它的 App。读不到时Back false。
     */
    /**
     * 读已Send的Attachments的All字节（经Files闸门），最多 [limit] 个；读不到or超了Back null。
     * Conversations里的 .vexia_zovexapp「Import as mini app」用它。
     */
    suspend fun readSent(context: Context, conversationId: String, path: String, limit: Long): ByteArray? {
        val rel = relative(path) ?: return null
        return withContext(Dispatchers.IO) {
            runCatching {
                val dirs = SandboxDirs(context)
                dirs.gate.openRead(dirs.workspace(WorkspaceResolver.resolveFor(context, conversationId)), rel).use { g ->
                    val out = java.io.ByteArrayOutputStream()
                    val buf = ByteArray(64 * 1024)
                    var total = 0L
                    val input = g.input()
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        total += n
                        if (total > limit) return@runCatching null
                        out.write(buf, 0, n)
                    }
                    out.toByteArray()
                }
            }.onFailure { VexiaZovexLog.w("AttachFiles", "read sent $path", it) }.getOrNull()
        }
    }

    suspend fun openSent(context: Context, conversationId: String, path: String): Boolean {
        val rel = relative(path) ?: return false
        val name = path.substringAfterLast('/')
        val uri = copyToViewing(context, name) { out ->
            val dirs = SandboxDirs(context)
            dirs.gate.openRead(dirs.workspace(WorkspaceResolver.resolveFor(context, conversationId)), rel).use { g ->
                out.outputStream().use { g.input().copyTo(it) }
            }
        } ?: return false
        FileViewer.open(context, uri, name)
        return true
    }

    /**
     * 点开待Send的本地Attachments:App 自己的FilesAddress确认可读后直接Open,其余ContentAddress先Copy到缓存 viewing/ 再交给 [FileViewer]
     * (系统FilesChoose器授予的临时Permissions不能再经 Intent 转发给View页or第三方Apply)。读不到or打不开时Back false。
     */
    suspend fun openPending(context: Context, uri: String, name: String): Boolean {
        val parsed = runCatching { Uri.parse(uri) }.getOrNull()?.takeIf { !it.scheme.isNullOrBlank() } ?: return false
        val ownProvider = parsed.scheme == ContentResolver.SCHEME_CONTENT &&
            parsed.authority == AttachFilesProvider.authority(context.packageName)
        val viewUri = if (ownProvider) {
            val readable = withContext(Dispatchers.IO) {
                runCatching { context.contentResolver.openInputStream(parsed)?.use { true } ?: false }.getOrDefault(false)
            }
            if (!readable) return false
            parsed
        } else {
            val copyName = Attachments.withExtension(name, Attachments.typeExtension(context, parsed))
            copyToViewing(context, copyName) { out ->
                val input = context.contentResolver.openInputStream(parsed) ?: error("Cannot open $parsed")
                input.use { src -> out.outputStream().use { dst -> src.copyTo(dst) } }
            } ?: return false
        }
        return runCatching {
            FileViewer.open(context, viewUri, name)
            true
        }.onFailure {
            VexiaZovexLog.w("AttachFiles", "openPending failed uri=$uri", it)
        }.getOrDefault(false)
    }
}

/** Photo能不能直接读:All", "只给了部分(安卓 14 起)", "没给。 */
enum class PhotoAccess { Full, Partial, None }

/** Attachments面板里「Recent photos」:Permissions和媒体库里的Photo。 */
object RecentPhotos {
    private const val PREFS = "attach"
    private const val ASKED = "photos_asked"

    /** 要申请的Permissions:安卓 14 起连同「部分Photo」一起要,13 要读Photo,12 及以前要读外部存储。 */
    fun permissions(): Array<String> = when {
        Build.VERSION.SDK_INT >= 34 -> arrayOf(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)
        Build.VERSION.SDK_INT >= 33 -> arrayOf(Manifest.permission.READ_MEDIA_IMAGES)
        else -> arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
    }

    fun access(context: Context): PhotoAccess {
        fun granted(p: String) = ContextCompat.checkSelfPermission(context, p) == PackageManager.PERMISSION_GRANTED
        return when {
            Build.VERSION.SDK_INT >= 33 && granted(Manifest.permission.READ_MEDIA_IMAGES) -> PhotoAccess.Full
            Build.VERSION.SDK_INT >= 34 && granted(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED) -> PhotoAccess.Partial
            Build.VERSION.SDK_INT < 33 && granted(Manifest.permission.READ_EXTERNAL_STORAGE) -> PhotoAccess.Full
            else -> PhotoAccess.None
        }
    }

    /** 第一次Open面板时问一次;之后只在User点「Allow photo access」时再问。 */
    fun asked(context: Context): Boolean = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(ASKED, false)

    fun markAsked(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(ASKED, true).apply()

    /** PhotoPermissions被拒过的记号:点「Allow photo access」时据此判断系统是不是不再弹框(见 [PermissionDenial])。 */
    internal val denial by lazy { PermissionDenial(PREFS, "photos_denied", *permissions()) }

    /** Recent加进媒体库的Photo,New的在前;读不到(没Permissions)为空。 */
    suspend fun query(context: Context, limit: Int = 120): List<PendingAttachment> = withContext(Dispatchers.IO) {
        val base = MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
        val args = Bundle().apply {
            putStringArray(ContentResolver.QUERY_ARG_SORT_COLUMNS, arrayOf(MediaStore.Images.Media.DATE_ADDED))
            putInt(ContentResolver.QUERY_ARG_SORT_DIRECTION, ContentResolver.QUERY_SORT_DIRECTION_DESCENDING)
            putInt(ContentResolver.QUERY_ARG_LIMIT, limit)
        }
        val projection = arrayOf(MediaStore.Images.Media._ID, MediaStore.Images.Media.DISPLAY_NAME, MediaStore.Images.Media.SIZE)
        runCatching {
            context.contentResolver.query(base, projection, args, null)?.use { c ->
                buildList {
                    while (c.moveToNext()) {
                        val uri = ContentUris.withAppendedId(base, c.getLong(0)).toString()
                        add(PendingAttachment(uri, c.getString(1) ?: "photo.jpg", if (c.isNull(2)) 0L else c.getLong(2), photo = true))
                    }
                }
            }
        }.getOrNull().orEmpty()
    }
}

/** Attachments里的一张图:还没Send的(ContentAddress)or已Send的(Conversation workspaces里的路径)。 */
sealed interface AttachImage {
    data class Picked(val uri: String) : AttachImage
    data class Sent(val conversationId: String, val path: String) : AttachImage
}

/** 按要的边长(像素)读一张缩Small的图;读不到为 null。界面TestUse成假的。 */
fun interface AttachImages {
    suspend fun load(image: AttachImage, px: Int): ImageBitmap?

    /** 已经解过的直接给(列表来回滑时不闪占位);None为 null。 */
    fun cached(image: AttachImage, px: Int): ImageBitmap? = null
}

/** 给了就用它读Attachments的图(Test);没给时读PhoneUp的。 */
val LocalAttachImages = staticCompositionLocalOf<AttachImages?> { null }

/** PhoneUp的Attachments图:缩Small着解(不解整张),在Background线程,解过的按字节数记着。 */
private class StoredAttachImages(private val context: Context) : AttachImages {
    override fun cached(image: AttachImage, px: Int): ImageBitmap? = cache.get("$image@$px")

    override suspend fun load(image: AttachImage, px: Int): ImageBitmap? = withContext(Dispatchers.IO) {
        val key = "$image@$px"
        cache.get(key)?.let { return@withContext it }
        val bmp = runCatching {
            when (image) {
                is AttachImage.Picked -> context.contentResolver.loadThumbnail(Uri.parse(image.uri), Size(px, px), null).asImageBitmap()
                is AttachImage.Sent -> sentBytes(image)?.let { decodeSmall(it, px) }
            }
        }.getOrNull()
        bmp?.also { cache.put(key, it) }
    }

    private fun sentBytes(image: AttachImage.Sent): ByteArray? {
        val rel = AttachFiles.relative(image.path) ?: return null
        val dirs = SandboxDirs(context)
        return dirs.gate.openRead(dirs.workspace(WorkspaceResolver.resolveFor(context, image.conversationId)), rel).use { f ->
            if (f.size > MAX_BYTES) null else f.read(0, f.size.toInt())
        }
    }

    companion object {
        /** 一张图超过这么Large就不解了(只Show占位)。 */
        const val MAX_BYTES = 40L shl 20
        val cache = object : LruCache<String, ImageBitmap>(24 shl 20) {
            override fun sizeOf(key: String, value: ImageBitmap) = value.width * value.height * 4
        }
    }
}

/** 解成短边不Small于 [px] 的缩Small图(按 2 的倍数缩),Photo的方向按 EXIF 摆正。 */
private fun decodeSmall(bytes: ByteArray, px: Int): ImageBitmap =
    ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(bytes))) { d, info, _ ->
        val short = minOf(info.size.width, info.size.height)
        var sample = 1
        while (short / (sample * 2) >= px) sample *= 2
        d.setTargetSampleSize(sample)
    }.asImageBitmap()

/** 读一张Attachments图(在Background);还没读到", "读不到时为 null。 */
@Composable
fun rememberAttachImage(image: AttachImage, px: Int): ImageBitmap? {
    val context = LocalContext.current
    val given = LocalAttachImages.current
    val images = remember(given, context) { given ?: StoredAttachImages(context.applicationContext) }
    val bmp by produceState(images.cached(image, px), image, px) {
        value = images.cached(image, px)
        if (value == null) value = runCatching { images.load(image, px) }.getOrNull()
    }
    return bmp
}
