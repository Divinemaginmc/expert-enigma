package com.wangzan101.vexia_zovex.assistant

import com.wangzan101.vexia_zovex.diag.VexiaZovexLog
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.Bundle
import android.service.voice.VoiceInteractionSession
import android.view.View
import android.view.WindowManager
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.ComposeView
import androidx.core.view.WindowCompat
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.wangzan101.vexia_zovex.VexiaZovexApp
import com.wangzan101.vexia_zovex.R
import com.wangzan101.vexia_zovex.assistant.ui.AssistantPanel
import com.wangzan101.vexia_zovex.cap.phone.a11y.OverlayOwners
import com.wangzan101.vexia_zovex.cap.phone.a11y.applyShareChoice
import com.wangzan101.vexia_zovex.capsule.CapsuleTalk
import com.wangzan101.vexia_zovex.capsule.CapsuleVoice
import com.wangzan101.vexia_zovex.capsule.handIn
import com.wangzan101.vexia_zovex.chat.ui.screenThumbnail
import com.wangzan101.vexia_zovex.core.screen.user.CapturedScreen
import com.wangzan101.vexia_zovex.i18n.AppLanguage
import com.wangzan101.vexia_zovex.i18n.tr
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexTheme
import com.wangzan101.vexia_zovex.voice.HoldToTalk
import com.wangzan101.vexia_zovex.voice.SpeechFailure
import com.wangzan101.vexia_zovex.voice.ui.VoiceCopy
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 面板里此刻的Look(Compose Status,只在主线程Change)。 */
internal class AssistantUi {
    /** this screen截Down来", "EditOK了;没截(前台是 Vexia Zovex", "认不出 App)为 null。 */
    class Screen(val shot: CapturedScreen, val thumb: ImageBitmap?)

    var draft by mutableStateOf(" ")
    /** 还在等系统交来界面结构和Screenshot", "or在Edit。 */
    var collecting by mutableStateOf(false)
    var screen by mutableStateOf<Screen?>(null)
    /** User点了「不附this screen」。 */
    var attach by mutableStateOf(true)
    /** this screen的 App 在禁止名单里:Package名和Name,等User在面板Up放行。 */
    var shareBlocked by mutableStateOf<Pair<String, String>?>(null)
    /** 面板Up的一句Notes(没Listen清", "Voice用不了……);[noteOpensVexiaZovex] 时点它Open Vexia Zovex。 */
    var note by mutableStateOf<String?>(null)
    var noteOpensVexiaZovex by mutableStateOf(false)

    fun reset(collecting: Boolean) {
        draft = " "
        this.collecting = collecting
        screen = null
        attach = true
        shareBlocked = null
        note = null
        noteOpensVexiaZovex = false
    }
}

/**
 * Vexia Zovex 是Default数字助理时,UserLong-pressing电源键 / 主屏幕键", "从屏幕底角Up滑叫出来的那一次:在系统给助手的窗口里画一个Small面板
 * (不要「Show在OtherApplyUp层」,也不靠Floating capsule),收Down系统交来的前台界面结构和ScreenshotEdit成「this screen」([AssistScreen]),
 * UserSpeak一句(Hold to talk", "TappingListen写,和胶囊同一套 [CapsuleTalk])orType,发给 Vexia Zovex:和双击胶囊发屏幕走同一条路([handIn])。
 * Send后面板Collapse,Answer在胶囊卡片和Conversations里看。
 */
class AssistantSession(context: Context) : VoiceInteractionSession(context) {
    private val app get() = context.applicationContext as VexiaZovexApp
    private val owners = OverlayOwners()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    internal val ui = AssistantUi()
    internal val talk by lazy { CapsuleTalk(context, { app.voice }, scope, ::spoken) }
    /** 这次是TappingFromListen写的(Speak完字进Input框);按住Speak的松开Send now出。 */
    private var tapMode = false

    /** 这一次叫出来时系统交来的东西;[round] 每次叫出来加一,迟到的Up一次的结果不算。 */
    private var round = 0
    private val states = ArrayList<AssistState>()
    private var expected = -1
    private var screenshot: Bitmap? = null
    private var screenshotArrived = false
    private var wantsAssist = false
    private var wantsScreenshot = false
    private var waiting: Job? = null
    private var building: Deferred<Unit>? = null

    override fun onCreate() {
        super.onCreate()
        owners.start()
        // Content自己按系统栏和Input法让位(见面板的 imePadding)
        window?.window?.let {
            WindowCompat.setDecorFitsSystemWindows(it, false)
            it.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        }
    }

    override fun onCreateContentView(): View = ComposeView(AppLanguage.wrap(context)).apply {
        setViewTreeLifecycleOwner(owners)
        setViewTreeSavedStateRegistryOwner(owners)
        setViewTreeViewModelStoreOwner(owners)
        setContent {
            VexiaZovexTheme {
                AssistantPanel(
                    ui, talk,
                    onSend = { send(null) },
                    onDismiss = ::hide,
                    onMicTap = ::micTap,
                    onHoldStart = { begin(byTouch = true) },
                    onHoldEnd = { talk.finish(CapsuleVoice.Drop.Send) },
                    onShareChoice = ::allowShare,
                    onOpenVexiaZovex = ::openVexiaZovex,
                )
            }
        }
    }

    override fun onPrepareShow(args: Bundle?, showFlags: Int) {
        super.onPrepareShow(args, showFlags)
        round++
        states.clear()
        expected = -1
        screenshot = null
        screenshotArrived = false
        building = null
        wantsAssist = showFlags and SHOW_WITH_ASSIST != 0
        wantsScreenshot = showFlags and SHOW_WITH_SCREENSHOT != 0
        ui.reset(collecting = wantsAssist || wantsScreenshot)
        waiting?.cancel()
        // 系统没把东西交全(User在系统里关了「Use屏幕Up的Text」等)也不一直等
        if (ui.collecting) waiting = scope.launch {
            delay(WAIT_MS)
            build()
        }
    }

