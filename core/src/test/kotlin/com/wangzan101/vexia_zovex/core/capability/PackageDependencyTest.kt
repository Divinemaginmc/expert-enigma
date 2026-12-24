package com.wangzan101.vexia_zovex.core.capability

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 依赖方向:Capabilities → 核心;核心不Quoted任何Capabilities,Capabilities之间不互相Quoted;只有装配层同时认识几种Capabilities。
 * Tools引擎(core/tool)不Quoted界面Status(core/screen/uistate):界面Status属于有界面的Capabilities,引擎只经 SurfaceLayer 用到它。
 * App 里 cap/ Down各Capabilities的Directory同样互不Quoted(core 里对应Capabilities的Package除外);App 的Capabilities层也不Quoted界面和别的业务功能。
 * Computer connection:core/mcp(JSON-RPC 适配)依赖 core/remote(门口", "任务Server", "PhoneTools),core/remote 不Quoted core/mcp。
 * 按源码里的 import 和写全的Name查,整行注释不算。
 */
class PackageDependencyTest {
    private val core = File("src/main/kotlin/com/wangzan101/vexia_zovex/core")
    private val app = File("../app/src/main/java/com/wangzan101/vexia_zovex")
    private val ref = Regex(" ""com\.wangzan101\.vexia_zovex\.(core\.)?(cap\.([a-z0-9_]+)|assembly|screen\.uistate)\b" "")

    private class Use(val file: File, val line: Int, val text: String, val target: String)

    /** [root] Down源码里Quoted到的CapabilitiesPackage与装配层([Use.target] 是 cap.<Capabilities> or core.assembly 一类)。 */
    private fun uses(root: File): List<Use> = root.walkTopDown().filter { it.isFile && it.extension == "kt" }.flatMap { f ->
        f.readLines().asSequence().mapIndexedNotNull { i, line ->
            val t = line.trim()
            if (t.startsWith("//") || t.startsWith("*") || t.startsWith("/*") || t.startsWith("package ")) null else Triple(i, line, t)
        }.flatMap { (i, line, _) ->
            ref.findAll(line).map { m -> Use(f, i + 1, line.trim(), (m.groupValues[1] + m.groupValues[2]).removeSuffix(".")) }
        }.toList()
    }.toList()

    /** [f] 所在的CapabilitiesDirectory名;不在 cap/ Down为 null。 */
    private fun capOf(root: File, f: File): String? {
        val rel = f.relativeTo(root).invariantSeparatorsPath
        return if (rel.startsWith("cap/")) rel.removePrefix("cap/").substringBefore('/') else null
    }

    private fun report(bad: List<Use>, root: File) = bad.joinToString("\n") { "${it.file.relativeTo(root)}:${it.line}: ${it.text}" }

    @Test fun sourcesAreFound() {
        assertTrue("找不到源码Directory(工作Directory应为 core/)", core.isDirectory && File(core, "cap").isDirectory)
    }

    @Test fun coreDoesNotKnowCapabilities() {
        val bad = uses(core).filter { u ->
            val rel = u.file.relativeTo(core).invariantSeparatorsPath
            !rel.startsWith("cap/") && !rel.startsWith("assembly/") && (u.target.startsWith("core.cap.") || u.target == "core.assembly")
        }
        assertTrue("核心Quoted了Capabilitiesor装配层:\n" + report(bad, core), bad.isEmpty())
    }

    @Test fun toolEngineDoesNotKnowInterfaceState() {
        val bad = uses(core).filter { u -> u.file.relativeTo(core).invariantSeparatorsPath.startsWith("tool/") && u.target == "core.screen.uistate" }
        assertTrue("Tools引擎Quoted了界面Status:\n" + report(bad, core), bad.isEmpty())
    }

    @Test fun capabilitiesDoNotKnowEachOther() {
        val bad = uses(core).filter { u ->
            val own = capOf(core, u.file) ?: return@filter false
            u.target == "core.assembly" || (u.target.startsWith("core.cap.") && u.target != "core.cap.$own")
        }
        assertTrue("Capabilities之间互相Quoted,orQuoted了装配层:\n" + report(bad, core), bad.isEmpty())
    }

