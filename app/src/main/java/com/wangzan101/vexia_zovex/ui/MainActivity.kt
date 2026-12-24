package com.wangzan101.vexia_zovex.ui

import com.wangzan101.vexia_zovex.diag.VexiaZovexLog
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.MotionEvent
import android.widget.Toast
import com.wangzan101.vexia_zovex.cap.phone.a11y.isSelfInput
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.lifecycleScope
import com.wangzan101.vexia_zovex.BuildConfig
import com.wangzan101.vexia_zovex.VexiaZovexApp
import com.wangzan101.vexia_zovex.R
import com.wangzan101.vexia_zovex.about.Diagnostics
import com.wangzan101.vexia_zovex.about.DiagnosticsCollector
import com.wangzan101.vexia_zovex.about.VexiaZovexLinks
import com.wangzan101.vexia_zovex.about.QrImage
import com.wangzan101.vexia_zovex.about.ReleaseInfo
import com.wangzan101.vexia_zovex.about.StarPromptPolicy
import com.wangzan101.vexia_zovex.about.StarPromptState
import com.wangzan101.vexia_zovex.browser.UserBrowser
import com.wangzan101.vexia_zovex.calls.CallStandbyRecoveryJob
import com.wangzan101.vexia_zovex.calls.activeVoiceProfile
import com.wangzan101.vexia_zovex.cap.phone.PhoneServices
import com.wangzan101.vexia_zovex.cap.sandbox.AttachmentFailure
import com.wangzan101.vexia_zovex.cap.phone.setup.DeveloperSettings
import com.wangzan101.vexia_zovex.cap.phone.setup.PairingNotifier
import com.wangzan101.vexia_zovex.chat.ConversationStore
import com.wangzan101.vexia_zovex.chat.CurrentChat
import com.wangzan101.vexia_zovex.chat.SharedDraft
import com.wangzan101.vexia_zovex.chat.SharedDraftImporter
import com.wangzan101.vexia_zovex.task.ConfirmationNotifier
import com.wangzan101.vexia_zovex.core.learn.replay.restored
import com.wangzan101.vexia_zovex.core.device.shell.BuiltinShellStatus
import com.wangzan101.vexia_zovex.i18n.AppLanguage
import com.wangzan101.vexia_zovex.memory.MemoryRuntime
import com.wangzan101.vexia_zovex.settings.FeatureFlags
import com.wangzan101.vexia_zovex.settings.Prerequisites
import com.wangzan101.vexia_zovex.settings.ProviderStore
import com.wangzan101.vexia_zovex.settings.SystemStatusMonitor
import com.wangzan101.vexia_zovex.task.TaskService
import com.wangzan101.vexia_zovex.ui.components.KeyboardDismissArea
import com.wangzan101.vexia_zovex.ui.components.SubPage
import com.wangzan101.vexia_zovex.ui.components.glassSource
import com.wangzan101.vexia_zovex.ui.components.rememberGlassBackdrop
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexTheme
import com.wangzan101.vexia_zovex.ui.theme.animationsOff
import com.wangzan101.vexia_zovex.ui.theme.appearanceDark
import com.wangzan101.vexia_zovex.ui.theme.systemBarsFor
import com.wangzan101.vexia_zovex.voicecall.ui.VoiceCallDeps
import com.wangzan101.vexia_zovex.task.screenConversations
import com.wangzan101.vexia_zovex.voicecall.ui.VoiceCallBar
import com.wangzan101.vexia_zovex.voicecall.ui.VoiceCallHost
import com.wangzan101.vexia_zovex.voicecall.ui.VoiceCallScreen
import com.wangzan101.vexia_zovex.voicecall.ui.liveCall
import com.wangzan101.vexia_zovex.voicecall.ui.rememberVoiceCallController
import com.wangzan101.vexia_zovex.voicecall.VoiceCallService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.wangzan101.vexia_zovex.about.ui.AboutCopy
import com.wangzan101.vexia_zovex.about.ui.AboutScreen
import com.wangzan101.vexia_zovex.about.ui.LicensesScreen
import com.wangzan101.vexia_zovex.about.ui.StarPromptDialog
import com.wangzan101.vexia_zovex.about.ui.UpdateMirrorsScreen
import com.wangzan101.vexia_zovex.about.ui.UpdateReadyCapsule
import com.wangzan101.vexia_zovex.about.ui.UpdateSheet
import com.wangzan101.vexia_zovex.backup.BackupRestoreGate
import com.wangzan101.vexia_zovex.backup.ui.BackupRestoredDialog
import com.wangzan101.vexia_zovex.browser.ui.BrowserScreen
import com.wangzan101.vexia_zovex.calls.ui.CallModeScreen
import com.wangzan101.vexia_zovex.calls.ui.CallSettingsScreen
import com.wangzan101.vexia_zovex.chat.ui.AttachFiles
import com.wangzan101.vexia_zovex.chat.ui.ChatScreen
import com.wangzan101.vexia_zovex.chat.ui.ChatWithDrawer
import com.wangzan101.vexia_zovex.chat.ui.ShareContent
import com.wangzan101.vexia_zovex.chat.ui.SourceScreen
import com.wangzan101.vexia_zovex.chat.ui.SourceViewModel
import com.wangzan101.vexia_zovex.chat.ui.draft
import com.wangzan101.vexia_zovex.chat.ui.isShareIntent
import com.wangzan101.vexia_zovex.chat.ui.readShare
import com.wangzan101.vexia_zovex.chat.ui.shareCanRead
import com.wangzan101.vexia_zovex.files.ui.FileLibraryScreen
import com.wangzan101.vexia_zovex.memory.ui.MemoryDataScreen
import com.wangzan101.vexia_zovex.memory.ui.rememberMemoryViewModel
import com.wangzan101.vexia_zovex.memory.ui.MemoryPart
import com.wangzan101.vexia_zovex.settings.ui.Fix
import com.wangzan101.vexia_zovex.settings.ui.PersonaScreen
import com.wangzan101.vexia_zovex.settings.ui.PhoneSetupScreen
import com.wangzan101.vexia_zovex.settings.ui.SettingsPage
import com.wangzan101.vexia_zovex.settings.ui.SettingsModelRoute
import com.wangzan101.vexia_zovex.settings.ui.SettingsScreen
import com.wangzan101.vexia_zovex.settings.ui.UsageScreen
import com.wangzan101.vexia_zovex.settings.ui.models.ImageModelScreen
import com.wangzan101.vexia_zovex.settings.ui.models.VideoModelScreen
import com.wangzan101.vexia_zovex.settings.ui.models.ModelSetupScreen
import com.wangzan101.vexia_zovex.settings.ui.models.ModelsScreen
import com.wangzan101.vexia_zovex.settings.ui.models.refresh
import com.wangzan101.vexia_zovex.setup.ui.Onboarding
import com.wangzan101.vexia_zovex.setup.ui.OnboardingState
import com.wangzan101.vexia_zovex.setup.ui.OnboardingStep
import com.wangzan101.vexia_zovex.setup.ui.WelcomeScreen
import com.wangzan101.vexia_zovex.task.ui.PlansScreen
import com.wangzan101.vexia_zovex.task.ui.RunTimelineScreen
import com.wangzan101.vexia_zovex.task.ui.RunTimelineViewModel
import com.wangzan101.vexia_zovex.task.ui.TaskPlaybackScreen
import com.wangzan101.vexia_zovex.task.ui.TaskReportScreen
import com.wangzan101.vexia_zovex.task.ui.TaskReportViewModel
import com.wangzan101.vexia_zovex.teach.ui.TeachScreen
import com.wangzan101.vexia_zovex.voice.ui.RealtimeVoiceScreen
import com.wangzan101.vexia_zovex.voice.ui.SpeechModelScreen
import com.wangzan101.vexia_zovex.voice.ui.VoiceCatalogScreen
import com.wangzan101.vexia_zovex.voice.ui.VoiceModelScreen
import com.wangzan101.vexia_zovex.voice.ui.VoiceServicesScreen