    override fun onHandleAssist(state: AssistState) {
        states += state
        expected = state.count
        collected()
    }

    override fun onHandleScreenshot(screenshot: Bitmap?) {
        this.screenshot = screenshot
        screenshotArrived = true
        collected()
    }

    private fun collected() {
        val assistDone = !wantsAssist || (expected >= 0 && states.size >= expected)
        val shotDone = !wantsScreenshot || screenshotArrived
        if (assistDone && shotDone) build()
    }

    /** 交来的东西Edit成this screen(在Background),OK了放进面板。只Edit一次。 */
    private fun build() {
        if (building != null || !ui.collecting) return
        waiting?.cancel()
        val r = round
        val st = states.toList()
        val bmp = screenshot
        building = scope.async {
            val shot = runCatching { AssistScreen.build(context, st, bmp) }
                .onFailure { VexiaZovexLog.w(TAG, "could not read the screen", it) }.getOrNull()
            if (r != round) return@async
            ui.collecting = false
            shot ?: return@async
            val thumb = withContext(Dispatchers.Default) { shot.jpeg?.let(::screenThumbnail) }
            ui.screen = AssistantUi.Screen(shot, thumb)
            val access = app.appAccess.current()
            shot.sourcePackages.firstOrNull { !access.canShare(it) }?.let { pkg ->
                ui.shareBlocked = pkg to (shot.screen.appLabel ?: pkg)
            }
        }
    }

    /** 面板Up「仅AllowShare屏幕」「移出禁止名单」:和胶囊截屏时弹的那一问同一套Choose。 */
    private fun allowShare(choice: Int) {
        val (pkg, _) = ui.shareBlocked ?: return
        if (runCatching { applyShareChoice(choice, pkg, app.appAccess) }.getOrDefault(false)) ui.shareBlocked = null
    }

    /**
     * Send:等this screenEditOK(还在等系统时先用已经到了的),放行了才附Up;没字也没屏不发。
     * 教学Medium面板留着(Notes由 [handIn] 给)。
     */
    private fun send(spoken: String?) {
        val words = (spoken ?: ui.draft).trim()
        scope.launch {
            if (ui.collecting) build()
            building?.await()
            val shot = ui.screen?.shot?.takeIf { ui.attach && ui.shareBlocked == null }
            if (words.isEmpty() && shot == null) return@launch
            val label = words.ifEmpty { tr(R.string.assistant_this_screen) }
            val ok = app.capsule.handIn(shot, words) { kind ->
                Toast.makeText(context, CapsuleVoice.sent(kind, label), Toast.LENGTH_SHORT).show()
            }
            if (ok) {
                ui.draft = " "
                hide()
            }
        }
    }

    private fun micTap() {
        if (talk.active && !talk.released) {
            talk.finish(CapsuleVoice.Drop.Edit)
            return
        }
        begin(byTouch = false)
        tapMode = true
    }

    private fun begin(byTouch: Boolean) {
        tapMode = false
        ui.note = null
        when (talk.begin(" ", byTouch)) {
            CapsuleTalk.Begin.Started -> Unit
            CapsuleTalk.Begin.NoPermission -> note(tr(R.string.capsule_voice_need_mic), opensVexiaZovex = true)
            is CapsuleTalk.Begin.Unavailable -> note(tr(R.string.capsule_voice_not_ready), opensVexiaZovex = true)
        }
    }

    /** Speak完了:TappingListen写的字接进Input框,按住Speak的Send now出;没Listen清", "Error时面板UpSpeak一句(Speak法和胶囊一样)。 */
    private fun spoken(drop: CapsuleVoice.Drop, state: HoldToTalk.State) {
        val tapped = tapMode
        tapMode = false
        when (state) {
            is HoldToTalk.State.Done -> {
                val text = HoldToTalk.join(ui.draft.trim(), state.text)
                if (tapped || drop == CapsuleVoice.Drop.Edit) ui.draft = text else send(text)
            }
            is HoldToTalk.State.Problem -> when (val why = state.why) {
                null -> note(VoiceCopy.NO_MATCH, opensVexiaZovex = false)
                SpeechFailure.NoPermission -> note(tr(R.string.capsule_voice_need_mic), opensVexiaZovex = true)
                is SpeechFailure.ServiceNoPermission -> note(tr(R.string.capsule_voice_service_need_mic), opensVexiaZovex = true)
                is SpeechFailure.Unavailable -> note(tr(R.string.capsule_voice_not_ready), opensVexiaZovex = true)
                else -> note(VoiceCopy.failure(why), opensVexiaZovex = false)
            }
            else -> Unit
        }
    }

    private fun note(text: String, opensVexiaZovex: Boolean) {
        ui.note = text
        ui.noteOpensVexiaZovex = opensVexiaZovex
    }

    /** Open Vexia Zovex(录音Permissions", "Voice chat settings在那里处理),面板Collapse。 */
    private fun openVexiaZovex() {
        context.packageManager.getLaunchIntentForPackage(context.packageName)?.let {
            runCatching { context.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        }
        hide()
    }

    override fun onHide() {
        talk.abort()
        waiting?.cancel()
        super.onHide()
    }

    override fun onDestroy() {
        talk.abort()
        scope.cancel()
        owners.destroy()
        super.onDestroy()
    }

    private companion object {
        const val TAG = "VexiaZovexAssistant"
        /** 等系统交来界面结构和Screenshot最多这么久。 */
        const val WAIT_MS = 2_500L
    }
}
