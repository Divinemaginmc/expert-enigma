package com.wangzan101.vexia_zovex.eval

import android.hardware.display.DisplayManager
import android.util.DisplayMetrics
import android.view.Display
import androidx.test.platform.app.InstrumentationRegistry
import com.wangzan101.vexia_zovex.cap.phone.a11y.AndroidScreen
import com.wangzan101.vexia_zovex.cap.phone.a11y.DeviceSupport
import com.wangzan101.vexia_zovex.core.eval.APP_CAPABILITIES
import com.wangzan101.vexia_zovex.core.eval.AppCapabilities
import com.wangzan101.vexia_zovex.core.eval.Checks
import com.wangzan101.vexia_zovex.core.eval.PROBE_ALLOWLIST
import com.wangzan101.vexia_zovex.core.screen.uistate.ActionResult
import com.wangzan101.vexia_zovex.cap.phone.display.AgentDisplay
import com.wangzan101.vexia_zovex.core.cap.web.WebUrlPolicy
import com.wangzan101.vexia_zovex.cap.web.PageScript
import com.wangzan101.vexia_zovex.cap.web.WebHost
import com.wangzan101.vexia_zovex.cap.web.WebSites
import com.wangzan101.vexia_zovex.cap.web.WebTab
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import java.io.File

/**
 * 评测器自己对Device的Read onlyView:白名单探针", "前置条件", "任务Until后在Virtual displayUp开 App 找字。
 * [sh] 以 shell 身份执行命令;[loggedIn] 是人工Mark「Signed in」的Package名列表Files(一行一个Package名)。
 */
class EvalProbes(private val sh: (String) -> String, private val loggedIn: File) {

    /** 只执行 [PROBE_ALLOWLIST] 里的命令;任务Files写不进任意命令。 */
    fun run(name: String): String {
        val cmd = PROBE_ALLOWLIST[name] ?: error("probe not in allowlist: $name")
        return sh(cmd).trim()
    }

    /**
     * This phoneUp能处理某类事的 App(见 [APP_CAPABILITIES]):按Standard Intent 查,Default处理的排在前面。
     * 命令只由Capabilities表拼出,任务Files写不进去。NoneStandard Intent 的CapabilitiesBack空。
     */
    fun appCandidates(capability: String): List<String> = APP_CAPABILITIES[capability].orEmpty()
        .flatMap { i -> AppCapabilities.commands(i).flatMap { cmd -> AppCapabilities.packagesIn(runCatching { sh(cmd) }.getOrDefault(" ")) } }
        .distinct()

    /**
     * `installed:<Package名>`", "`app:<Capabilities>`", "`signedIn:<Package名or网站>`(旧写法 `login:<Package名>`", "`site:<主机名>`)。
     * Sign in态:网站只认站点登记表里「User在 Vexia Zovex 里Sign in过」的(在Settings「网站Sign in」里Sign in过);App 只认人工Mark([loggedIn]),
     * 评测器不替User判断 App 的Sign in态(None对All apps 都可靠的探法)。没Sign in的题Skipped,原因写「未Sign in」。
     */
    fun requirementMet(req: String): Pair<Boolean, String> {
        val kind = req.substringBefore(':')
        val pkg = req.substringAfter(':', " ")
        when (kind) {
            "site" -> return siteSignedIn(pkg)?.let { if (it) true to " " else false to "未Sign in:$pkg None在Settings「网站Sign in」里Sign in过" }
                ?: (false to "前置条件写法不对:$req")
            "signedIn" -> return if (siteSignedIn(pkg) == true || appMarked(pkg)) true to " "
                else false to "未Sign in:$pkg(网站要在Settings「网站Sign in」里Sign in过,App 要Mark在 ${loggedIn.name} 里)"
            "app" -> return if (appCandidates(pkg).isNotEmpty()) true to " " else false to "This phoneUpNone能处理「$pkg」的 App"
        }
        if (!PACKAGE.matches(pkg)) return false to "前置条件写法不对:$req"
        return when (kind) {
            "installed" ->
                if (sh("pm path $pkg").contains("package:")) true to " " else false to "没装 $pkg"
            "login" -> if (appMarked(pkg)) true to " " else false to "未Sign in:$pkg NoneMark为Signed in(${loggedIn.name})"
            else -> false to "不认识的前置条件:$req"
        }
    }

    /** 人工Mark为Signed in的 App(一行一个Package名)。 */
    private fun appMarked(pkg: String) = runCatching { loggedIn.readLines().map { it.trim() } }.getOrDefault(emptyList()).contains(pkg)

    /** 网站在Settings「网站Sign in」里Sign in过:同一个可注册域名才算(认不出可注册域名时要主机名完全相同);写法不是网站时为 null。 */
    private fun siteSignedIn(site: String): Boolean? {
        val host = WebUrlPolicy.host("https://$site") ?: return null
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val want = WebUrlPolicy.registrable(host) ?: host
        return WebSites.registry(ctx).list().any { it.loggedInByUser && (WebUrlPolicy.registrable(it.host) ?: it.host) == want }
    }

