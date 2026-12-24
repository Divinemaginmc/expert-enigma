package com.wangzan101.vexia_zovex.core

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * 仓库规则里能机械检查的部分（原先写在 CLAUDE.md", "CONTRIBUTING 里的Text）。Error信息Speak明规则本身和怎么Change。
 * 存量例外冻结在各条的 baseline 里：只拦New增，不要求一次Change完旧的。
 * 工作Directory是 core/，仓库根是Up一级。
 */
class RepoRulesTest {
    private val root = File("..").canonicalFile
    private val app = File(root, "app/src/main/java/com/wangzan101/vexia_zovex")
    private val core = File(root, "core/src/main/kotlin/com/wangzan101/vexia_zovex/core")

    private fun rel(f: File) = f.relativeTo(root).invariantSeparatorsPath
    private fun kt(dir: File) = dir.walkTopDown().filter { it.isFile && it.extension == "kt" }
    private fun resource(name: String) = File(root, "core/src/test/resources/repo-rules/$name").readLines().filter { it.isNotBlank() }.toSet()

    /** 整行注释不算代码。 */
    private fun codeLines(f: File) = f.readLines().withIndex().filterNot { (_, l) ->
        val t = l.trim(); t.startsWith("//") || t.startsWith("*") || t.startsWith("/*")
    }

    @Test fun sourcesAreFound() {
        assertTrue("找不到源码Directory（工作Directory应为 core/）", app.isDirectory && core.isDirectory)
    }

    // ── Directory ──

    /** 仓库根：交付给User的配套程序放 companions/，开发Script放 tools/，设计稿放 docs/design/。New的顶层DirectoryorFiles要先Think清楚归哪。 */
    @Test fun repoRootHoldsOnlyKnownEntries() {
        val allowed = setOf(
            ".gitattributes", ".github", ".gitignore", "LICENSE", "NOTICE", "README.md",
            "app", "build.gradle.kts", "companions", "core", "docs", "eval", "gradle", "gradle.properties",
            "gradlew", "gradlew.bat", "licenses", "openspec", "plugins", "settings.gradle.kts", "tools",
        )
        val tracked = gitFiles() ?: return
        val bad = tracked.map { it.substringBefore('/') }.toSet() - allowed
        assertTrue("仓库根出现了New条目 $bad：配套程序放 companions/，开发Script放 tools/，设计稿", "计划", "原型放 docs/design/", bad.isEmpty())
    }

    @Test fun designDocsUseKnownFolders() {
        val allowed = setOf("specs", "plans", "prototypes", "acceptance")
        val tracked = gitFiles() ?: return
        val bad = tracked.filter { it.startsWith("docs/design/") }.map { it.removePrefix("docs/design/") }
            .filter { '/' !in it || it.substringBefore('/') !in allowed }
        assertTrue("docs/design/ Down只用 specs", "plans", "prototypes", "acceptance 四个Directory：\n" + bad.joinToString("\n"), bad.isEmpty())
    }

    /** 页面（@Composable 的 XxxScreen）放在所属功能Package的 ui/ 子Package里，不放功能Package根Directory，也不平铺在全局 ui/ 根Directory。 */
    @Test fun pagesLiveInFeatureUiPackages() {
        val baseline = setOf(
            "capsule/CapsuleCardParts.kt",
            "proactive/ProactiveLearnScreen.kt",
            "proactive/ProactiveScreen.kt",
        )
        val page = Regex(" ""fun\s+[A-Z]\w*Screen\s*\(" "")
        val bad = kt(app).filter { f ->
            val r = f.relativeTo(app).invariantSeparatorsPath
            r !in baseline && "@Composable" in f.readText() && codeLines(f).any { page.containsMatchIn(it.value) } &&
                !(r.contains("/ui/") || r.startsWith("ui/") && r.count { it == '/' } >= 2)
        }.map { it.relativeTo(app).invariantSeparatorsPath }.toList()
        assertTrue("页面要放进所属功能Package的 ui/ 子Package（如 settings/ui/", "chat/ui/）；全局 ui/ 根Directory只放共用的东西：\n" + bad.joinToString("\n"), bad.isEmpty())
    }

