package com.wangzan101.vexia_zovex.settings

import com.wangzan101.vexia_zovex.core.device.access.AppAccessPolicy
import com.wangzan101.vexia_zovex.core.device.access.AppAccessState
import com.wangzan101.vexia_zovex.core.workspace.AtomicFiles
import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.*

/** App access:禁用了哪些 App", "哪些被禁用的 App AllowYou主动Share屏幕;NoneRecords的Package名DefaultAllow。 */
class AppAccessStore(private val file: File) : AppAccessPolicy {
    private val mutable = MutableStateFlow(load())
    val state = mutable.asStateFlow()
    @Volatile var sensitiveUi: Boolean = false
        private set
    private var sensitiveCount = 0

    override fun current(): AppAccessState = mutable.value

    @Synchronized fun protectUi(): AutoCloseable {
        sensitiveCount++
        sensitiveUi = true
        var closed = false
        return AutoCloseable { synchronized(this) {
            if (!closed) { closed = true; sensitiveCount--; sensitiveUi = sensitiveCount > 0 }
        } }
    }

    @Synchronized fun setBlocked(pkg: String, blocked: Boolean) = update {
        it.copy(blocked = if (blocked) it.blocked + pkg else it.blocked - pkg, shareAllowed = it.shareAllowed - pkg)
    }

    @Synchronized fun setShareAllowed(pkg: String, allowed: Boolean) = update {
        it.copy(shareAllowed = if (allowed) it.shareAllowed + pkg else it.shareAllowed - pkg)
    }

    @Synchronized fun reset() = persist(AppAccessState(revision = current().revision + 1))

    private fun update(change: (AppAccessState) -> AppAccessState) {
        check(current().available) { "Application access settings must be reset before editing." }
        persist(change(current()).copy(revision = current().revision + 1))
    }

    private fun persist(next: AppAccessState) {
        file.parentFile?.mkdirs()
        val json = buildJsonObject {
            put("version", 1)
            put("blocked", JsonArray(next.blocked.sorted().map(::JsonPrimitive)))
            put("shareAllowed", JsonArray(next.shareAllowed.sorted().map(::JsonPrimitive)))
        }
        AtomicFiles.write(file, json.toString(), durable = false)
        mutable.value = next
    }

    private fun load(): AppAccessState {
        if (!file.exists()) return AppAccessState()
        return runCatching {
            val o = Json.parseToJsonElement(file.readText()).jsonObject
            require(o["version"]?.jsonPrimitive?.int == 1)
            fun strings(key: String) = o.getValue(key).jsonArray.map { it.jsonPrimitive.content }.toSet()
            // 旧Versions还存了 AI 分类(classifications),NowNone,读时Ignore", "Down次Save时丢掉
            AppAccessState(strings("blocked"), strings("shareAllowed"))
        }.getOrElse { AppAccessState(available = false) }
    }
}
