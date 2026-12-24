package com.wangzan101.vexia_zovex.core.learn.teach

/** 折叠后的一条路线步骤。[kind] 为 null 表示合成的启动/切Use步,不是示范里的一次Actions。 */
data class RouteStep(val app: String?, val text: String, val kind: TeachKind?)

/** 这次示范里真正用到的 App。 [browser] 由Calls方按System defaultBrowser判断，只作为Notes。 */
data class RouteApp(val packageName: String, val label: String, val browser: Boolean)

data class TeachRoute(
    val steps: List<RouteStep>,
    val apps: List<RouteApp>,
    val folded: List<String>,
) {
    /**
     * 把「人的Actions」Edit成「Vexia Zovex 的How-tos」的Confirm性第一步:
     * 回桌面", "找图标", "点开 App 这些只是为了让人进到 App 里,Skills里写成「启动/Switch/回到 <App>」。
     *
     * Speech input不到桌面时([launcherPackages] 为空)整段原样保留,不误删任何步骤。
     * Speech input不到Browser时只是不给角色Notes,不影响折叠。
     */
    companion object {
        fun fold(
            steps: List<TeachStep>,
            launcherPackages: Set<String>,
            browserPackages: Set<String>,
            label: (String) -> String,
        ): TeachRoute {
            if (launcherPackages.isEmpty()) return failOpen(steps, browserPackages, label)

            val apps = LinkedHashMap<String, RouteApp>()
            val out = ArrayList<RouteStep>(steps.size)
            val folded = ArrayList<String>()
            var lastApp: String? = null
            var viaLauncher = false

            steps.forEach { step ->
                val pkg = step.packageName
                if (pkg != null && pkg in launcherPackages) {
                    folded += foldLine(step)
                    viaLauncher = true
                    return@forEach
                }
                // 窗口本身不是Actions:它可能是负一屏", "Input法", "系统弹层,不能因此把那个Package当成这次要用的 App。
                if (step.kind == TeachKind.Window) return@forEach
                if (pkg == null) {
                    out += RouteStep(null, teachLine(step), step.kind)
                    return@forEach
                }
                val name = label(pkg).trim().ifEmpty { pkg }
                val previous = lastApp
                when {
                    previous == null && viaLauncher ->
                        out += RouteStep(pkg, "启动 $name", null)
                    viaLauncher && pkg == previous ->
                        out += RouteStep(pkg, "回到 $name", null)
                    previous != null && pkg != previous ->
                        out += RouteStep(pkg, (if (pkg in apps) "回到 " else "Switch ") + name, null)
                }
                lastApp = pkg
                viaLauncher = false
                apps.getOrPut(pkg) { RouteApp(pkg, name, pkg in browserPackages) }
                // 窗口切Use本身不是Actions:它是Previous的结果,or已经由合成步表达。
                if (step.kind != TeachKind.Window) out += RouteStep(pkg, teachLine(step), step.kind)
            }
            return TeachRoute(out, apps.values.toList(), folded)
        }

        private fun failOpen(
            steps: List<TeachStep>,
            browserPackages: Set<String>,
            label: (String) -> String,
        ): TeachRoute {
            val apps = LinkedHashMap<String, RouteApp>()
            steps.forEach { step ->
                val pkg = step.packageName ?: return@forEach
                apps.getOrPut(pkg) { RouteApp(pkg, label(pkg).trim().ifEmpty { pkg }, pkg in browserPackages) }
            }
            return TeachRoute(
                steps = steps.map { RouteStep(it.packageName, teachLine(it), it.kind) },
                apps = apps.values.toList(),
                folded = emptyList(),
            )
        }

        /**
         * 只用于给人看「省掉了什么」和给Model一条对照。Don’t sendPackage名和窗口的技术Speak明。
         */
        private fun foldLine(step: TeachStep): String {
            val target = step.nodeName ?: step.viewId
            return when (step.kind) {
                TeachKind.Window -> step.window?.let { "切到「$it」" } ?: "切Use了界面"
                TeachKind.Click -> target?.let { "点了「$it」" } ?: "点了一Down"
                TeachKind.LongClick -> target?.let { "Long-pressing了「$it」" } ?: "Long-pressing了一Down"
                TeachKind.Type -> target?.let { "在「$it」Input了Text" } ?: "Input了Text"
                TeachKind.Scroll -> "Scroll"
            }
        }
    }
}