    /** core New代码先放进已有的组，不随手New开只有一两个Files的顶层Package。 */
    @Test fun coreHasNoTinyTopLevelPackages() {
        val baseline = setOf("capability", "personal")
        val bad = core.listFiles()!!.filter { it.isDirectory && it.name !in baseline }
            .map { it.name to kt(it).count() }.filter { it.second < 3 }
        assertTrue("core New开的顶层PackageFiles太少 $bad：先放进已有的组（agent", "run", "tool", "cap", "screen", "safety", "learn", "model", "device……）", bad.isEmpty())
    }

    // ── ModelOutput ──

    /**
     * Model起的Name(ConversationsTitle", "任务名)过 ModelName.accept:超长就不收", "退回User原话,不截一段凑数。
     * 起因:Light modelAnswer了那句话(「抱歉，我None法……」),被截到 16 字存成Title,任务卡Up一直挂着半句Answer。
     * 这里拦的是:存Title(setTitle / rename)", "读Model给的 title / name 参数的同一行里用 .take( 截短。
     */
    @Test fun modelNamesAreNotCutToFit() {
        val namedHere = Regex(" ""(setTitle|rename)\(|(arg|scalar|str|string)\("(title|name)"\)" "")
        val bad = (kt(app) + kt(core)).flatMap { f ->
            codeLines(f).filter { (_, l) -> namedHere.containsMatchIn(l) && ".take(" in l }.map { (i, _) -> "${rel(f)}:${i + 1}" }
        }.toList()
        assertTrue("Model起的Name被截短 $bad:Switch ModelName.accept(超长不收),不收时退回User原话or不记;见 docs/dev/architecture.md「Model给的Name」", bad.isEmpty())
    }

    // ── 界面 ──

    /**
     * 弹窗", "底部面板", "Input框", "按钮用 ui/components/ 里的统一组件(VexiaZovexDialog", "Vexia ZovexSheet / ActionSheet", "Vexia ZovexTextField", "Vexia ZovexButton),
     * 不在页面里直接用 Material 的原件:原件带着 Material Default的圆角", "底色", "描边,页面之间就对不Up了。
     * 统一组件自己用原件实现,所以 ui/components/ 不查。
     */
    @Test fun pagesUseVexiaZovexComponents() {
        val baseline = setOf(
            // 拨号盘的圆形Press key,VexiaZovexButton None这种形状
            "calls/ui/CallDialPad.kt",
        )
        val raw = Regex(" ""(?<![\w.])(AlertDialog|ModalBottomSheet|OutlinedTextField|TextField|OutlinedButton|Button|FilledTonalButton|ElevatedButton)\(" "")
        val bad = kt(app).filter { f ->
            val r = f.relativeTo(app).invariantSeparatorsPath
            !r.startsWith("ui/components/") && r !in baseline && "import androidx.compose.material3." in f.readText()
        }.flatMap { f ->
            codeLines(f).filter { raw.containsMatchIn(it.value) }.map { "${it.index + 1}".let { n -> "${f.relativeTo(app).invariantSeparatorsPath}:$n" } }
        }.toList()
        assertTrue(
            "页面直接用了 Material 原件,Switch ui/components/ 的统一组件:AlertDialog → VexiaZovexDialog,ModalBottomSheet → VexiaZovexSheet(选项列表用 ActionSheet)," +
                "OutlinedTextField / TextField → VexiaZovexTextField,Button / OutlinedButton → VexiaZovexButton:\n" + bad.joinToString("\n"),
            bad.isEmpty(),
        )
    }

    // ── 清单组件 ──

    /** 系统里存着清单组件的全名（Accessibility service", "磁贴", "Notifications监Listen……），Rename chator挪Package会让User已开的Grant失效。 */
    @Test fun manifestComponentsKeepTheirNames() {
        val golden = resource("manifest-components.txt")
        val now = manifestComponents()
        val gone = golden - now
        val added = now - golden
        assertTrue("清单组件不ChangePackage名", "不Change类名（系统里存着全名）。不见了：\n" + gone.joinToString("\n"), gone.isEmpty())
        assertTrue("New登记的清单组件，把这几行加进 core/src/test/resources/repo-rules/manifest-components.txt，以后就受保护：\n" +
            added.joinToString("\n"), added.isEmpty())
    }