    /** 在一块NewVirtual displayUp冷启动 [pkg](or用它Open深链接),Reading the screen直到看到 [text] or超时。 */
    suspend fun screenHas(pkg: String, text: String, deepLink: String?): Boolean {
        require(PACKAGE.matches(pkg)) { "bad package: $pkg" }
        val shell = DeviceSupport.shell()
        val metrics = DisplayMetrics().also {
            InstrumentationRegistry.getInstrumentation().targetContext.getSystemService(DisplayManager::class.java)
                .getDisplay(Display.DEFAULT_DISPLAY).getRealMetrics(it)
        }
        val display = AgentDisplay(shell, metrics.widthPixels, metrics.heightPixels, metrics.densityDpi, InstrumentationRegistry.getInstrumentation().targetContext.getSystemService(android.hardware.display.DisplayManager::class.java))
        try {
            val screen = AndroidScreen(DeviceSupport.service(), shell, DeviceSupport.ready(display))
            if (deepLink == null) {
                if (screen.openApp(pkg, cold = true) !is ActionResult.Ok) return false
            } else {
                // 链接只当Data传给 am,不能带引号拼出别的命令
                require('\'' !in deepLink && '\n' !in deepLink) { "bad deep link" }
                sh("am start --display ${display.displayId} -a android.intent.action.VIEW -d '$deepLink' -p $pkg")
            }
            val end = System.currentTimeMillis() + SCREEN_WAIT_MS
            val opened = mutableSetOf<String>()
            while (true) {
                val shot = screen.snapshot()
                val names = shot.elements.map { it.name }
                if (Checks.screenShows(names, text)) return true
                // 列表里只Show了前一截:点进去View full text,看完退回列表,每一项至多点一次;总时限照样算
                val cut = Checks.truncatedAt(names, text).map { shot.elements[it] }.firstOrNull { it.name !in opened }
                if (cut != null && opened.size < MAX_OPENED && System.currentTimeMillis() <= end) {
                    opened += cut.name
                    if (screen.tapRef(cut.ref, shot.snapshotId) !is ActionResult.Ok) continue
                    if (insideShows(screen, text)) return true
                    // 只有真Use了一页才退回;点了没反应时按Back会退出这个 App
                    if (screen.snapshot().elements.map { it.name } != names) {
                        screen.back()
                        delay(800)
                    }
                    continue
                }
                if (System.currentTimeMillis() > end) return false
                delay(500)
            }
        } finally {
            display.release()
        }
    }

    /** 点开以后的那一页 [INSIDE_WAIT_MS] 内出现了完整的 [text]。 */
    private suspend fun insideShows(screen: AndroidScreen, text: String): Boolean {
        val end = System.currentTimeMillis() + INSIDE_WAIT_MS
        while (System.currentTimeMillis() < end) {
            delay(500)
            if (Checks.screenShows(screen.snapshot().elements.map { it.name }, text)) return true
        }
        return false
    }

    /**
     * 在一个New的Background page标签里Open [url],读整页Text(至多 [WEB_PAGES] 段),找 [text](Ignore空白)。
     * 用 vexia_zovex WebConfiguring,Sign inStatus和 Agent 用的一样。
     */
    suspend fun webHas(url: String, text: String): Boolean {
        require(WebUrlPolicy.checkNavigable(url) == null) { "bad url: $url" }
        val instr = InstrumentationRegistry.getInstrumentation()
        val ctx = instr.targetContext
        val metrics = DisplayMetrics().also {
            ctx.getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY).getRealMetrics(it)
        }
        lateinit var host: WebHost
        lateinit var tab: WebTab
        withContext(Dispatchers.Main) {
            host = WebHost(ctx, metrics.widthPixels, metrics.heightPixels, metrics.densityDpi)
            tab = WebTab(ctx, "probe", "eval", EvalSites.loaders(instr.context))
            host.attach(tab)
        }
        try {
            tab.load(url)
            val page = PageScript(tab)
            page.install()
            val want = text.replace(WS, " ")
            var offset = 0
            repeat(WEB_PAGES) {
                val o = runCatching { Json.parseToJsonElement(page.readPage(30_000, offset)).jsonObject }.getOrNull() ?: return false
                val got = (o["text"] as? JsonPrimitive)?.content.orEmpty().replace(WS, " ")
                if (want in got) return true
                offset = (o["nextOffset"] as? JsonPrimitive)?.intOrNull ?: return false
            }
            return false
        } finally {
            withContext(Dispatchers.Main + NonCancellable) {
                tab.destroy()
                host.close()
            }
        }
    }

    private companion object {
        const val WEB_PAGES = 5
        val PACKAGE = Regex("^[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z0-9_]+)+$")
        val WS = Regex("\\s+")
        const val SCREEN_WAIT_MS = 10_000L
        /** 列表里截断的项至多点开几个。 */
        private const val MAX_OPENED = 3
        private const val INSIDE_WAIT_MS = 5_000L
    }
}
