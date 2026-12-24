package com.wangzan101.vexia_zovex.core.miniapp

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/** Package里的 meta.json：[format] 是PackageFormatVersions，[lib] 是组件库Versions，[note] 是变更Speak明，[withData] 表示带了 data.db。 */
@Serializable
data class PackageMeta(val format: Int = 1, val vexia_zovexVersion: String, val lib: Int, val note: String, val withData: Boolean)

/** 一个Package的AllContent；[files] 是 ui/", "scripts/ Down的Files和 icon.png（相对路径 → 字节），[data] 是 data.db。 */
data class PackageContent(val manifest: MiniAppManifest, val files: Map<String, ByteArray>, val meta: PackageMeta, val data: ByteArray?)

/**
 * 装一个Package的结果（Import页", "Computer经 MCP Import同一条路）：[outcome] 是Save器的结果；成了且Package里With data时，[dataRows] 是拷进去的行数，
 * [dataError] 是Data没能用的原因（这时Mini apps照样装OK，只是空的；英文细节只进日志）。
 */
data class InstallResult(val outcome: SaveOutcome, val dataRows: Int? = null, val dataError: DataProblem? = null)

/** Package为什么收不了：界面按它给出当地Language的Speak法。 */
enum class PackageProblem {
    /** 不是合格的Package（zip 坏了", "条目不对", "清单or meta 读不了等）。 */
    Invalid,

    /** Package本身or解开后超过 5 MB。 */
    TooLarge,

    /** Package的Format比这一版 Vexia Zovex 认得的New。 */
    NewerFormat,

    /** 这个Address不让从这里Open（Apply层用）。 */
    NotAllowed,

    /** 没拿到Package（Apply层用）。 */
    Empty,
}

/** 读PackageError；[problem] 给界面，Messages是只进日志的英文细节。 */
class PackageException(message: String, val problem: PackageProblem = PackageProblem.Invalid) : Exception(message)

/**
 * Share用的 .vexia_zovexapp Package（设计稿 §12）：一个 zip，里面 app.json", "meta.json", "ui/…", "scripts/…", "icon.png，With data时还有 data.db。
 * 读Package面对的是别人给的Files：路径逐条检查", "按实际解压的字节数和Files数设Up限，任何一处不对整个Error，不给部分Content。
 */
object MiniAppPackage {
    const val MAX_BYTES = 5L * 1024 * 1024
    const val MAX_FILES = 200
    const val FORMAT = 1

    private const val APP_JSON = "app.json"
    private const val META_JSON = "meta.json"
    private const val ICON = "icon.png"
    private const val DATA_DB = "data.db"
    private val DIRS = listOf("ui/", "scripts/")
    private val TOP_FILES = setOf(APP_JSON, META_JSON, ICON, DATA_DB)

    /** meta.json 先看FormatVersions再按CurrentFormat解析；不认识的键不报错，交给FormatVersions把关。 */
    private val META_CODEC = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    /**
     * 打Package。条目顺序固定（app.json", "meta.json", "icon.png", "ui/ 和 scripts/ 按路径排序", "data.db Last），
     * Time一律写成同一个Value，所以同样的Content打出同样的字节。绑定项要先用 [stripBindings] 清掉，这里原样写出。
     */
    fun export(content: PackageContent): ByteArray {
        content.files.keys.forEach { p -> fileIssue(p)?.let { throw IllegalArgumentException("bad file path \"$p\": $it") } }
        require(content.meta.withData == (content.data != null)) { "meta.withData must match whether data is given" }
        val entries = buildList {
            add(APP_JSON to MiniAppJson.encodeToString(MiniAppManifest.serializer(), content.manifest).toByteArray())
            add(META_JSON to META_CODEC.encodeToString(PackageMeta.serializer(), content.meta).toByteArray())
            content.files[ICON]?.let { add(ICON to it) }
            content.files.filterKeys { it != ICON }.toSortedMap().forEach { (p, b) -> add(p to b) }
            content.data?.let { add(DATA_DB to it) }
        }
        // 按当地Time zoneUse算的固Scheduled刻，写成 DOS Time后在任何Time zone都是 2000-01-01 00:00，Don’t sendExtensionsTime戳
        val fixedTime = LocalDateTime.of(2000, 1, 1, 0, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            entries.forEach { (name, bytes) ->
                zip.putNextEntry(ZipEntry(name).apply { time = fixedTime })
                zip.write(bytes)
                zip.closeEntry()
            }
        }
        return out.toByteArray()
    }

