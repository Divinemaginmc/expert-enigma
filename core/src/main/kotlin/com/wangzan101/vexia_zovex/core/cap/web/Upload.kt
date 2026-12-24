package com.wangzan101.vexia_zovex.core.cap.web

import com.wangzan101.vexia_zovex.core.safety.gate.GateTarget
import com.wangzan101.vexia_zovex.core.prompt.Feedback
import com.wangzan101.vexia_zovex.core.prompt.Prompts
import com.wangzan101.vexia_zovex.core.tool.Args
import com.wangzan101.vexia_zovex.core.tool.Risk
import com.wangzan101.vexia_zovex.core.tool.ToolContext
import com.wangzan101.vexia_zovex.core.tool.ToolDef
import com.wangzan101.vexia_zovex.core.tool.ToolExecution
import com.wangzan101.vexia_zovex.core.tool.Verb
import com.wangzan101.vexia_zovex.core.tool.fail
import com.wangzan101.vexia_zovex.core.tool.str
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import com.wangzan101.vexia_zovex.core.workspace.WorkspacePathCheck
import com.wangzan101.vexia_zovex.core.screen.uistate.action
import com.wangzan101.vexia_zovex.core.screen.uistate.withPortRef

/**
 * 把Workspace里的Files交给页面Up的Files控件;要点Files控件,和Tap一样判不可逆。
 * How-tos是真实Tapping", "接住页面弹出的FilesChoose框,所以点的可以是FilesInput框本身(role file),也可以是页面自己做的「Select files」按钮
 * (常见写法把真正的Input框藏起来,Reading the screen里None它);点了没弹出Choose框时Port报 upload_not_opened。
 */
internal object Upload : WebTool {
    override val verb = Verb.Upload
    override val label = "Upload file"
    override val risk = Risk.External
    override val gateTarget = GateTarget.FileControl
    override val logged = true
    override val wideTarget = true
    override val def = ToolDef("web_upload",
        Prompts.tool("web_upload", "max_files" to UPLOAD_MAX_FILES, "workspace" to WORKSPACE_PREFIX),
        mapOf(
            "ref" to str("ref of the file input (role file) or of the page's own button for choosing files, from the latest web_observe/web_list_elements."),
            "snapshotId" to str("snapshotId of that web_observe/web_list_elements result."),
            "paths" to buildJsonObject {
                put("type", "array"); put("description", "1-$UPLOAD_MAX_FILES workspace paths, e.g. /workspace/inbox/photo.jpg.")
                put("minItems", 1); put("maxItems", UPLOAD_MAX_FILES); put("items", buildJsonObject { put("type", "string") })
            },
        ), listOf("ref", "snapshotId", "paths"))

    override suspend fun execute(a: Args, ctx: ToolContext): ToolExecution {
        val ref = a.ref()!!
        val paths = a.strList("paths", 1, UPLOAD_MAX_FILES)!!.map(String::trim)
        // 没接Workspace检查时一律当越界:宁可传不了,不能把Workspace外的Files交给页面
        val pathCheck = ctx.workspacePath ?: { WorkspacePathCheck.Outside }
        for (p in paths) {
            val check = if (!workspaceShaped(p)) WorkspacePathCheck.Outside else pathCheck(p)
            when (check) {
                WorkspacePathCheck.Outside -> return fail("path_outside_workspace",
                    Feedback.format("upload.outside", "path" to p, "workspace" to WORKSPACE_PREFIX))
                WorkspacePathCheck.NotFound -> return fail("file_not_found", Feedback.format("upload.not_found", "path" to p))
                WorkspacePathCheck.Ok -> Unit
            }
        }
        // 稳定编号开着时,Model手里的编号要先Use回Port编号与Port那一屏;过期原因原样交给统一的 ref_expired
        return ctx.withPortRef(ref) { r -> ctx.action(ctx.web!!.upload(r!!.first, r.second, paths)) }
    }

    /** /workspace/ Down", "None . 和 .. 段", "None连续斜杠的路径;其余交给 app 侧规范化后再判。 */
    private fun workspaceShaped(p: String): Boolean {
        if (!p.startsWith(WORKSPACE_PREFIX) || "//" in p) return false
        return p.removePrefix(WORKSPACE_PREFIX).split('/').none { it == "." || it == ".." || it.isEmpty() }
    }

    override fun logTarget(o: JsonObject, r: ToolExecution, ctx: ToolContext) =
        (o["paths"] as? JsonArray)?.joinToString(", ") { (it as? JsonPrimitive)?.contentOrNull.orEmpty() }
}