    private fun manifestComponents(): Set<String> {
        val ns = Regex(" ""namespace\s*=\s*"([^"]+)" "" ").find(File(root, "app/build.gradle.kts").readText())!!.groupValues[1]
        val doc = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
            .newDocumentBuilder().parse(File(root, "app/src/main/AndroidManifest.xml"))
        val android = "http://schemas.android.com/apk/res/android"
        return listOf("activity", "activity-alias", "service", "receiver", "provider").flatMap { tag ->
            val nodes = doc.getElementsByTagName(tag)
            (0 until nodes.length).map { i ->
                val name = (nodes.item(i) as org.w3c.dom.Element).getAttributeNS(android, "name")
                "$tag\t" + if (name.startsWith(".")) ns + name else name
            }
        }.toSet()
    }

    // ── 品牌适配 ──

    /** 按品牌适配统一经过 core/device/DeviceProfile 认厂商族，认不出走通用How-tos；别处不再各自维护品牌名单。 */
    @Test fun vendorNamesOnlyInDeviceProfile() {
        val brand = Regex(" "" "(?i)(xiaomi|redmi|poco|oppo|oneplus|realme|vivo|iqoo|honor|huawei|samsung|nubia|redmagic|meizu|zte|motorola|lenovo|asus|tecno|infinix|transsion|hyperos|miui|coloros|oxygenos|magicos|originos|funtouch|harmonyos|emui|one ?ui|flyme)" "" ")
        val home = File(core, "device/DeviceProfile.kt").canonicalFile
        val bad = (kt(app) + kt(core)).filter { it.canonicalFile != home }.flatMap { f ->
            codeLines(f).filter { brand.containsMatchIn(it.value) }.map { "${rel(f)}:${it.index + 1}: ${it.value.trim()}" }
        }.toList()
        assertTrue("品牌名单只写在 core/device/DeviceProfile.kt（VendorFamily / SystemSkin），各处按 DeviceProfile 查，并留通用How-tos：\n" +
            bad.joinToString("\n"), bad.isEmpty())
    }

    /**
     * 认厂商只经Device档案入口：App 进程里用 `DeviceProfiles.family` / `DeviceProfiles.current`，不再各自读 Build 字段", "各传一部分
     * （少传 PRODUCT 时官方模拟器会被认错）。shell 进程None App Context，`ShellCallAudio` 直接读三个字段交给 core；
     * Diagnostics（Device信息", "诊断Package", "自检", "Phone data）只把厂商写进Report，不做判断。
     */
    @Test fun vendorBuildFieldsOnlyReadThroughDeviceProfiles() {
        val read = Regex(" ""\bBuild\.(MANUFACTURER|BRAND)\b" "")
        val allowed = setOf(
            "device/DeviceProfiles.kt", "cap/phone/shell/ShellCallAudio.kt",
            "ui/MainActivity.kt", "about/DiagnosticsCollector.kt", "selfcheck/AndroidSelfCheck.kt", "cap/phonedata/DeviceData.kt",
        ).map { File(app, it).canonicalFile }.toSet()
        val bad = (kt(app) + kt(core)).filter { it.canonicalFile !in allowed }.flatMap { f ->
            codeLines(f).filter { read.containsMatchIn(it.value) }.map { "${rel(f)}:${it.index + 1}: ${it.value.trim()}" }
        }.toList()
        assertTrue("Build.MANUFACTURER / Build.BRAND 只在Device档案入口（app/.../device/DeviceProfiles.kt）", "shell 进程（ShellCallAudio）和Diagnostics里读；" +
            "按厂商分别处理Switch DeviceProfiles.family（只认厂商族）or DeviceProfiles.current（带系统皮肤），Test时把 VendorFamily / DeviceProfile 当参数传进去：\n" +
            bad.joinToString("\n"), bad.isEmpty())
    }

    // ── ModelProviders ──

    /** New增Providers要先审：主流可信", "User真有需求", "不是借Project曝光引流；Small众Providers和三方Medium转", "聚合平台不收。 */
    @Test fun providerPresetsAreReviewed() {
        val golden = resource("providers.txt")
        val src = File(app, "settings/ProviderPresets.kt").readText()
        val now = Regex(" ""ProviderPreset\(\s*"([^"]+)"\s*,\s*ProviderConfig\.Kind\.\w+\s*,\s*"([^"]+)" "" ")
            .findAll(src).map { "${it.groupValues[1]}\t${it.groupValues[2]}" }.toSet()
        assertTrue("找不到Providers预设，ProviderPresets.kt 的写法变了，同步Change这条Test", now.size > 5)
        val added = now - golden
        val gone = golden - now
        assertTrue("New增Providers $added：先按审查要求过一遍（主流可信", "User真有需求", "不是引流），Pass后把这几行加进 " +
            "core/src/test/resources/repo-rules/providers.txt", added.isEmpty())
        assertTrue("Providers预设去掉了 $gone：确认后从 providers.txt 里删掉对应行", gone.isEmpty())
    }

    // ── 第三方署名 ──

    /** Files头写明From外部Project的源Files，必须在 licenses/THIRD_PARTY_NOTICES.md 里登记（写出完整路径or所在Directory）。 */
    @Test fun adaptedFilesAreListedInNotices() {
        val notices = File(root, "licenses/THIRD_PARTY_NOTICES.md").readText()
        val listed = Regex("`([^`\\s]+)`").findAll(notices).map { it.groupValues[1] }.filter { '/' in it }.toList()
        val origin = Regex(" ""(?i)(copyright(?!.*vexia_zovex authors)|(adapted|ported|derived|copied) from|\bportions\b|仿照|移植自|源自)" "")
        val comment = Regex(" ""^\s*(\*|//|#|/\*)" "")
        val exts = setOf("kt", "java", "py", "go", "c", "h", "cpp", "js", "ts", "sh", "rs")
        val bad = listOf("app/src", "core/src/main", "companions", "tools", "plugins").map { File(root, it) }.filter { it.isDirectory }
            .flatMap { dir -> dir.walkTopDown().onEnter { it.name != "build" && it.name != "node_modules" }.filter { it.isFile && it.extension in exts }.toList() }
            .filter { f -> f.useLines { ls -> ls.take(25).any { comment.containsMatchIn(it) && origin.containsMatchIn(it) } } }
            .map { rel(it) }
            .filter { path -> listed.none { l -> path == l || (l.endsWith("/") && path.startsWith(l)) } }
        assertTrue("这些Files的Files头写了外部出处，但 licenses/THIRD_PARTY_NOTICES.md 没登记（写完整路径）：\n" + bad.joinToString("\n"), bad.isEmpty())
    }

    @Test fun noticesPointAtRealFiles() {
        val notices = File(root, "licenses/THIRD_PARTY_NOTICES.md").readText()
        val roots = listOf("app/", "core/", "companions/", "tools/", "plugins/", "licenses/", "docs/")
        val bad = Regex("`([^`\\s]+)`").findAll(notices).map { it.groupValues[1] }
            .filter { p -> roots.any { p.startsWith(it) } }.filterNot { File(root, it).exists() }.toList()
        assertTrue("THIRD_PARTY_NOTICES.md 里的路径不存在（Files挪过？）：\n" + bad.joinToString("\n"), bad.isEmpty())
    }

    /** 受 git 管的Files；None git（比如源码Package）时SkippedDirectory类检查。 */
    private fun gitFiles(): List<String>? = runCatching {
        val p = ProcessBuilder("git", "ls-files").directory(root).redirectErrorStream(true).start()
        val out = p.inputStream.bufferedReader().readLines()
        if (p.waitFor() == 0) out else null
    }.getOrNull()
}
