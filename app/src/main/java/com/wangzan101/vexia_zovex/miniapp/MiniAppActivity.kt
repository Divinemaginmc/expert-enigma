package com.wangzan101.vexia_zovex.miniapp

import com.wangzan101.vexia_zovex.diag.VexiaZovexLog
import android.app.ActivityManager
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.util.Log
import android.view.ContextThemeWrapper
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityNodeProvider
import android.webkit.ConsoleMessage
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.lifecycleScope
import com.wangzan101.vexia_zovex.BuildConfig
import com.wangzan101.vexia_zovex.VexiaZovexApp
import com.wangzan101.vexia_zovex.R
import com.wangzan101.vexia_zovex.capsule.CapsuleLauncher
import com.wangzan101.vexia_zovex.capsule.LaunchEntry
import com.wangzan101.vexia_zovex.capsule.LaunchSlot
import com.wangzan101.vexia_zovex.capsule.launchIcon
import com.wangzan101.vexia_zovex.chat.ui.ChatCopy
import com.wangzan101.vexia_zovex.core.miniapp.MiniAppEntry
import com.wangzan101.vexia_zovex.core.miniapp.MiniAppManifest
import com.wangzan101.vexia_zovex.core.miniapp.MiniAppStore
import com.wangzan101.vexia_zovex.core.miniapp.Suggestion
import com.wangzan101.vexia_zovex.i18n.AppLanguage
import com.wangzan101.vexia_zovex.miniapp.ui.MiniAppFeedsSheet
import com.wangzan101.vexia_zovex.miniapp.ui.MiniAppLogSheet
import com.wangzan101.vexia_zovex.miniapp.ui.MiniAppMenuItem
import com.wangzan101.vexia_zovex.miniapp.ui.MiniAppScaffold
import com.wangzan101.vexia_zovex.miniapp.ui.MiniAppVersionsSheet
import com.wangzan101.vexia_zovex.settings.FeatureFlags
import com.wangzan101.vexia_zovex.task.TaskService
import com.wangzan101.vexia_zovex.ui.MainActivity
import com.wangzan101.vexia_zovex.ui.components.ActionSheet
import com.wangzan101.vexia_zovex.ui.components.VexiaZovexDialog
import com.wangzan101.vexia_zovex.ui.components.SheetAction
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexIcons
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexRadius
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexTheme
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexType
import com.wangzan101.vexia_zovex.ui.theme.animationsOff
import com.wangzan101.vexia_zovex.ui.theme.appearanceDark
import com.wangzan101.vexia_zovex.ui.theme.systemBarsFor
import com.wangzan101.vexia_zovex.ui.viewer.FileViewer
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * 一个Mini apps的界面（设计稿 §8）：外框是 [MiniAppScaffold]，里面一个 WebView 跑CurrentVersions的页面，页面经 [MiniAppBridge] 用Data。
 * 每个Mini apps在Recent任务里各占一格（intent 按 id 区分）；Mini apps不在了就Notes一句关掉。
 * 存了NewVersions", "深浅色orAccent color变了", "渲染进程没了都New codeNew的 WebView；Data变了只Notifications页面重查。
 */
class MiniAppActivity : ComponentActivity() {
    private val mini by lazy { MiniApps.get(this) }
    private lateinit var appId: String

    /** onResume 时加一：回到前台重读登记（建议可能在Background起草OK了）。 */
    private var resumes by mutableIntStateOf(0)

