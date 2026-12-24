package com.wangzan101.vexia_zovex.task

import com.wangzan101.vexia_zovex.core.agent.TaskState
import com.wangzan101.vexia_zovex.core.cap.telegram.TelegramAccount
import com.wangzan101.vexia_zovex.core.cap.telegram.TelegramApi
import com.wangzan101.vexia_zovex.core.run.ChannelPeer
import com.wangzan101.vexia_zovex.core.run.Delivery
import com.wangzan101.vexia_zovex.core.run.DeliveryState
import com.wangzan101.vexia_zovex.core.run.Outbox
import com.wangzan101.vexia_zovex.core.run.RunDeliveryIds
import com.wangzan101.vexia_zovex.i18n.EnglishTexts
import com.wangzan101.vexia_zovex.settings.KeyCipher
import com.wangzan101.vexia_zovex.telegram.TelegramChannel
import com.wangzan101.vexia_zovex.telegram.TelegramStore
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.util.concurrent.TimeUnit

/** Queued被Cancel的渠道任务欠渠道的那一条([queuedCancelDelivery])。 */
class QueuedCancelNoticeTest {
    @get:Rule val texts = EnglishTexts()
    @get:Rule val tmp = TemporaryFolder()

    private lateinit var server: MockWebServer
    private lateinit var channel: TelegramChannel
    private lateinit var peer: ChannelPeer

    private val testAccount = TelegramAccount(
        botToken = "123456:ABCdefGHIjklMNOpqrsTUVwxyz",
        botId = 123456L,
        botUsername = "vexia_zovex_test_bot",
        botName = "Vexia Zovex",
        ownerUserId = 777L,
        ownerChatId = 777L,
        ownerUsername = "owner",
        ownerDisplayName = "Owner",
    )

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        val store = TelegramStore(tmp.newFolder("tg"), object : KeyCipher {
            override fun encrypt(plain: ByteArray): ByteArray = plain
            override fun decrypt(cipher: ByteArray): ByteArray = cipher
        })
        store.saveAccount(testAccount)
        store.setEnabled(true)
        peer = store.messagePeer(testAccount)!!
        channel = TelegramChannel(store, TelegramApi(OkHttpClient(), baseUrl = server.url("/").toString().trimEnd('/')), log = {})
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    /** 取Down一条请求;等的那条没发时过一会儿就当Error,不一直挂着。 */
    private fun request(what: String): RecordedRequest =
        checkNotNull(server.takeRequest(10, TimeUnit.SECONDS)) { "no $what request reached Telegram" }

    private fun RecordedRequest.messageId() = Json.parseToJsonElement(body.readUtf8()).jsonObject["message_id"]!!.jsonPrimitive.long

    @Test
    fun `a task cancelled while queued owes the channel a stopped result carrying its run key`() {
        val owed = queuedCancelDelivery(ChannelPeer("telegram", "owner", "c1"), "run-7", "c1")

        // Speak法与开跑后被Stop的一样;编号带任务号,和登记确认解析出的是同一个任务
        assertEquals(TaskService.resultDelivery("result:run-7", "c1", TaskState.Cancelled, null), owed)
        assertEquals("Task stopped", owed.title)
        assertEquals("You stopped this task", owed.text)
        assertEquals(RunDeliveryIds.runKey(Delivery.Notice(RunDeliveryIds.accepted("run-7"), "c1", " ")), RunDeliveryIds.runKey(owed))
    }

    @Test
    fun `the stopped result deletes that task's own placeholder and leaves the earlier task's alone`() = runBlocking {
        fun sent(id: Int) = MockResponse().setBody(" ""{"ok":true,"result":{"message_id":$id,"chat":{"id":777,"type":"private"}}}" "")
        fun deleted() = MockResponse().setBody(" ""{"ok":true,"result":true}" "")
        val outbox = Outbox()
        val thinking = "Vexia Zovex Thinking…"

        // 同一Conversations里两件任务先后登记(Queue的那件同样有登记确认),各有一条占位
        server.enqueue(sent(101)); server.enqueue(sent(102))
        outbox.deliver(channel, peer, Delivery.Notice(RunDeliveryIds.accepted("run-1"), peer.threadId, thinking))
        outbox.deliver(channel, peer, Delivery.Notice(RunDeliveryIds.accepted("run-2"), peer.threadId, thinking))
        request("first accepted"); request("second accepted")

        // 排在后面的那件开跑前被Cancel:New发一条「Stopped」,再删它自己的占位(102),不是先登记的 101
        server.enqueue(sent(103)); server.enqueue(deleted())
        assertEquals(DeliveryState.Delivered, outbox.deliver(channel, peer, queuedCancelDelivery(peer, "run-2", peer.threadId)).state)
        val result = request("stopped result")
        assertTrue(result.path!!, result.path!!.endsWith("/sendMessage"))
        assertEquals("You stopped this task", Json.parseToJsonElement(result.body.readUtf8()).jsonObject["text"]!!.jsonPrimitive.content)
        val delete = request("placeholder delete")
        assertTrue(delete.path!!, delete.path!!.endsWith("/deleteMessage"))
        assertEquals(102L, delete.messageId())

        // 第一件的占位还在:它的结果到了才删
        server.enqueue(sent(104)); server.enqueue(deleted())
        outbox.deliver(channel, peer, Delivery.Result(RunDeliveryIds.result("run-1"), peer.threadId, "Done"))
        request("first task's result")
        assertEquals(101L, request("first task's placeholder delete").messageId())
    }
}
