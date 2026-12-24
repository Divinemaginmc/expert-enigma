package com.wangzan101.vexia_zovex.core.remote

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.*
import org.junit.Test
import java.net.ServerSocket

class RelayGatewayTest {
    @Test fun productionRequiresHttpsOriginWithoutCredentialsOrQuery() {
        assertEquals("https://relay.example/", RelayGateway.parse("https://relay.example").toString())
        for (bad in listOf("http://relay.example", "http://127.0.0.1", "https://user:pass@relay.example", "https://relay.example/path", "https://relay.example?key=secret", "https://relay.example/#fragment")) {
            try { RelayGateway.parse(bad); fail("unsafe address accepted") } catch (_: IllegalArgumentException) { }
        }
    }

    @Test fun pairingSendsOnlyCodeAndChecksReturnedEndpoint() = runBlocking {
        MockWebServer().use { server ->
            server.start()
            server.enqueue(MockResponse().setBody(" ""{"deviceToken":"${"d".repeat(43)}","mcpUrl":"${server.url("/mcp")}"}" ""))
            val result = RelayGateway(server.url("/"), RelayGateway.http()).pair("one-time-code")
            val sent = Json.parseToJsonElement(server.takeRequest().body.readUtf8()).jsonObject
            assertEquals("one-time-code", sent.getValue("code").jsonPrimitive.content)
            assertEquals(setOf("code"), sent.keys)
            assertFalse(result.toString().contains(result.deviceToken))
        }
    }

    @Test fun redirectsNeverReceivePairingSecrets() = runBlocking {
        MockWebServer().use { server -> MockWebServer().use { other ->
            server.start(); other.start()
            server.enqueue(MockResponse().setResponseCode(307).setHeader("Location", other.url("/pair")))
            try { RelayGateway(server.url("/"), RelayGateway.http()).pair("one-time-code"); fail() }
            catch (_: RelayGateway.Failure) { }
            assertEquals(0, other.requestCount)
        } }
    }

    @Test fun revokedGatewayCanBeForgottenWithoutClearingAnotherDevice() = runBlocking {
        MockWebServer().use { server ->
            server.start(); server.enqueue(MockResponse().setResponseCode(401))
            RelayGateway(server.url("/"), RelayGateway.http()).unpair("old-device-token")
            assertEquals("DELETE", server.takeRequest().method)
        }
    }

    /** Pairing code被网关Refuse(401/403)与连不Web关", "网关Back别的错,Error的性质不同。 */
    private suspend fun pairFailure(setup: (MockWebServer) -> Unit): RelayGateway.Failure {
        var failure: RelayGateway.Failure? = null
        MockWebServer().use { server ->
            server.start(); setup(server)
            try { RelayGateway(server.url("/"), RelayGateway.http()).pair("one-time-code") }
            catch (e: RelayGateway.Failure) { failure = e }
        }
        return requireNotNull(failure) { "pairing unexpectedly succeeded" }
    }

    @Test fun rejectedPairingCodeIsToldApartFromOtherFailures() = runBlocking {
        // 网关明确RefusePairing code:填错", "过期or已用过。
        for (code in listOf(401, 403)) assertTrue("HTTP $code",
            pairFailure { it.enqueue(MockResponse().setResponseCode(code).setBody(" ""{"error":"invalid_pairing_code"}" "")) }.unauthorized)
        // 别的都算通用Error:网关Paired过别的Phone", "BackContent不对。
        assertFalse(pairFailure { it.enqueue(MockResponse().setResponseCode(409).setBody(" ""{"error":"pairing_unavailable"}" "")) }.unauthorized)
        assertFalse(pairFailure { it.enqueue(MockResponse().setResponseCode(200).setBody(" ""{"deviceToken":"short","mcpUrl":"https://elsewhere.example/mcp"}" "")) }.unauthorized)
        // 根本连不Web关。
        val port = ServerSocket(0).use { it.localPort }
        var unreachable: RelayGateway.Failure? = null
        try { RelayGateway("http://127.0.0.1:$port/".toHttpUrl(), RelayGateway.http()).pair("one-time-code") }
        catch (e: RelayGateway.Failure) { unreachable = e }
        assertNotNull(unreachable)
        assertFalse(unreachable!!.unauthorized)
    }

    /**
     * 网关对Pairing的限流(同一客户端一分钟内超过 5 次)和Pairing code填错都是 403,只差 body 里的错误码;
     * Medium间Device拦Down来的 403 连网关的Format都不是。只有网关明SpeakPairing codeNone效才算Pairing code被拒。
     */
    @Test fun onlyTheGatewaysInvalidCodeCountsAsARejectedPairingCode() = runBlocking {
        assertFalse("rate limited", pairFailure { it.enqueue(MockResponse().setResponseCode(403).setBody(" ""{"error":"access_denied"}" "")) }.unauthorized)
        assertFalse("blocked by a proxy", pairFailure { it.enqueue(MockResponse().setResponseCode(403).setBody("<html><body>403 Forbidden</body></html>")) }.unauthorized)
        assertFalse("empty body", pairFailure { it.enqueue(MockResponse().setResponseCode(403)) }.unauthorized)
        assertFalse("another gateway error", pairFailure { it.enqueue(MockResponse().setResponseCode(403).setBody(" ""{"error":"invalid_device_token"}" "")) }.unauthorized)
        assertTrue("wrong code", pairFailure { it.enqueue(MockResponse().setResponseCode(403).setBody(" ""{"error":"invalid_pairing_code"}" "")) }.unauthorized)
    }

    /**
     * 网关限流(同一客户端一分钟内超过 5 次)时该做的是等一分钟,不是查Address", "网络和Pairing code,所以单独算一种。
     * 只有网关明Speak的 access_denied 算限流:Pairing code被拒", "Medium间Device拦Down来的 403", "别的网关错误", "别的Status码都不算。
     */
    @Test fun onlyTheGatewaysAccessDeniedCountsAsRateLimitedPairing() = runBlocking {
        assertTrue("rate limited", pairFailure { it.enqueue(MockResponse().setResponseCode(403).setBody(" ""{"error":"access_denied"}" "")) }.rateLimited)
        assertFalse("wrong code", pairFailure { it.enqueue(MockResponse().setResponseCode(403).setBody(" ""{"error":"invalid_pairing_code"}" "")) }.rateLimited)
        assertFalse("blocked by a proxy", pairFailure { it.enqueue(MockResponse().setResponseCode(403).setBody("<html><body>403 Forbidden</body></html>")) }.rateLimited)
        assertFalse("empty body", pairFailure { it.enqueue(MockResponse().setResponseCode(403)) }.rateLimited)
        assertFalse("another gateway error", pairFailure { it.enqueue(MockResponse().setResponseCode(403).setBody(" ""{"error":"invalid_device_token"}" "")) }.rateLimited)
        assertFalse("another status", pairFailure { it.enqueue(MockResponse().setResponseCode(409).setBody(" ""{"error":"access_denied"}" "")) }.rateLimited)
    }
}
