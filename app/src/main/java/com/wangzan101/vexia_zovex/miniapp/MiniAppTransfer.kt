package com.wangzan101.vexia_zovex.miniapp

import com.wangzan101.vexia_zovex.diag.VexiaZovexLog
import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import com.wangzan101.vexia_zovex.BuildConfig
import com.wangzan101.vexia_zovex.core.miniapp.AppOrigin
import com.wangzan101.vexia_zovex.core.miniapp.DataCheck
import com.wangzan101.vexia_zovex.core.miniapp.DataProblem
import com.wangzan101.vexia_zovex.core.miniapp.ImportedData
import com.wangzan101.vexia_zovex.core.miniapp.ImportedDataException
import com.wangzan101.vexia_zovex.core.miniapp.InstallResult
import com.wangzan101.vexia_zovex.core.miniapp.ManifestCheck
import com.wangzan101.vexia_zovex.core.miniapp.MiniAppManifest
import com.wangzan101.vexia_zovex.core.miniapp.MiniAppPackage
import com.wangzan101.vexia_zovex.core.miniapp.PackageContent
import com.wangzan101.vexia_zovex.core.miniapp.PackageException
import com.wangzan101.vexia_zovex.core.miniapp.PackageMeta
import com.wangzan101.vexia_zovex.core.miniapp.PackageProblem
import com.wangzan101.vexia_zovex.core.miniapp.SaveOutcome
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.time.ZoneId
import java.util.UUID
import java.util.zip.ZipInputStream

/**
 * Mini apps的Export与Import（设计稿 §12.1", "§12.2）。
 *
 * Export：清掉本机绑定（NotificationsData source绑的Apply），Don’t send id", "绑定的Conversations和建议；按读Package同样的Up限先核对再交出去。
 * Import：只认别的 App 给的 content:// Address，限量读进内存，用 [MiniAppPackage.read] 读（None ZipFile），
 * 给Import页看 [Preview]，User点了Add才 [install]：走Save器同一条路（清单检查", "Files在不在", "试跑），Source记成ImportorDirectory。
 * Package里带的 data.db 一概不信，见 [ImportedData]。
 */
object MiniAppTransfer {
    private const val TAG = "MiniAppTransfer"
    private const val IMPORT_DIR = "miniapp-import"
    private const val EXPORT_DIR = "miniapp-export"
    private const val KEEP_HANDOFFS = 3
    private val UNSAFE_NAME = Regex("[^\\p{L}\\p{N}._ -]")

    /** Package超出Up限（[bytes] 是压OKLargeSmall，[entries] 是条目数），没法交出去。 */
    class TooLarge(val bytes: Long, val entries: Int) : Exception("package of $bytes bytes, $entries entries is over the limit")

    // ---- Export ----

    /** Export with data前确认框里Speak的总行数。读库，Background调。 */
    fun dataRows(context: Context, appId: String): Int {
        return MiniApps.get(context).store.engine(appId, ZoneId.systemDefault()).counts().values.sum()
    }

    /**
     * 打Package [appId]，[withData] 时带UpData，写到Mini appsFiles的ShareDirectory，BackRead onlyAddress。
     * 超出Up限抛 [TooLarge]。读写盘，Background调。
     */
    fun export(context: Context, appId: String, withData: Boolean): Uri {
        val store = MiniApps.get(context).store
        val entry = store.entry(appId) ?: throw IOException("no mini app $appId")
        val m = MiniAppPackage.stripBindings(store.manifest(appId))
        val files = store.files(appId).keys.associateWith { p -> store.read(appId, p) ?: throw IOException("file $p vanished") }
        val note = store.versions(appId).lastOrNull { it.version == entry.version }?.note.orEmpty()
        val data = if (withData) exportData(context, appId) else null
        val content = PackageContent(m, files, PackageMeta(vexia_zovexVersion = BuildConfig.VERSION_NAME, lib = m.lib, note = note, withData = withData), data)
        val packed = MiniAppPackage.export(content)
        if (!fits(content, packed)) throw TooLarge(packed.size.toLong(), entries(content))
        // Last把关：别人拿到后用同一个读Package器读，这里读不过的就不交出去
        MiniAppPackage.read(packed).getOrElse { throw IOException("exported package does not read back: ${it.message}", it) }
        return MiniAppFilesProvider.write(context, fileName(m.name)) { it.writeBytes(packed) }
    }

