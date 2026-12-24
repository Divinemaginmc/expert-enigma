package com.wangzan101.vexia_zovex.mcp.ui

/** MCP servers页里的几层:[List] 是这一页的首页(ServerDirectory也在这页),其余是SteerConnection", "Server管理和Custom server。 */
internal enum class McpRoute { List, Connect, Manage, Custom }

/**
 * BackUp一层。顶栏Back按钮和系统Back键都按这张表走;[List] Back null,表示再Back就Leave这一页。
 * [customFrom] 是「Custom server」从哪一级进来的(首页orServer管理):Back时回到那里,不Skipped一层。
 */
internal fun McpRoute.up(customFrom: McpRoute): McpRoute? = when (this) {
    McpRoute.List -> null
    McpRoute.Connect -> McpRoute.List
    McpRoute.Manage -> McpRoute.List
    McpRoute.Custom -> customFrom
}

/** 供 [com.wangzan101.vexia_zovex.ui.NavSlide] 判断进栈还是退栈的层级深度。 */
internal fun McpRoute.depth(customFrom: McpRoute): Int = when (this) {
    McpRoute.List -> 0
    McpRoute.Connect, McpRoute.Manage -> 1
    McpRoute.Custom -> if (customFrom == McpRoute.List) 1 else 2
}
