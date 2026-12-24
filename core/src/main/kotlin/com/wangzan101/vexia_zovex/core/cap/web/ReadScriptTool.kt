package com.wangzan101.vexia_zovex.core.cap.web

import com.wangzan101.vexia_zovex.core.learn.knowledge.SiteCommandFile
import com.wangzan101.vexia_zovex.core.net.UrlHost
import com.wangzan101.vexia_zovex.core.screen.observation.Untrusted
import com.wangzan101.vexia_zovex.core.prompt.Prompts
import com.wangzan101.vexia_zovex.core.tool.ArgError
import com.wangzan101.vexia_zovex.core.tool.Args
import com.wangzan101.vexia_zovex.core.tool.Risk
import com.wangzan101.vexia_zovex.core.tool.ToolContext
import com.wangzan101.vexia_zovex.core.tool.ToolDef
import com.wangzan101.vexia_zovex.core.tool.ToolExecution
import com.wangzan101.vexia_zovex.core.tool.Verb
import com.wangzan101.vexia_zovex.core.tool.fail
import com.wangzan101.vexia_zovex.core.tool.failCode
import com.wangzan101.vexia_zovex.core.tool.int
import com.wangzan101.vexia_zovex.core.tool.ok
import com.wangzan101.vexia_zovex.core.tool.str
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import com.wangzan101.vexia_zovex.core.screen.uistate.lastSnapshot

private fun timeoutProp() = int("Time limit, 1000-$READ_SCRIPT_MAX_TIMEOUT_MS ms (default $READ_SCRIPT_DEFAULT_TIMEOUT_MS).", 1000, READ_SCRIPT_MAX_TIMEOUT_MS)

/** 读Script(读DataScript", "站点命令)跑在PortUp;结果From page,交给Model时套不可信Mark,也作为观察交给Check。 */
private suspend fun readScript(ctx: ToolContext, code: String, args: JsonObject?, timeoutMs: Int, what: String): ToolExecution {
    val r = try {
        ctx.web!!.evaluate(code, timeoutMs.toLong(), args)
    } catch (e: WebTabCrashed) {
        return failCode("tab_crashed")
    } catch (e: WebTabHandedOver) {
        return failCode("handed_over")
    } catch (e: WebDialogOpen) {
        return failCode(DIALOG_OPEN)
    }
    val url = ctx.lastSnapshot?.web?.url
    return when (r) {
        is EvalJs.Failed -> fail(r.error, r.message)
        is EvalJs.Ok -> ok {
            put("result", Untrusted.wrap(r.json))
            put("truncated", r.truncated)
            if (r.fresh) put("state", "new")
        }.observing(webRead("$what(${url ?: "CurrentWeb"})\n${r.json}", url))
    }
}

/** 读DataScript:在Current页面的Read世界里Read only地跑(真实 DOM", "同源 GET);要动页面走动作Tools。 */
internal object EvaluateJs : WebTool {
    override val verb = Verb.EvaluateJs
    override val label = "Read page data"
    override val risk = Risk.Read
    override val def = ToolDef("web_evaluate_js",
        Prompts.tool("web_evaluate_js", "result_max" to EVAL_RESULT_MAX_CHARS, "default_seconds" to READ_SCRIPT_DEFAULT_TIMEOUT_MS / 1000),
        mapOf(
            "script" to str("JavaScript, 1-$EVAL_SCRIPT_MAX_CHARS characters: one expression (e.g. `document.title`), or the body of an async function that returns the result."),
            "timeoutMs" to timeoutProp(),
        ),
        listOf("script"))

    override suspend fun execute(a: Args, ctx: ToolContext): ToolExecution {
        val script = a.str("script", max = EVAL_SCRIPT_MAX_CHARS)!!
        PageScriptProtocol.codeProblem(script)?.let { throw ArgError("script", it) }
        val timeout = a.int("timeoutMs", 1000, READ_SCRIPT_MAX_TIMEOUT_MS) ?: READ_SCRIPT_DEFAULT_TIMEOUT_MS
        return readScript(ctx, script, null, timeout, "Web dataScript的结果")
    }
}

/**
 * 站点命令:Current站点知识里声明的 `scripts/<name>.js`,在Read世界里Read only地跑,参数按声明校验。
 * 只有Built in知识里有站点命令时才提供;只认Current页面所属站点的命令。
 */
internal object RunSiteCommand : WebTool {
    override val verb = Verb.SiteCommand
    override val label = "Run site command"
    override val risk = Risk.Read
    override fun available(ctx: ToolContext) = ctx.web != null && ctx.config.skills?.hasSiteCommands() == true
    override val def = ToolDef("web_run_site_command",
        Prompts.tool("web_run_site_command", "result_max" to EVAL_RESULT_MAX_CHARS),
        mapOf(
            "name" to str("Command name, as listed for the current site."),
            "args" to buildJsonObject {
                put("type", "object"); put("description", "Arguments the command declares, name to value (omit when it takes none).")
            },
            "timeoutMs" to timeoutProp(),
        ),
        listOf("name"))

    override suspend fun execute(a: Args, ctx: ToolContext): ToolExecution {
        val name = a.str("name", max = 40)!!.trim()
        val args = when (val v = a.o["args"]) {
            null, is JsonNull -> JsonObject(emptyMap())
            is JsonObject -> v
            else -> throw ArgError("args", "must be an object")
        }
        val timeout = a.int("timeoutMs", 1000, READ_SCRIPT_MAX_TIMEOUT_MS) ?: READ_SCRIPT_DEFAULT_TIMEOUT_MS
        val url = currentUrl(ctx) ?: return failCode("no_tab_open")
        val host = UrlHost.of(url) ?: return fail("unknown_command", "The current page ($url) is not on a site with commands.")
        val commands = ctx.config.skills?.siteCommands(host).orEmpty()
        val command = commands.firstOrNull { it.decl.name == name }
            ?: return fail("unknown_command",
                if (commands.isEmpty()) "$host has no site commands; read the page with web_read_page or web_evaluate_js."
                else "$host has no command '$name'. Its commands: ${commands.joinToString { it.decl.name }}.")
        SiteCommandFile.checkArgs(command.decl, args)?.let { throw ArgError("args", it) }
        return readScript(ctx, command.body, args, timeout, "站点命令 ${command.site}/${command.decl.name} 的结果")
    }

    /** Current标签的URL:按标签列表,读不到时用Recent一次Reading the screen的。 */
    private suspend fun currentUrl(ctx: ToolContext): String? {
        val tabs = try { ctx.web!!.tabs() } catch (e: CancellationException) { throw e } catch (e: Exception) { emptyList() }
        return tabs.firstOrNull { it.current }?.url?.takeIf { it.isNotBlank() } ?: ctx.lastSnapshot?.web?.url
    }
}
