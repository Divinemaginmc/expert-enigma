package com.wangzan101.vexia_zovex.voice.ui

import android.Manifest
import com.wangzan101.vexia_zovex.ui.components.VexiaZovexSheet
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.SystemClock
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleStartEffect
import com.wangzan101.vexia_zovex.ui.components.appDetailsIntent
import com.wangzan101.vexia_zovex.R
import com.wangzan101.vexia_zovex.i18n.tr
import com.wangzan101.vexia_zovex.ui.components.ButtonKind
import com.wangzan101.vexia_zovex.ui.components.ButtonSize
import dev.chrisbanes.haze.HazeState
import com.wangzan101.vexia_zovex.ui.components.GlassBar
import com.wangzan101.vexia_zovex.ui.components.GlassBlurSupported
import com.wangzan101.vexia_zovex.ui.components.VexiaZovexButton
import com.wangzan101.vexia_zovex.ui.components.floatShadow
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexIcons
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexTheme
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexType
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexRadius
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexShapes
import com.wangzan101.vexia_zovex.voice.model.VoiceModelError
import com.wangzan101.vexia_zovex.voice.HoldToTalk
import com.wangzan101.vexia_zovex.voice.SpeechEngineSpec
import com.wangzan101.vexia_zovex.voice.model.VoiceModelEnvironment
import com.wangzan101.vexia_zovex.voice.ondevice.OnDeviceSttException
import com.wangzan101.vexia_zovex.voice.SpeechFailure
import com.wangzan101.vexia_zovex.voice.VoiceSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import com.wangzan101.vexia_zovex.chat.ui.ChatCopy
import com.wangzan101.vexia_zovex.chat.ui.ComposerMode
import com.wangzan101.vexia_zovex.chat.ui.Spinner
import com.wangzan101.vexia_zovex.settings.ui.models.edit

/**
 * ConversationsInput栏的Hold to talk:Input框Up的手势([holdToTalk])", "按住时整条变蓝的Input栏([VoiceBarCover])", "
 * Input栏Up方的「Listening」卡片和「Slide up to send or cancel」Notes", "没Listen清之类的轻Notes([VoiceFloat])", "
 * 「Voice input isn’t ready」和录音Permissions的Speak明([VoiceSheetHost])。Status都在 [HoldToTalk] 里,这里只管画和接线。
 */

/** 按住约这么久(毫秒)才FromListen;不到就是TappingType。 */
private const val HOLD_MS = 300L

/** 从手指按Down算,不到这么久(毫秒)松开就当误触", "没Listen清。 */
private const val MIN_TOTAL_MS = 500L

/** 一次最多Listen这么久;Last [COUNTDOWN_MS] 卡片RightDown角倒数。 */
private const val MAX_MS = 60_000L
private const val COUNTDOWN_MS = 10_000L

/** 「Listening」卡片还没排OK版时:手指往Up滑过这么多就是「松开Cancel」。 */
private val CancelLift = 80.dp

/** 手指要往Up滑过这么多,停在「Listening」卡片里才是「Let go to send」;拇指稍微一动不会就Send now出去。 */
private val SendLift = 32.dp

/** 松开时手指落在哪:Cancel", "Send now送,or都不是(字填进Input框)。 */
internal enum class VoiceAim { Fill, Send, Cancel }

/**
 * 按着Talk时手指的落点。[finger] 和 [card](「Listening」卡片)都是根布局坐标,[upPx] 是从按Down处往Move up了多少。
 * 卡片还没排OK版(空的)时照旧只看Up滑距离:过了 [cancelLiftPx] 是Cancel。
 * 排OK版后:手指在卡片Up沿以Up是Cancel(「Slide up to send or cancel」的Small胶囊就在那里);在卡片里", "且Up滑过 [sendLiftPx] 是Send now送;
 * 其余(还在Input栏Up", "or卡片和Input栏之间)是填进Input框。只看纵向,卡片本来就差不多和屏幕一样宽。
 */
internal fun voiceAim(finger: Offset, card: Rect, upPx: Float, cancelLiftPx: Float, sendLiftPx: Float): VoiceAim = when {
    card.isEmpty -> if (upPx > cancelLiftPx) VoiceAim.Cancel else VoiceAim.Fill
    finger.y < card.top -> VoiceAim.Cancel
    finger.y <= card.bottom && upPx > sendLiftPx -> VoiceAim.Send
    else -> VoiceAim.Fill
}

/** 底部弹层:哪种Speak明。 */
internal sealed interface VoiceSheet {
    data object Permission : VoiceSheet
    /** 已经Allow录音,Speech inputServer仍SpeakNonePermissionsor录音Error:Speak明系统的Microphone总开关和Permissions管理,or被别的Apply占用。 */
    data object MicBlocked : VoiceSheet
    data class Unavailable(val why: SpeechEngineSpec.Why) : VoiceSheet
    /** 缺录音Permissions的是Speech inputServer(另一个Apply),不是 Vexia Zovex:Speak明这一点,「Set up」Open的是它的Settings页。 */
    data class ServicePermission(val service: com.wangzan101.vexia_zovex.voice.SpeechServiceTarget) : VoiceSheet
}

