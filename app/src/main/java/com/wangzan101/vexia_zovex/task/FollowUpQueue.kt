package com.wangzan101.vexia_zovex.task

import com.wangzan101.vexia_zovex.core.run.Attendance
import com.wangzan101.vexia_zovex.core.run.ChannelPeer
import com.wangzan101.vexia_zovex.core.run.RunOrigin
import com.wangzan101.vexia_zovex.core.run.RunProvenance
import com.wangzan101.vexia_zovex.core.workspace.AtomicFiles
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import java.io.File

/** Queue项的来历:User明确选了「Queue」,orSteer没赶UpCurrent任务收尾", "只能排到Down一件。 */
enum class QueuedSource { Explicit, Fallback }

/**
 * 这个Conversations里等着Down一件From的话:User选了Queue的,or没来得及交给Current任务的Steer。
 * [claimed] 只在内存里:Server已经取走", "正在登记运行;进程此时被杀,重启后它仍是Pending(宁可重跑,不能丢)。
 */
data class QueuedFollowUp(
    val id: String,
    val conversationId: String,
    val text: String,
    val createdAt: Long = 0L,
    val source: QueuedSource = QueuedSource.Explicit,
    val claimed: Boolean = false,
    /** Queue不能Change变任务身份；Restore后仍按原渠道执行", "Reply并Apply对应的解锁Strategy。 */
    val provenance: RunProvenance = RunProvenance(),
    val channelPeer: ChannelPeer? = null,
    val channelMessageId: String? = null,
)

/** Queue项的落盘方式,Test里Use成内存实现。 */
interface FollowUpQueueStore {
    fun load(): List<QueuedFollowUp>
    fun save(items: List<QueuedFollowUp>)
}

/** 只存在内存里的队列,Test和 `FollowUpQueue` 的Default依赖用。 */
class MemoryFollowUpQueueStore(initial: List<QueuedFollowUp> = emptyList()) : FollowUpQueueStore {
    private var items = initial.toList()
    @Synchronized override fun load(): List<QueuedFollowUp> = items
    @Synchronized override fun save(items: List<QueuedFollowUp>) { this.items = items.toList() }
}

/**
 * App 私有Directory里的Queue账本:每次增删先写临时Files", "落盘", "再原子替Use。
 * 读不出来时把原Files挪到 `.corrupt-Time戳` 留着,当作空队列,不覆盖User可能还Think看的Files。
 * `claimed` 不落盘:进程在取走之后", "运行登记之前被杀,重启后这条仍是Pending。
 */
