package com.wangzan101.vexia_zovex.core.cap.web

import com.wangzan101.vexia_zovex.core.prompt.Feedback
import com.wangzan101.vexia_zovex.core.prompt.Prompts
import com.wangzan101.vexia_zovex.core.tool.Args
import com.wangzan101.vexia_zovex.core.tool.Risk
import com.wangzan101.vexia_zovex.core.tool.ToolContext
import com.wangzan101.vexia_zovex.core.tool.ToolDef
import com.wangzan101.vexia_zovex.core.tool.ToolExecution
import com.wangzan101.vexia_zovex.core.tool.Verb
import com.wangzan101.vexia_zovex.core.tool.argStr
import com.wangzan101.vexia_zovex.core.tool.failCode
import com.wangzan101.vexia_zovex.core.tool.ok
import com.wangzan101.vexia_zovex.core.tool.str
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * 留Down的那一页为什么关了;[wire] 记进Conversations。到Time", "内存不够被系统收回", "渲染进程崩了", "User关的", "留了另一页", "Vexia Zovex 退出了。
 */
enum class KeptPageClose(val wire: String) {
    Expired("expired"), Memory("memory"), Crashed("crashed"), User("user"), Replaced("replaced"), AppExit("app_exit");

    companion object {
        fun of(wire: String?): KeptPageClose? = entries.firstOrNull { it.wire == wire }
    }
}

/** 任务Until后留Down的那一页至多留几个Small时(到时Automatic关)。 */
const val KEEP_OPEN_HOURS = 2

/**
 * 任务Until时Default关掉这个任务的AllWeb;要页面在Answer之后接着运行(接着Play", "挂着", "等它自己走完)时,用它把Current这一页留Down。
 * 只是Remember「Until时留Down」,此刻什么也不动;全局只留一页,留New的会关掉旧的;Undo用 keep=false。
 */
internal object KeepOpen : WebTool {
    override val verb = Verb.KeepOpen
    override val label = "Keep page open"
    override val risk = Risk.Write
    override val logged = true
    override val def = ToolDef("web_keep_open",
        Prompts.tool("web_keep_open", "hours" to KEEP_OPEN_HOURS),
        mapOf(
            "reason" to str("Why this page must keep running after the task, in a few words (e.g. the user wants the video to keep playing)."),
            "keep" to buildJsonObject { put("type", "boolean"); put("description", "false takes back an earlier keep in this task (default true).") },
        ), listOf("reason"))

    override suspend fun execute(a: Args, ctx: ToolContext): ToolExecution {
        val reason = a.str("reason", max = 200)!!.trim()
        val keep = a.bool("keep", true)
        val r = try { ctx.web!!.keepOpen(keep, reason) } catch (e: WebTabCrashed) { return failCode("tab_crashed") }
            catch (e: WebTabIsUsers) { return failCode("users_page") }
            catch (e: UnsupportedOperationException) { return failCode("keep_open_unavailable") }
            ?: return failCode("no_tab_open")
        return ok {
            put("keep", r.keep)
            r.tabId?.let { put("tabId", it) }
            r.host?.let { put("site", it) }
            r.title?.let { put("title", it) }
            if (r.keep) {
                put("hours", r.hours)
                r.replaces?.let { put("replaces", it) }
                put("hint", if (r.replaces != null) Feedback.format("keep_open.replaces", "site" to r.replaces, "hours" to r.hours.toString())
                    else Feedback.format("keep_open.kept", "hours" to r.hours.toString()))
            } else put("hint", Feedback["keep_open.taken_back"])
        }
    }

    override fun logTarget(o: JsonObject, r: ToolExecution, ctx: ToolContext) = o.argStr("reason")
}