/**
 * 按着时Listen到的字:定Down的深色", "还在变的浅色。放不Down [maxLines] 行时按 [VoiceCopy.fitHeard] 去掉前面Speak完的整句,
 * 最New的字一直看得见。Input框和Floating capsule共用。
 */
@Composable
internal fun HeardText(stable: String, tail: String, style: androidx.compose.ui.text.TextStyle, maxLines: Int, modifier: Modifier = Modifier) {
    val c = VexiaZovexTheme.colors
    val measurer = androidx.compose.ui.text.rememberTextMeasurer()
    androidx.compose.foundation.layout.BoxWithConstraints(modifier) {
        val width = constraints.maxWidth
        val (shownStable, shownTail) = remember(stable, tail, width, style, maxLines) {
            VoiceCopy.fitHeard(stable, tail) { st, tl ->
                measurer.measure(
                    androidx.compose.ui.text.AnnotatedString(st + tl), style,
                    constraints = androidx.compose.ui.unit.Constraints(maxWidth = width.coerceAtLeast(1)),
                ).lineCount <= maxLines
            }
        }
        Text(
            buildAnnotatedString {
                withStyle(SpanStyle(color = c.ink)) { append(shownStable) }
                withStyle(SpanStyle(color = c.ink2)) { append(shownTail) }
            },
            Modifier.fillMaxWidth(), style = style, maxLines = maxLines, overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * 本机Speech inputError给User的那一句:原因链里是「Files损坏」([OnDeviceSttException.Kind.Corrupt])才Speak「Voice packs已损坏,请Download again」;
 * 超时", "内存不足", "解码Error([OnDeviceSttException.Kind.Failed])", "Cancel", "Model被释放", "清单读不了等Download again没用,只Speak「离线Speech inputError,请Retry」。
 */
internal fun onDeviceFailureText(error: VoiceModelError.OnDeviceFailed): Int {
    val corrupt = generateSequence<Throwable>(error) { it.cause }.take(8)
        .any { it is OnDeviceSttException && it.kind == OnDeviceSttException.Kind.Corrupt }
    return if (corrupt) R.string.voice_pack_corrupt_error else R.string.voice_on_device_failed
}

/** Hold to talk时界面Up要的Text;不碰界面,单测直接测。 */
internal object VoiceCopy {
    /** 一句Speak完的地方:这些标点之后断开。 */
    private val sentenceEnd = setOf('。', '！', '？', '；', '!', '?', ';', '.', '…', '\n')

    /**
     * 按着时Listen到的字太多", "卡片里放不Down时:从前面去掉已经Speak完的整句([stable] 里句号", "问号等之后断开),前面加「…」,
     * 留DownRecent的几句和还在Speak的 [tail];只剩还在Speak的那句也放不Down时,留它的末尾。[fits] 量一段字(定Down的", "还在变的)放不放得Down。
     * 只ChangeShow,交出去的Text不变。
     */
    fun fitHeard(stable: String, tail: String, fits: (String, String) -> Boolean): Pair<String, String> {
        if (fits(stable, tail)) return stable to tail
        val cuts = stable.indices.filter { stable[it] in sentenceEnd && it + 1 < stable.length }.map { it + 1 }
        for (cut in cuts) {
            val rest = ELLIPSIS + stable.substring(cut).trimStart()
            if (fits(rest, tail)) return rest to tail
        }
        if (fits(ELLIPSIS, tail)) return ELLIPSIS to tail
        // 还在Speak的那句自己就放不Down:找能放Down的最长末尾
        var lo = 0
        var hi = tail.length
        while (lo < hi) {
            val mid = (lo + hi + 1) / 2
            if (fits(ELLIPSIS, tail.takeLast(mid))) lo = mid else hi = mid - 1
        }
        return ELLIPSIS to tail.takeLast(lo)
    }

    private const val ELLIPSIS = "…"

    /** 卡片顶Up的Small标签:用的是哪个转Text。 */
    fun engine(spec: SpeechEngineSpec): String = when (spec) {
        is SpeechEngineSpec.Doubao -> tr(R.string.speech_doubao_model)
        is SpeechEngineSpec.FunAsr -> tr(R.string.speech_funasr_model)
        is SpeechEngineSpec.Bailian -> spec.model
        is SpeechEngineSpec.System -> tr(if (spec.onDevice) R.string.voice_engine_phone_offline else R.string.voice_engine_phone)
        is SpeechEngineSpec.Provider -> spec.model
        is SpeechEngineSpec.Vendor -> spec.model
        is SpeechEngineSpec.OnDevice -> tr(R.string.voice_engine_on_device)
        is SpeechEngineSpec.Unavailable -> " "
    }

    /** Error时Input栏Up方那一句;Permissions", "引擎用不了平时走Speak明弹层,这里只给一句Title兜底。 */
    fun failure(why: SpeechFailure): String = when (why) {
        SpeechFailure.Busy -> tr(R.string.voice_busy)
        SpeechFailure.Network -> tr(R.string.voice_network)
        SpeechFailure.MicUnavailable, SpeechFailure.AudioError -> tr(R.string.voice_mic_unavailable)
        is SpeechFailure.Provider -> when (why.error) {
            // 本机Voice packs没装:和开不了会话时同一句「Needs download」
            is VoiceModelError.PackMissing -> unavailable(SpeechEngineSpec.Why.VoicePackMissing)
            // 本机Speech inputError:Speak该怎么办,不露英文的原因(只有Files坏了才叫人Download again)
            is VoiceModelError.OnDeviceFailed -> tr(onDeviceFailureText(why.error))
            // Providers的错沿用ModelError时的Speak法(额度", "Key", "找不到Model……)
            else -> tr(R.string.voice_provider_failed, why.error.message.orEmpty())
        }
        SpeechFailure.NoPermission -> tr(R.string.voice_permission_title)
        is SpeechFailure.ServiceNoPermission -> tr(R.string.voice_service_permission_title)
        is SpeechFailure.Unavailable -> tr(R.string.voice_unavailable_title)
    }

    val NO_MATCH get() = tr(R.string.voice_no_match)

    fun unavailable(why: SpeechEngineSpec.Why): String = when (why) {
        SpeechEngineSpec.Why.DoubaoNotConfigured -> tr(R.string.speech_doubao_missing)
        SpeechEngineSpec.Why.BailianNotConfigured -> tr(R.string.speech_bailian_missing)
        SpeechEngineSpec.Why.NoSystemNoModel -> tr(R.string.voice_unavailable_no_engine)
        SpeechEngineSpec.Why.SystemGone -> tr(R.string.voice_unavailable_system_gone)
        SpeechEngineSpec.Why.SystemNoResponse -> tr(R.string.voice_unavailable_system_silent)
        SpeechEngineSpec.Why.SystemFailed -> tr(R.string.voice_unavailable_system_failed)
        SpeechEngineSpec.Why.ProviderGone -> tr(R.string.voice_unavailable_provider_gone)
        SpeechEngineSpec.Why.Off -> tr(R.string.voice_unavailable_off)
        SpeechEngineSpec.Why.VoicePackMissing -> tr(R.string.voice_unavailable_pack_missing)
        SpeechEngineSpec.Why.OnDeviceUnsupported -> tr(R.string.voice_unavailable_on_device_unsupported)
    }

    /** 「Voice input isn’t ready」里要不要给「Download an offline voice pack」:None能用的Speech input", "自带Speech input不响应", "选的Voice packs没装。 */
    fun offersVoicePacks(why: SpeechEngineSpec.Why): Boolean = when (why) {
        SpeechEngineSpec.Why.NoSystemNoModel, SpeechEngineSpec.Why.SystemNoResponse, SpeechEngineSpec.Why.VoicePackMissing -> true
        else -> false
    }

    /** Last十秒的倒数;还早时为 null。 */
    fun countdown(elapsedMs: Long): String? {
        val left = MAX_MS - elapsedMs
        if (left > COUNTDOWN_MS) return null
        return tr(R.string.voice_left, ((left + 999) / 1000).toInt().coerceAtLeast(0))
    }
}

/**
 * Input栏一次Hold to talk的界面Status:手指是不是还按着([holding])", "卡片Up的引擎标签", "弹层和轻Notes。
 * 开会话", "转事件", "收尾都交给 [hold]。
 */
@Stable
internal class VoiceHold(private val voice: VoiceSource, private val scope: CoroutineScope) {
    // 「太短」按手指按Down算不到半秒:FromListen时已经按了 HOLD_MS,Status机只再数剩Down的
    val hold = HoldToTalk(clock = SystemClock::elapsedRealtime, maxMs = MAX_MS, minMs = MIN_TOTAL_MS - HOLD_MS)

    /** 引擎NowUnavailable(Speech inputServerNo response/没配Providers)。手势照常进Voice流程(begin 弹Speak明页),这只决定点话筒是Notes还是直接弹Speak明。 */
    internal val engineUsable: Boolean get() = voice.spec() !is SpeechEngineSpec.Unavailable

    /** 点话筒时引擎Unavailable:弹「Voice input isn’t ready」Speak明页(原因 + Pick one引擎的路),功能Unavailable也不装死。 */
    fun explainUnavailable() {
        toast = null
        (voice.spec() as? SpeechEngineSpec.Unavailable)?.let { sheet = VoiceSheet.Unavailable(it.why) }
    }

    /** Long-pressingFrom以后手指还没Leave。 */
    var holding by mutableStateOf(false)
        private set
    var engine by mutableStateOf(" ")
        private set
    var sheet by mutableStateOf<VoiceSheet?>(null)
    var toast by mutableStateOf<String?>(null)

    /** 有录音Permissions时Back true;None时去要(or弹Speak明)并Back false,这一次不From。由界面装Up(要 Activity)。 */
    internal var ensureMic: () -> Boolean = { true }
    internal var haptic: () -> Unit = {}
    private var collector: Job? = null

    /**
     * 「Listening」卡片在根布局里的Location,卡片排OK版后报Up来。松开后卡片还在(在等字)时照样留着:
     * 这时再按住,卡片没动", "不会再报一次。
     */
    internal var cardAt = Rect.Zero
    /** Calls方能Send now出时才有「Let go to send」;不能时手指在卡片里也只是填进Input框。 */
    internal var canSend = false

    /**
     * Long-pressing到时:先看能不能用", "有NonePermissions,都行才FromListen。
     * Up一段松开后还在转(Providers卡住", "or自带Speech input在收尾)也可以重New按:Up一段不要了,由 [HoldToTalk.press] Cancel。
     */
    fun begin() {
        if (holding) return
        toast = null
        hold.reset()
        val spec = voice.spec()
        if (spec is SpeechEngineSpec.Unavailable) {
            sheet = VoiceSheet.Unavailable(spec.why)
            return
        }
        if (!ensureMic()) return
        haptic()
        val session = voice.start()
        engine = VoiceCopy.engine(spec)
        hold.press(session)
        holding = true
        collector?.cancel()
        collector = scope.launch { session.events.collect { hold.onEvent(it) } }
    }

    /** 手指移到了根布局里的 [finger],比按Down处往Up [upPx]:算出落点告诉Status机。 */
    fun move(finger: Offset, upPx: Float, cancelLiftPx: Float, sendLiftPx: Float) {
        if (!holding) return
        val aim = voiceAim(finger, cardAt, upPx, cancelLiftPx, sendLiftPx)
        hold.aim(cancel = aim == VoiceAim.Cancel, send = aim == VoiceAim.Send && canSend)
    }

    /** 手指Leave:交给Status机(Cancel", "Send now送", "太短", "收尾)。 */
    fun end() {
        if (!holding) return
        holding = false
        hold.release()
    }

    /** 手势被打断", "Leave页面", "转屏", "App 到Background:这一段不要了。 */
    fun abort() {
        holding = false
        hold.dispose()
        collector?.cancel()
        collector = null
    }
}

private val IdleState = MutableStateFlow<HoldToTalk.State>(HoldToTalk.State.Idle)

/**
 * Input栏要的那一份 [VoiceHold];None [voice] orUser在Settings里选了「None」时为 null(Input框只能Type)。
 * Speak完的字交给 [onText];松开在「Let go to send」Up时交给 [onSend],Send now出。None [onSend] 时None「Let go to send」。
 */
@Composable
internal fun rememberVoiceHold(voice: VoiceSource?, onText: (String) -> Unit, onSend: ((String) -> Unit)? = null): VoiceHold? {
    val off = remember(voice) {
        val spec = voice?.spec()
        voice == null || (spec is SpeechEngineSpec.Unavailable && spec.why == SpeechEngineSpec.Why.Off)
    }
    val scope = rememberCoroutineScope()
    val vh = remember(voice, off) { if (off || voice == null) null else VoiceHold(voice, scope) } ?: return null
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        MicDenial.InputBar.record(context, denied = !granted)
    }
    vh.haptic = { haptics.performHapticFeedback(HapticFeedbackType.LongPress) }
    vh.canSend = onSend != null
    vh.ensureMic = {
        if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) true
        else {
            // 第一次按住才要Permissions;拒过且系统不再弹框时,Change成Speak明 + 去系统Settings
            if (MicDenial.InputBar.blocked(context)) vh.sheet = VoiceSheet.Permission else launcher.launch(Manifest.permission.RECORD_AUDIO)
            false
        }
    }
    val state by vh.hold.state.collectAsState()
    LaunchedEffect(state) {
        when (val s = state) {
            is HoldToTalk.State.Done -> {
                if (s.send && onSend != null) onSend(s.text) else onText(s.text)
                vh.hold.reset()
            }
            is HoldToTalk.State.Problem -> {
                when (val why = s.why) {
                    null -> vh.toast = VoiceCopy.NO_MATCH
                    is SpeechFailure.Unavailable -> vh.sheet = VoiceSheet.Unavailable(why.why)
                    // 录音Permissions还没给:照旧弹系统框or「Set up」。已经给了仍报NonePermissions,orSpeech inputServer报录音Error:
                    // 另弹Speak明(系统的Microphone总开关", "Permissions管理)。Microphone起不来的Other情况照旧Notes可能被占用
                    // 查得出来是Speech inputServer自己None录音Permissions:Speak明是它,带User去它的Settings页(去 Vexia Zovex 的Permissions页是指错了地方)
                    is SpeechFailure.ServiceNoPermission -> vh.sheet = VoiceSheet.ServicePermission(why.service)
                    SpeechFailure.NoPermission -> if (vh.ensureMic()) vh.sheet = VoiceSheet.MicBlocked
                    SpeechFailure.AudioError -> vh.sheet = VoiceSheet.MicBlocked
                    else -> vh.toast = VoiceCopy.failure(why)
                }
                vh.hold.reset()
            }
            else -> Unit
        }
    }
    // 按着时由界面推着走:计时", "到 60 秒收尾(录音到点自己停,不收尾字就丢了)
    val listening = state is HoldToTalk.State.Listening
    LaunchedEffect(listening) {
        while (listening) {
            delay(100)
            vh.hold.tick()
        }
    }
    LaunchedEffect(vh.toast) {
        val t = vh.toast ?: return@LaunchedEffect
        delay(if (t == VoiceCopy.NO_MATCH) 2_000 else 3_500)
        vh.toast = null
    }
    // Leave页面", "转屏", "App 到Background:丢掉正在Speak的这一段
    LifecycleStartEffect(vh) { onStopOrDispose { vh.abort() } }
    return vh
}

/** [vh] 此刻的Status;None [vh] 时一直是平时。 */
@Composable
internal fun voiceState(vh: VoiceHold?): HoldToTalk.State = (vh?.hold?.state ?: IdleState).collectAsState().value

/**
 * 盖在没聚焦的Input框Up的手势:Tapping照旧Type([onTap] 聚焦弹键盘),按住约 0.3 秒FromListen,
 * 按着往Up滑进「Listening」卡片是Send now送", "滑过卡片Up沿是Cancel(见 [voiceAim]),松开交给Status机。
 */
@Composable
internal fun Modifier.holdToTalk(vh: VoiceHold, onTap: () -> Unit): Modifier {
    val density = LocalDensity.current
    val cancelLift = with(density) { CancelLift.toPx() }
    val sendLift = with(density) { SendLift.toPx() }
    // 手势这块在根布局里的Location:手指的坐标是相对它的,卡片的是根布局的
    val origin = remember { arrayOf(Offset.Zero) }
    return onGloballyPositioned { origin[0] = it.positionInRoot() }.pointerInput(vh, cancelLift, sendLift) {
        awaitEachGesture {
            val down = awaitFirstDown()
            down.consume()
            // true:Tapping;false:手指动了or没了,不算我们的;null:按满了FromListen——引擎Unavailable也由 begin 弹Speak明页,功能入口不消失
            val tapped = withTimeoutOrNull<Boolean>(HOLD_MS) {
                var result: Boolean? = null
                while (result == null) {
                    val ch = awaitPointerEvent().changes.firstOrNull { it.id == down.id }
                    result = when {
                        ch == null -> false
                        !ch.pressed -> { ch.consume(); true }
                        (ch.position - down.position).getDistance() > viewConfiguration.touchSlop -> false
                        else -> null
                    }
                }
                result
            }
            when (tapped) {
                true -> { onTap(); return@awaitEachGesture }
                false -> return@awaitEachGesture
                null -> Unit
            }
            vh.begin()
            if (!vh.holding) {
                // 没起Listen:Speak明页/Permissions框已经弹出来了。按住了就留着Speak明页——这是User发现Voice入口", "被带Set up的路;
                // 不足半秒松手照旧回退点按:收掉Speak明页", "当点按处理,不吃手势
                while (true) {
                    val ch = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: return@awaitEachGesture
                    if (!ch.pressed) {
                        ch.consume()
                        if (ch.uptimeMillis - down.uptimeMillis < MIN_TOTAL_MS) { vh.sheet = null; onTap() }
                        return@awaitEachGesture
                    }
                    ch.consume()
                }
            }
            var ended = false
            try {
                while (true) {
                    val ch = awaitPointerEvent().changes.firstOrNull { it.id == down.id }
                    if (ch == null || !ch.pressed) {
                        ch?.consume()
                        ended = true
                        vh.end()
                        // 按得太短(多半是Think来点按的):Status机已当没Listen清Cancel,这里补当点按——开键盘/出Notes,不吃手势
                        if (ch != null && ch.uptimeMillis - down.uptimeMillis < MIN_TOTAL_MS) onTap()
                        break
                    }
                    ch.consume()
                    vh.move(origin[0] + ch.position, down.position.y - ch.position.y, cancelLift, sendLift)
                }
            } finally {
                if (!ended) vh.abort()
            }
        }
    }
}

/** 按着时整条Input栏变蓝(Up滑到Cancel时变红", "滑进卡片要Send now送时变绿),Medium间波形和「Let go to fill in」;盖在玻璃Input栏Up。 */
@Composable
internal fun VoiceBarCover(vh: VoiceHold, state: HoldToTalk.State, reduceMotion: Boolean, modifier: Modifier = Modifier) {
    val s = state as? HoldToTalk.State.Listening
    if (!vh.holding || s == null) return
    val c = VexiaZovexTheme.colors
    val label = when {
        s.cancelArmed -> stringResource(R.string.voice_release_cancel)
        s.sendArmed -> stringResource(R.string.voice_release_send)
        s.live -> stringResource(R.string.voice_release_fill)
        else -> stringResource(R.string.voice_release_convert)
    }
    Row(
        modifier.clip(CircleShape).background(aimTone(s, c.accent)).testTag("voice-bar"),
        horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        VoiceWave(s.level, flat = s.cancelArmed, reduceMotion = reduceMotion, color = c.onAccent)
        Text(label, style = BarLabel, color = c.onAccent, maxLines = 1)
    }
}

/** 波形:14 根细条,HighLow跟着音量走;关了动画时只跟音量,不自己摆。Input栏和Floating capsule的Talk面板共用。 */
@Composable
internal fun VoiceWave(level: Float, flat: Boolean, reduceMotion: Boolean, color: Color) {
    val loud by animateFloatAsState(if (flat) 0f else level.coerceIn(0f, 1f), if (reduceMotion) snap() else tween(120), label = "wave-level")
    val phase = if (reduceMotion || flat) 0f else rememberInfiniteTransition(label = "wave").animateFloat(
        0f, (2 * Math.PI).toFloat(), infiniteRepeatable(tween(1000, easing = LinearEasing), RepeatMode.Restart), label = "wave-phase",
    ).value
    Row(Modifier.height(22.dp), horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.CenterVertically) {
        repeat(WAVE_BARS) { k ->
            val peak = 8f + kotlin.math.abs(kotlin.math.sin(k * 1.7f)) * 14f
            val swing = if (reduceMotion) 1f else 0.55f + 0.45f * kotlin.math.sin(phase + k * 0.9f)
            val h = if (flat) 4f else 5f + (peak - 5f) * (0.25f + 0.75f * loud) * swing
            Box(Modifier.width(3.dp).height(h.dp).background(color, VexiaZovexShapes.Micro))
        }
    }
}

private const val WAVE_BARS = 14

/**
 * Input栏Up方浮起的那一层,不占布局(放在Input栏前面", "High度算 0", "往Up画):
 * 按着时的「Slide up to send or cancel」Notes", "「Listening」卡片,以及没Listen清之类的轻Notes。
 * [title] 是卡片顶Up那句(平时「Listening」,任务在跑时「插话给『…』」)。
 */
@Composable
internal fun VoiceFloat(vh: VoiceHold, state: HoldToTalk.State, title: String, haze: HazeState?, reduceMotion: Boolean) {
    val gap = with(LocalDensity.current) { 12.dp.roundToPx() }
    val listening = state as? HoldToTalk.State.Listening
    // 卡片Collapse的动画里还要画Last那一刻的Content
    val last = remember { arrayOfNulls<HoldToTalk.State.Listening>(1) }
    if (listening != null) last[0] = listening
    Box(
        Modifier.fillMaxWidth().layout { m, cons ->
            val p = m.measure(cons.copy(minHeight = 0, maxHeight = Constraints.Infinity))
            layout(cons.maxWidth, 0) { p.place(0, -p.height - gap) }
        },
    ) {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            val armed = listening?.cancelArmed == true
            AnimatedVisibility(vh.holding && listening != null, enter = fadeIn(tween(if (reduceMotion) 0 else 200)), exit = fadeOut(tween(if (reduceMotion) 0 else 150))) {
                CancelHint(armed, Modifier.padding(bottom = 14.dp))
            }
            AnimatedVisibility(
                listening != null,
                enter = if (reduceMotion) fadeIn(snap()) else
                    fadeIn(tween(200)) + slideInVertically(tween(200)) { it / 12 } + scaleIn(tween(200), initialScale = 0.98f),
                exit = fadeOut(tween(if (reduceMotion) 0 else 150)),
            ) {
                last[0]?.let { ListenCard(it, title, vh.engine, haze) { at -> vh.cardAt = at } }
            }
            val toast = vh.toast
            if (toast != null && listening == null) VoiceToast(toast)
        }
    }
}