class MainActivity : ComponentActivity() {
    private lateinit var monitor: SystemStatusMonitor
        private set
    private var requestedConversation by mutableStateOf<String?>(null)
    private var requestedCalls by mutableStateOf(false)
    private var requestedCallHistoryId by mutableStateOf<String?>(null)
    private var voiceCallSignal by mutableIntStateOf(0)
    private var requestedCallStandby by mutableStateOf(false)
    private var openTeach by mutableStateOf(false)
    private var requestedSharedDraft by mutableStateOf<SharedDraftRequest?>(null)
    private var shareJob: Job? = null
    private var shareSerial = 0L
    private var shareInCurrent = false
    private var shareHandled = false
    private var verifiedShareUris: List<String> = emptyList()

    private val notificationPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        // User选过「不再询问」时系统不再弹窗,只能Set up里Open
        if (!granted && !shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS)) openNotificationSettings()
        monitor.refresh()
    }

    // 安卓 12 及以前套Up App 里选的Language;13 起系统自己套
    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(AppLanguage.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) {
            (application as VexiaZovexApp).chat.cancelPendingSharedDraft()
        }
        requestedConversation = intent.getStringExtra(EXTRA_OPEN_CONVERSATION)
        requestedCalls = intent.getBooleanExtra(EXTRA_OPEN_CALLS, false)
        requestedCallHistoryId = intent.getStringExtra(EXTRA_CALL_HISTORY_ID)
        takeVoiceCall(intent)
        takeCallStandby(intent)
        takeTeach(intent)
        shareInCurrent = savedInstanceState?.getBoolean(STATE_SHARE_IN_CURRENT, false) ?: false
        shareHandled = savedInstanceState?.getBoolean(STATE_SHARE_HANDLED, false) ?: false
        verifiedShareUris = savedInstanceState?.getStringArrayList(STATE_VERIFIED_SHARE_URIS).orEmpty()
        // Handled完的Share在旋转/重建时不重复触发;真正的冷启动Shareor尚未Done的BackgroundShareResume收Down。
        if (!shareHandled && (savedInstanceState == null || isShareIntent(intent))) {
            receiveShare(intent, inCurrentConversation = shareInCurrent)
        }
        if (!shareHandled) takeDraftText(intent)
        monitor = SystemStatusMonitor(this, PhoneServices.of(this).shellControl)
        val store = ProviderStore.get(this)
        setContent {
            // Appearance按Settings来,Change了当场Use;系统栏图标的深浅跟着界面
            val dark = appearanceDark()
            LaunchedEffect(dark) { systemBarsFor(dark) }
            VexiaZovexTheme(dark = dark, reduceMotion = animationsOff(this)) {
                // 在Input框外面Tappingor拖动就Collapse键盘,全 App 统一
                KeyboardDismissArea(Modifier.fillMaxSize()) {
                    VexiaZovexRoot(
                        store, monitor, ::perform, requestedConversation, { requestedConversation = null },
                        requestedCalls, requestedCallHistoryId, { requestedCalls = false; requestedCallHistoryId = null },
                        voiceCallSignal,
                        requestedSharedDraft,
                        onSharedDraftOpened = { accepted, draft ->
                            requestedSharedDraft = null
                            shareHandled = true
                            // 处理完后Use掉 intent,避免Later旋转屏幕再次把这次Share当成NewShareor重复弹ErrorNotes。
                            setIntent(Intent(this@MainActivity, MainActivity::class.java))
                            if (!accepted) {
                                (application as VexiaZovexApp).sharedDrafts.discard(draft.attachments)
                                Toast.makeText(this@MainActivity, R.string.share_draft_failed, Toast.LENGTH_SHORT).show()
                            }
                        },
                        openTeach = openTeach,
                        onTeachOpened = { openTeach = false },
                        requestedCallStandby = requestedCallStandby,
                        onCallStandbyOpened = { requestedCallStandby = false },
                    )
                }
            }
        }
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean = ev.isSelfInput() || super.dispatchTouchEvent(ev)

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (Build.VERSION.SDK_INT >= 35) {
            setIntent(intent, runCatching { currentCaller }.getOrNull())
        } else {
            setIntent(intent)
        }
        val app = application as VexiaZovexApp
        shareJob?.cancel()
        requestedConversation = intent.getStringExtra(EXTRA_OPEN_CONVERSATION)
        requestedCalls = intent.getBooleanExtra(EXTRA_OPEN_CALLS, false)
        requestedCallHistoryId = intent.getStringExtra(EXTRA_CALL_HISTORY_ID)
        if (requestedConversation != null || intent.getBooleanExtra(EXTRA_OPEN_TEACH, false)) {
            app.chat.cancelPendingSharedDraft()
        }
        takeVoiceCall(intent)
        takeCallStandby(intent)
        takeTeach(intent)
        requestedSharedDraft?.let { app.sharedDrafts.discard(it.draft.attachments) }
        requestedSharedDraft = null
        // 界面已在Background存活时收到Share:放入CurrentOpen的会话,而不是New conversation。
        shareInCurrent = true
        shareHandled = false
        verifiedShareUris = emptyList()
        receiveShare(intent, inCurrentConversation = true)
        takeDraftText(intent)
    }

    /** 别处（Mini apps的「问 Vexia Zovex」）要开一个New chat并预填Input框：和Share来的Text走同一条路，处理完同样Use掉 intent。 */
    private fun takeDraftText(intent: Intent) {
        val text = intent.getStringExtra(EXTRA_DRAFT_TEXT)?.takeIf { it.isNotBlank() } ?: return
        requestedSharedDraft = SharedDraftRequest(SharedDraft(" ", text), ++shareSerial, inCurrentConversation = false)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(STATE_SHARE_IN_CURRENT, shareInCurrent)
        outState.putBoolean(STATE_SHARE_HANDLED, shareHandled)
        if (!shareHandled && verifiedShareUris.isNotEmpty()) {
            outState.putStringArrayList(STATE_VERIFIED_SHARE_URIS, ArrayList(verifiedShareUris))
        }
    }

    private fun rejectShare() {
        shareHandled = true
        setIntent(Intent(this, MainActivity::class.java))
        Toast.makeText(this, R.string.share_draft_failed, Toast.LENGTH_SHORT).show()
    }

    private fun receiveShare(intent: Intent, inCurrentConversation: Boolean) {
        val content = readShare(intent) ?: return
        shareJob?.cancel()
        when (content) {
            ShareContent.Rejected -> rejectShare()
            is ShareContent.Text -> requestedSharedDraft = SharedDraftRequest(SharedDraft(" ", content.text), ++shareSerial, inCurrentConversation)
            is ShareContent.Files -> {
                val uriStrings = content.uris.map { it.toString() }
                if (verifiedShareUris != uriStrings && content.uris.any { !shareCanRead(intent, it, content.clipUris) }) {
                    return rejectShare()
                }
                verifiedShareUris = uriStrings
                shareJob = lifecycleScope.launch {
                    // Share来的是一份Skills(SKILL.md", ".skill,or带 SKILL.md 的 zip):直接Open「Import skills」Preview,不进Conversations
                    if (content.uris.size == 1) {
                        val skill = withContext(Dispatchers.IO) {
                            runCatching { com.wangzan101.vexia_zovex.skills.SkillImportFlow.readUri(this@MainActivity, content.uris[0]) }.getOrNull()
                                ?.takeIf { (name, bytes) -> com.wangzan101.vexia_zovex.skills.SkillImportFlow.looksLikeSkill(name, bytes) }
                        }
                        if (skill != null) {
                            shareHandled = true
                            setIntent(Intent(this@MainActivity, MainActivity::class.java))
                            com.wangzan101.vexia_zovex.memory.MemoryRuntime.of(this@MainActivity).requestOpen(com.wangzan101.vexia_zovex.memory.MemoryOpen(
                                import = com.wangzan101.vexia_zovex.skills.ui.SkillImportRequest(fileName = skill.first, bytes = skill.second)))
                            return@launch
                        }
                    }
                    val prepared = SharedDraftImporter(this@MainActivity, (application as VexiaZovexApp).sharedDrafts)
                        .attachments(content.text, content.uris, content.type)
                    if (prepared == null) rejectShare()
                    else requestedSharedDraft = SharedDraftRequest(
                        prepared.draft, ++shareSerial, inCurrentConversation,
                        rejected = prepared.failures, overLimit = content.overLimit,
                    )
                }
            }
        }
    }

    private var updateWatch: Job? = null

    override fun onStart() {
        super.onStart()
        // 主人亲手Open Vexia Zovex:清掉「系统里被主动Stop」的Records,按已有Grant重New排UpIncoming待命的周期检查
        CallStandbyRecoveryJob.onOwnerOpenedApp(application as VexiaZovexApp)
        monitor.start()
        // 每次Open都悄悄查一次NewVersions(两分钟内连着Open的只查一次),Error不吭声
        val app = application as VexiaZovexApp
        val check = app.updates.autoCheckInBackground()
        updateWatch = lifecycleScope.launch {
            check.join()
            app.automaticUpdates.watch(app.updates.state)
        }
        // Computer connection开着", "Server却不在(被系统停过", "从Background没能起来):界面在前台时补起来
        (application as VexiaZovexApp).mcp.ensureRunning()
        // Remote渠道的保活Server同理:Android 12+ Background拉不起来,回到前台一并补Up
        (application as VexiaZovexApp).channels.ensureRunning()
        // 启动时因为连着崩Skipped的主动Capabilities,User亲手Open后补Up
        (application as VexiaZovexApp).resumeSkippedAutoStart()
    }

    override fun onResume() {
        super.onResume()
        foreground = true
        monitor.refresh()
    }

    override fun onStop() {
        updateWatch?.cancel()
        monitor.stop()
        foreground = false
        super.onStop()
    }

    override fun onDestroy() {
        shareJob?.cancel()
        // 还没绑到Conversations的私有副本随这次接收Until清掉;Added受的草稿由 CurrentChat Restore,不在这里Delete。
        requestedSharedDraft?.let { (application as VexiaZovexApp).sharedDrafts.discard(it.draft.attachments) }
        requestedSharedDraft = null
        if (isFinishing) {
            (application as VexiaZovexApp).chat.cancelPendingSharedDraft()
        }
        super.onDestroy()
    }

    private val phone get() = PhoneServices.of(this)

    private fun perform(fix: Fix) {
        when (fix) {
            Fix.OpenAccessibility -> open(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            Fix.OpenAppInfo -> open(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))
            Fix.AllowNotifications -> {
                val needsGrant = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                    checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                if (needsGrant) notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS) else openNotificationSettings()
            }
            Fix.OpenAttentionChannel -> openChannelSettings(TaskService.CHANNEL_ATTENTION)
            Fix.OpenResultChannel -> openChannelSettings(TaskService.CHANNEL_RESULT)
            Fix.OpenPairingChannel -> openChannelSettings(PairingNotifier.ensureChannel(this).id)
            Fix.AddModel -> Unit // Settings页自己处理
            // Use页由 VexiaZovexRoot 处理
            Fix.OpenPhoneSetup, Fix.OpenPhoneHelper, Fix.RepairPhoneHelper -> Unit
            Fix.RetryPhoneHelper -> phone.pairing.scope.launch {
                phone.sharedShell.reconnect()
                phone.shellControl.retry()
            }
            Fix.OpenAboutPhone -> openFirst(DeveloperSettings.aboutPhone())
            Fix.OpenDeveloperOptions -> openFirst(DeveloperSettings.developerOptionsPage())
            Fix.OpenUsbDebugging -> openFirst(DeveloperSettings.usbDebuggingPage())
            Fix.OpenWirelessDebugging -> openFirst(DeveloperSettings.wirelessDebuggingPage())
            Fix.OpenWifi -> openFirst(DeveloperSettings.wifiPage())
        }
    }

    private fun appNotificationSettings() =
        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName)

    private fun openNotificationSettings() = open(appNotificationSettings())

    /** 直接Open某个Notifications频道的Settings页;系统None这个页面时退回ApplyNotifications总页。 */
    private fun openChannelSettings(channelId: String) {
        val channelPage = Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
            .putExtra(Settings.EXTRA_APP_PACKAGE, packageName).putExtra(Settings.EXTRA_CHANNEL_ID, channelId)
        firstThatStarts(listOf(channelPage, appNotificationSettings())) { intent ->
            if (intent.resolveActivity(packageManager) == null) false
            else try { startActivity(intent); true } catch (e: ActivityNotFoundException) { false }
        }
    }

    /** 依次试,第一个能Open的就用:各家Settings页不一定都认同一个入口。 */
    private fun openFirst(intents: List<Intent>) {
        val hit = intents.firstOrNull { it.resolveActivity(packageManager) != null } ?: intents.last()
        open(hit)
    }

    private fun open(intent: Intent) {
        try {
            startActivity(intent)
        } catch (e: ActivityNotFoundException) {
            VexiaZovexLog.w(TAG, "no activity for ${intent.action}", e)
        }
    }

    private fun takeTeach(intent: Intent) {
        if (!intent.getBooleanExtra(EXTRA_OPEN_TEACH, false)) return
        openTeach = true
        (application as VexiaZovexApp).teach.prefill(intent.getStringExtra(EXTRA_TEACH_GOAL))
        intent.removeExtra(EXTRA_OPEN_TEACH)
    }

    /** 胶囊Menu「Voice chat」直开:信号 +1 交给界面层;读一次就摘掉,旋转不重复触发。 */
    private fun takeVoiceCall(intent: Intent) {
        if (!intent.getBooleanExtra(EXTRA_OPEN_VOICE_CALL, false)) return
        voiceCallSignal++
        intent.removeExtra(EXTRA_OPEN_VOICE_CALL)
    }

    /** 待命Notifications「Fix」直开Phone页的待命检查:一次性请求,Phone页Open检查页后清掉;读一次就摘掉,旋转不重复触发。 */
    private fun takeCallStandby(intent: Intent) {
        if (!intent.getBooleanExtra(EXTRA_OPEN_CALL_STANDBY, false)) return
        requestedCallStandby = true
        intent.removeExtra(EXTRA_OPEN_CALL_STANDBY)
    }

    companion object {
        const val EXTRA_OPEN_CONVERSATION = "open_conversation"
        /** 开一个New chat，Input框里预填这段Text（不Send）。 */
        const val EXTRA_DRAFT_TEXT = "draft_text"
        const val EXTRA_OPEN_CALLS = "open_calls"
        const val EXTRA_CALL_HISTORY_ID = "call_history_id"
        const val EXTRA_OPEN_CALL_STANDBY = "open_call_standby"
        const val EXTRA_OPEN_TEACH = "open_teach"
        const val EXTRA_TEACH_GOAL = "teach_goal"
        const val EXTRA_OPEN_VOICE_CALL = "open_voice_call"
        private const val STATE_SHARE_IN_CURRENT = "share_in_current"
        private const val STATE_SHARE_HANDLED = "share_handled"
        private const val STATE_VERIFIED_SHARE_URIS = "verified_share_uris"
        private const val TAG = "VexiaZovexMain"

        /** 主界面(Chat)此刻是否在前台可见。Task done时据此决定要不要弹DoneNotifications(#731)。 */
        @Volatile var foreground: Boolean = false
    }
}

