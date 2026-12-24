package com.wangzan101.vexia_zovex.core.cap.phone

import com.wangzan101.vexia_zovex.core.prompt.Prompts
import com.wangzan101.vexia_zovex.core.screen.observation.ObsKind
import com.wangzan101.vexia_zovex.core.screen.observation.Observation
import com.wangzan101.vexia_zovex.core.screen.uistate.ActionResult
import com.wangzan101.vexia_zovex.core.screen.uistate.action
import com.wangzan101.vexia_zovex.core.tool.ArgError
import com.wangzan101.vexia_zovex.core.tool.Args
import com.wangzan101.vexia_zovex.core.tool.EvidenceLog
import com.wangzan101.vexia_zovex.core.tool.LinkPolicy
import com.wangzan101.vexia_zovex.core.tool.Risk
import com.wangzan101.vexia_zovex.core.tool.ToolContext
import com.wangzan101.vexia_zovex.core.tool.ToolDef
import com.wangzan101.vexia_zovex.core.tool.ToolExecution
import com.wangzan101.vexia_zovex.core.tool.str
import com.wangzan101.vexia_zovex.core.workspace.SandboxPaths
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * 把Workspace里的一个FilesShare给一个 App(ACTION_SEND + EXTRA_STREAM),在 Vexia Zovex 的屏UpOpen它的Share页:
 * 只Open,不Send;收件人和「Send」由Model在那一页Up用屏幕ToolsDone,Send仍走现有的确认关卡。
 * Audio", "Images", "Video三个Tools只差Files种类", "文案和屏Up的那一个Calls。
 *
 * @param kind 英文种类词(audio / image / video),拼进参数Speak明和报错
 * @param kindZh Chinese种类词,拼进观察文本
 * @param pathExample 参数 path Speak明里的示例路径
 */
internal abstract class ShareFileTool(
    toolName: String,
    private val kind: String,
    private val kindZh: String,
    pathExample: String,
) : PhoneTool {
    override val risk = Risk.Write
    override val showsScreenAfter = true
    override val logged = true
    override val def = ToolDef(toolName, Prompts.tool(toolName),
        mapOf(
            "package" to str("Exact package name of the app to share the $kind to, e.g. com.example.app."),
            "path" to str("Workspace $kind path, e.g. $pathExample."),
            "text" to str("Optional caption to share with the $kind, at most 2000 characters."),
        ),
        listOf("package", "path"))

    /** 屏Up真正OpenShare页的那一步。 */
    protected abstract suspend fun share(ctx: ToolContext, packageName: String, path: String, text: String?): ActionResult

    override fun offered(ctx: ToolContext) = available(ctx)

    override suspend fun execute(a: Args, ctx: ToolContext): ToolExecution {
        val p = a.str("package")!!
        if (!LinkPolicy.PACKAGE.matches(p)) throw ArgError("package", "must be an Android package name")
        val path = a.str("path", max = 500)!!.trim()
        val prefix = SandboxPaths.WORKSPACE + "/"
        if (!path.startsWith(prefix) || path.removePrefix(prefix).split('/').any { it.isEmpty() || it == "." || it == ".." }) {
            throw ArgError("path", "must be a workspace $kind path under $prefix")
        }
        val text = a.str("text", max = 2000)
        // Use了 App,之前被拒的Pay申报就不是这次的了
        ctx.refusedPay = null
        val r = ctx.action(share(ctx, p, path, text))
        if (r.content["ok"] != JsonPrimitive(true)) return r
        ctx.appOpened = true
        return r
    }

    override fun logTarget(o: JsonObject, r: ToolExecution, ctx: ToolContext): String? =
        (o["package"] as? JsonPrimitive)?.content

    override fun observations(o: JsonObject, r: ToolExecution, log: EvidenceLog): List<Observation> {
        if (r.content["ok"] != JsonPrimitive(true)) return emptyList()
        return listOfNotNull((o["package"] as? JsonPrimitive)?.content?.let { p ->
            Observation(ObsKind.Fact, "$name Open了 $p 的${kindZh}Share页(还没Send)", source = PHONE)
        })
    }
}
