package com.wangzan101.vexia_zovex.core.remote

import com.wangzan101.vexia_zovex.core.device.DeviceAccess
import com.wangzan101.vexia_zovex.core.device.toJson
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** 主屏准备是独立的Confirm性流程。Tools不接收Credentials,Credentials只能在PhoneSettings。沿用 MCP 的认证门口。 */
internal class DeviceTools(private val device: DeviceAccess) {
    private val schema = buildJsonObject {
        put("type", "object"); put("properties", JsonObject(emptyMap()))
        put("required", buildJsonArray {}); put("additionalProperties", false)
    }
    val tools = listOf(
        RemoteTool(STATE, "Read phone screen/lock state and whether local remote-unlock permission is enabled. No credentials are returned.", schema, true),
        RemoteTool(WAKE, "Wake the main phone screen. Requires the phone's remote wake/unlock setting. Does not unlock it.", schema, false),
        RemoteTool(UNLOCK, "Wake and unlock the phone using only permission and credentials configured locally on the phone. " +
            "Call before vexia_zovex_run_task, or when a task is paused because the phone is locked. A failed credential attempt blocks further attempts until reconfigured on the phone. " +
            "Cannot approve payments or bypass authentication.", schema, false),
    )

    suspend fun call(name: String, args: JsonObject): JsonObject {
        if (args.isNotEmpty()) throw RemoteToolError("Device tools accept no arguments; configure credentials on the phone.")
        val r = when (name) {
            STATE -> device.state()
            WAKE -> device.wake()
            UNLOCK -> device.unlock()
            else -> throw RemoteToolError("Unknown tool: $name")
        }
        return r.toJson()
    }

    companion object {
        const val STATE = "vexia_zovex_device_state"
        const val WAKE = "vexia_zovex_wake_device"
        const val UNLOCK = "vexia_zovex_unlock_device"
    }
}