/**
 * Open web page链接(GitHub", "X", "Speak明文档等):Vexia Zovex 自带Browser,Web一律在Built-in browser的NewTabs里Open;
 * 不是Web的链接(orBuilt-in browser还没准备OK)才交给系统。
 */
internal fun openInBrowser(context: Context, url: String) {
    val web = url.startsWith("https://", ignoreCase = true) || url.startsWith("http://", ignoreCase = true)
    if (web && InAppLinks.open?.invoke(url) == true) return
    openInSystemBrowser(context, url)
}

/** Built-in browserOpen web page的入口,由主界面在Show时挂Up。 */
internal object InAppLinks {
    @Volatile var open: ((String) -> Boolean)? = null
}

/** 一定用系统BrowserOpen:Sign inGrant页要回跳 Vexia Zovex,得走系统Browser。 */
internal fun openInSystemBrowser(context: Context, url: String) {
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE))
    } catch (e: ActivityNotFoundException) {
        Toast.makeText(context, AboutCopy.NO_BROWSER, Toast.LENGTH_SHORT).show()
    }
}

/** GitHub 安卓 App 的Package名。 */
private const val GITHUB_APP_PACKAGE = "com.github.android"

/** Open GitHub 链接:装了 GitHub App 就跳 App(点 Star 更顺手),没装or打不开才退回Built-in browser。 */
internal fun openGitHub(context: Context, url: String) {
    if (context.packageManager.getLaunchIntentForPackage(GITHUB_APP_PACKAGE) != null) {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
            setPackage(GITHUB_APP_PACKAGE)
            addCategory(Intent.CATEGORY_BROWSABLE)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            context.startActivity(intent)
            return
        } catch (_: ActivityNotFoundException) {
            // 装了但这一版认不了这个链接,退回Built-in browser
        }
    }
    openInBrowser(context, url)
}