    /** Data库Export成一份副本（[MiniAppPackage.exportData]）后读进内存，副本随即删掉。 */
    private fun exportData(context: Context, appId: String): ByteArray {
        val dir = File(context.cacheDir, EXPORT_DIR).resolve(UUID.randomUUID().toString()).apply { mkdirs() }
        try {
            val out = dir.resolve("data.db")
            MiniAppPackage.exportData(MiniApps.get(context).store.db(appId), out, AndroidSqlOpener)
            if (out.length() > MiniAppPackage.MAX_BYTES) throw TooLarge(out.length(), 0)
            return out.readBytes()
        } finally {
            dir.deleteRecursively()
        }
    }

    private fun entries(c: PackageContent) = c.files.size + 2 + (if (c.data != null) 1 else 0)

    /**
     * Package能不能被读Package器收Down：条目数（含 app.json", "meta.json", "data.db）不超过 [MiniAppPackage.MAX_FILES]，
     * 压OKLargeSmall和解开后的总字节数都不超过 [MiniAppPackage.MAX_BYTES]。
     */
    internal fun fits(content: PackageContent, packed: ByteArray): Boolean {
        if (packed.size > MiniAppPackage.MAX_BYTES || entries(content) > MiniAppPackage.MAX_FILES) return false
        var total = 0L
        ZipInputStream(packed.inputStream()).use { zip ->
            val buf = ByteArray(64 * 1024)
            while (zip.nextEntry != null) {
                while (true) {
                    val n = zip.read(buf)
                    if (n < 0) break
                    total += n
                    if (total > MiniAppPackage.MAX_BYTES) return false
                }
            }
        }
        return true
    }

    /** Share出去的Files名：Mini apps的Name只留字母", "数字和少数标点。 */
    private fun fileName(name: String): String =
        name.replace(UNSAFE_NAME, "_").trim('.', '_', ' ').take(60).ifEmpty { "mini-app" } + ".vexia_zovexapp"

    // ---- Import：拿到Package ----

    /**
     * 外面给的Address只收 content://，而且不能是 Vexia Zovex 自己的Content提供方（[ownPackage] or以它开头的Grant）：
     * 不然别的 App 能借Import页让 Vexia Zovex 读自己的Attachments", "Mini appsFiles（借刀）。
     */
    internal fun acceptsUri(scheme: String?, authority: String?, ownPackage: String): Boolean =
        scheme.equals(ContentResolver.SCHEME_CONTENT, ignoreCase = true) && !authority.isNullOrEmpty() &&
            authority != ownPackage && !authority.startsWith("$ownPackage.")

    /** 从别的 App 给的 [uri] 读Package：最多读Up限加一个字节，超了就Error。 */
    suspend fun read(context: Context, uri: Uri): Result<PackageContent> = readBytes(context, uri).mapCatching { b ->
        MiniAppPackage.read(b).getOrThrow()
    }

    /** 读 [uri] 的原始字节（Import页还要知道LargeSmall）。 */
    suspend fun readBytes(context: Context, uri: Uri): Result<ByteArray> = withContext(Dispatchers.IO) {
        runCatching {
            if (!acceptsUri(uri.scheme, uri.authority, context.packageName)) throw PackageException("uri ${uri.scheme}://${uri.authority} is not accepted", PackageProblem.NotAllowed)
            val input = context.contentResolver.openInputStream(uri) ?: throw IOException("cannot read the file")
            input.use(::readLimited)
        }
    }

    private fun readLimited(input: InputStream): ByteArray {
        val limit = MiniAppPackage.MAX_BYTES
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(64 * 1024)
        var total = 0L
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            total += n
            if (total > limit) throw PackageException("package is larger than 5 MB", PackageProblem.TooLarge)
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }

    // ---- Apply内交给Import页的Package（Conversations里的Attachments", "DirectoryDownload的） ----

    /** 交给Import页的一个Package。 */
    class Handed(val bytes: ByteArray, val origin: AppOrigin)

