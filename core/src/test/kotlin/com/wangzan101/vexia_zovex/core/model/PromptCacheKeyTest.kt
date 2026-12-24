package com.wangzan101.vexia_zovex.core.model

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Before
import org.junit.Test

/**
 * Chat Completions 和 Responses 都把Conversations的会话号发作 `prompt_cache_key`:同一段Conversations每一步", "每个Model都是同一个键,
 * Use一段Conversations就不同;Server端点名不认这个字段时去掉Resend,这个Model之后都Don’t send。
 */
class PromptCacheKeyTest {
    private lateinit var server: MockWebServer

    @Before fun setUp() { server = MockWebServer().also { it.start() } }
    @After fun tearDown() { server.shutdown() }

    private val caps = Capabilities(true, false, 128000, false)
    private val user = listOf(Message(Role.User, listOf(Part.Text("hi")), Author.User))
    private fun base() = server.url("/v1").toString().trimEnd('/')
    private fun sent(): JsonObject = Json.parseToJsonElement(server.takeRequest().body.readUtf8()).jsonObject
    private fun key(body: JsonObject) = body["prompt_cache_key"]?.jsonPrimitive?.content
    private fun chatOk() = MockResponse().setHeader("Content-Type", "application/json")
        .setBody(" ""{"choices":[{"message":{"content":"a"}}]}" "")
    private fun responsesOk() = MockResponse().setHeader("Content-Type", "text/event-stream")
        .setBody(" ""data: {"type":"response.completed","response":{"status":"completed"}}" "" + "\n\n")
    private fun rejected(status: Int) = MockResponse().setResponseCode(status)
        .setBody(" ""{"error":{"message":"Unrecognized request argument: prompt_cache_key","param":"prompt_cache_key"}}" "")

    private fun chat(session: ModelSession?) =
        OpenAiCompatModel(base(), "sk", "m", caps, OkHttpClient(), promptCacheKey = session?.id)
    private fun responses(session: ModelSession?) =
        ResponsesModel(base(), BearerToken.fixed("k"), "gpt-x", caps, OkHttpClient(), promptCacheKey = session?.id)

    @Test fun sameConversationSharesOneKeyAcrossStepsAndModels() = runTest {
        val a = ModelSession.of("conv-a")
        // Main model走 Responses", "View image/轻量走 Chat Completions,各自重New出来(同一段Conversations里每一步都按Conversations id 取会话号)
        repeat(2) {
            server.enqueue(responsesOk()); responses(ModelSession.of("conv-a")).complete("s", user, emptyList())
            server.enqueue(chatOk()); chat(ModelSession.of("conv-a")).complete("s", user, emptyList())
        }
        val keys = List(4) { key(sent()) }
        assertEquals(List(4) { a.id }, keys)

        server.enqueue(chatOk()); chat(ModelSession.of("conv-b")).complete("s", user, emptyList())
        assertNotEquals(a.id, key(sent()))

        server.enqueue(chatOk()); chat(null).complete("s", user, emptyList())
        assertFalse(sent().containsKey("prompt_cache_key"))
    }

    @Test fun rejectedKeyIsDroppedAndNotSentAgain() = runTest {
        val session = ModelSession.of("conv-a")
        for (status in listOf(400, 422)) {
            val m = chat(session)
            server.enqueue(rejected(status)); server.enqueue(chatOk()); server.enqueue(chatOk())
            m.complete("s", user, emptyList())
            m.complete("s", user, emptyList())
            assertEquals(session.id, key(sent()))
            assertFalse(sent().containsKey("prompt_cache_key"))
            assertFalse(sent().containsKey("prompt_cache_key"))
        }

        val r = responses(session)
        server.enqueue(rejected(400)); server.enqueue(responsesOk()); server.enqueue(responsesOk())
        r.complete("s", user, emptyList())
        r.complete("s", user, emptyList())
        assertEquals(session.id, key(sent()))
        assertFalse(sent().containsKey("prompt_cache_key"))
        assertFalse(sent().containsKey("prompt_cache_key"))
    }
}
