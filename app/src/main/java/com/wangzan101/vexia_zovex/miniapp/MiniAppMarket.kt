package com.wangzan101.vexia_zovex.miniapp

import android.content.Context
import com.wangzan101.vexia_zovex.core.miniapp.MiniAppPackage
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/** Directory里的一个Mini apps：[bytes] 和 [sha256] 是Package的LargeSmall和摘要，DownloadDown来对不Up就不收。 */
@Serializable
data class MarketApp(val name: String, val title: String, val description: String, val bytes: Long, val sha256: String)

@Serializable
private data class MarketIndex(val version: Int, val apps: List<MarketApp>)

/**
 * Mini app directory（设计稿 §12.3），照Skills市场：一个公开 GitHub 仓库 main 分支Down的 `miniapps/index.json` 和
 * `miniapps/<name>.vexia_zovexapp`。仓库名", "条目名都按白名单核对，拼不出别的Address；不跟重定向；
 * Package先按登记的LargeSmall限量读，再核对LargeSmall和 SHA-256，对不Up就抛 [IllegalArgumentException]。
 * DownloadDown来的Package只交给Import页给人看，Directory从不直接装。都是阻塞Calls，在 IO 线程Up调。
 */
class MiniAppMarket(private val http: OkHttpClient = client, private val base: HttpUrl = RAW) {
    companion object {
        /** Package的Up限和读Package时一样。 */
        const val MAX_PACKAGE_BYTES = MiniAppPackage.MAX_BYTES
        private const val MAX_INDEX_BYTES = 128L * 1024
        private const val MAX_APPS = 100
        private val RAW = "https://raw.githubusercontent.com/".toHttpUrl()
        private val client = OkHttpClient.Builder().followRedirects(false).followSslRedirects(false)
            .callTimeout(15, TimeUnit.SECONDS).build()
        private val repoPattern = Regex("[A-Za-z0-9][A-Za-z0-9-]{0,38}/[A-Za-z0-9_][A-Za-z0-9_.-]{0,99}")
        private val namePattern = Regex("[a-z0-9]+(-[a-z0-9]+)*")
        private val hash = Regex("[0-9a-f]{64}")
        private val json = Json { ignoreUnknownKeys = true }

        /** `owner/repository`；`.`", "`..` 这样的仓库名也不收。 */
        fun validRepo(value: String) = repoPattern.matches(value) && value.substringAfter('/').trim('.').isNotEmpty()

        fun validName(value: String) = value.length <= 64 && namePattern.matches(value)

        private const val PREFS = "miniapp_market"
        private const val KEY_REPO = "repo"

        /** Settings里填的Directory仓库，Default空（None官方Directory）。 */
        fun repo(context: Context): String =
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_REPO, " ").orEmpty()

        fun setRepo(context: Context, repo: String) {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY_REPO, repo.trim()).apply()
        }
    }

    /** 读Directory索引；Format", "条数", "Name", "LargeSmall", "摘要哪一处不对都抛 [IllegalArgumentException]。 */
    fun list(repo: String): List<MarketApp> {
        require(validRepo(repo)) { "bad repository" }
        val bytes = fetch(repo, "miniapps/index.json", MAX_INDEX_BYTES)
        val doc = json.decodeFromString<MarketIndex>(bytes.decodeToString(throwOnInvalidSequence = true))
        require(doc.version == 1 && doc.apps.size <= MAX_APPS && doc.apps.distinctBy { it.name }.size == doc.apps.size) { "bad index" }
        require(doc.apps.all { a ->
            validName(a.name) && a.title.isNotBlank() && a.title.length <= 80 && a.description.length <= 300 &&
                a.bytes in 1..MAX_PACKAGE_BYTES && hash.matches(a.sha256)
        }) { "bad index entry" }
        return doc.apps
    }

    /** Download [app] 的Package：最多读登记的LargeSmall，LargeSmall和摘要都要对Up。 */
    fun download(repo: String, app: MarketApp): ByteArray {
        require(validRepo(repo)) { "bad repository" }
        require(validName(app.name) && app.bytes in 1..MAX_PACKAGE_BYTES && hash.matches(app.sha256)) { "bad entry" }
        val bytes = fetch(repo, "miniapps/${app.name}.vexia_zovexapp", app.bytes)
        require(bytes.size.toLong() == app.bytes) { "size does not match the directory" }
        require(sha256(bytes) == app.sha256) { "checksum does not match the directory" }
        return bytes
    }

    /** 读 [path]，超过 [limit] 字节抛 [IllegalArgumentException]。 */
    private fun fetch(repo: String, path: String, limit: Long): ByteArray {
        val (owner, name) = repo.split('/')
        val url = base.newBuilder().addPathSegment(owner).addPathSegment(name).addPathSegment("main")
            .addPathSegments(path).build()
        val request = Request.Builder().url(url).build()
        return http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
            val source = response.body?.source() ?: throw IOException("Empty response")
            require(!source.request(limit + 1)) { "larger than $limit bytes" }
            source.readByteArray()
        }
    }

    private fun sha256(bytes: ByteArray) =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString(" ") { "%02x".format(it) }
}