/** 「Slide up to send or cancel」的Small胶囊:往Up滑进卡片是Send", "再滑过卡片到这里是Cancel;滑到这里变红写「Let go to cancel」。 */
@Composable
private fun CancelHint(armed: Boolean, modifier: Modifier = Modifier) {
    val c = VexiaZovexTheme.colors
    val shape = VexiaZovexShapes.Card
    Row(
        modifier.floatShadow(c, shape).background(if (armed) c.bad else c.surface, shape)
            .padding(horizontal = 14.dp, vertical = 7.dp).testTag("voice-cancel-hint"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        val fg = if (armed) c.onAccent else c.ink2
        Icon(VexiaZovexIcons.Up, null, Modifier.size(15.dp), tint = fg)
        Text(stringResource(if (armed) R.string.voice_release_cancel else R.string.voice_slide_send_cancel), style = HintText, color = fg)
    }
}

/**
 * 「Listening」卡片:顶Previous match红点(在录)", "Speak给谁", "用的哪个转Text", "Time taken;Medium间Realtime的字(末尾还可能变的几个字浅一些);
 * 底DownSpeak松开以后会怎样,Last十秒倒数。Up滑到Cancel时字划掉", "边框变红;滑进卡片要Send now送时边框变绿。
 * 排OK版后把自己在根布局里的Location交给 [onPlaced](手指落在卡片里就是Send now送)。
 */
@Composable
private fun ListenCard(
    s: HoldToTalk.State.Listening, title: String, engine: String, haze: HazeState?, onPlaced: (Rect) -> Unit,
) {
    val c = VexiaZovexTheme.colors
    val shape = RoundedCornerShape(VexiaZovexRadius.Bubble)
    GlassBar(
        Modifier.fillMaxWidth().testTag("voice-listen").onGloballyPositioned { onPlaced(it.boundsInRoot()) }
            .then(if (s.cancelArmed || s.sendArmed) Modifier.border(1.5.dp, aimTone(s, c.accent), shape) else Modifier),
        haze, shape,
    ) {
        Column(Modifier.weight(1f).padding(start = 10.dp, end = 10.dp, top = 8.dp, bottom = 6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                RecDot(s)
                Text(title, Modifier.weight(1f, fill = false), style = HeadText, color = c.ink2, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (engine.isNotEmpty()) {
                    Text(
                        engine, Modifier.background(c.fill, VexiaZovexShapes.Tile).padding(horizontal = 8.dp, vertical = 2.dp),
                        style = ChipText, color = c.ink2, maxLines = 1,
                    )
                }
                Spacer(Modifier.weight(1f))
                Text(ChatCopy.clock(s.elapsedMs), style = TimeText, color = c.ink3)
            }
            val heard = s.stable + s.tail
            val style = if (s.cancelArmed) ListenText.copy(textDecoration = TextDecoration.LineThrough) else ListenText
            val modifier = Modifier.fillMaxWidth().padding(top = 10.dp).heightIn(min = 54.dp).alpha(if (s.cancelArmed) 0.4f else 1f)
            if (heard.isEmpty()) {
                Text(
                    stringResource(if (s.live) R.string.voice_say_now else R.string.voice_recording), modifier,
                    style = style, color = c.ink3, maxLines = 6, overflow = TextOverflow.Ellipsis,
                )
            } else {
                HeardText(s.stable, s.tail, style, maxLines = 6, modifier)
            }
            Row(Modifier.fillMaxWidth().padding(top = 8.dp)) {
                Text(
                    stringResource(if (s.live) R.string.voice_foot_live else R.string.voice_foot_convert),
                    Modifier.weight(1f), style = FootText, color = c.ink3, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                if (!s.unlimited) VoiceCopy.countdown(s.elapsedMs)?.let { Text(it, style = FootText, color = c.warn) }
            }
        }
    }
}

/** 卡片顶Up那个点:在录时Blue一圈一圈往外;要Cancel时变红", "要Send now送时变绿,都不动。 */
@Composable
private fun RecDot(s: HoldToTalk.State.Listening) {
    val c = VexiaZovexTheme.colors
    val reduce = VexiaZovexTheme.reduceMotion
    val armed = s.cancelArmed || s.sendArmed
    val halo = if (armed || reduce) 0f else rememberInfiniteTransition(label = "rec").animateFloat(
        0f, 1f, infiniteRepeatable(tween(600), RepeatMode.Reverse), label = "rec-halo",
    ).value
    val dot = aimTone(s, c.accent)
    val soft = c.accentSoft
    Box(
        Modifier.size(8.dp).drawBehind {
            if (halo > 0f) drawCircle(soft, radius = size.minDimension / 2 + 5.dp.toPx() * halo)
            drawCircle(dot)
        },
    )
}

/** 落点的颜色:Cancel红", "Send now送绿,其余 [idle]。Input栏", "卡片边框和卡片Up的点共用,和Cancel一个样式。 */
@Composable
private fun aimTone(s: HoldToTalk.State.Listening, idle: Color): Color {
    val c = VexiaZovexTheme.colors
    return when {
        s.cancelArmed -> c.bad
        s.sendArmed -> c.ok
        else -> idle
    }
}

/** Input栏Up方的一句轻Notes(没Listen清", "Speech inputServer忙……),一会儿自己消失。 */
@Composable
private fun VoiceToast(text: String) {
    val c = VexiaZovexTheme.colors
    Text(
        text,
        Modifier.background(c.ink.copy(alpha = 0.88f), VexiaZovexShapes.Card).padding(horizontal = 16.dp, vertical = 9.dp).testTag("voice-toast"),
        style = ToastText, color = c.bg, maxLines = 2,
    )
}

/** Providers松开后在转:Input框里转圈加「Converting…」。 */
@Composable
internal fun VoiceConverting(modifier: Modifier = Modifier) {
    val c = VexiaZovexTheme.colors
    Row(modifier.testTag("voice-converting"), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Spinner(Modifier.size(13.dp), spinning = !VexiaZovexTheme.reduceMotion, track = c.accentSoft, head = c.accent)
        Text(stringResource(R.string.voice_converting), style = VexiaZovexType.Body, color = c.ink2, maxLines = 1)
    }
}

/** 能Hold to talk时的灰字：Left对齐,和光标Location一致(这行第一身份是文本框)。 */
@Composable
internal fun VoicePlaceholder(mode: ComposerMode, modifier: Modifier = Modifier) {
    val c = VexiaZovexTheme.colors
    Row(modifier.fillMaxWidth()) {
        Text(ChatCopy.voicePlaceholder(mode), style = VexiaZovexType.Body, color = c.ink3, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** 按着Talk时ConversationsContent虚化变淡,注意力在卡片Up;安卓 12 以Down只变淡。 */
@Composable
internal fun Modifier.voiceDim(on: Boolean, reduceMotion: Boolean): Modifier {
    val p by animateFloatAsState(if (on) 1f else 0f, if (reduceMotion) snap() else tween(250), label = "voice-dim")
    if (p == 0f) return this
    return graphicsLayer {
        alpha = 1f - 0.55f * p
        if (GlassBlurSupported) {
            val r = 1.5.dp.toPx() * p
            renderEffect = if (r >= 0.5f) BlurEffect(r, r, TileMode.Clamp) else null
        }
    }
}

/** 「Voice input isn’t ready」(「Pick one」到Settings里选转Text)和录音Permissions的Speak明(「Set up」到系统里 Vexia Zovex 的Permissions页)。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun VoiceSheetHost(
    vh: VoiceHold,
    onPickSpeech: () -> Unit,
    onOpenVoicePacks: () -> Unit = {},
    /** 这台Device有None能跑的Offline voice packs(None就不给「Download an offline voice pack」);null 是看 App 里的Voice packs环境。Test里Use掉。 */
    voicePacksAvailable: (() -> Boolean)? = null,
) {
    val sheet = vh.sheet ?: return
    val c = VexiaZovexTheme.colors
    val context = LocalContext.current
    val packsHere = remember(sheet) {
        (sheet as? VoiceSheet.Unavailable)?.let { VoiceCopy.offersVoicePacks(it.why) } == true &&
            (voicePacksAvailable?.invoke() ?: VoiceModelEnvironment.get(context).hasRunnableVoicePacks())
    }
    // Voice packs缺了:主按钮就是去Download;别的没引擎的情况在Down面再加一个
    val packFirst = packsHere && (sheet as VoiceSheet.Unavailable).why == SpeechEngineSpec.Why.VoicePackMissing
    val title: String
    val body: String
    val action: String
    val go: () -> Unit
    when (sheet) {
        is VoiceSheet.Unavailable -> {
            title = stringResource(R.string.voice_unavailable_title)
            body = VoiceCopy.unavailable(sheet.why)
            action = stringResource(if (packFirst) R.string.voice_go_voice_packs else R.string.voice_go_pick)
            go = if (packFirst) onOpenVoicePacks else onPickSpeech
        }
        is VoiceSheet.ServicePermission -> {
            val service = sheet.service
            title = stringResource(R.string.voice_service_permission_title)
            body = stringResource(R.string.voice_service_permission_body, service.label)
            action = stringResource(R.string.voice_permission_open)
            // Vexia Zovex 不能替别的Apply申请Permissions,只能带User到它的Settings页。回来之后不自己重New录音:Down次按住时再试。
            // 这一页打不开时(有的系统不让看某些Apply的Details)告诉User到哪里找
            go = {
                try {
                    context.startActivity(
                        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", service.packageName, null))
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    )
                } catch (_: RuntimeException) {
                    vh.toast = tr(R.string.voice_service_settings_failed, service.label)
                }
            }
        }
        VoiceSheet.Permission, VoiceSheet.MicBlocked -> {
            val blocked = sheet == VoiceSheet.MicBlocked
            title = stringResource(if (blocked) R.string.voice_mic_blocked_title else R.string.voice_permission_title)
            body = stringResource(if (blocked) R.string.voice_mic_blocked_body else R.string.voice_permission_body)
            action = stringResource(R.string.voice_permission_open)
            go = {
                context.startActivity(appDetailsIntent(context))
            }
        }
    }
    VexiaZovexSheet(
        onDismissRequest = { vh.sheet = null },
    ) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(start = 20.dp, end = 20.dp, bottom = 18.dp).testTag("voice-sheet")) {
            Text(title, style = VexiaZovexType.Title, color = c.ink)
            Text(body, Modifier.padding(top = 8.dp), style = SheetBody, color = c.ink2)
            Row(Modifier.fillMaxWidth().padding(top = 18.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                VexiaZovexButton(stringResource(R.string.ok_got_it), { vh.sheet = null }, Modifier.weight(1f), kind = ButtonKind.Tonal, size = ButtonSize.Medium)
                VexiaZovexButton(action, { vh.sheet = null; go() }, Modifier.weight(1f), size = ButtonSize.Medium)
            }
            if (packsHere && !packFirst) {
                VexiaZovexButton(
                    stringResource(R.string.voice_go_voice_packs),
                    { vh.sheet = null; onOpenVoicePacks() },
                    Modifier.fillMaxWidth().padding(top = 10.dp).testTag("voice-sheet-voice-packs"),
                    kind = ButtonKind.Tonal,
                    size = ButtonSize.Medium,
                )
            }
        }
    }
}

private val BarLabel = VexiaZovexType.Value.copy(fontWeight = FontWeight.Medium)
private val HintText = VexiaZovexType.Label
private val HeadText = VexiaZovexType.Hint
private val ChipText = VexiaZovexType.Micro
private val TimeText = VexiaZovexType.Hint.copy(fontFeatureSettings = "tnum")
private val ListenText = VexiaZovexType.Title
private val FootText = VexiaZovexType.Hint
private val ToastText = VexiaZovexType.Caption
private val SheetBody = VexiaZovexType.Body