    private val handoffs = object : LinkedHashMap<String, Handed>(KEEP_HANDOFFS + 1, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Handed>?) = size > KEEP_HANDOFFS
    }

    /** 放Next matchPackage，BackImport页取它用的钥匙；只留Recent几个（页面关了没放掉的也不会越攒越多）。 */
    fun handoff(bytes: ByteArray, origin: AppOrigin): String = synchronized(handoffs) {
        UUID.randomUUID().toString().also { handoffs[it] = Handed(bytes, origin) }
    }

    /** 取 [key] 对应的Package；转屏", "回来再看都还在，直到 [release]。 */
    fun handed(key: String): Handed? = synchronized(handoffs) { handoffs[key] }

    fun release(key: String) {
        synchronized(handoffs) { handoffs.remove(key) }
    }

    // ---- Import：给人看 ----

    /**
     * Import页要Show的：Package的Content", "LargeSmall", "清单检查的问题（有问题就不能Add），以及带的Data能不能用（没With data为 null）。
     */
    class Preview(val content: PackageContent, val size: Long, val issues: List<String>, val data: DataCheck?)

    /** 读Package并核对，给Import页看。读写盘，Background调。 */
    suspend fun preview(context: Context, bytes: ByteArray): Result<Preview> = withContext(Dispatchers.IO) {
        previewOf(bytes) { d, m -> withDataFile(context, d) { ImportedData.check(it, m, AndroidSqlOpener) } }.onSuccess { p ->
            // 界面只Speak原因的Large类，英文细节留在日志里
            (p.data as? DataCheck.Unusable)?.let { VexiaZovexLog.w(TAG, "data not usable (${it.problem}): ${it.detail}") }
        }
    }

    /** [preview] 不碰安卓的部分：读Package", "再清一遍绑定（手做的Package可能带着）", "按清过的清单核对；带了Data才交 [checkData] 核对。 */
    internal fun previewOf(bytes: ByteArray, checkData: (ByteArray, MiniAppManifest) -> DataCheck): Result<Preview> =
        MiniAppPackage.read(bytes).map { c ->
            val m = MiniAppPackage.stripBindings(c.manifest)
            val issues = ManifestCheck.issues(m, c.files.keys)
            Preview(c.copy(manifest = m), bytes.size.toLong(), issues, c.data?.let { checkData(it, m) })
        }

    // ---- Import：装 ----

    /**
     * 装 [content]：清绑定 → 走Save器（清单检查", "Files在不在", "试跑）建一个Source为 [origin] 的NewMini apps →
     * 带了Data就按清单把行拷进去。Data不能Time taken不装Data", "照实Speak（结构没问题，Data和结构分得开；
     * 拷是一个事务，Error了库是空的，不会半截）。读写盘，Background调。
     */
    suspend fun install(context: Context, content: PackageContent, origin: AppOrigin): InstallResult = withContext(Dispatchers.IO) {
        val mini = MiniApps.get(context)
        installWith(content, origin, mini::install, onDataError = { id, e -> VexiaZovexLog.w(TAG, "data of $id not imported", e) }) { id, data ->
            withDataFile(context, data) { mini.store.importData(id, it) }
        }
    }

    /**
     * [install] 不碰安卓的部分：[save] 是Save器的Import（NewMini apps的Data source一律关着），[importData] 把Package里的库拷进建OKMini apps", "
     * Back行数。
     */
    internal suspend fun installWith(content: PackageContent, origin: AppOrigin,
        save: suspend (MiniAppManifest, Map<String, ByteArray>, AppOrigin, String) -> SaveOutcome,
        onDataError: (String, Exception) -> Unit = { _, _ -> },
        importData: (String, ByteArray) -> Int): InstallResult {
        require(origin != AppOrigin.Own) { "imported mini apps are never own" }
        val m = MiniAppPackage.stripBindings(content.manifest)
        val outcome = save(m, content.files, origin, content.meta.note.take(MAX_NOTE))
        val saved = outcome as? SaveOutcome.Saved ?: return InstallResult(outcome)
        val data = content.data ?: return InstallResult(outcome)
        return try {
            InstallResult(outcome, dataRows = importData(saved.entry.id, data))
        } catch (e: Exception) {
            onDataError(saved.entry.id, e)
            InstallResult(outcome, dataError = (e as? ImportedDataException)?.problem ?: DataProblem.CopyFailed)
        }
    }

    /** 把Package里的库写成 `cache/miniapp-import/<随机>/data.db` 交给 [block]，用完连同 WAL 等边Files一起删掉。 */
    private fun <T> withDataFile(context: Context, data: ByteArray, block: (File) -> T): T {
        val dir = File(context.cacheDir, IMPORT_DIR).resolve(UUID.randomUUID().toString()).apply { mkdirs() }
        try {
            val f = dir.resolve("data.db").apply { writeBytes(data) }
            return block(f)
        } finally {
            dir.deleteRecursively()
        }
    }

    private const val MAX_NOTE = 200
}