    @Test fun remoteDoesNotKnowMcp() {
        val mcp = Regex(" ""com\.wangzan101\.vexia_zovex\.core\.mcp\b" "")
        val bad = File(core, "remote").walkTopDown().filter { it.isFile && it.extension == "kt" }.flatMap { f ->
            f.readLines().mapIndexedNotNull { i, line ->
                val t = line.trim()
                if (t.startsWith("//") || t.startsWith("*") || t.startsWith("/*") || !mcp.containsMatchIn(line)) null
                else "${f.relativeTo(core)}:${i + 1}: $t"
            }
        }.toList()
        assertTrue("core/remote Quoted了 core/mcp(MCP 经 ProtocolEndpoint 挂进来):\n" + bad.joinToString("\n"), bad.isEmpty())
    }

    @Test fun appCapabilitiesDoNotKnowEachOther() {
        if (!File(app, "cap").isDirectory) return
        val bad = uses(app).filter { u ->
            val own = capOf(app, u.file) ?: return@filter false
            val other = u.target.removePrefix("core.").removePrefix("cap.")
            u.target.contains("cap.") && other != own
        }
        assertTrue("App 里的CapabilitiesDirectory互相Quoted:\n" + report(bad, app), bad.isEmpty())
    }

    /** App Capabilities层(cap/)可以用的Package:core", "Capabilities自己", "资源与构建信息", "App 本身", "日志", "Language", "媒体", "Settings", "Device,以及留给清单组件的入口Package。 */
    private val capAllowed = setOf(
        "cap", "core", "R", "BuildConfig", "VexiaZovexApp", "diag", "i18n", "media", "settings", "device", "shell",
        "a11y", "assist", "sandbox", "setup", "web", "ui.theme",
    )
    private val appRef = Regex(" ""com\.wangzan101\.vexia_zovex\.([A-Za-z_][A-Za-z0-9_]*(?:\.[a-z][a-z0-9_]*)*)" "")

    /**
     * App 的Capabilities层(cap/)不反向依赖界面和别的业务功能:不Quoted ui/(共用的 ui.theme 除外)和任何功能的 ui 子Package(如 settings.ui),
     * 也不QuotedConversations", "Phone", "任务", "教学", "胶囊", "接管这些功能Package。Up层要的东西由Up层注入(构造参数", "回调)or向Capabilities层注册
     * (如 ScreenAccessibility.addEventListener);要Open主界面按组件名(SystemIntents.MAIN_PAGE_CLASS)。字符串里的组件名不算。
     */
    @Test fun appCapabilitiesDoNotKnowFeatures() {
        val cap = File(app, "cap")
        if (!cap.isDirectory) return
        val bad = cap.walkTopDown().filter { it.isFile && it.extension == "kt" }.flatMap { f ->
            f.readLines().asSequence().mapIndexedNotNull { i, line ->
                val t = line.trim()
                if (t.startsWith("//") || t.startsWith("*") || t.startsWith("/*") || t.startsWith("package ")) return@mapIndexedNotNull null
                val code = t.replace(Regex(" "" "(?:[^"\\]|\\.)*" "" "), "\"\" ").substringBefore("//")
                appRef.findAll(code).map { it.groupValues[1] }.firstOrNull { path ->
                    val parts = path.split('.')
                    val allowed = if (parts[0] == "ui") path == "ui.theme" || path.startsWith("ui.theme.") else parts[0] in capAllowed && "ui" !in parts
                    !allowed
                }?.let { "${f.relativeTo(app)}:${i + 1}: $t" }
            }.toList()
        }.toList()
        assertTrue(
            "App 的Capabilities层(cap/)Quoted了界面or别的业务功能。Capabilities层在Down", "功能在Up:要用Up层的东西Change成由Up层注入(构造参数", "回调)" +
                "or向Capabilities层注册;文案", "纯Data类挪到Capabilities层or core;Open界面按组件名。Ready的Package见 capAllowed。\n" + bad.joinToString("\n"),
            bad.isEmpty(),
        )
    }
}
