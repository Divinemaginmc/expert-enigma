package com.wangzan101.vexia_zovex.settings

import com.wangzan101.vexia_zovex.core.workspace.AtomicFiles
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.File

/**
 * 询问 / 自主(New任务开工时取它),存成一个Small JSON Files;没存过", "读不懂都按自主(DefaultOpen)。
 * 先写临时Files再Rename chat,写一半断电不会留Down坏Files。
 */
class ApprovalStore(private val file: File) {
    private val _autonomous: MutableStateFlow<Boolean>

    init {
        val o = runCatching { Json.parseToJsonElement(file.readText()) as? JsonObject }.getOrNull()
        _autonomous = MutableStateFlow((o?.get("autonomous") as? JsonPrimitive)?.booleanOrNull ?: true)
    }

    /**
     * Autonomous mode(DefaultOpen):Pay", "打Phone", "UninstallorClear App 这些也不先问You,直接做完;关掉时这几样先问(见 docs/modes.md)。
     * Use它请走 [ApprovalControl.setAutonomous],正在跑的任务才会跟着Use。
     */
    val autonomous: StateFlow<Boolean> = _autonomous.asStateFlow()

    @Synchronized fun setAutonomous(on: Boolean) {
        _autonomous.value = on
        save()
    }

    @Synchronized private fun save() {
        file.parentFile?.mkdirs()
        AtomicFiles.write(file, buildJsonObject { put("autonomous", _autonomous.value) }.toString(), durable = false)
    }
}
