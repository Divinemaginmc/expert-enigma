package com.wangzan101.vexia_zovex.core.remote

import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.security.MessageDigest

/**
 * Computer connection的门口:每个请求先过这里,过了才交给协议层。顺序固定:
 * Browser来的(带 Origin)一律 403;同一Address认证Error太多次先 429;Access token不对 401。路由和错误序列化交给入口适配器。
 * 令牌按常量Time比较;Error次数按请求的Source([HttpRequest.source])记,[clock] 可Use,Test里拨Time。
 * 冷却期间正确令牌也不放行:放行就等于告诉猜的人「这回猜对了」,冷却就挡不住猜令牌。
 * 经网关转发的请求按网关看到的Calls方分开记,一个匿名Calls方猜错只冷却它自己。
 * [token] 从哪里来的Connection都认;[loopbackToken](Via USB 的Computer connection用的那个)只认本机回环来的Connection。
 * [oauth] 给了时,它Send的Access token也认(Web版 AI 经网关连进来),归属和 [token] 一样;401 带Up去哪Grant的Notes。
 * [grants] 给了时,CopySetup instructions", "Configuring时发给每个 AI 的令牌也认,归属和 [token] 一样,请求Up带着是哪个 AI 的。
 */
class RemoteAccess(
    private val token: () -> String?,
    private val clock: () -> Long = System::currentTimeMillis,
    private val maxFailures: Int = 5,
    private val windowMs: Long = 60_000,
    private val lockMs: Long = 60_000,
    private val loopbackToken: () -> String? = { null },
    private val oauth: RemoteOAuth? = null,
    /** 门后并列的 MCP 入口:Refuse它路径Up的请求时按它的Format回错误。 */
    private val protocol: ProtocolEndpoint? = null,
    /** 发给每个 AI 的令牌:对Up了是哪个 AI 的编号,对不Up为 null。 */
    private val grants: ((String) -> String?)? = null,
) {
    sealed interface Verdict {
        data class Pass(val owner: String, val client: RemoteOAuth.ClientRef? = null, val grant: String? = null) : Verdict
        data class Reject(val status: Int, val message: String, val headers: Map<String, String> = emptyMap()) : Verdict
    }

    private class Failures(var count: Int, var since: Long, var lockedUntil: Long)
    private val failures = HashMap<String, Failures>()

    fun check(req: HttpRequest): Verdict {
        // Browser的请求总带 Origin;ComputerUp的 MCP 客户端Don’t send。Web不该能碰到这个Port(防 DNS 重绑定)
        if (req.header("origin") != null) return Verdict.Reject(403, "Browser requests are not allowed")
        val who = req.source
        val now = clock()
        synchronized(failures) {
            val f = failures[who]
            if (f != null && f.lockedUntil > now) {
                val wait = ((f.lockedUntil - now + 999) / 1000).coerceAtLeast(1)
                return Verdict.Reject(429, "Too many failed attempts", mapOf("Retry-After" to wait.toString()))
            }
        }
        val given = presented(req)
        val loopback = if (req.remote.isLoopbackAddress) loopbackToken() else null
        // 两个都比,不因对Up了第一个就少比一次。
        val networkMatch = given != null && matches(given, token())
        val usbMatch = given != null && matches(given, loopback)
        val grant = if (given != null && !networkMatch && !usbMatch) grants?.invoke(given) else null
        val client = if (given != null && !networkMatch && !usbMatch && grant == null) oauth?.clientFor(given) else null
        val oauthMatch = client != null
        if (given == null || !(networkMatch || usbMatch || grant != null || oauthMatch)) {
            fail(who, now)
            return Verdict.Reject(401, "Missing or wrong access token", mapOf("WWW-Authenticate" to (oauth?.challenge() ?: "Bearer")))
        }
        synchronized(failures) { failures.remove(who) }

        // 归属认令牌位,不认令牌Value:Use令牌后旧任务仍归这个令牌位([RemoteOwnership])。
        return Verdict.Pass(if (networkMatch || oauthMatch || grant != null) RemoteOwnership.NETWORK else RemoteOwnership.USB, client, grant)
    }

    /** 本地监Listen与Remote转发共用鉴权和协议错误;只有Pass后才进入任务层。 */
    fun handle(req: HttpRequest, next: (HttpRequest) -> HttpResponse): HttpResponse = when (val verdict = check(req)) {
        is Verdict.Reject -> if (protocol != null && req.path == protocol.path)
            protocol.rejected(verdict.status, verdict.message, verdict.headers)
        else RemoteTaskApi.error(verdict.status, "access_denied", verdict.message, verdict.headers)
        is Verdict.Pass -> next(req.ownedBy(verdict.owner, verdict.client, verdict.grant))
    }

    private fun presented(req: HttpRequest) = req.header("authorization")?.let { h ->
        if (h.length > 7 && h.substring(0, 7).equals("Bearer ", ignoreCase = true)) h.substring(7).trim() else null
    }

    private fun matches(given: String, expected: String?) = !expected.isNullOrEmpty() && same(given, expected)

    private fun fail(who: String, now: Long) = synchronized(failures) {
        val f = failures.getOrPut(who) { Failures(0, now, 0) }
        if (now - f.since > windowMs) { f.count = 0; f.since = now }
        f.count++
        if (f.count >= maxFailures) { f.lockedUntil = now + lockMs; f.count = 0; f.since = now }
        // Address多了只留Recent的,不让表None限长
        if (failures.size > 256) failures.entries.minByOrNull { it.value.since }?.let { failures.remove(it.key) }
    }

    companion object {
        /** 常量Time比较:先各自摘要成等长,再逐字节比,耗时不随前面对Up了几个字符变。 */
        fun same(a: String, b: String): Boolean {
            val d = MessageDigest.getInstance("SHA-256")
            val x = d.digest(a.toByteArray(Charsets.UTF_8))
            val y = d.digest(b.toByteArray(Charsets.UTF_8))
            return MessageDigest.isEqual(x, y)
        }

        /**
         * 收不收这个Address的Connection:本机回环", "局域网私有段(10/8", "172.16/12", "192.168/16)", "
         * 私有组网常用的运营商级 NAT 段(100.64/10)", "IPv4 链路本地,以及 IPv6 的唯一本地(fc00::/7)和链路本地(fe80::/10)。
         * 公网Address(比如走移动Data时)一律不收。
         */
        fun privateAddress(a: InetAddress): Boolean {
            val v4 = when (a) {
                is Inet4Address -> a.address
                is Inet6Address -> a.address.let { b ->
                    // IPv4 映射成 IPv6 的写法(::ffff:a.b.c.d)按 IPv4 看
                    if ((0 until 10).all { b[it] == 0.toByte() } && b[10] == 0xff.toByte() && b[11] == 0xff.toByte()) b.copyOfRange(12, 16) else null
                }
                else -> null
            }
            if (v4 != null) {
                val o0 = v4[0].toInt() and 0xff
                val o1 = v4[1].toInt() and 0xff
                return o0 == 127 || o0 == 10 || (o0 == 172 && o1 in 16..31) || (o0 == 192 && o1 == 168) ||
                    (o0 == 100 && o1 in 64..127) || (o0 == 169 && o1 == 254)
            }
            if (a.isLoopbackAddress) return true
            val b0 = a.address[0].toInt() and 0xff
            val b1 = a.address[1].toInt() and 0xff
            return (b0 and 0xfe) == 0xfc || (b0 == 0xfe && (b1 and 0xc0) == 0x80)
        }
    }
}