    private var picking: CompletableDeferred<Uri?>? = null
    private val picker = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        picking?.complete(uri)
        picking = null
    }

    // 安卓 12 及以前套Up App 里选的Language;13 起系统自己套
    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(AppLanguage.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val entry = intent.getStringExtra(EXTRA_APP)?.let(mini.store::entry)
        if (entry == null) {
            gone()
            return
        }
        appId = entry.id
        setTaskDescription(ActivityManager.TaskDescription(entry.name))
        // 「RecentUse」：Open就算用过（页面里每次取数由Port按分钟节流地Refresh）
        lifecycleScope.launch(Dispatchers.IO) { runCatching { mini.store.update(appId) { it.copy(usedMs = mini.store.clock()) } } }
        setContent {
            val dark = appearanceDark()
            LaunchedEffect(dark) { systemBarsFor(dark) }
            VexiaZovexTheme(dark = dark, reduceMotion = animationsOff(this)) {
                Screen(entry, dark)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        resumes++
    }

    override fun onDestroy() {
        picking?.complete(null)
        super.onDestroy()
    }

    /** 打不开了(桌面Fast捷方式", "胶囊那格还在,Mini apps已经删了):SpeakThis mini app is no longer available。 */
    private fun gone() {
        Toast.makeText(this, R.string.miniapp_unavailable, Toast.LENGTH_SHORT).show()
        finishAndRemoveTask()
    }

    @Composable
    private fun Screen(first: MiniAppEntry, dark: Boolean) {
        var entry by remember { mutableStateOf(first) }
        val version = mini.changes.collectAsState().value[appId]
        LaunchedEffect(version, resumes) {
            val now = withContext(Dispatchers.IO) { mini.store.entry(appId) }
            if (now == null) gone() else entry = now
        }
        LaunchedEffect(entry.name) { setTaskDescription(ActivityManager.TaskDescription(entry.name)) }
        val look = look()
        MiniAppScaffold(
            title = entry.name,
            suggestion = entry.suggestions.firstOrNull(),
            menu = menuItems(entry),
            onBack = ::finish,
            onAsk = { askVexiaZovex(entry.name) },
            onEdit = ::openIteration,
            onAccept = ::acceptSuggestion,
            onDismiss = { s -> dropSuggestion(s) { entry = it } },
        ) {
            Page(entry.version, dark, look)
        }
        capsulePick?.let { pick ->
            ActionSheet(getString(R.string.miniapp_capsule_pick), pick.actions, onDismiss = { capsulePick = null })
        }
        when (manage) {
            Manage.Feeds -> MiniAppFeedsSheet(appId) { manage = null }
            Manage.Versions -> MiniAppVersionsSheet(appId) { manage = null }
            Manage.Log -> MiniAppLogSheet(appId) { manage = null }
            Manage.Delete -> DeleteDialog(entry.name)
            Manage.Export -> ActionSheet(
                getString(R.string.miniapp_menu_export),
                listOf(
                    // No data included在前，是Default
                    SheetAction(getString(R.string.miniapp_export_plain), VexiaZovexIcons.Share) { export(withData = false) },
                    SheetAction(getString(R.string.miniapp_export_with_data), VexiaZovexIcons.Archive) { askExportData() },
                ),
                onDismiss = { if (manage == Manage.Export) manage = null },
            )
            null -> Unit
        }
        exportRows?.let { ExportDataDialog(it) }
    }

    /** Menu里Open的管理页（Task 23）；同一Time一个。 */
    private enum class Manage { Feeds, Versions, Log, Delete, Export }

    private var manage by mutableStateOf<Manage?>(null)

    /**
     * 顶栏Menu：Data source", "Versions", "Change log（Task 23），Export（Task 25），Add to home screen", "Pin to capsule（Task 21），Delete（Task 23）放Last。
     */
    private fun menuItems(entry: MiniAppEntry): List<MiniAppMenuItem> = listOf(
        MiniAppMenuItem(getString(R.string.miniapp_menu_feeds), VexiaZovexIcons.Refresh, "miniapp-menu-feeds") { manage = Manage.Feeds },
        MiniAppMenuItem(getString(R.string.miniapp_menu_versions), VexiaZovexIcons.Archive, "miniapp-menu-versions") { manage = Manage.Versions },
        MiniAppMenuItem(getString(R.string.miniapp_menu_log), VexiaZovexIcons.Lines, "miniapp-menu-log") { manage = Manage.Log },
        MiniAppMenuItem(getString(R.string.miniapp_menu_export), VexiaZovexIcons.Share, "miniapp-menu-export") { manage = Manage.Export },
        MiniAppMenuItem(getString(R.string.miniapp_add_to_home), VexiaZovexIcons.Desktop, "miniapp-menu-home") { addToHome(entry) },
        MiniAppMenuItem(getString(R.string.miniapp_pin_capsule), VexiaZovexIcons.Pin, "miniapp-menu-capsule") { pinToCapsule(entry) },
        MiniAppMenuItem(getString(R.string.miniapp_menu_delete), VexiaZovexIcons.Trash, "miniapp-menu-delete", destructive = true) { manage = Manage.Delete },
    )

    // ---- Delete ----

    /** Delete前问一句（不能Restore）；删的时候按钮点不了。 */
    @Composable
    private fun DeleteDialog(name: String) {
        var deleting by remember { mutableStateOf(false) }
        VexiaZovexDialog(
            onDismissRequest = { if (!deleting) manage = null },
            modifier = Modifier.testTag("miniapp-delete"),
            title = { Text(getString(R.string.miniapp_delete_title, name)) },
            text = { Text(getString(R.string.miniapp_delete_body)) },
            confirmButton = {
                TextButton(
                    { if (!deleting) { deleting = true; delete(name) } },
                    Modifier.testTag("miniapp-delete-yes"), enabled = !deleting,
                ) { Text(getString(R.string.miniapp_menu_delete), color = VexiaZovexTheme.colors.bad) }
            },
            dismissButton = { TextButton({ manage = null }, enabled = !deleting) { Text(getString(R.string.cancel)) } },
        )
    }

    /** User确认后在Background删（[MiniApps.delete]：计划", "桌面Fast捷方式", "胶囊那格", "存储），删完关掉这一页和它的Recent任务格子。 */
    private fun delete(name: String) {
        lifecycleScope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching { mini.delete(appId) }.onFailure { VexiaZovexLog.w(TAG, "delete $appId", it) }.isSuccess
            }
            manage = null
            if (!ok) {
                Toast.makeText(this@MiniAppActivity, R.string.miniapp_delete_failed, Toast.LENGTH_SHORT).show()
                return@launch
            }
            Toast.makeText(this@MiniAppActivity, getString(R.string.miniapp_deleted, name), Toast.LENGTH_SHORT).show()
            finishAndRemoveTask()
        }
    }

    // ---- Export ----

    /** Export with data的确认框里Speak的总行数；null 时不Show。 */
    private var exportRows by mutableStateOf<Int?>(null)

    private var exporting = false

    /** Export with data前先在Background数一数有多少条，再问一句（Data和里面的链接都会给出去）。 */
    private fun askExportData() {
        manage = null
        lifecycleScope.launch {
            val rows = withContext(Dispatchers.IO) {
                runCatching { MiniAppTransfer.dataRows(this@MiniAppActivity, appId) }.onFailure { VexiaZovexLog.w(TAG, "count rows of $appId", it) }.getOrNull()
            }
            if (rows == null) Toast.makeText(this@MiniAppActivity, R.string.miniapp_export_failed, Toast.LENGTH_SHORT).show()
            else exportRows = rows
        }
    }

    @Composable
    private fun ExportDataDialog(rows: Int) {
        VexiaZovexDialog(
            onDismissRequest = { exportRows = null },
            modifier = Modifier.testTag("miniapp-export-data"),
            title = { Text(getString(R.string.miniapp_export_data_title)) },
            text = { Text(getString(R.string.miniapp_export_data_body, rows)) },
            confirmButton = {
                TextButton({ exportRows = null; export(withData = true) }, Modifier.testTag("miniapp-export-data-yes")) {
                    Text(getString(R.string.miniapp_export_data_confirm))
                }
            },
            dismissButton = { TextButton({ exportRows = null }) { Text(getString(R.string.cancel)) } },
        )
    }

    /** 在Background打Package（[MiniAppTransfer.export]），成了交给系统的Share面板；超出Up限Speak清楚。 */
    private fun export(withData: Boolean) {
        manage = null
        if (exporting) return
        exporting = true
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { MiniAppTransfer.export(this@MiniAppActivity, appId, withData) } }
            exporting = false
            result.onSuccess { uri ->
                // Share面板里不列 Vexia Zovex 自己的「Add mini app」：Export的Files在 Vexia Zovex 自己的Content提供方里，那边按设计不收（防借刀）
                val self = listOf(ComponentName(this@MiniAppActivity, MiniAppImportActivity::class.java))
                FileViewer.share(this@MiniAppActivity, uri, uri.lastPathSegment.orEmpty(), exclude = self)
            }.onFailure { e ->
                VexiaZovexLog.w(TAG, "export $appId", e)
                val text = if (e is MiniAppTransfer.TooLarge) R.string.miniapp_export_too_large else R.string.miniapp_export_failed
                Toast.makeText(this@MiniAppActivity, text, Toast.LENGTH_LONG).show()
            }
        }
    }

    // ---- Add to home screen", "Pin to capsule ----

    /** 「Add to home screen」:Background读图标,请桌面加Fast捷方式;桌面接了请求就Remember放过(删Mini apps时按它停用)。桌面Not supported时Notes一句。 */
    private fun addToHome(entry: MiniAppEntry) {
        lifecycleScope.launch {
            val icon = withContext(Dispatchers.IO) { MiniAppShortcuts.icon(mini.store, entry.id) }
            if (!MiniAppShortcuts.pin(this@MiniAppActivity, entry, icon)) {
                Toast.makeText(this@MiniAppActivity, R.string.miniapp_shortcut_failed, Toast.LENGTH_SHORT).show()
                return@launch
            }
            withContext(Dispatchers.IO) { runCatching { mini.store.update(entry.id) { it.copy(shortcut = true) } } }
        }
    }

    /** 「Pin to capsule」选哪一格Use掉:四格各一项(Name", "图标和Settings › Capsule shortcuts里一样)。 */
    private class CapsulePick(val actions: List<SheetAction>)

    private var capsulePick by mutableStateOf<CapsulePick?>(null)

    /**
     * 「Pin to capsule」:已经在四格里就Speak一句;否则列出四格让User挑一格Use成这个Mini apps,和Settings里Use一格同一条路
     * ([CapsuleLauncher.replace] 后存进 [FeatureFlags.setCapsuleSlots]),胶囊那边跟着变。格子的Name在Background读。
     */
    private fun pinToCapsule(entry: MiniAppEntry) {
        val flags = FeatureFlags.get(this)
        val mine = LaunchSlot(LaunchEntry.MiniApp, entry.id)
        val slots = flags.capsuleSlots()
        if (mine in slots) {
            Toast.makeText(this, R.string.miniapp_capsule_already, Toast.LENGTH_SHORT).show()
            return
        }
        lifecycleScope.launch {
            val labels = withContext(Dispatchers.IO) { slotLabels(slots) }
            capsulePick = CapsulePick(slots.mapIndexed { index, slot ->
                SheetAction(labels[index], launchIcon(slot.entry)) {
                    val now = flags.capsuleSlots()
                    // 挑的时候四格可能在Settings里Change过:按此刻的四格Use;已经钉Up了就不重复
                    if (mine !in now) flags.setCapsuleSlots(CapsuleLauncher.replace(now, index, mine))
                    Toast.makeText(this@MiniAppActivity, R.string.miniapp_capsule_pinned, Toast.LENGTH_SHORT).show()
                }
            })
        }
    }

    /** 四格各自的Name:Saved tasks用Title", "Mini apps用Name(都读盘,Background调);找不到时用入口的通用Name。 */
    private fun slotLabels(slots: List<LaunchSlot>): List<String> {
        val app = applicationContext as? VexiaZovexApp
        val saved = if (slots.none { it.entry == LaunchEntry.Saved }) emptyList()
        else app?.recommendedTasks?.run {
            ensureLoaded(seed = { ChatCopy.recommendationSeeds() }, retired = { ChatCopy.retiredRecommendationSeeds(applicationContext) })
            tasks.value
        }.orEmpty()
        val names = if (slots.none { it.entry == LaunchEntry.MiniApp }) emptyMap()
        else runCatching { mini.store.list().associate { it.id to it.name } }.getOrDefault(emptyMap())
        return slots.map { slot ->
            when (slot.entry) {
                LaunchEntry.Saved -> saved.firstOrNull { it.id == slot.taskId }?.title
                LaunchEntry.MiniApp -> names[slot.taskId]
                else -> null
            } ?: CapsuleLauncher.label(slot.entry)
        }
    }

    /** Current主题给页面的颜色", "圆角", "字体（`--vexia_zovex-*`）与组件里的固定Text（`window.vexia_zovexStrings`）。 */
    @Composable
    private fun look(): MiniAppWebSetup.Look {
        val c = VexiaZovexTheme.colors
        return remember(c.bg, c.ink, c.accent) {
            MiniAppWebSetup.Look(
                vars = mapOf(
                    "--vexia_zovex-bg" to css(c.bg),
                    "--vexia_zovex-fg" to css(c.ink),
                    "--vexia_zovex-accent" to css(c.accent),
                    "--vexia_zovex-radius" to "${VexiaZovexRadius.Chip.value.toInt()}px",
                    "--vexia_zovex-font" to "system-ui, sans-serif",
                ),
                strings = STRINGS.mapValues { getString(it.value) },
            )
        }
    }

    @Composable
    private fun Page(version: Int, dark: Boolean, look: MiniAppWebSetup.Look) {
        var generation by remember { mutableIntStateOf(0) }
        val manifest = remember(version) { runCatching { mini.store.manifest(appId) }.onFailure { VexiaZovexLog.w(TAG, "manifest of $appId", it) }.getOrNull() }
        if (manifest == null) {
            Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                Text(getString(R.string.miniapp_ui_load_failed), style = VexiaZovexType.Body, color = VexiaZovexTheme.colors.ink2)
            }
            return
        }
        val bg = VexiaZovexTheme.colors.bg
        key(version, look, generation) {
            AndroidView(
                factory = { newPage(manifest, dark, look, bg) { generation++ } },
                modifier = Modifier.fillMaxSize(),
                onRelease = { it.release() },
            )
        }
    }

    /**
     * New一个页面的 WebView。用深色or浅色主题的 context 建：页面里 prefers-color-scheme 跟着 App 的AppearanceSettings，
     * 而不是系统的（组件库的线", "图表色按它分深浅）。
     */
    private fun newPage(manifest: MiniAppManifest, dark: Boolean, look: MiniAppWebSetup.Look, bg: Color, onGone: () -> Unit): PageView {
        val theme = if (dark) android.R.style.Theme_DeviceDefault_NoActionBar else android.R.style.Theme_DeviceDefault_Light_NoActionBar
        val web = PageView(ContextThemeWrapper(this, theme))
        web.setBackgroundColor(bg.toArgb())
        val bridge = MiniAppBridge(
            appId, mini.port, web.scope, post = web::post, ui = screen,
            scriptsAvailable = mini.host::scriptsAvailable, page = web.touch,
        )
        bridge.watch(mini.changes)
        MiniAppWebSetup.install(web, appId, mini.store.uiDir(appId), manifest, bridge, probeMode = false, look = look, onRenderGone = onGone)
        if (BuildConfig.DEBUG) web.webChromeClient = ConsoleToLog(appId)
        web.loadUrl(MiniAppWebSetup.entryUrl(manifest))
        return web
    }

    /**
     * Mini apps页面的 WebView：桥的协程跟着它走，拆掉时一起Cancel。
     * User真的点这个页面时记进 [touch]（页面发起 ask_vexia_zovex 要它，见 [PageTouch]）：手指按Down", "抬起，
     * 确认键（外接键盘", "方向键），Accessibility service（TalkBack 双击）点页面里的元素。页面Script造不出这几样。
     */
    private class PageView(context: Context) : WebView(context) {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val touch = PageTouch()
        private var released = false
        private var a11y: ClickNoting? = null

        override fun dispatchTouchEvent(event: MotionEvent): Boolean {
            // 按Down", "抬起都算：页面的Tap处理在抬起后跑，也有页面在 touchstart", "pointerdown 里就调桥
            if (event.actionMasked == MotionEvent.ACTION_DOWN || event.actionMasked == MotionEvent.ACTION_UP) touch.touched()
            return super.dispatchTouchEvent(event)
        }

        override fun dispatchKeyEvent(event: KeyEvent): Boolean {
            if (event.keyCode in CONFIRM_KEYS) touch.touched()
            return super.dispatchKeyEvent(event)
        }

        /** 页面里的元素是 WebView 的虚拟节点，None障碍Tap不经触摸事件，走这个 provider 的 performAction。 */
        override fun getAccessibilityNodeProvider(): AccessibilityNodeProvider? {
            val inner = super.getAccessibilityNodeProvider() ?: return null
            a11y?.takeIf { it.inner === inner }?.let { return it }
            return ClickNoting(inner, touch).also { a11y = it }
        }

        /** 把Script交回主线程执行；已拆掉就不执行。 */
        fun post(script: String) {
            post { if (!released) evaluateJavascript(script, null) }
        }

        fun release() {
            if (released) return
            released = true
            scope.cancel()
            stopLoading()
            destroy()
        }
    }

    /** 原样转给 WebView 自己的 provider，只在None障碍Tap时先记一Down点按。 */
    private class ClickNoting(val inner: AccessibilityNodeProvider, private val touch: PageTouch) : AccessibilityNodeProvider() {
        override fun createAccessibilityNodeInfo(virtualViewId: Int): AccessibilityNodeInfo? = inner.createAccessibilityNodeInfo(virtualViewId)

        override fun addExtraDataToAccessibilityNodeInfo(virtualViewId: Int, info: AccessibilityNodeInfo, extraDataKey: String, arguments: Bundle?) =
            inner.addExtraDataToAccessibilityNodeInfo(virtualViewId, info, extraDataKey, arguments)

        override fun findAccessibilityNodeInfosByText(text: String, virtualViewId: Int): MutableList<AccessibilityNodeInfo>? =
            inner.findAccessibilityNodeInfosByText(text, virtualViewId)

        override fun findFocus(focus: Int): AccessibilityNodeInfo? = inner.findFocus(focus)

        override fun performAction(virtualViewId: Int, action: Int, arguments: Bundle?): Boolean {
            if (action == AccessibilityNodeInfo.ACTION_CLICK) touch.touched()
            return inner.performAction(virtualViewId, action, arguments)
        }
    }

    /** 调试Package里把页面的控制台Output记进日志（真机核对用）；正式Package不记，页面里可能有User的Data。 */
    private class ConsoleToLog(private val appId: String) : WebChromeClient() {
        override fun onConsoleMessage(m: ConsoleMessage): Boolean {
            Log.i(TAG, "$appId console ${m.messageLevel()}: ${m.message()} (${m.sourceId()}:${m.lineNumber()})")
            return true
        }
    }

    // ---- 顶栏与建议条 ----

    /** 「问 Vexia Zovex」：主界面开一个New chat，Input框预填「关于<Name>：」。 */
    private fun askVexiaZovex(name: String) {
        startActivity(
            Intent(this, MainActivity::class.java).putExtra(MainActivity.EXTRA_DRAFT_TEXT, getString(R.string.miniapp_ask_about, name)),
        )
    }

    /** 「Edit」：Open绑定的Conversations（None就New开一个并绑Up，§11.2）。 */
    private fun openIteration() {
        lifecycleScope.launch {
            val conversation = withContext(Dispatchers.IO) { mini.conversationFor(appId) } ?: return@launch gone()
            openConversation(conversation)
        }
    }

    /** 建议的「OK」：在绑定的Conversations里把建议的目标当User的话Send去，再Open那个Conversations；这条建议处理掉了。 */
    private fun acceptSuggestion(s: Suggestion) {
        lifecycleScope.launch {
            val conversation = withContext(Dispatchers.IO) {
                mini.conversationFor(appId)?.also { removeSuggestion(s) }
            } ?: return@launch gone()
            TaskService.start(this@MiniAppActivity, s.goal, conversation)
            openConversation(conversation)
        }
    }

    /** 建议的「None」：删掉这一条；起草Time（drafted）不动，同样的信号 7 days内不再起草。 */
    private fun dropSuggestion(s: Suggestion, shown: (MiniAppEntry) -> Unit) {
        lifecycleScope.launch {
            val now = withContext(Dispatchers.IO) {
                removeSuggestion(s)
                mini.store.entry(appId)
            } ?: return@launch gone()
            shown(now)
        }
    }

    private fun removeSuggestion(s: Suggestion) {
        runCatching { mini.store.update(appId) { e -> e.copy(suggestions = e.suggestions.filterNot { it.id == s.id }) } }
    }

    private fun openConversation(id: String) {
        startActivity(Intent(this, MainActivity::class.java).putExtra(MainActivity.EXTRA_OPEN_CONVERSATION, id))
    }

    // ---- 页面要界面办的事 ----

    private val screen = object : MiniAppBridge.Ui {
        override suspend fun toast(text: String) = withContext(Dispatchers.Main) {
            Toast.makeText(this@MiniAppActivity, text.take(MAX_TOAST), Toast.LENGTH_SHORT).show()
        }

        override suspend fun shareText(text: String) = withContext(Dispatchers.Main) {
            val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
            try {
                startActivity(Intent.createChooser(send, null))
            } catch (_: ActivityNotFoundException) {
                Toast.makeText(this@MiniAppActivity, R.string.viewer_no_share_app, Toast.LENGTH_SHORT).show()
            }
        }

        override suspend fun shareFile(path: String) {
            val file = dataFile(path)
            val uri = withContext(Dispatchers.IO) { MiniAppFilesProvider.copy(this@MiniAppActivity, file) }
            withContext(Dispatchers.Main) { FileViewer.share(this@MiniAppActivity, uri, file.name) }
        }

        override suspend fun openFile(path: String, asText: Boolean) {
            val file = dataFile(path)
            // Web", "SVG 这类会跑东西的ContentChange叫 .txt，View器只当TextShow，不交给Web视图or别的 App
            val name = if (asText) "${file.name}.txt" else file.name
            val uri = withContext(Dispatchers.IO) { MiniAppFilesProvider.copy(this@MiniAppActivity, file, name) }
            withContext(Dispatchers.Main) { FileViewer.open(this@MiniAppActivity, uri, name) }
        }

        override suspend fun head(path: String): ByteArray = withContext(Dispatchers.IO) {
            val file = dataFile(path)
            if (!file.isFile) return@withContext ByteArray(0)
            file.inputStream().use { input ->
                val buf = ByteArray(MiniAppBridge.ACTIVE_SNIFF)
                var n = 0
                while (n < buf.size) {
                    val r = input.read(buf, n, buf.size - n)
                    if (r < 0) break
                    n += r
                }
                buf.copyOf(n)
            }
        }

        override suspend fun pickFile(accept: String?): String? {
            val wait = withContext(Dispatchers.Main) {
                picking?.complete(null)
                CompletableDeferred<Uri?>().also {
                    picking = it
                    picker.launch(accept?.takeIf { a -> '/' in a } ?: "*/*")
                }
            }
            val uri = wait.await() ?: return null
            return withContext(Dispatchers.IO) { keepPicked(uri) }
        }
    }

    private fun dataFile(path: String): File = mini.store.filesDir(appId).resolve(path)

    /** User选的FilesCopy进 data/files/，Name是Time加原名（只留安全字符）；Back相对路径。太Large的不收。 */
    private fun keepPicked(uri: Uri): String {
        val display = contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }.orEmpty()
        val safe = display.replace(UNSAFE, "_").trim('.', '_').takeLast(MAX_NAME).ifEmpty { "file" }
        val rel = "${System.currentTimeMillis()}-$safe"
        MiniAppStore.pathIssue(rel)?.let { error("bad file name: $it") }
        val out = mini.store.filesDir(appId).apply { mkdirs() }.resolve(rel)
        val input = contentResolver.openInputStream(uri) ?: error("cannot read the chosen file")
        try {
            input.use { src ->
                out.outputStream().use { dst ->
                    val buf = ByteArray(64 * 1024)
                    var total = 0L
                    while (true) {
                        val n = src.read(buf)
                        if (n < 0) break
                        total += n
                        if (total > MAX_PICK_BYTES) error("the file is larger than ${MAX_PICK_BYTES / (1024 * 1024)} MB")
                        dst.write(buf, 0, n)
                    }
                }
            }
        } catch (e: Exception) {
            out.delete()
            throw e
        }
        return rel
    }

    companion object {
        private const val TAG = "MiniAppActivity"
        const val EXTRA_APP = "app"
        private const val MAX_TOAST = 200
        private const val MAX_NAME = 80
        private const val MAX_PICK_BYTES = 50L * 1024 * 1024
        private val UNSAFE = Regex("[^A-Za-z0-9_.-]")

        /** 在页面Up算「点了一Down」的Press key：Enter", "空格", "方向键Medium间键。 */
        private val CONFIRM_KEYS = setOf(
            KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER, KeyEvent.KEYCODE_SPACE, KeyEvent.KEYCODE_DPAD_CENTER,
        )

        /** 组件库 FALLBACK 的键 → 字符串资源；页面里是 `window.vexia_zovexStrings`。 */
        internal val STRINGS = mapOf(
            "submit" to R.string.miniapp_ui_submit,
            "saved" to R.string.miniapp_ui_saved,
            "delete" to R.string.miniapp_ui_delete,
            "confirmDelete" to R.string.miniapp_ui_confirm_delete,
            "deleted" to R.string.miniapp_ui_deleted,
            "undo" to R.string.miniapp_ui_undo,
            "undone" to R.string.miniapp_ui_undone,
            "empty" to R.string.miniapp_ui_empty,
            "byVexiaZovex" to R.string.miniapp_ui_by_vexia_zovex,
            "auto" to R.string.miniapp_ui_auto,
            "imported" to R.string.miniapp_ui_imported,
            "asked" to R.string.miniapp_ui_asked,
            "loadFailed" to R.string.miniapp_ui_load_failed,
            "failed" to R.string.miniapp_ui_failed,
            "chooseFile" to R.string.miniapp_ui_choose_file,
            "other" to R.string.miniapp_ui_other,
            "prevMonth" to R.string.miniapp_ui_prev_month,
            "nextMonth" to R.string.miniapp_ui_next_month,
            "done" to R.string.miniapp_ui_done,
            "cannotRun" to R.string.miniapp_ui_cannot_run,
            "needsTap" to R.string.miniapp_ui_needs_tap,
            "busy" to R.string.miniapp_ui_busy,
            "aiTimeout" to R.string.miniapp_ui_ai_timeout,
        )

        /**
         * Open [appId] 这个Mini apps；每个Mini apps一个Recent任务格子。系统找已有的文档任务（intoExisting）比的是 data，
         * 不看 identifier，所以 data 按Mini apps区分，见 [documentData]。
         */
        fun intent(context: Context, appId: String): Intent =
            Intent(context, MiniAppActivity::class.java).setData(Uri.parse(documentData(appId)))
                .putExtra(EXTRA_APP, appId).setIdentifier("miniapp:$appId")

        /** Mini apps界面 intent 的 data：每个Mini apps一个", "每次一样，系统据此把它放回自己的Recent任务格子。 */
        internal fun documentData(appId: String): String = "vexia_zovex-miniapp://app/$appId"

        /**
         * 从入口（列表页", "Conversations卡片", "胶囊）Open [appId]：不是从界面里Open（胶囊在Server里）时另起任务。
         * Mini apps不在了由界面自己Notes并关掉。
         */
        fun open(context: Context, appId: String) {
            val intent = intent(context, appId)
            if (context !is android.app.Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            runCatching { context.startActivity(intent) }.onFailure { VexiaZovexLog.w(TAG, "open $appId", it) }
        }

        /** 颜色写成 CSS 能认的 `#rrggbb` or `rgba(…)`。 */
        internal fun css(c: Color): String {
            val argb = c.toArgb()
            val r = (argb shr 16) and 0xff
            val g = (argb shr 8) and 0xff
            val b = argb and 0xff
            val a = (argb ushr 24) and 0xff
            return if (a == 0xff) "#%02x%02x%02x".format(r, g, b) else "rgba($r, $g, $b, ${"%.3f".format(java.util.Locale.ROOT, a / 255f)})"
        }
    }
}
