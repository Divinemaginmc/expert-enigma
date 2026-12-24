package com.wangzan101.vexia_zovex.core.cap.phone

import com.wangzan101.vexia_zovex.core.prompt.Prompts
import com.wangzan101.vexia_zovex.core.tool.ArgError
import com.wangzan101.vexia_zovex.core.tool.Args
import com.wangzan101.vexia_zovex.core.tool.FAILURE_MESSAGES
import com.wangzan101.vexia_zovex.core.tool.REF
import com.wangzan101.vexia_zovex.core.tool.Risk
import com.wangzan101.vexia_zovex.core.tool.SNAP
import com.wangzan101.vexia_zovex.core.tool.ToolContext
import com.wangzan101.vexia_zovex.core.tool.ToolDef
import com.wangzan101.vexia_zovex.core.tool.ToolExecution
import com.wangzan101.vexia_zovex.core.tool.Verb
import com.wangzan101.vexia_zovex.core.tool.argStr
import com.wangzan101.vexia_zovex.core.tool.str
import com.wangzan101.vexia_zovex.core.screen.uistate.ActionResult
import com.wangzan101.vexia_zovex.core.screen.uistate.WheelOutcome
import com.wangzan101.vexia_zovex.core.screen.uistate.action
import com.wangzan101.vexia_zovex.core.screen.uistate.screen
import com.wangzan101.vexia_zovex.core.screen.uistate.withPortRef
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * 把一个滚轮Choose器(Time", "Date", "地区……)转到一个Value:一次Calls在Port里转到位(能Input就Input,能None障碍滚就滚,
 * 不行就按一格多High拖),NoneModel一格一格看。转不到时照实报此刻Show的Value。
 */
internal object SetWheel : PhoneTool {
    override val verb = Verb.SetWheel
    override val batchable = true
    override val label = "Turn picker wheel"
    override val risk = Risk.Write
    override val showsScreenAfter = true
    override val reportsEffect = true
    override val logged = true
    override val def = ToolDef("phone_set_wheel", Prompts.tool("phone_set_wheel"), mapOf(
        "ref" to str("$REF The wheel itself, or the item it currently shows."),
        "snapshotId" to str(SNAP),
        "value" to str("The value the wheel should show, as written on it, e.g. 9, 40, 2026, PM, Beijing."),
    ), listOf("ref", "snapshotId", "value"))

    override suspend fun execute(a: Args, ctx: ToolContext): ToolExecution {
        val ref = a.ref() ?: throw ArgError("ref", "required")
        val value = a.str("value", max = 60)!!.trim()
        return ctx.withPortRef(ref) { r ->
            val o = ctx.screen.setWheel(r!!.first, r.second, value)
            if (o.error == "ref_expired" || o.error == "no_app_open") return@withPortRef ctx.action(ActionResult.Failed(o.error))
            result(o, value)
        }
    }

    private fun result(o: WheelOutcome, value: String): ToolExecution {
        val body = buildJsonObject {
            put("ok", o.reached)
            if (!o.reached) {
                val code = when (o.error) {
                    "not_a_wheel" -> "not_a_wheel"
                    "at_end" -> "wheel_at_end"
                    "unknown_value" -> "wheel_unreadable"
                    "not_moving" -> "wheel_not_moving"
                    else -> "wheel_not_reached"
                }
                put("error", code)
                put("message", listOfNotNull(FAILURE_MESSAGES.getValue(code), o.hint).joinToString(" "))
            }
            put("target", value)
            o.value?.let { put("value", it) }
            o.from?.let { put("from", it) }
            put("attempts", o.attempts)
            put("method", o.method)
            if (o.reached) o.hint?.let { put("hint", it) }
        }
        return ToolExecution(body, changed = o.attempts > 0 && o.value != o.from)
    }

    override fun logTarget(o: JsonObject, r: ToolExecution, ctx: ToolContext): String? = o.argStr("value")
}
