package com.wangzan101.vexia_zovex.core

import com.wangzan101.vexia_zovex.core.assembly.knownToolNames
import com.wangzan101.vexia_zovex.core.frontdesk.DeskToolSet
import com.wangzan101.vexia_zovex.core.frontdesk.DeskTools
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 文档和代码不脱节:文档里反引号Package着的Files路径", "Kotlin 类名", "Tools名,必须在仓库里真的有。
 * 范围:README.md", "docs/ DownAll .md(含 docs/readme/ 里各Language的 README)", "eval/README.md", "tools/sandbox/README.md。
 * 另外,同样这些文档里不写死会变的个数(Built in知识", "Tools", "Providers", "评测题有多少),见 [docsDoNotHardCodeCounts]。
 *
 * 只检查「整段反引号Content就是一个标识符」的写法;Down面这些一律不查(规则,不是白名单):
 *  - 围栏代码块(```)整块不看;行内反引号里含空白的是命令or代码片段;
 *  - 含 < > * … { } ( ) = : " ' $ , ; | # 的是占位", "通配", "Calls", "键Value", "示例Value;
 *  - 以 / ~ 开头的是Deviceor系统路径,含 :// 的是URL;
 *  - 路径:带 / 的,只有第一段是仓库根Down真有的DirectoryorFiles才查(`files/sandbox/rootfs`", "`read/system` 这类是运行时产物or分类名);
 *    Don’t send / 的,只有代码类Extensions名(kt", "py", "xml 等)才查,json", "md", "txt 这类常是运行时产物;
 *    查的时候:根DirectoryDown直接存在,or「模块/Package路径/Files」的简写(`app/task/X.kt`),orMedium间用 ... 省略(`core/.../X.kt`),or短Files名在仓库任意Location;
 *  - 类名:Large驼峰且至少两个Large写字母(`Vexia Zovex` 这样的单词不当类名);在 core", "app 的源码(含Test)里有 class/object/interface/typealias
 *    or fun/val 声明", "or同名Files;源码里从本仓库以外的PackageImport过的(安卓", "JDK", "库的类)不归本仓库管;
 *  - Tools名:只查「第一段是现有Tools名的第一段」的 snake_case(`max_seconds` 这样的参数名不查),对照 [knownToolNames],
 *    那是Tools注册处的名单,不是金样Fast照。
 */
class DocsConsistencyTest {
    private val root = File("..").canonicalFile
    private val skipDirs = setOf("build", ".gradle", ".git", ".kotlin", ".idea", "reference", "dist", ".claude", ".omc", "node_modules")

    private val repoFiles: List<String> by lazy {
        root.walkTopDown().onEnter { it.name !in skipDirs }.filter { it.isFile }
            .map { it.relativeTo(root).invariantSeparatorsPath }.toList()
    }
    private val repoFileNames: Set<String> by lazy { repoFiles.map { it.substringAfterLast('/') }.toSet() }
    private val repoDirs: List<String> by lazy {
        root.walkTopDown().onEnter { it.name !in skipDirs }.filter { it.isDirectory && it != root }
            .map { it.relativeTo(root).invariantSeparatorsPath }.toList()
    }

    private val sourceFiles: List<File> by lazy {
        listOf("core/src", "app/src").map { File(root, it) }.filter { it.isDirectory }
            .flatMap { d -> d.walkTopDown().filter { it.isFile && (it.extension == "kt" || it.extension == "java") }.toList() }
    }
    private val sourceText: String by lazy { sourceFiles.joinToString("\n") { it.readText() } }
    private val sourceNames: Set<String> by lazy { sourceFiles.map { it.nameWithoutExtension }.toSet() }

    /** 源码里 class/object/interface/typealias or fun/val 声明过的Name。先扫一遍成集合,不为每个类名重扫整份源码。 */
    private val declaredNames: Set<String> by lazy {
        Regex(" ""\b(?:class|object|interface|typealias|fun|val)\s+(\w+)\b" "").findAll(sourceText).map { it.groupValues[1] }.toSet()
    }

    /** 从本仓库以外的PackageImport过的Name:`import a.b.C.D` 里第一段以后的每一段(C", "D)。 */
    private val outsideImportNames: Set<String> by lazy {
        Regex(" ""(?m)^import\s+(?!com\.wangzan101\.vexia_zovex\.)([\w.]+)" "").findAll(sourceText)
            .flatMap { it.groupValues[1].split('.').drop(1) }.filter { it.isNotEmpty() }.toSet()
    }

    private fun docs(): List<File> {
        val list = mutableListOf(File(root, "README.md"), File(root, "eval/README.md"), File(root, "tools/sandbox/README.md"))
        File(root, "docs").takeIf { it.isDirectory }?.walkTopDown()?.filter { it.isFile && it.extension == "md" }?.let { list += it }
        return list.filter { it.isFile }
    }

    /** 去掉围栏代码块后,取所有行内反引号里的Content。 */
    private fun spans(text: String): List<String> {
        var fenced = false
        val prose = text.lines().filter { line ->
            if (line.trimStart().startsWith("```")) { fenced = !fenced; false } else !fenced
        }.joinToString("\n")
        return Regex("`([^`\n]+)`").findAll(prose).map { it.groupValues[1].trim() }.toList()
    }

    private val notIdentifier = Regex(" ""[\s<>*…{}()=:"'$,;|#]" "")
    private val pathExtensions = setOf("kt", "kts", "java", "md", "json", "xml", "txt", "yml", "yaml", "gradle", "toml", "properties", "py", "sh", "js", "html", "pro", "aidl", "cpp", "h")
    private val tool = Regex(" ""[a-z][a-z0-9]*(_[a-z0-9]+)+" "")
    // Status码不是ModelTools名,即使其前缀与Tools相同;WeChatMessages里的字段名", "评测题的核对项类型(eval/README.md)也一样(不是发给Model的Tools)。
    private val nonToolNames = setOf("copy_not_found", "copy_not_opened", "task_progress", "image_item", "miniapp_has")

    /**
     * 前台(Chat", "通话)注册给Model的Tools:定义在 [DeskTools],不在 Agent 的Tools表里,文档提到它们时按「确实存在」放过。
     * 另加早先通话设计稿里的 `vexia_zovex_request`:前台Up线后已由这些Tools取代,设计稿记的是当时的方案,不Change。
     */
    private val sessionToolNames: Set<String> =
        DeskToolSet.entries.flatMap(DeskTools::specs).map { it["name"]!!.jsonPrimitive.content }.toSet() + "vexia_zovex_request"
    private val classLike = Regex(" ""[A-Z][A-Za-z0-9]*" "")

    private val toolNames: Set<String> by lazy { knownToolNames() }
    private val toolPrefixes: Set<String> by lazy { toolNames.map { it.substringBefore('_') }.toSet() }

    /**
     * Computer/Remote API 的Name,不是发给Model的Tools名。`vexia_zovex_` Now是自身Tools的前缀,文档里这些
     * RemoteCalls名不能再靠「前缀不认识」Automatic放过,逐个列出来。
     */
    /** Computer经 MCP / HTTP 调的Tools名:从 core/mcp", "core/remote 源码里的 `"vexia_zovex_…"` 字面量取,New增ToolsNone再回来登记。 */
    private val mcpToolNames: Set<String> by lazy {
        listOf("mcp", "remote").asSequence().flatMap { File(root, "core/src/main/kotlin/com/wangzan101/vexia_zovex/core/$it").walkTopDown() }
            .filter { it.extension == "kt" }
            .flatMap { Regex("\"(vexia_zovex_[a-z_]+)\" ").findAll(it.readText()).map { m -> m.groupValues[1] } }.toSet()
    }

    private val remoteApiNames: Set<String> by lazy {
        mcpToolNames + setOf(
            // Computer侧控制 API 的Name(不是发给Model的Tools);`task_` 因 task_memory_* 成了Tools前缀后也要逐个列出。
            "task_steer", "task_id", "task_recovery", "task_files", "task_interrupted", "task_result_v2",
            "miniapp_import", "run_export_chunks",
        )
    }

    private fun isPath(s: String): Boolean =
        !s.startsWith("/") && !s.startsWith("~") && "://" !in s &&
            ('/' in s || s.substringAfterLast('.', " ").let { it in pathExtensions && s.length > it.length + 1 })

    /** 文档里写的是 App 运行时才有的东西(DeviceUp的Directory和Files),不在仓库里;逐个写明为什么。 */
    private val runtimeOnly = mapOf(
        "eval/logged-in.txt" to "评测的人工Sign inMark,放在DeviceUp App 的外部FilesDirectory,不进仓库",
        "usb-start.sh" to "Phone助手启动Script由 App 写到Device外部FilesDirectory,不进仓库",
        "connect-computer.sh" to "Computer connectionScript由 App 写到Device外部FilesDirectory,不进仓库",
    )

    /** 只有仓库根Down确有的一级DirectoryorFiles开头的路径", "以及代码类的短Files名,才是在指仓库里的东西;其余是运行时产物or相对写法。 */
    private val topLevel: Set<String> by lazy { File(root, ".").list().orEmpty().filter { it !in skipDirs }.toSet() }
    private val codeExtensions = setOf("kt", "kts", "java", "py", "sh", "gradle", "xml", "aidl", "cpp", "h")

    private fun pathExists(rel: String): Boolean {
        val clean = rel.removePrefix("./").trimEnd('/')
        if (clean.isEmpty() || clean in runtimeOnly) return true
        // 经过 build/", "dist/ 这类Directory的是构建产物,不在仓库里,不核对;
        // 不能拿磁盘Up有None来判断,否则本机编译过就Pass", "CI 的干净检出就Error
        if (clean.split('/').any { it in skipDirs }) return true
        val dir = rel.endsWith("/")
        // Medium间用 ... 省略的写法:开头是真Directory前缀,结尾是某个Files路径的结尾(可Don’t sendExtensions名)
        if ("..." in clean) {
            val head = clean.substringBefore("...").trimEnd('/')
            val tail = clean.substringAfterLast("...").trimStart('/')
            return repoFiles.any { f -> f.startsWith(head) && (f.endsWith("/$tail") || f.substringBeforeLast('.').endsWith("/$tail")) }
        }
        if ('/' !in clean) {
            return if (clean.substringAfterLast('.', " ") in codeExtensions) clean in repoFileNames else true
        }
        val first = clean.substringBefore('/')
        if (first !in topLevel) return true
        if (File(root, clean).exists()) return true
        // 「模块/Package路径/Files」的简写(如 app/task/X.kt 指 app/src/main/java/.../task/X.kt):模块Down任一路径以后面部分结尾即可
        val rest = clean.substringAfter('/')
        return if (dir) repoDirs.any { it.startsWith("$first/") && (it.endsWith("/$rest")) }
        else repoFiles.any { it.startsWith("$first/") && it.endsWith("/$rest") }
    }

    private fun classExists(name: String): Boolean =
        name in sourceNames || name in declaredNames

    private fun importedFromOutside(name: String): Boolean = name in outsideImportNames

    private fun problems(doc: File): List<String> {
        val rel = doc.relativeTo(root).invariantSeparatorsPath
        return spans(doc.readText()).distinct().mapNotNull { s ->
            if (notIdentifier.containsMatchIn(s)) return@mapNotNull null
            when {
                isPath(s) -> if (pathExists(s)) null else "$rel: 路径 `$s` 在仓库里找不到"
                tool.matches(s) -> if (s in remoteApiNames || s in nonToolNames || s in sessionToolNames || s.substringBefore('_') !in toolPrefixes || s in toolNames) null else "$rel: Tools名 `$s` 不在现有Tools里"
                classLike.matches(s) && s.count { it.isUpperCase() } >= 2 && s.any { it.isLowerCase() } ->
                    if (classExists(s) || importedFromOutside(s)) null else "$rel: 类名 `$s` 在 core/app 的源码里找不到"
                else -> null
            }
        }
    }

    /**
     * 会变的东西不写死个数:「18 份 App」「60 多个Tools」「128 道评测题」(英文的「18 apps」「60+ tools」)这类写法一加Content就过期。
     * 要列清单就用 README 里Generate的段落(`./gradlew updateReadme`);确实要写个数的那一行末尾加 [countOk] 并Speak明为什么。
     */
    private val hardCount = Regex(
        " ""\d+\s*多?\s*(份|个|道|家)\s*(Built in)?\s*(App|app|网站|站点|Skills|Tools|Providers|预设|(真机)?评测题)" "" +
            " ""|\b\d+\+?\s+(built-in\s+)?(apps?|websites?|sites?|skills?|tools?|providers?|presets?|(on-device\s+)?eval\s+tasks?)\b" "",
        RegexOption.IGNORE_CASE,
    )
    private val countOk = "<!-- count-ok -->"

    @Test fun docsDoNotHardCodeCounts() {
        val bad = docs().flatMap { doc ->
            val rel = doc.relativeTo(root).invariantSeparatorsPath
            doc.readLines().withIndex().filter { (_, line) -> countOk !in line && hardCount.containsMatchIn(line) }
                .map { (i, line) -> "$rel:${i + 1}: 「${hardCount.find(line)!!.value}」" }
        }
        assertTrue("文档里写死了会变的个数,Change成Don’t send个数的Speak法(清单用 README 的Generate段落):\n" + bad.joinToString("\n"), bad.isEmpty())
    }

    @Test fun countPatternCatchesTypicalWording() {
        listOf("18 份 App", "12 份网站", "4 份Skills", "60 多个Tools", "128 道真机评测题", "7 家Providers",
            "18 apps", "12 websites", "4 skills", "60 tools", "60+ tools", "7 providers", "18 built-in apps", "128 eval tasks").forEach {
            assertTrue(it, hardCount.containsMatchIn(it))
        }
        listOf("最多 3 条知识", "一次最多 9 个", "每个任务最多 3 份,关联的Skills",
            "Android 13 and later", "python3 tools/x.py", "up to 3 notes", "arm64 devices").forEach {
            assertTrue(it, !hardCount.containsMatchIn(it))
        }
    }

    @Test fun inputsAreFound() {
        assertTrue("找不到仓库根Directory(工作Directory应为 core/)", File(root, "settings.gradle.kts").isFile)
        assertTrue("没找到文档", docs().size >= 5)
        assertTrue(toolNames.contains("knowledge_read"))
        assertTrue(classExists("ToolDef"))
        // 前台的Tools(Chat", "通话都注册)文档里提到时算存在
        assertTrue(sessionToolNames.containsAll(listOf("dispatch_task", "add_to_task", "answer_task", "cancel_task", "ask_owner")))
        assertTrue(spans(docs().joinToString("\n") { it.readText() }).size > 50)
    }

    @Test fun buildOutputsAreNotCheckedAgainstTheDisk() {
        // 本机编译过和 CI 干净检出的结果要一样:构建产物的路径一律不核对,真的源码路径照样核对
        listOf("app/build/outputs/apk/release/", "core/build/reports/tests/repoTest/index.html", "app/build/nope.apk").forEach {
            assertTrue(it, pathExists(it))
        }
        assertTrue(pathExists("app/build.gradle.kts"))
        assertTrue(!pathExists("app/src/main/java/NoSuchFile.kt"))
    }

    @Test fun docsMentionOnlyThingsThatExist() {
        // Implementation plans intentionally name files and classes that later tasks will create.
        val bad = docs().filterNot {
            it.relativeTo(root).invariantSeparatorsPath.startsWith("docs/design/plans/")
        }.flatMap(::problems)
        assertTrue("文档里提到了仓库里None的东西:\n" + bad.joinToString("\n"), bad.isEmpty())
    }
}