/** 依次试 [candidates],第一个 [start] OK的就停;都不行Back false。系统Settings页各家不一定都有,靠这个退回通用页。 */
internal fun <T> firstThatStarts(candidates: List<T>, start: (T) -> Boolean): Boolean = candidates.any(start)

private data class SharedDraftRequest(
    val draft: SharedDraft,
    val serial: Long,
    val inCurrentConversation: Boolean = false,
    val rejected: List<AttachmentFailure> = emptyList(),
    val overLimit: Int = 0,
)

/**
 * 页面切Use:Conversations页是根,Sidebar和Settings等入口把页面压进 [NavStack],Back键和页面Up的Back按钮都走 [NavStack.back]。
 * 各页面只Pass回调进出,不知道彼此。
 */
@Composable
private fun VexiaZovexRoot(
    store: ProviderStore,
    monitor: SystemStatusMonitor,
    activityFix: (Fix) -> Unit,
    requestedConversation: String?,
    onConversationOpened: () -> Unit,
    requestedCalls: Boolean,
    requestedCallHistoryId: String?,
    onCallsOpened: () -> Unit,
    voiceCallSignal: Int,
    sharedDraft: SharedDraftRequest?,
    onSharedDraftOpened: (Boolean, SharedDraft) -> Unit,
    openTeach: Boolean,
    onTeachOpened: () -> Unit,
    requestedCallStandby: Boolean = false,
    onCallStandbyOpened: () -> Unit = {},
) {
    val context = LocalContext.current
    var focusedCallHistoryId by remember { mutableStateOf<String?>(null) }
    val nav = rememberNavStack(Route.Chat)
    var filesFromDrawer by rememberSaveable { mutableStateOf(false) }
    var filesConversation by rememberSaveable { mutableStateOf<String?>(null) }
    // 从Settings页「Pair again」进来时先回到Pairing一步
    var setupRepair by rememberSaveable { mutableStateOf(false) }
    // 首次Up手正在走哪一步;为空时不在Up手流程里。Set up a model页从哪儿来就回哪儿去
    var onboarding by rememberSaveable { mutableStateOf<OnboardingStep?>(null) }
    // 升级后第一次Open弹「求 Star」;点过 Star or看过了就不再弹
    var starPrompt by remember { mutableStateOf(false) }
    // 点「去 GitHub」后先Collapse弹窗,等User回到Conversations页再弹Last一次
    var starAwaitingReturn by remember { mutableStateOf(false) }
    // 走Built-in browser:从Browser返Back to chat页(导航变回 Chat)就重弹一次
    LaunchedEffect(nav.current) {
        if (starAwaitingReturn && nav.current == Route.Chat) {
            starPrompt = true
            starAwaitingReturn = false
        }
    }
    // 跳外部 GitHub App:切回 Vexia Zovex", "且已在Conversations页就重弹一次
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        if (starAwaitingReturn && nav.current == Route.Chat) {
            starPrompt = true
            starAwaitingReturn = false
        }
    }
    // 别处要直接Open的Settings子页(Phone control", "Sidebar的Saved tasks);Settings页接手后Clear
    var settingsOpen by rememberSaveable { mutableStateOf<SettingsPage?>(null) }
    // Open时要亮出的那一行(SettingsFocusKey);随 settingsOpen 一起交给Settings页
    var settingsFocus by rememberSaveable { mutableStateOf<String?>(null) }
    val onFix: (Fix) -> Unit = { fix ->
        when (fix) {
            Fix.AddModel -> nav.push(Route.Models)
            Fix.OpenPhoneSetup, Fix.RepairPhoneHelper -> {
                setupRepair = fix == Fix.RepairPhoneHelper
                nav.push(Route.PhoneSetup)
            }
            // Shizuku 没装", "没Grant:去Phone control页,Shizuku 那一行就在Connection里
            Fix.OpenPhoneHelper -> {
                settingsOpen = SettingsPage.PhoneOps
                nav.push(Route.Settings)
            }
            else -> activityFix(fix)
        }
    }
    var runId by rememberSaveable { mutableStateOf<String?>(null) }
    // 「How it went」是从通话页点开的:Back时调它把通话页亮回来;从别处Open时为 null
    var reportRunId by rememberSaveable { mutableStateOf<String?>(null) }
    var playbackScreenshotId by rememberSaveable { mutableStateOf<Int?>(null) }
    var sourceRunId by rememberSaveable { mutableStateOf<String?>(null) }
    var sourceLegacyText by rememberSaveable { mutableStateOf<String?>(null) }
    val status by monitor.status.collectAsState()
    val roles by store.roles.collectAsState()
    val hasMain = roles.hasMain
    val check = Prerequisites.check(status, hasMain)
    val app = context.applicationContext as VexiaZovexApp
    val personasOn = FeatureFlags.get(context).persona()
    // 通话入口:Input栏常驻Listen筒按钮;信号一涨就亮出通话页(直开 extra or按钮都行)
    var localVoiceCall by remember { mutableIntStateOf(0) }
    val voiceCallScope = rememberCoroutineScope()
    val voiceCallResumed = remember { MutableStateFlow(true) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { voiceCallResumed.value = true }
    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) { voiceCallResumed.value = false }
    val voiceCallDeps = remember(app) {
        VoiceCallDeps(
            context = context,
            scope = voiceCallScope,
            appScope = app.appScope,
            profile = { app.calls.activeVoiceProfile() },
            credentials = { app.calls.voiceProfiles.credentials(it) },
            foregroundResumed = voiceCallResumed,
            desks = app.desks,
            conversationId = { app.chat.ui.value.conversationId },
            newConversation = { app.chat.claimConversation() },
            deskParent = { ConversationStore.shared(context).availableDeskParent(it) },
            turns = { ConversationStore.shared(context).turns(it) },
            // 通话里边Speak边存,从Apply级作用域调过来:Files读写放到 IO Up
            appendTurn = { id, turn -> withContext(Dispatchers.IO) { ConversationStore.shared(context).append(id, turn) } },
            recordCall = { id, call -> withContext(Dispatchers.IO) { ConversationStore.shared(context).recordCall(id, call) } },
            attachService = { VoiceCallService.attach(context, it) },
            persona = { com.wangzan101.vexia_zovex.frontdesk.deskPersona(app) },
            openConversation = { id ->
                app.chat.openConversation(id)
                nav.reset()
            },
            // How it went压在通话页Up面,Back就回到通话页
            openRun = { id ->
                runId = id
                nav.push(Route.Run)
            },
            calls = { ConversationStore.shared(context).observeCalls(it) },
            // 通话Records里点一条:到Chat里那一通开头(通话接着通,顶Up有「On a call」那条)
            openCallRecord = { id, callId ->
                app.chat.openConversationAt(id, com.wangzan101.vexia_zovex.chat.ui.ChatTarget.Call(callId))
                nav.reset()
            },
            liveRun = { id -> app.taskState.run(id)?.runId?.value },
            screens = app.taskState.screenConversations(app.appScope),
            frames = { id -> app.taskState.run(id)?.frames },
            meter = { ConversationStore.shared(context).meter(it) },
        )
    }
    val voiceCall = rememberVoiceCallController(voiceCallDeps)
    // 查到的NewVersions:Sidebar", "Settings首页", "关于页的红点都看它
    val updateState by app.updates.state.collectAsState()
    val autoUpdate by app.automaticUpdates.enabled.collectAsState()
    val readyUpdate by app.automaticUpdates.ready.collectAsState()
    val mirrorEnabled by app.updateMirrors.enabled.collectAsState()
    val mirrors by app.updateMirrors.mirrors.collectAsState()
    LaunchedEffect(requestedConversation) {
        if (requestedConversation != null) {
            app.chat.openConversation(requestedConversation)
            nav.reset()
            onConversationOpened()
        }
    }
    LaunchedEffect(requestedCalls, requestedCallHistoryId) {
        if (requestedCalls) {
            focusedCallHistoryId = requestedCallHistoryId
            nav.push(Route.Calls)
            onCallsOpened()
        }
    }
    // 只负责把Phone页摆到最Up面;请求留到Phone页真的Open检查页时才清(onCallStandbyOpened)
    LaunchedEffect(requestedCallStandby) {
        if (requestedCallStandby) {
            focusedCallHistoryId = null
            nav.bringToTop(Route.Calls)
        }
    }
    // 求 Star:升级(Versions号变Large)才弹;第一次全New安装不弹,只RememberCurrentVersions
    LaunchedEffect(Unit) {
        val state = StarPromptState(context)
        val current = BuildConfig.VERSION_CODE
        val existing = store.roles.value.hasMain
        if (StarPromptPolicy.shouldShow(state.starred(), state.lastVersion(), current, existing)) {
            state.markShown(current)
            starPrompt = true
        } else if (!state.starred() && state.lastVersion() == 0) {
            state.markShown(current)
        }
    }
    LaunchedEffect(sharedDraft) {
        val draft = sharedDraft?.draft
        if (draft != null) {
            val accepted = app.chat.openSharedDraft(
                draft,
                inCurrentConversation = sharedDraft.inCurrentConversation,
                rejected = sharedDraft.rejected,
                overLimit = sharedDraft.overLimit,
            )
            if (accepted) nav.reset()
            onSharedDraftOpened(accepted, draft)
        }
    }
    // 消费任务or内部Notifications入口Submit的自身Actions请求。
    suspend fun openSelfFile(file: com.wangzan101.vexia_zovex.self.SelfFileRequest) {
        if (!AttachFiles.openSent(context, file.conversationId, file.path)) {
            Toast.makeText(context, R.string.self_file_failed, Toast.LENGTH_SHORT).show()
        }
    }
    fun openSelfUrl(url: String, newTab: Boolean = false, show: Boolean = true) {
        nav.push(Route.Browser)
        val browser = UserBrowser.of(context)
        val error = if (newTab) browser.openInNewTab(url, select = show) else browser.open(url)
        error?.let { Toast.makeText(context, R.string.self_browser_failed, Toast.LENGTH_SHORT).show() }
    }
    fun openSelfLogin(host: String) {
        nav.push(Route.Browser)
        UserBrowser.of(context).openFavorite(com.wangzan101.vexia_zovex.browser.FavoriteSite(host, loggedIn = false))
            ?.let { Toast.makeText(context, R.string.self_browser_failed, Toast.LENGTH_SHORT).show() }
    }
    // Settings", "关于", "Speak明里的Web链接都进Built-in browser;这样Open的,退到头就回原来的页面
    var browserReturn by remember { mutableStateOf(false) }
    DisposableEffect(Unit) {
        val open: (String) -> Boolean = { url -> browserReturn = true; openSelfUrl(url, newTab = true); true }
        InAppLinks.open = open
        onDispose { if (InAppLinks.open === open) InAppLinks.open = null }
    }
    val selfRequest by app.selfUi.request.collectAsState()
    LaunchedEffect(selfRequest?.id) {
        val r = selfRequest ?: return@LaunchedEffect
        when {
            r.url != null -> openSelfUrl(r.url, r.newTab, r.show)
            r.loginHost != null -> openSelfLogin(r.loginHost)
            r.file != null -> openSelfFile(r.file)
            r.screen != null -> nav.push(r.screen.route())
        }
        app.selfUi.consumed(r.id)
    }
    val release = remember { Build.VERSION.RELEASE }
    // 结果卡片Up点了「Take a look」", "or系统Share来SkillsFiles:OpenSkills页
    val memoryRuntime = remember { MemoryRuntime.of(context) }
    val phoneSetup = remember { PhoneServices.of(context).setupPrompt }
    val openMemory by memoryRuntime.openRequest.collectAsState()
    LaunchedEffect(openMemory) { if (openMemory != null) nav.push(Route.Skills) }
    LaunchedEffect(openTeach) {
        if (openTeach) {
            nav.push(Route.Teach)
            onTeachOpened()
        }
    }
    // 第一次Open:欢迎 → Set up a model → Phone control;配过Model的Skipped前两步,Phone control is readyor看过Steer的SkippedLast一步
    val onboardingState = remember { OnboardingState(context) }
    fun onboardingInputs() = Onboarding.Inputs(
        hasMainModel = store.roles.value.hasMain,
        modelSetupDone = onboardingState.modelSetupDone(),
        phoneNeeded = status.builtinShell != BuiltinShellStatus.Running && status.sdkInt >= Prerequisites.MIN_SDK,
        phoneGuideSeen = phoneSetup.guideSeen(),
    )
    fun goOnboarding(step: OnboardingStep?) {
        onboarding = step
        when (step) {
            // Up手的每一步都直接放在Conversations页Up面一层,做完回到Conversations页
            OnboardingStep.Welcome -> nav.show(Route.Welcome)
            OnboardingStep.Model -> nav.show(Route.ModelSetup)
            OnboardingStep.Phone -> { setupRepair = false; nav.show(Route.PhoneSetup) }
            null -> nav.reset()
        }
    }
    LaunchedEffect(Unit) {
        if (onboarding == null && requestedConversation == null) {
            Onboarding.start(onboardingInputs())?.let(::goOnboarding)
        }
    }
    val phoneSetupNeed by phoneSetup.needed.collectAsState()
    // 页面有自己的Back处理时(Settings页里的子页", "Sidebar)由它们先接;这里只管退回Up一页
    BackHandler(enabled = nav.canGoBack) { nav.back() }
    val back: () -> Unit = { nav.back() }
    // 各页Leave组合树时保留列表Location和InputContent:还在Back栈里的页按Back原样Restore,出栈的页丢掉", "Down次进来从头From;
    // Conversations页是根页面,一直留着
    val screenStates = rememberPageStates(keep = { it == Route.Chat.name })
    val sidebarPage = nav.current in setOf(Route.Chat, Route.Plans, Route.Browser)
    // 通话页不在最Up面时,顶Up一条「On a call · back to the call」;Down面的页面从它Down面From
    val liveCall = voiceCall.liveCall()
    val callBar = liveCall != null && nav.current != Route.VoiceCall
    Column(Modifier.fillMaxSize()) {
    if (callBar && liveCall != null) VoiceCallBar(liveCall) { nav.bringToTop(Route.VoiceCall) }
    Box(Modifier.weight(1f).fillMaxWidth().then(if (callBar) Modifier.consumeWindowInsets(WindowInsets.statusBars) else Modifier)) {
    AdaptiveWindow(navigation = sidebarPage) {
        // 只在Tap时读,放普通容器里:组合MediumChange它不触发重组
        val openDrawerAction = remember { arrayOf<() -> Unit>({}) }
        val movablePage = remember { movableContentOf<@Composable () -> Unit> { body -> body() } }
        val page: @Composable () -> Unit = {
            val openDrawer: () -> Unit = { openDrawerAction[0]() }
    // 全局Use页套Swipe推入过渡;页内一律用 route None nav.current:过渡动画期间旧页还在渲染,读RealtimeStatus会瞬间变脸
    NavSlide(nav.stack, depth = { it.size }, states = screenStates, pageKey = { it.last().name }) { stack ->
    val route = stack.last()
    // 页面样式按 Route.style 统一套,各分支只画页面本身
    RouteStyle(route.style) {
    when (route) {
        Route.PhoneSetup -> PhoneSetupScreen(status, setupRepair, onFix, onboarding = onboarding == OnboardingStep.Phone) {
            phoneSetup.markGuideSeen()
            if (onboarding == OnboardingStep.Phone) goOnboarding(null) else nav.back()
        }
        Route.Welcome -> WelcomeScreen { goOnboarding(OnboardingStep.Model) }
        Route.ModelSetup -> {
            val inOnboarding = onboarding == OnboardingStep.Model
            ModelSetupScreen(
                store, onboarding = inOnboarding,
                onBack = { if (inOnboarding) goOnboarding(OnboardingStep.Welcome) else nav.back() },
                onDone = {
                    if (inOnboarding) {
                        onboardingState.markModelSetupDone()
                        goOnboarding(Onboarding.next(OnboardingStep.Model, onboardingInputs()))
                    } else nav.back()
                },
            )
        }
        Route.Chat -> {
            // Conversations页重New看得见(回到前台", "从别的页面回来):补Up别处存进来的轮次,接Up别处From的任务
            LifecycleStartEffect(Unit) {
                app.chat.refresh()
                onStopOrDispose {}
            }
            // Chat页看得见时,前台的汇报Speak在Conversations里;Leaveor退到Background就交回兜底(Notifications)
            LifecycleStartEffect(route) {
                app.chat.pageShown(route == Route.Chat)
                onStopOrDispose { app.chat.pageShown(false) }
            }
            Box(Modifier.fillMaxSize()) {
                    val readyRelease = readyUpdate?.takeIf { autoUpdate && it.apkUrl == updateState.update?.apkUrl }
                    val updateBackdrop = if (readyRelease != null) rememberGlassBackdrop() else null
                    Box(Modifier.fillMaxSize().glassSource(updateBackdrop)) {
                        ChatScreen(
                            vm = app.chat,
                            check = check,
                            frames = app.taskState.frames,
                            webOpen = app.tasks.webScreenOpen,
                            pipInput = app.taskState.pipInput,
                            screens = remember(app) { app.taskState.screenConversations(app.appScope) },
                            pipSoundOn = app.taskState.pipSoundOn,
                            reduceMotion = VexiaZovexTheme.reduceMotion,
                            onOpenDrawer = openDrawer,
                            openSettings = { nav.push(Route.Settings) },
                            openUsage = { nav.push(Route.Usage) },
                            onOpenBrowser = { nav.push(Route.Browser) },
                            openRun = { runId = it; nav.push(Route.Run) },
                            phoneSetupNeed = (if (status.builtinShell != BuiltinShellStatus.Running) phoneSetupNeed else null),
                            openPhoneSetup = { onFix(Fix.OpenPhoneSetup) },
                            voice = app.voice,
                            openSpeechModel = { nav.push(Route.SpeechModel) },
                            openVoicePacks = { nav.push(Route.VoicePacks) },
                            onOpenTeach = { hint ->
                                app.teach.prefill(hint)
                                nav.push(Route.Teach)
                            },
                            // 入口常驻:没配Credentials/协议不兼容时进的是门禁页(Speak明 + Set up),不静默消失
                            onVoiceCall = { localVoiceCall++ },
                            onSkydive = { nav.push(Route.Skydive) },
                            openDeskRun = { id, phase ->
                                voiceCallScope.launch {
                                    val live = app.taskState.run(id)?.runId?.value
                                    val run = withContext(Dispatchers.IO) {
                                        com.wangzan101.vexia_zovex.voicecall.VoiceCallTaskLink.runFor(phase, live) { ConversationStore.shared(context).turns(id) }
                                    }
                                    if (run == null) app.chat.openConversation(id) else { runId = run; nav.push(Route.Run) }
                                }
                            },
                            openCallSettings = { nav.push(Route.CallMode) },
                        )
                    }
                    var installUpdate by remember { mutableStateOf<ReleaseInfo?>(null) }
                    readyRelease?.let { release ->
                        UpdateReadyCapsule(
                            release,
                            onInstall = {
                                installUpdate = release
                                app.automaticUpdates.dismiss(release)
                            },
                            onTimeout = { app.automaticUpdates.dismiss(release) },
                            onDisable = { app.automaticUpdates.setEnabled(false) },
                            backdrop = updateBackdrop,
                            modifier = Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = 54.dp),
                        )
                    }
                    installUpdate?.let { release ->
                        UpdateSheet(release, BuildConfig.VERSION_NAME, BuildConfig.BETA,
                            onOpenUrl = { openInBrowser(context, it) }, onDismiss = { installUpdate = null })
                    }
                }
        }
        Route.Settings -> {
            // Settings用简约列表:浅灰页面", "纯白分组", "图标不垫底块
            SettingsScreen(store, status, release, onFix, onBack = back, onOpenMemory = { nav.push(Route.Memory) }, onOpenSkills = { nav.push(Route.Skills) },
                onUseSavedTask = { prompt -> if (app.chat.openSharedDraft(SharedDraft(" ", prompt), inCurrentConversation = false)) nav.reset() },
                onOpenConversation = { app.chat.openConversation(it); nav.reset() },
                onOpenModels = { nav.push(Route.Models) },
                onOpenFiles = { filesFromDrawer = false; filesConversation = app.chat.ui.value.conversationId; nav.push(Route.Files) },
                onOpenPlans = { nav.push(Route.Plans) },
                onOpenMiniApps = { nav.push(Route.MiniApps) },
                onOpenPersonas = if (personasOn) ({ nav.push(Route.Persona) }) else null,
                updateVersion = updateState.update?.version, onOpenAbout = { nav.push(Route.About) },
                mcpServers = app.mcpServers,
                openPage = settingsOpen, openFocus = settingsFocus, onPageOpened = { settingsOpen = null; settingsFocus = null },
                onOpenModelRoute = { route ->
                    nav.push(when (route) {
                        SettingsModelRoute.Usage -> Route.Usage
                        SettingsModelRoute.Speech -> Route.SpeechModel
                        SettingsModelRoute.Voice -> Route.VoiceModel
                        SettingsModelRoute.CallMode -> Route.CallMode
                        SettingsModelRoute.VoiceServices -> Route.VoiceServices
                        SettingsModelRoute.Image -> Route.ImageModel
                        SettingsModelRoute.Video -> Route.VideoModel
                    })
                })
        }
        // Settings里点进去的独立页面同样用简约列表样式
        Route.Models -> ModelsScreen(store, onBack = back, onOpenSpeech = { nav.push(Route.SpeechModel) }, onOpenVoice = { nav.push(Route.VoiceModel) }, onOpenImage = { nav.push(Route.ImageModel) }, onOpenVideo = { nav.push(Route.VideoModel) }, onOpenUsage = { nav.push(Route.Usage) }, onOpenVoiceCatalog = { nav.push(Route.VoiceServices) }, onOpenCallMode = { nav.push(Route.CallMode) },
            // Web search页在Settings里:直接Open那一页,Back回到Model页
            onOpenWebSearch = { settingsOpen = SettingsPage.WebSearch; nav.push(Route.Settings) })
        Route.VoiceModel -> VoiceModelScreen(store, onBack = back, onAsk = { ask ->
            com.wangzan101.vexia_zovex.settings.ui.models.VendorDirectoryRequest.pending.value = ask
            nav.push(Route.Models)
        })
        Route.VoiceCall -> VoiceCallScreen(voiceCall, onGone = { nav.leave(Route.VoiceCall) })
        Route.CallMode -> CallModeScreen(onBack = back, onOpenStt = { nav.push(Route.SpeechModel) }, onOpenThink = { nav.push(Route.CallThink) }, onOpenTts = { nav.push(Route.VoiceModel) }, onOpenRealtime = { nav.push(Route.RealtimeVoice) })
        Route.CallThink -> com.wangzan101.vexia_zovex.calls.ui.CallThinkScreen(store, onBack = back, onOpenModels = { nav.push(Route.Models) })
        Route.RealtimeVoice -> RealtimeVoiceScreen(store, onBack = back, onOpenCalls = { nav.push(Route.Calls) }, onOpenServices = { nav.push(Route.VoiceServices) })
        Route.VoiceServices -> VoiceServicesScreen(store, onBack = back, onOpenCustom = { nav.push(Route.VoiceCatalog) })
        Route.VoiceCatalog -> VoiceCatalogScreen(com.wangzan101.vexia_zovex.voice.model.VoiceModelEnvironment.get(context), onBack = back)
        Route.ImageModel -> ImageModelScreen(store, onBack = back, onAsk = { ask ->
            com.wangzan101.vexia_zovex.settings.ui.models.VendorDirectoryRequest.pending.value = ask
            nav.push(Route.Models)
        })
        Route.VideoModel -> VideoModelScreen(store, onBack = back, onAsk = { ask ->
            com.wangzan101.vexia_zovex.settings.ui.models.VendorDirectoryRequest.pending.value = ask
            nav.push(Route.Models)
        })
        Route.Persona -> if (personasOn) PersonaScreen(app.personas, onBack = back) else LaunchedEffect(Unit) { nav.back() }
        Route.Usage -> UsageScreen(app.usage, store, onBack = back)
        Route.SpeechModel -> SpeechModelScreen(store, onBack = back, onOpenVoicePacks = { nav.push(Route.VoicePacks) }, onAsk = { ask ->
            com.wangzan101.vexia_zovex.settings.ui.models.VendorDirectoryRequest.pending.value = ask
            nav.push(Route.Models)
        })
        Route.VoicePacks -> com.wangzan101.vexia_zovex.voice.ui.VoicePacksScreen(onBack = back)
        Route.Skydive -> com.wangzan101.vexia_zovex.skydive.ui.SkydiveScreen(
            onBack = { nav.leave(Route.Skydive) },
            phoneHelper = status.builtinShell,
            // 和Conversations页一样按助手此刻的Status挑:重连", "Grant access Shizuku", "Turn on Wireless debuggingor走SettingsSteer
            onPhoneSetup = {
                onFix(com.wangzan101.vexia_zovex.settings.ui.StatusCopy.directFix(com.wangzan101.vexia_zovex.settings.Problem.PhoneHelper(status.builtinShell)) ?: Fix.OpenPhoneSetup)
            },
        )
        Route.MiniApps -> {
            val draft = androidx.compose.ui.res.stringResource(R.string.miniapp_new_draft)
            // 「New」:开一个New chat,Input框预填「"Build me a mini app: "」,和别处预填Text走同一条路
            // 列表页加Up「Import」「Directory」（Task 25）
            com.wangzan101.vexia_zovex.miniapp.ui.MiniAppsPage(onBack = back, onNew = {
                if (app.chat.openSharedDraft(SharedDraft(" ", draft), inCurrentConversation = false)) nav.reset()
            })
        }
        Route.About -> AboutScreen(
            versionName = BuildConfig.VERSION_NAME, build = BuildConfig.GIT_HASH, beta = BuildConfig.BETA,
            update = updateState,
            issueUrl = remember {
                val d = com.wangzan101.vexia_zovex.device.DeviceProfiles.identity
                VexiaZovexLinks.issueUrl(
                    VexiaZovexLinks.Device(d.manufacturer, d.model, d.androidRelease, d.sdk, BuildConfig.VERSION_NAME, BuildConfig.GIT_HASH),
                )
            },
            onCheck = app.updates::checkInBackground,
            autoUpdate = autoUpdate,
            onAutoUpdate = app.automaticUpdates::setEnabled,
            mirrorEnabled = mirrorEnabled,
            mirrorCount = mirrors.size,
            onOpenMirrors = { nav.push(Route.UpdateMirrors) },
            onOpenUrl = { openInBrowser(context, it) },
            onOpenRepo = { openGitHub(context, VexiaZovexLinks.REPO) },
            onSaveQr = { QrImage.saveToPictures(context) },
            onOpenLicense = { nav.push(Route.License) },
            onBack = back,
            diagnostics = {
                Diagnostics.render(DiagnosticsCollector.collect(context, status))
            },
        )
        Route.UpdateMirrors -> UpdateMirrorsScreen(app.updateMirrors, onBack = back)
        Route.License -> LicensesScreen(onBack = back)
        Route.Browser -> BrowserScreen(remember { UserBrowser.of(context) }, onBack = { browserReturn = false; back() }, returnOnClose = browserReturn)
        Route.Files -> FileLibraryScreen(app.chat, filesConversation, filesFromDrawer, onBack = back, onAdded = { id ->
            app.chat.openConversation(id)
            val opened = app.chat.ui.value.conversationId == id
            if (opened) nav.reset()
            opened
        }, onOpenSource = { id, target ->
            app.chat.openConversationAt(id, target)
            val opened = app.chat.ui.value.conversationId == id
            if (opened) nav.reset()
            opened
        })
        Route.Memory, Route.Skills -> {
            val part = if (nav.current == Route.Skills) MemoryPart.Skills else MemoryPart.Memory
            val vm by rememberMemoryViewModel(memoryRuntime)
            val closeMemory: () -> Unit = { memoryRuntime.requestOpen(null); nav.back() }
            vm?.let { m ->
                MemoryDataScreen(
                    m, part = part,
                    onBack = closeMemory,
                    importRequest = openMemory?.import.takeIf { part == MemoryPart.Skills },
                    onTeach = { app.teach.prefill(" "); nav.push(Route.Teach) },
                )
            } ?: run {
                // Data还没读完时也先画页面骨架,让它跟着Use页动效滑入。
                BackHandler(onBack = closeMemory)
                val title = when {
                    part == MemoryPart.Memory -> R.string.memory_memory
                    openMemory?.import == null -> R.string.memory_skills
                    else -> R.string.skills_import
                }
                SubPage(stringResource(title), closeMemory) {}
            }
       }
        Route.Run -> {
            val id = runId
            val vm = remember(id) { id?.let { RunTimelineViewModel(
                    app.runRecords, it, resolveMemory = app.chat::usedMemoryTexts,
                    alive = { run -> app.taskState.runs.value.any { r -> r.runId.value == run } },
                ) } }
            if (vm != null) RunTimelineScreen(vm, back) else LaunchedEffect(Unit) { nav.back() }
        }
        Route.Report, Route.Playback -> {
            val id = reportRunId
            val vm = remember(id) { id?.let { TaskReportViewModel(app.runRecords, it) } }
            if (vm == null) LaunchedEffect(Unit) { nav.back() }
            else if (route == Route.Report) TaskReportScreen(vm, back,
                onReplay = { playbackScreenshotId = it; nav.push(Route.Playback) },
                onTimeline = { runId = id; nav.push(Route.Run) })
            else TaskPlaybackScreen(vm, playbackScreenshotId, back)
        }
        Route.Source -> {
            val vm = remember(sourceRunId, sourceLegacyText) {
                SourceViewModel(app.runRecords, sourceRunId, sourceLegacyText) { ConfirmationNotifier.appLabel(context, it) }
            }
            SourceScreen(vm, back)
        }
        Route.Plans -> PlansScreen(context, onBack = back, onOpenConversation = {
            app.chat.openConversation(it)
            nav.reset()
        }, onOpenScreenOff = {
            settingsOpen = SettingsPage.PhoneOps
            settingsFocus = com.wangzan101.vexia_zovex.settings.ui.SettingsFocusKey.LOCK_SCREEN_TASKS
            nav.push(Route.Settings)
        })
        Route.Teach -> TeachScreen(
            app.teach,
            onBack = { nav.back() },
        )
        Route.Calls -> CallSettingsScreen(app.calls, onBack = back, initialHistoryCallId = focusedCallHistoryId,
            openStandbyChecklist = requestedCallStandby, onStandbyChecklistOpened = onCallStandbyOpened,
            onOpenVoiceCatalog = { nav.push(Route.VoiceServices) },
            onOpenPermission = { settingsOpen = SettingsPage.Permissions; settingsFocus = it; nav.push(Route.Settings) })
    }
    }
    }
        }
        val permanent = LocalAdaptiveLayout.current.hasNavigation
        // Sidebar「Update」按钮Open的New版Speak明:弹在SidebarUp面,关掉还回到Sidebar
        var updateSheet by remember { mutableStateOf(false) }
        if (nav.current == Route.Chat || (permanent && sidebarPage)) {
            fun openFromSidebar(route: Route) {
                if (permanent && nav.current != Route.Chat) nav.reset()
                nav.pushFromDrawer(route)
            }
            ChatWithDrawer(
                vm = app.chat,
                check = check,
                reduceMotion = VexiaZovexTheme.reduceMotion,
                conversations = { ConversationStore.shared(context).list(includeArchived = true) },
                conversationChanges = ConversationStore.shared(context).changes,
                conversationTitle = { ConversationStore.shared(context).title(it) },
                search = ConversationStore.shared(context).search,
                onSettings = { openFromSidebar(Route.Settings) },
                onAbout = { openFromSidebar(Route.About) },
                onUpdate = updateState.update?.let { { updateSheet = true } },
                reopen = nav.reopenDrawer,
                onReopened = nav::drawerReopened,
                onRegularChat = nav::reset,
                resetKey = nav.resetSerial,
                // Personal Assistant开着才在Sidebar露出入口(开关在Settings「Preferences」)
                onPlans = { openFromSidebar(Route.Plans) },
                onMiniApps = { openFromSidebar(Route.MiniApps) },
                onFiles = { filesFromDrawer = true; filesConversation = app.chat.ui.value.conversationId; openFromSidebar(Route.Files) },
                onSavedTasks = { settingsOpen = SettingsPage.Recommendations; openFromSidebar(Route.Settings) },
                onBrowser = { openFromSidebar(Route.Browser) },
                onTeach = { app.teach.prefill(" "); openFromSidebar(Route.Teach) },
                onCalls = { openFromSidebar(Route.Calls) },
                // 和Settings里那两行进的是同一页,在它Up面Back就回到Sidebar
                onConnectAi = { settingsOpen = SettingsPage.ComputerAccess; openFromSidebar(Route.Settings) },
                onChannels = { settingsOpen = SettingsPage.MessagingChannels; openFromSidebar(Route.Settings) },
                frames = if (nav.current == Route.Chat) app.taskState.frames else null,
                operationRun = app.taskState::run,
                chatActive = nav.current == Route.Chat,
                content = { openDrawer ->
                    openDrawerAction[0] = openDrawer
                    movablePage(page)
                },
            )
        } else {
            openDrawerAction[0] = {}
            movablePage(page)
        }
        if (updateSheet) updateState.update?.let { release ->
            UpdateSheet(release, BuildConfig.VERSION_NAME, BuildConfig.BETA,
                onOpenUrl = { openInBrowser(context, it) }, onDismiss = { updateSheet = false })
        }
    }
    }
    }

    // 通话的宿主在导航外面:通话页是页面栈里的一页,Leave它通话接着通(Server保活),随时能回去
    VoiceCallHost(voiceCall, voiceCallSignal + localVoiceCall, showPage = { nav.bringToTop(Route.VoiceCall) }, hidePage = { nav.leave(Route.VoiceCall) }, onGoConfigure = { gate ->
        // Standard通话缺的是Listen and speak的Model,去「Call mode」;Live call缺Credentials,Outgoing话页的Voice chat settings
        nav.push(if (gate == com.wangzan101.vexia_zovex.voicecall.ui.VoiceCallGateStage.NeedListenSpeak) Route.CallMode else Route.Calls)
    })

    // 备份RestoreOK了:进程里还是Import前那份Providers", "Conversations和Project,盘Up已经是Restore回来的Data。
    // 盖在最Up面", "只留「Turn off Vexia Zovex」:不点它就够不着任何页面,再写的东西也就不会落在刚Restore的FilesUp。
    val restored by BackupRestoreGate.restored.collectAsState()
    restored?.let { manifest ->
        BackupRestoredDialog(manifest, onCloseApp = { com.wangzan101.vexia_zovex.VexiaZovexRestart.closeForRestore(context) })
    }
    if (starPrompt) StarPromptDialog(
        onGoGitHub = {
            starPrompt = false
            starAwaitingReturn = true
            openGitHub(context, VexiaZovexLinks.REPO)
        },
        onStarred = { StarPromptState(context).markStarred(); starPrompt = false },
        onDismiss = { starPrompt = false },
    )
}

/** 自身Tools能Open的 Vexia Zovex 顶层页;只给这几页,不给Permissions/root/开发者子页。 */
private fun com.wangzan101.vexia_zovex.core.self.SelfScreen.route(): Route = when (this) {
    com.wangzan101.vexia_zovex.core.self.SelfScreen.Chat -> Route.Chat
    com.wangzan101.vexia_zovex.core.self.SelfScreen.Settings -> Route.Settings
    com.wangzan101.vexia_zovex.core.self.SelfScreen.Memory -> Route.Memory
    com.wangzan101.vexia_zovex.core.self.SelfScreen.Plans -> Route.Plans
    com.wangzan101.vexia_zovex.core.self.SelfScreen.Browser -> Route.Browser
    com.wangzan101.vexia_zovex.core.self.SelfScreen.Models -> Route.Models
    com.wangzan101.vexia_zovex.core.self.SelfScreen.Usage -> Route.Usage
    com.wangzan101.vexia_zovex.core.self.SelfScreen.About -> Route.About
}
