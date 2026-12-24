package com.wangzan101.vexia_zovex.about

import android.net.Network
import com.wangzan101.vexia_zovex.download.DownloadFile
import com.wangzan101.vexia_zovex.download.VerifiedDownload
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import okhttp3.Call
import okhttp3.ConnectionPool
import okhttp3.Dns
import okhttp3.OkHttpClient
import java.io.File
import java.io.IOException
import java.net.InetAddress
import java.net.Proxy
import java.net.ProxySelector
import java.net.SocketAddress
import java.net.URI
import javax.net.SocketFactory

/**
 * Apply内UpdateDownload,用于绑定 Wi-Fi 的AutomaticDownload以及UseApply代理的手动Download。
 * 是 [VerifiedDownload] Up固定一个任务 key 的薄Package装:先写到 `<目标>.part`,Down完整了再Rename chat成目标Files,
 * 所以「目标Files在」就是DownOK了。进程里只有一份(同一Time只Next match,`start` 会CancelPrevious match);
 * 进程被杀后没Down完的算Error,UserRetry即可。Voice packs等别的Download用别的 key,和它互不Cancel。
 */
class ProxiedApkDownload(
    private val http: OkHttpClient,
    scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
) {
    private val downloads = VerifiedDownload(http, scope)
    @Volatile private var target: File? = null

    /**
     * 按 [sources] 的顺序Download,前一个Error就UseNext match;每个SourceDown完都先过 [verify](LargeSmall", "摘要),
     * 不Pass也当这个SourceError。AllError时进程里不留目标Files,Status回到 Failed,User可Retry。
     */
    @Synchronized
    fun start(
        sources: List<String>,
        file: File,
        wifi: Network? = null,
        verify: (File) -> Unit = {},
    ) {
        require(sources.isNotEmpty()) { "no download source" }
        cancel()
        target = file
        // Use Wi-Fi 自己的 DNS 和 socket，断开后Connection failed，不会切到移动DataDownload anyway。
        val client = wifi?.let { network ->
            wifiBoundClient(http, network.socketFactory, object : Dns {
                override fun lookup(hostname: String): List<InetAddress> = network.getAllByName(hostname).toList()
            })
        }
        // UpdatePackage总是重Down:原来的How-tos是覆盖or删掉同名Files,不像Voice packs那样Skipped已校验过的。
        file.delete()
        downloads.start(KEY, listOf(DownloadFile(file, sources, verify)), client)
    }

    /** [file] 这一份的Status:正在Down", "DownOK了,orError(没在Down", "也None完整的Files)。 */
    @Synchronized
    fun state(file: File): ApkDownloadState {
        val progress = downloads.progress(KEY).value
        return when {
            progress.phase == DownloadPhase.Downloading && target == file ->
                ApkDownloadState(DownloadPhase.Downloading, progress.doneBytes, progress.totalBytes)
            file.isFile -> ApkDownloadState(DownloadPhase.Ready, file.length(), file.length())
            else -> ApkDownloadState(DownloadPhase.Failed)
        }
    }

    @Synchronized
    fun cancel() {
        // 连带掐断Connection,不等读完这一块
        downloads.cancel(KEY)
        target?.let { File(it.path + PART).delete() }
    }

    companion object {
        private const val PART = ".part"
        private const val KEY = "app-update"

        /** 每次路由（Package括重定向）都按目标选代理，禁止绕过 Wi-Fi socket factory 的 SOCKS。 */
        internal fun wifiBoundClient(http: OkHttpClient, sockets: SocketFactory, dns: Dns): OkHttpClient {
            val delegate = http.proxySelector
            val selector = object : ProxySelector() {
                override fun select(uri: URI): List<Proxy> {
                    val proxies = http.proxy?.let { listOf(it) } ?: delegate.select(uri)
                    if (proxies.any { it.type() == Proxy.Type.SOCKS }) {
                        // IOException is retried by OkHttp during route selection, so fail without retrying.
                        throw IllegalStateException("SOCKS proxy cannot be bound to Wi-Fi")
                    }
                    return proxies
                }

                override fun connectFailed(uri: URI, address: SocketAddress, error: IOException) {
                    delegate.connectFailed(uri, address, error)
                }
            }
            return http.newBuilder().proxy(null).proxySelector(selector).socketFactory(sockets).dns(dns)
                .connectionPool(ConnectionPool()).build()
        }

        /** 把 [url] Down到 [file]:边Down边报进度(已Down", "总共,不知道总共为 -1);不是 2xx", "or没Down完整就抛错,不留目标Files。 */
        suspend fun fetch(http: OkHttpClient, url: String, file: File, onCall: (Call) -> Unit = {}, progress: (Long, Long) -> Unit) =
            VerifiedDownload.fetch(http, url, file, onCall, progress)
    }
}
