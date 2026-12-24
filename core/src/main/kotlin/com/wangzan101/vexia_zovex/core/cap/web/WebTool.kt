package com.wangzan101.vexia_zovex.core.cap.web

import com.wangzan101.vexia_zovex.core.screen.uistate.ScreenFamily
import com.wangzan101.vexia_zovex.core.screen.uistate.tools.ScreenTool
import com.wangzan101.vexia_zovex.core.tool.AgentTool
import com.wangzan101.vexia_zovex.core.tool.ToolContext

/** Web专属的Tools:只有接了WebPort时才提供。 */
internal interface WebTool : AgentTool {
    override val capability: String get() = WEB
    override fun available(ctx: ToolContext) = ctx.web != null
}

/** WebCapabilities的 id,也是Web那一套ToolsName的前缀。 */
const val WEB = "web"

/** WebUp press_key 只接受这些键:Enter", "Delete", "Delete", "Tab", "方向键", "翻页键。 */
private val KEYS = setOf(66, 160, 67, 112, 61, 19, 20, 21, 22, 92, 93)
private const val KEYS_HINT = "on a web page only Enter, Backspace, Delete, Tab, arrow and page keys are allowed"

/** Web那一套屏幕Tools:Reading the screen编号以 w 开头,「在哪」报站点;经验路线不记WebUp的How-tos。 */
internal val WEB_FAMILY = ScreenFamily(
    WEB, snapshotPrefix = "w", placeKey = ScreenFamily.SITE_PLACE, keys = KEYS, keysHint = KEYS_HINT,
    ownPrompts = setOf("observe", "back"), emptyHint = "empty_page",
)

/** Web一组:那一套屏幕Tools,再加Web专属的导航", "读页", "标签", "DownloadUp传", "Script", "Wait", "任务Until后留Down这一页。按发给Model的顺序。 */
internal object WebGroup {
    val tools: List<AgentTool> = ScreenTool.of(WEB_FAMILY) + listOf(
        Navigate, ReadPage, EvaluateJs, RunSiteCommand, Tabs, Downloads, Upload, SiteMode, WebScriptTool, Interact, Capture, WebWaitFor, KeepOpen,
    )
}