    /** 读一个别人给的Package。任何检查不过都BackError（MessagesSpeak明哪里不对），不Back读到一半的Content。 */
    fun read(bytes: ByteArray): Result<PackageContent> = try {
        Result.success(readChecked(bytes))
    } catch (e: PackageException) {
        Result.failure(e)
    } catch (e: Exception) {
        // zip 结构坏了（ZipException", "EOF", "Name不是合法 UTF-8 等）
        Result.failure(PackageException("not a valid package: ${e.message ?: e.javaClass.simpleName}"))
    }

    /** 清掉和本机有关的绑定项：每个NotificationsData source的 apps。别的都不动。 */
    fun stripBindings(m: MiniAppManifest): MiniAppManifest = m.copy(
        feeds = m.feeds.map { f ->
            val n = f.on.notification ?: return@map f
            f.copy(on = f.on.copy(notification = n.copy(apps = emptyList())))
        },
    )

    /**
     * 把 [db] Export成一份可以放进Package里的库 [target]（不能已存在）：先 checkpoint 再 VACUUM INTO，
     * 然后用 [opener] Open副本，删掉 _vexia_zovex_log", "每张User表的 _source Change成 import", "_vexia_zovex_meta 去掉日志批次相关的Records，
     * LastEdit一遍，让删掉的Content不留在空闲页里。原库不动。
     */
    fun exportData(db: SqlDb, target: File, opener: SqlOpener) {
        db.checkpoint()
        db.vacuumInto(target)
        opener.open(target, false).use { copy ->
            copy.tx {
                copy.exec("DROP TABLE IF EXISTS _vexia_zovex_log")
                userTables(copy).forEach { t ->
                    val hasSource = copy.query("PRAGMA table_info(${SchemaSql.quote(t)})").rows.any { it[1] == "_source" }
                    if (hasSource) copy.exec("UPDATE ${SchemaSql.quote(t)} SET _source = 'import'")
                }
                copy.exec(
                    "DELETE FROM _vexia_zovex_meta WHERE key LIKE 'undone:%' OR key = 'batch_high' OR key LIKE ?",
                    listOf(BatchNumbers.TABLE_DROP_PREFIX + "%"),
                )
            }
            copy.exec("VACUUM")
            copy.checkpoint()
        }
    }

    /** User表：除了 _vexia_zovex_ 开头的内部表和 sqlite_ 开头的系统表以外的All表。 */
    private fun userTables(db: SqlDb): List<String> = db.query(
        "SELECT name FROM sqlite_master WHERE type = 'table' AND name NOT LIKE '\\_vexia_zovex\\_%' ESCAPE '\\' " +
            "AND name NOT LIKE 'sqlite\\_%' ESCAPE '\\' ORDER BY name",
    ).rows.map { it.single() as String }

