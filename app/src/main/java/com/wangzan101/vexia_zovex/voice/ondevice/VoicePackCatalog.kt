package com.wangzan101.vexia_zovex.voice.ondevice

import android.content.Context
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Voice packs里的一个Files。[url] 是这个Files的Up游绝对Address(如License证原文),None时Up游Address是Package的 [VoicePackEntry.upstream] 加Files名。 */
@Serializable
data class VoicePackFile(
    val name: String,
    val role: String,
    val size: Long,
    val sha256: String,
    val url: String? = null,
    /** Byte offset of the model's per-token output bias (float32, little endian), when [CtcScript] may limit its letters. */
    val vocabBias: Long? = null,
)

@Serializable
data class VoicePackLicense(val name: String, val file: String, val attribution: String)

/** 一个可Download的离线Speech inputVoice packs。[backend] + [family] 决定由哪个Speech input引擎加载它。 */
@Serializable
data class VoicePackEntry(
    val id: String,
    val version: Int,
    val backend: String,
    val family: String,
    val displayName: String,
    val languages: List<String>,
    val recommendedFor: List<String>,
    val files: List<VoicePackFile>,
    val license: VoicePackLicense,
    val upstream: String,
) {
    /** 所有Files加起来的字节数(Download量", "占用空间)。 */
    val totalBytes: Long get() = files.sumOf { it.size }
}

/**
 * 随 APK 自带的Voice packs清单(`assets/voice-models/catalog.json`)。只留DownCurrentVersions认得的引擎和Model族,
 * New版清单里多出来的Package和字段都不影响解析。
 */
class VoicePackCatalog(val release: String, val packs: List<VoicePackEntry>) {

    fun entry(id: String): VoicePackEntry? = packs.firstOrNull { it.id == id }

    /** 发布页Up的Address:Release 里的Files按「Package id--Files名」平铺存放。Download优先走这里。 */
    fun releaseUrl(entry: VoicePackEntry, file: VoicePackFile): String = release + entry.id + "--" + file.name

    /** Up游原始Address:Files自带绝对Address时用它,否则是Package的Up游Directory加Files名。Release 取不到时退回这里。 */
    fun upstreamUrl(entry: VoicePackEntry, file: VoicePackFile): String = file.url ?: (entry.upstream + file.name)

    @Serializable
    private data class Manifest(val schema: Int, val release: String, val packs: List<VoicePackEntry>)

    companion object {
        const val SCHEMA = 1
        const val ASSET = "voice-models/catalog.json"

        private val json = Json { ignoreUnknownKeys = true }

        /**
         * 解析清单;[supported] 判断某个引擎/Model族Current能不能跑,不能跑的Package不列出来。
         * Package id or某个Files名不是安全的单段Name([isSafeName])时,这个Package也不列出来:id 和Files名会直接拼成
         * 安装Directory和Download", "Import写入的路径;只藏这一个Package,别的Package照常能用。
         * 清单随 APK 一起发,结构Versions对不Up是打PackageError,直接抛 [IllegalStateException]。
         */
        fun parse(json: String, supported: (backend: String, family: String) -> Boolean): VoicePackCatalog {
            val m = this.json.decodeFromString<Manifest>(json)
            check(m.schema == SCHEMA) { "voice-pack catalog schema ${m.schema}, expected $SCHEMA" }
            return VoicePackCatalog(m.release, m.packs.filter { p ->
                supported(p.backend, p.family) && isSafeName(p.id) && p.files.all { isSafeName(it.name) }
            })
        }

        /** 能直接当一段路径用的Name:非空", "不是 `.` or `..`", "不含 `/` 和 `\`。 */
        fun isSafeName(name: String): Boolean =
            name.isNotEmpty() && name != "." && name != ".." && '/' !in name && '\\' !in name

        fun load(context: Context, supported: (backend: String, family: String) -> Boolean): VoicePackCatalog =
            parse(context.assets.open(ASSET).bufferedReader().use { it.readText() }, supported)
    }
}