class FileFollowUpQueueStore(private val file: File) : FollowUpQueueStore {
    @Synchronized override fun load(): List<QueuedFollowUp> {
        if (!file.isFile) return emptyList()
        return runCatching {
            Json.parseToJsonElement(file.readText()).jsonArray.mapNotNull { element ->
                val o = element as? JsonObject ?: return@mapNotNull null
                val id = o["id"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
                val conversationId = o["conversationId"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
                val text = o["text"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
                QueuedFollowUp(
                    id = id,
                    conversationId = conversationId,
                    text = text,
                    createdAt = o["createdAt"]?.jsonPrimitive?.longOrNull ?: 0L,
                    source = QueuedSource.entries.firstOrNull { it.name == o["source"]?.jsonPrimitive?.contentOrNull }
                        ?: QueuedSource.Explicit,
                    provenance = provenance(o),
                    channelPeer = channelPeer(o),
                    channelMessageId = o["channelMessageId"]?.jsonPrimitive?.contentOrNull,
                )
            }.distinctBy { it.id }
        }.getOrElse {
            // 坏Files留着,别让Down一次写入把它盖掉;同一毫秒重复时加个序号
            runCatching { AtomicFiles.quarantine(file, AtomicFiles.Quarantine.RenameCorrupt) }
            emptyList()
        }
    }

    @Synchronized override fun save(items: List<QueuedFollowUp>) {
        file.parentFile?.mkdirs()
        val json = JsonArray(items.map { q ->
            buildJsonObject {
                put("id", q.id)
                put("conversationId", q.conversationId)
                put("text", q.text)
                put("createdAt", q.createdAt)
                put("source", q.source.name)
                put("provenance", buildJsonObject {
                    put("origin", q.provenance.origin.name)
                    put("attendance", q.provenance.attendance.name)
                })
                q.channelPeer?.let { peer -> put("channelPeer", buildJsonObject {
                    put("channelId", peer.channelId)
                    put("peerId", peer.peerId)
                    put("threadId", peer.threadId)
                    peer.group?.let { put("group", it) }
                    peer.replyReference?.let { put("replyReference", it) }
                }) }
                put("channelMessageId", q.channelMessageId)
            }
        }).toString()
        if (!AtomicFiles.write(file, json, durable = true, move = AtomicFiles.Move.Rename)) {
            AtomicFiles.tempFor(file).delete()
            error("follow-up queue rename failed")
        }
    }

    private fun provenance(o: JsonObject): RunProvenance {
        val value = o["provenance"] as? JsonObject ?: return RunProvenance()
        return RunProvenance(
            origin = RunOrigin.entries.firstOrNull { it.name == value["origin"]?.jsonPrimitive?.contentOrNull }
                ?: RunOrigin.Ui,
            attendance = Attendance.entries.firstOrNull { it.name == value["attendance"]?.jsonPrimitive?.contentOrNull }
                ?: Attendance.Present,
        )
    }

    private fun channelPeer(o: JsonObject): ChannelPeer? {
        val peer = o["channelPeer"] as? JsonObject ?: return null
        return runCatching {
            ChannelPeer(
                peer.getValue("channelId").jsonPrimitive.content,
                peer.getValue("peerId").jsonPrimitive.content,
                peer.getValue("threadId").jsonPrimitive.content,
                peer["group"]?.jsonPrimitive?.contentOrNull,
                peer["replyReference"]?.jsonPrimitive?.contentOrNull,
            )
        }.getOrNull()
    }
}

/**
 * 同ConversationsDown一件任务的持久 FIFO:User明确Queue的和Steer fallback 都在这里。
 * Server按Conversations一次只取一件([claimNext]);取走后登记运行,真正From执行时再 [remove]。
 * `changes` 是界面看到的唯一Source(Package括已 claim", "还没 remove 的项,界面按 `claimed` Hide)。
 */
class FollowUpQueue(private val store: FollowUpQueueStore = MemoryFollowUpQueueStore()) {
    private val _changes = MutableStateFlow(store.load())
    val changes: StateFlow<List<QueuedFollowUp>> = _changes.asStateFlow()

    /** 按 id 幂等:同一句又入队一次时Use成未 claim 的NewVersions(Send与收尾赛跑用)。 */
    @Synchronized
    fun add(item: QueuedFollowUp): Boolean {
        val current = _changes.value
        val next = if (current.any { it.id == item.id }) {
            current.map { if (it.id == item.id) item.copy(claimed = false) else it }
        } else current + item.copy(claimed = false)
        return publish(next)
    }

    /** UserCancel:已经 claim(正在From)的不能Cancel。 */
    @Synchronized
    fun cancel(id: String): QueuedFollowUp? {
        val item = _changes.value.firstOrNull { it.id == id && !it.claimed } ?: return null
        return if (publish(_changes.value.filterNot { it.id == id })) item else null
    }

    /**
     * 取Down一件:只给所在Conversations空闲", "且还没 claim 的项;给了 [onlyConversation] 时只看那个Conversations。
     * 不给Conversations时每个Conversations至多取一件(按队列先后)。claim 不落盘:登记前死亡会Retry,登记后由Run records里的 followUpId 去重。
     */
    @Synchronized
    fun claimNext(isFree: (String) -> Boolean, onlyConversation: String? = null,
        alreadyStarted: (QueuedFollowUp) -> Boolean = { false }): List<QueuedFollowUp> {
        val picked = mutableListOf<QueuedFollowUp>()
        val conversations = mutableSetOf<String>()
        for (item in _changes.value) {
            if (item.claimed || alreadyStarted(item)) continue
            if (onlyConversation != null && item.conversationId != onlyConversation) continue
            if (!conversations.add(item.conversationId)) continue
            if (!isFree(item.conversationId)) { conversations.remove(item.conversationId); continue }
            picked += item
            if (onlyConversation != null) break
        }
        if (picked.isEmpty()) return emptyList()
        val ids = picked.map { it.id }.toSet()
        _changes.value = _changes.value.map { if (it.id in ids) it.copy(claimed = true) else it }
        return picked
    }

    /** 运行From执行", "已登记运行需要Restore去重,or容量Queue被Cancel:把这一项从账本里拿掉并落盘。 */
    @Synchronized
    fun remove(id: String): Boolean {
        val current = _changes.value
        if (current.none { it.id == id }) return false
        return publish(current.filterNot { it.id == id })
    }

    /** UserPause了 Vexia Zovex:整个队列Clear并落盘,Restore后不会自己跑起来。Back拿掉的项。 */
    @Synchronized
    fun clear(): List<QueuedFollowUp> {
        val current = _changes.value
        if (current.isEmpty() || !publish(emptyList())) return emptyList()
        return current
    }

    @Synchronized
    fun dropConversation(conversationId: String) {
        val current = _changes.value
        if (current.none { it.conversationId == conversationId }) return
        publish(current.filterNot { it.conversationId == conversationId })
    }

    /** 这个Conversations还没被取走的Queue项,按先后。 */
    @Synchronized
    fun pendingFor(conversationId: String): List<QueuedFollowUp> =
        _changes.value.filter { it.conversationId == conversationId && !it.claimed }

    @Synchronized
    fun containsId(id: String): Boolean = _changes.value.any { it.id == id }

    @Synchronized
    fun contains(conversationId: String): Boolean =
        _changes.value.any { it.conversationId == conversationId && !it.claimed }

    /** 先落盘再发布内存Status；写盘Error时Calls方不得把这一项Report为已持久Queue。 */
    private fun publish(items: List<QueuedFollowUp>): Boolean {
        val next = items.toList()
        return runCatching {
            store.save(next)
            _changes.value = next
        }.isSuccess
    }
}