    private fun readChecked(bytes: ByteArray): PackageContent {
        if (bytes.size > MAX_BYTES) fail("package is larger than 5 MB", PackageProblem.TooLarge)
        val entries = LinkedHashMap<String, ByteArray>()
        val dirs = HashSet<String>()
        var total = 0L
        var count = 0
        ZipInputStream(bytes.inputStream()).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                val name = entry.name
                // Directory也算条目：不然几万个空Directory条目也能塞进 5 MB
                if (++count > MAX_FILES) fail("package has more than $MAX_FILES entries")
                if (name in entries || name in dirs) fail("duplicate entry \"$name\" ")
                if (entry.isDirectory) {
                    dirIssue(name)?.let { fail("bad entry \"$name\": $it") }
                    // Directory条目不该有Content。不读就Skipped的话，Down一次 nextEntry 会把它的Data整个解压掉且不计数（Directory形式的 zip 炸弹）；
                    // 只试读一个字节，有就直接Error
                    if (zip.read() >= 0) fail("directory entry \"$name\" has data")
                    dirs += name
                    continue
                }
                entryIssue(name)?.let { fail("bad entry \"$name\": $it") }
                val data = readLimited(zip, MAX_BYTES - total)
                total += data.size
                entries[name] = data
            }
        }
        val appJson = entries.remove(APP_JSON) ?: fail("missing app.json")
        val metaJson = entries.remove(META_JSON) ?: fail("missing meta.json")
        val manifest = parseManifest(appJson.toString(Charsets.UTF_8))
            .getOrElse { fail("app.json is not a valid manifest: ${it.message}") }
        val meta = parseMeta(metaJson)
        val data = entries.remove(DATA_DB)
        if (meta.withData && data == null) fail("meta.json says withData but data.db is missing")
        if (!meta.withData && data != null) fail("data.db is present but meta.json says withData is false")
        return PackageContent(manifest, entries, meta, data)
    }

    private fun parseMeta(bytes: ByteArray): PackageMeta {
        val obj = runCatching { META_CODEC.parseToJsonElement(bytes.toString(Charsets.UTF_8)).jsonObject }
            .getOrElse { fail("meta.json is not a JSON object") }
        val format = obj["format"]?.let { e -> runCatching { e.jsonPrimitive.int }.getOrElse { fail("meta.json format is not a number") } } ?: FORMAT
        if (format < 1) fail("meta.json format $format is not valid")
        if (format > FORMAT) {
            fail("package format $format is newer than this version of Vexia Zovex supports ($FORMAT); update Vexia Zovex to import it", PackageProblem.NewerFormat)
        }
        return runCatching { META_CODEC.decodeFromJsonElement(PackageMeta.serializer(), obj) }
            .getOrElse { fail("meta.json is invalid: ${it.message}") }
    }

    /**
     * 从Current条目读出All字节，最多 [budget] 个；超了就Error。按实际解压出来的字节计，不信条目头里写的LargeSmall。
     */
    private fun readLimited(input: InputStream, budget: Long): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        var read = 0L
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            read += n
            if (read > budget) fail("package unpacks to more than 5 MB", PackageProblem.TooLarge)
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }

    /** Package里一个Files条目的路径哪里不对；null 表示可以。 */
    private fun entryIssue(name: String): String? = when {
        name in TOP_FILES -> null
        else -> fileIssue(name)
    }

    /** ui/", "scripts/ Down的Files和 icon.png 的路径规则：沿用VersionsDirectory的规则 [MiniAppStore.pathIssue]，再限定顶层Location。 */
    private fun fileIssue(path: String): String? {
        if (path == ICON) return null
        MiniAppStore.pathIssue(path)?.let { return it }
        return if (DIRS.any { path.startsWith(it) }) null else "only app.json, meta.json, icon.png, data.db, ui/ and scripts/ are allowed"
    }

    /** Directory条目只能是 ui/", "scripts/ or它们Down面合规的子Directory。 */
    private fun dirIssue(name: String): String? {
        val path = name.removeSuffix("/")
        if ("$path/" in DIRS) return null
        MiniAppStore.pathIssue(path)?.let { return it }
        return if (DIRS.any { path.startsWith(it) }) null else "only ui/ and scripts/ directories are allowed"
    }

    private fun fail(message: String, problem: PackageProblem = PackageProblem.Invalid): Nothing = throw PackageException(message, problem)
}
