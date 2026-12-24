package com.wangzan101.vexia_zovex.core.device.adb

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

/** Up次连Up的Wireless debuggingPort(App 私有存储)。 */
interface PortCache {
    fun load(): Int?
    fun save(port: Int)
}

/**
 * 一次找ConnectionPort各Source给出了几个候选(不含Port本身,Diagnostics用)。
 * [scanned] 为真时扫过本机:[scanOpen] 个Port开着,其Medium [scanAdb] 个像 adbd;[manual] 是这次带着User填的Port。
 */
data class ConnectCandidates(
    val property: Int,
    val mdns: Int,
    val cache: Int,
    val connected: Boolean,
    val scanned: Boolean = false,
    val scanOpen: Int = 0,
    val scanAdb: Int = 0,
    val manual: Boolean = false,
)

/**
 * 找本机Wireless debugging的ConnectionPort并连Up。按顺序试,哪个连Up就停:Up次连Up的Port", "系统属性(读得到才用)", "mDNS 查到的每一个", "
 * 扫本机Port([scan],前面都不行时才扫)", "User在Steer页填的Port([manual])。
 * 只靠 mDNS 不行:adbd 只在Turn on Wireless debugging时登记一次Server,mDNS 守护进程重启后登记就没了,有的网络还拦着组播;
 * mDNS 也可能同时查到已经失效的旧Port,所以查到几个试几个。缓存的Port失效时被拒得很Fast,所以排第一。
 * User填了Port就不再扫(之前就是扫不到才让填的),直接试它。
 * TLS Up被拒(UNAUTHORIZED", "TLS_FAILED)不一定是钥匙不对:有的系统让另一个Server先接住同一Port的第一次 TLS 握手,
 * 对谁的证书都拒,紧接着再连才落到 adbd。所以同一Port隔 [tlsRetryDelayMs] Try again,还不行就接着试其余候选;
 * 只有试遍都连不Up", "且有Port这样拒了我们,才报 UNAUTHORIZED(要Pair again)。有Port拒了我们也照样扫本机Port(Skipped已试过的):
 * 缓存", "属性", "mDNS 给的可能是旧Port,Up面还有Server回话却不认Current钥匙,而 adbd 已经Use到别的PortUp了。
 * 扫描有TimeUp限,扫不到别的才报 UNAUTHORIZED。
 */
class AdbConnectPort(
    private val property: () -> Int?,
    private val finder: AdbServiceFinder,
    private val cache: PortCache,
    private val mdnsTimeoutMs: Long = 3_000,
    /** 每次ConnectionUntil(连UporError)报一次各Source的候选个数。 */
    private val report: (ConnectCandidates) -> Unit = {},
    private val scan: LocalPortScan? = null,
    /** User这次填的Port;没填为 null。 */
    private val manual: () -> Int? = { null },
    /** From", "Until扫本机Port时各报一次(界面Show「正在本机查找…」)。 */
    private val scanning: (Boolean) -> Unit = {},
    private val localHost: String = LOCALHOST,
    private val tlsRetryDelayMs: Long = 300,
) {
    /** 用 [open] 依次试候选,Back第一个连Up的结果;一个都连不Up时抛有Port拒了我们的 UNAUTHORIZED,否则抛Last一个错。 */
    suspend fun <T> connect(open: (host: String, port: Int) -> T): T {
        val tried = HashSet<AdbEndpoint>()
        val triedPorts = HashSet<Int>()
        var last: AdbConnectionException? = null
        var rejected: AdbConnectionException? = null
        val manualPort = manual()?.takeIf { it in 1..65535 }
        var scanResult: ScanResult? = null
        fun local(vararg ports: Int?) = ports.filterNotNull().map { AdbEndpoint(localHost, it) }
        val sources: List<suspend () -> List<AdbEndpoint>> = listOf(
            { local(cache.load()) },
            { local(property()) },
            { finder.findPorts(AdbServiceTypes.CONNECT, mdnsTimeoutMs).map { AdbEndpoint(localHost, it) } },
            {
                if (scan == null || manualPort != null) emptyList() else {
                    scanning(true)
                    try {
                        scan.scan(triedPorts).also { scanResult = it }.endpoints
                    } finally {
                        scanning(false)
                    }
                }
            },
            { local(manualPort) },
        )
        val counts = IntArray(sources.size)
        var connected = false
        try {
            for ((i, source) in sources.withIndex()) {
                // 读不到的Source(属性被拦", "mDNS 起不来)当作None,不算Error
                val endpoints = try {
                    source()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    emptyList()
                }
                counts[i] = endpoints.size
                for (ep in endpoints) {
                    if (ep.port !in 1..65535 || !tried.add(ep)) continue
                    triedPorts += ep.port
                    var retried = false
                    while (true) {
                        try {
                            return open(ep.host, ep.port).also { cache.save(ep.port); connected = true }
                        } catch (e: AdbConnectionException) {
                            // AddressStrategyError不是这个Port暂时Unavailable:不能UsePortResume,更不能稍后AutomaticRetry。
                            if (e.reason == AdbConnectionException.Reason.NOT_LOCAL) throw e
                            val tls = e.reason == AdbConnectionException.Reason.UNAUTHORIZED ||
                                e.reason == AdbConnectionException.Reason.TLS_FAILED
                            if (tls && !retried) {
                                retried = true
                                delay(tlsRetryDelayMs)
                                continue
                            }
                            if (e.reason == AdbConnectionException.Reason.UNAUTHORIZED) rejected = e
                            last = e
                            break
                        }
                    }
                }
            }
            throw rejected ?: last ?: AdbConnectionException(AdbConnectionException.Reason.CONNECT_FAILED, "no wireless debugging port found")
        } finally {
            val s = scanResult
            report(
                ConnectCandidates(
                    property = counts[1], mdns = counts[2], cache = counts[0], connected = connected,
                    scanned = s != null, scanOpen = s?.open ?: 0, scanAdb = s?.adb ?: 0, manual = manualPort != null,
                ),
            )
        }
    }

    companion object {
        const val LOCALHOST = "127.0.0.1"
        /** `adb tcpip` Open的本机Port(USB 启动命令里用的就是它)。 */
        const val TCPIP_PORT = 5555
    }
}
