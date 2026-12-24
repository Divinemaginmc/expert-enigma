package com.wangzan101.vexia_zovex.voice

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.provider.Settings
import android.speech.RecognitionService
import android.speech.RecognitionSupport
import android.speech.RecognitionSupportCallback
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import com.wangzan101.vexia_zovex.core.device.SystemSkin
import com.wangzan101.vexia_zovex.core.device.VendorFamily
import com.wangzan101.vexia_zovex.device.DeviceProfiles
import com.wangzan101.vexia_zovex.i18n.AppLanguage
import kotlinx.coroutines.flow.Flow
import java.util.Locale

/** PhoneUp登记的一个Speech inputServer,见 [SystemSpeech.services]。[component] 是「Package名/类名」的短写。 */
data class RecognizerService(val component: String, val open: Boolean, val permission: String?)

/** PhoneSpeech input:Capabilities检测", "错误码怎么归类", "Speech input用的Language。 */
object SystemSpeech {
    /**
     * 安卓 11 起要在清单里声明查询 RecognitionService,否则这里永远是Unavailable。
     * [silent] 是之前试过", "Server不响应的记号(见 [SpeechSettings.systemSilent]):系统只能Speak有None,理不理要试了才知道。
     */
    fun capability(context: Context, silent: Boolean = false): SystemCapability {
        val onDevice = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            runCatching { SpeechRecognizer.isOnDeviceRecognitionAvailable(context) }.getOrDefault(false)
        // Vexia Zovex 自己登记的Speech inputServer只是给Default数字助理占位的(见 assist/VexiaZovexRecognitionService),不算
        val online = runCatching { SpeechRecognizer.isRecognitionAvailable(context) }.getOrDefault(false) && services(context).isNotEmpty()
        return SystemCapability(available = online || onDevice, onDevice = onDevice, responsive = !silent)
    }

    /**
     * Speech inputServer的错误码归到哪种Error;null 表示「这一段没Listen到话」(没匹配Up", "没开口),按着时重开", "松开后照已有的给结果。
     * 列表外的码(Server端错误", "LanguageNot supported", "各家自定的码等)按Server出了问题处理。
     * 这些错都是Server已经登记", "FromSpeech input后才报的,不能Speak成「Not on this phone自带Speech input」:
     * 那是Capabilities检测([capability])的Conclusion,Settings页同时会ShowReady,两边对不Up(#795)。
     */
    fun failureOf(code: Int): SpeechFailure? = when (code) {
        SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> null
        SpeechRecognizer.ERROR_RECOGNIZER_BUSY, ERROR_TOO_MANY_REQUESTS -> SpeechFailure.Busy
        SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT,
        SpeechRecognizer.ERROR_SERVER, ERROR_SERVER_DISCONNECTED -> SpeechFailure.Network
        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> SpeechFailure.NoPermission
        SpeechRecognizer.ERROR_AUDIO -> SpeechFailure.AudioError
        SpeechRecognizer.ERROR_CLIENT -> SpeechFailure.Unavailable(SpeechEngineSpec.Why.SystemFailed)
        else -> SpeechFailure.Unavailable(SpeechEngineSpec.Why.SystemFailed)
    }

    /**
     * 本机Speech input报了这个码", "还什么都没Listen到时,要不ChangeGo onlineSpeech inputTry again:Server本身Error的Use(本机Model没准备OK", "
     * 不认这个请求等);网络", "忙", "Permissions", "Microphone这类Use了Server也一样的不Use,没Listen到话的照常重开。
     */
    fun onDeviceFallsBack(code: Int): Boolean = failureOf(code) is SpeechFailure.Unavailable

    /** 一个错误码到了之后怎么办:重开", "按已Listen到的收尾", "报Error。 */
    sealed interface Outcome {
        data object Retry : Outcome
        /** Current入口用不了,Change试这次会话的Next matchSpeech inputServer。 */
        data object NextService : Outcome
        data object Finish : Outcome
        data class Fail(val why: SpeechFailure) : Outcome
    }

    /**
     * [holding] 是手还按着,[heard] 是已经Listen到过字。已经Listen到的字不丢:松开后", "or按着时Medium途Error,都按Listen到的收尾。
     * 松开后有的Server在 stopListening 之后报 ERROR_CLIENT,什么都没Listen到时那是没Listen清,不是Microphone坏了。
     */
    fun afterError(code: Int, holding: Boolean, heard: Boolean, canTryNext: Boolean = false): Outcome {
        val failure = failureOf(code)
        return when {
            failure == null && holding -> Outcome.Retry
            failure == null || heard -> Outcome.Finish
            !holding && code == SpeechRecognizer.ERROR_CLIENT -> Outcome.Finish
            code == SpeechRecognizer.ERROR_CLIENT && canTryNext -> Outcome.NextService
            else -> Outcome.Fail(failure)
        }
    }

    /**
     * FromListen之后 [SystemSpeechSession.NO_RESPONSE_MS] 内Speech inputServer一个回调都没给时怎么办。
     * [answered] 是这个Speech input器之前回过话(Speak明Server是OK,只是这一段卡住了):按已Listen到的收尾,什么都没Listen到就是没Listen清。
     * 从没回过话就是This phone的Speech inputServer不理第三方 App 的请求,再等也不会有字,报 [SpeechEngineSpec.Why.SystemNoResponse]。
     */
    fun afterSilence(answered: Boolean): Outcome =
        if (answered) Outcome.Finish else Outcome.Fail(SpeechFailure.Unavailable(SpeechEngineSpec.Why.SystemNoResponse))

    /**
     * 松开后再等 [SystemSpeechSession.FINAL_WAIT_MS] 仍None最终结果时怎么收。
     * 和 [afterSilence] 一样:回过话按已Listen到的收尾,从没回过话就是不响应。
     * 不能因为没回过话就什么也不做,否则Floating capsule会停在「Converting…」。
     */
    fun afterReleaseWait(answered: Boolean): Outcome = afterSilence(answered)

    /**
     * PhoneUp登记的Speech inputServer(声明了 RecognitionService 的组件)。[RecognizerService.open] 是它对别的 App 开放(exported);
     * [RecognizerService.permission] 是绑定它要的Permissions。给Diagnostics和 [attempts] 用。
     */
    fun services(context: Context): List<RecognizerService> = runCatching {
        context.packageManager.queryIntentServices(Intent(RecognitionService.SERVICE_INTERFACE), 0)
            // Vexia Zovex 自己的是给Default数字助理占位的,不能Speech input
            .filter { it.serviceInfo.packageName != context.packageName }
            .map { r ->
                val s = r.serviceInfo
                RecognizerService(ComponentName(s.packageName, s.name).flattenToShortString(), s.exported, s.permission)
            }
    }.getOrDefault(emptyList())

    /**
     * System default的Speech inputServer是不是 Vexia Zovex 自己:User把 Vexia Zovex 设成Default数字助理时,安卓通常把DefaultSpeech inputServer一起Use成助理登记的那个(占位的)。
     * 这时不能交给System default的,见 [attempts] 的 skipDefault。
     */
    fun defaultIsSelf(context: Context): Boolean = runCatching {
        Settings.Secure.getString(context.contentResolver, "voice_recognition_service")
            ?.let(ComponentName::unflattenFromString)?.packageName == context.packageName
    }.getOrDefault(false)

    /** [attempts] 接UpThis phone:登记的Speech inputServer(不含 Vexia Zovex 自己)", "Default的是不是 Vexia Zovex。 */
    fun attempts(context: Context, remembered: String?, compatibility: Boolean = false): List<String?> =
        attempts(services(context), remembered, compatibility, skipDefault = defaultIsSelf(context))

    /**
     * 一次会话依次去试的Speech inputServer,null 是System default的那个(不点名,由系统挑)。
     * 之前点名试过", "回了话的([remembered],还在PhoneUp)排最前;Default的一个回调都不给时,再点名试其余的,对别的 App 开放的先试。
     * 兼容模式Down即使只登记了一个Server,也保留点名的候选:登记了Server不代表系统已选OKDefault的。
     * OtherDevice保持原有的候选规则;最多试 [MAX_ATTEMPTS] 个,免得按着的人干等。
     * [skipDefault]:System default的是 Vexia Zovex 自己(见 [defaultIsSelf]),不试Default的,Change为点名试其余登记的(只有一个也试)。
     */
    fun attempts(
        services: List<RecognizerService>, remembered: String?, compatibility: Boolean = false, skipDefault: Boolean = false,
    ): List<String?> {
        val known = remembered?.takeIf { r -> services.any { it.component == r } }
        val others = if (services.size < 2 && !compatibility && !skipDefault) emptyList() else
            services.filter { it.component != known }.sortedBy { !it.open }.map { it.component }
        val default = if (skipDefault) emptyList() else listOf(null)
        return (listOfNotNull(known) + default + others).take(MAX_ATTEMPTS)
    }

    /**
     * 只对Verified的系统(安卓 14 起的 HyperOS)启用Speech inputServer兼容路径,不根据单个机型列白名单。
     * 厂商族和系统皮肤都取自Device档案([DeviceProfiles]),不Reador修Change系统的DefaultSpeech inputSettings;别的Device仍走原来的Calls方式。
     * 皮肤要读系统属性,只在厂商族对得Up时才取。
     */
    fun serviceCompatibility(
        sdk: Int = Build.VERSION.SDK_INT,
        family: VendorFamily = DeviceProfiles.family,
        skin: () -> SystemSkin? = { DeviceProfiles.current.skin },
    ): Boolean = sdk >= 34 && family == VendorFamily.Xiaomi && skin() == SystemSkin.HyperOS

    /** 一次会话最多试几个Speech inputServer(含Default的)。 */
    const val MAX_ATTEMPTS = 3

    /** 本机Speech inputSpeak这个Language用不了(没装LanguagePackage等):Use成Go onlineSpeech input再试。 */
    internal fun languageMissing(code: Int) = code == ERROR_LANGUAGE_NOT_SUPPORTED || code == ERROR_LANGUAGE_UNAVAILABLE

    /** App Language对应的Recognition language(BCP-47);Follow the system时用系统的Language。选的Language和系统Language相同时(Chinese除外)沿用系统的地区。 */
    fun speechTag(language: AppLanguage, system: Locale = Locale.getDefault()): String = when {
        language == AppLanguage.System -> languageRegion(system)
        // Chinese按选的简繁定地区,不跟系统
        language.language == "zh" -> language.speechTag!!
        // 系统也是这种Language时用系统的地区(英式English", "墨西哥西班牙语…),否则用这种Language最常见的地区。
        // 在 App 里选了Language后进程的DefaultLanguage就是它", "Don’t send地区(en):这时None地区可沿用,只送 en Speech inputServer不认
        AppLanguage.modernCode(system.language) == language.language && system.country.isNotEmpty() -> languageRegion(system)
        else -> language.speechTag!!
    }

    /**
     * 只留「Language-地区」:系统Language常带Text子标签(en-CN),Speech inputServer普遍只认 zh-CN 这样的写法,
     * 多一段就可能当成Not supported的Language。Extensions", "变体也一并去掉。
     */
    private fun languageRegion(locale: Locale): String =
        Locale.Builder().setLanguage(locale.language).setRegion(locale.country).build().toLanguageTag()

    /**
     * 本机Speech input装了的Language([installed],From checkRecognitionSupport)里,和 [tag] 同一种Language", "同一地区的那个写法;None就是 null。
     * 各家登记的写法不一:Pixel 的本机Speech input把台湾Chinese登记成 zh-Hant-TW 和 cmn-Hant-TW,送 zh-TW 它按「没装」报错。
     * 比的时候不看Text子标签,cmn(普通话)当作 zh;[tag] Don’t send地区时同一种Language的就算。[tag] 本身装了就用它。
     */
    fun installedTag(tag: String, installed: List<String>): String? {
        if (tag in installed) return tag
        val (language, region) = languageAndRegion(tag)
        return installed.firstOrNull { languageAndRegion(it) == language to region }
            ?: installed.firstOrNull { region.isEmpty() && languageAndRegion(it).first == language }
    }

    private fun languageAndRegion(tag: String): Pair<String, String> {
        val locale = Locale.forLanguageTag(tag)
        val language = AppLanguage.modernCode(locale.language)
        return (if (language == "cmn") "zh" else language) to locale.country
    }

    /** 转写API type要的 ISO-639-1 Language代码。 */
    fun isoCode(tag: String): String = Locale.forLanguageTag(tag).language

    // 安卓 12 起才有的错误码;写成数Value,LowVersions收不到也不影响
    private const val ERROR_TOO_MANY_REQUESTS = 10
    private const val ERROR_SERVER_DISCONNECTED = 11
    private const val ERROR_LANGUAGE_NOT_SUPPORTED = 12
    private const val ERROR_LANGUAGE_UNAVAILABLE = 13
}

/**
 * PhoneSpeech input的一次会话。[SpeechRecognizer] 只能在主线程建和调,所以这里所有对它的Actions都投到主线程。
 * 按着期间Speech inputServer自己Until一段(出最终结果or「没Listen到」)就立刻重开,各段由 [Segments] 拼起来;
 * 松开后 stopListening,最多等 [FINAL_WAIT_MS] 拿最终结果,等不到就用Last一次Medium间结果。
 * 每次 startListening 后 [NO_RESPONSE_MS] 内Server一个回调都None:手还按着", "[attempts] 里还有没试的Server,就UseNext match去Listen;
 * 都试过了按 [SystemSpeech.afterSilence] 收尾。从没回过话时调 [onNoResponse],回过话时调一次 [onAnswered] 并带Up回话的Server
 * (null 是System default的):Settings据此数连着几次不响应,够了才Remember,也记住点名试通的那个。
 * 本机Speech input报这个Language用不了时,先问它装了哪些Language:有同一种Language", "只是写法不同的(见 [SystemSpeech.installedTag])
 * 就Use那个写法接着用本机Speech input,None才UseGo onlineSpeech input。
 */
class SystemSpeechSession(
    context: Context,
    private val onDevice: Boolean,
    private val languageTag: String,
    private val onNoResponse: () -> Unit = {},
    private val onAnswered: (String?) -> Unit = {},
    /** 依次去试的Speech inputServer,见 [SystemSpeech.attempts];null 是System default的。 */
    private val attempts: List<String?> = listOf(null),
    /** Default关着:只由入口对已经确认需要兼容的DeviceTurn on。 */
    private val compatibility: Boolean = false,
    /**
     * Speech inputServerSpeakNonePermissions时问一句:是不是这次用的那个Server自己None录音Permissions。给的是这次点名的Server的Package名(没点名为 null)", "
     * 用的是不是本机Speech input;Confirm是它缺Permissions才Back它(见 [SpeechServiceMic.missing]),别的情况为 null。
     */
    private val serviceWithoutMic: (String?, Boolean) -> SpeechServiceTarget? = { _, _ -> null },
) : SpeechSession {
    private val context = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private val out = SessionEvents()
    private val segments = Segments()
    override val events: Flow<SpeechEvent> = out.flow
    override val live = true

    // Down面这些只在主线程读写
    private var recognizer: SpeechRecognizer? = null
    private var serviceLease: SpeechServiceLease? = null
    private var bindingPending = false
    /** UseSpeech input器orUntil时作废旧Connection回调。 */
    private var generation = 0L
    private var usingOnDevice = false
    /** 这次送给Speech inputServer的Language;本机Speech input装的是另一种写法时Use成那个,见 [retag]。 */
    private var tag = languageTag
    /** 这次会话已经问过本机Speech input装了哪些Language;只问一次。 */
    private var retagged = false
    /** 正在等本机Speech inputAnswer装了哪些Language。 */
    private var asking = false
    /** 正在试 [attempts] 里的第几个。 */
    private var attempt = 0
    private var holding = true
    private val restarts = Restarts()
    private var restartPending = false
    /** CurrentSpeech input器回过话None(决定收尾方式);错误不据此记为Down次优先Use的Server。 */
    private var answered = false
    /** CurrentSpeech input器已经报过 [onAnswered];每个Speech input器只报一次,切Use后再记,免得每个音量回调都写Settings。 */
    private var reported = false
    /** 这次会话已经因为不响应记过一次。松开后的Wait和静默计时可能先后到,不能记成两次。 */
    private var notedSilent = false
    // 松开后再等 [FINAL_WAIT_MS]。回过话按已Listen到的收尾;一个回调都None也要Until,不能停在「Converting…」
    private val timeout = Runnable { concludeRelease() }
    private val silence = Runnable {
        if (done()) return@Runnable
        if (!answered && holding && attempt + 1 < attempts.size) {
            // 这个Server一个回调都没给:手还按着,UseNext matchServer接着Listen
            attempt++
            open(preferOnDevice = false)
            return@Runnable
        }
        concludeSilence()
    }

    /** 额外绑定也要有WaitUp限,Cancel/松开不能留Down等Connection的会话。 */
    private val bindingTimeout = Runnable {
        if (!bindingPending || done()) return@Runnable
        bindingPending = false
        if (holding && attempt + 1 < attempts.size) {
            attempt++
            open(preferOnDevice = false)
        } else concludeSilence()
    }

    /** 静默到点", "且不再UseNext matchServer:按有None回过话收尾。不响应同一次会话只记一次。 */
    private fun concludeSilence() {
        if (done()) return
        when (val o = SystemSpeech.afterSilence(answered)) {
            is SystemSpeech.Outcome.Fail -> {
                noteSilent()
                finish(SpeechEvent.Failed(o.why))
            }
            else -> finish(SpeechEvent.Final(segments.full()))
        }
    }
    // 问本机Speech input装了哪些Language,到点没Answer:不再等,UseGo onlineSpeech input
    private val askTimeout = Runnable {
        if (!asking || done()) return@Runnable
        asking = false
        toOnline()
    }
    private val restart = Runnable {
        restartPending = false
        if (done()) return@Runnable
        if (holding) listen() else concludeRelease()
    }

    /** 松开后的Wait到点,or重开时发现手指已经Leave:一定Until这次会话。 */
    private fun concludeRelease() {
        if (done()) return
        when (val o = SystemSpeech.afterReleaseWait(answered)) {
            is SystemSpeech.Outcome.Fail -> {
                noteSilent()
                finish(SpeechEvent.Failed(o.why))
            }
            else -> finish(SpeechEvent.Final(segments.full()))
        }
    }

    private fun noteSilent() {
        if (notedSilent) return
        notedSilent = true
        onNoResponse()
    }

    override fun release() = onMain {
        if (!holding || done()) return@onMain
        holding = false
        if (bindingPending) {
            // 还没连Up,也就Not started yetListen:松开后不再突然Open录音。
            finish(SpeechEvent.Final(segments.full()))
            return@onMain
        }
        if (restartPending) {
            // Up一段已经Until", "还没重开:NoneListening的,直接按已Listen到的收尾
            finish(SpeechEvent.Final(segments.full()))
            return@onMain
        }
        try {
            // 正在问本机Speech input装了哪些Language时NoneListening的;问完重NewListen了再停,见 [afterSwitch]
            if (!asking) recognizer?.stopListening()
        } catch (_: RuntimeException) {
            handleError(SpeechRecognizer.ERROR_CLIENT)
        } finally {
            // stopListening 里同步回调可能已经Until会话,也可能拆掉了Wait;没Until就一定再排Up
            if (!done()) main.postDelayed(timeout, FINAL_WAIT_MS)
        }
    }

    override fun cancel() {
        // 先关事件出口(任何线程都立刻Worked),再到主线程收拾Speech input器
        if (!out.cancel()) return
        onMain {
            try { recognizer?.cancel() } catch (_: RuntimeException) {
                // CancelError也必须释放额外绑定。
            } finally { teardown() }
        }
    }

    private fun done() = out.finished || out.cancelled

    private fun open(preferOnDevice: Boolean) {
        if (done()) return
        teardown()
        answered = false
        reported = false
        val thisGeneration = generation
        val local = if (preferOnDevice && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            runCatching { SpeechRecognizer.createOnDeviceSpeechRecognizer(context) }.getOrNull()
        } else null
        usingOnDevice = local != null
        if (local != null) {
            startRecognizer(local)
            return
        }
        val named = attempts.getOrNull(attempt)?.let(ComponentName::unflattenFromString)
        fun begin() {
            if (done() || generation != thisGeneration) return
            val rec = runCatching { SpeechRecognizer.createSpeechRecognizer(context, named) }.getOrNull()
            if (rec == null) handleError(SpeechRecognizer.ERROR_CLIENT) else startRecognizer(rec)
        }
        // Default入口照旧由系统绑定。兼容路径点名的公开Server,在本次Voice会话期间带UpCalls方已有的前台Capabilities;
        // 等Connection建立才FromListen,不ChangeDefaultServer", "不替User授予Permissions,Until时由 teardown 一并解绑。
        val lease = if (compatibility && named != null) SpeechServiceLease.forService(context, named,
            onReady = {
                if (generation == thisGeneration && !done() && bindingPending) {
                    bindingPending = false
                    main.removeCallbacks(bindingTimeout)
                    begin()
                }
            },
            onUnavailable = {
                if (generation == thisGeneration && !done()) {
                    bindingPending = false
                    main.removeCallbacks(bindingTimeout)
                    handleError(SpeechRecognizer.ERROR_CLIENT)
                }
            },
        ) else null
        if (lease != null) {
            serviceLease = lease
            bindingPending = true
            main.postDelayed(bindingTimeout, NO_RESPONSE_MS)
            if (lease.start() || done() || generation != thisGeneration) return
            serviceLease = null
            bindingPending = false
            main.removeCallbacks(bindingTimeout)
            lease.close()
        }
        begin()
    }

    private fun startRecognizer(rec: SpeechRecognizer) {
        recognizer = rec
        try {
            rec.setRecognitionListener(listenerFor(rec))
            listen()
        } catch (_: RuntimeException) {
            handleError(SpeechRecognizer.ERROR_CLIENT)
        }
    }

    /** 初始化Error可在兼容模式内New code入口;已Listen到的字", "松开后的收尾优先,绝不重New录音。 */
    private fun handleError(error: Int) {
        if (done()) return
        if (usingOnDevice && SystemSpeech.languageMissing(error) && segments.full().isEmpty()) {
            heard(remember = false)
            if (!retag()) toOnline()
            return
        }
        if (usingOnDevice && holding && segments.full().isEmpty() && SystemSpeech.onDeviceFallsBack(error)) {
            android.util.Log.i(TAG, "on-device recognition failed with code $error; trying online recognition")
            heard(remember = false)
            toOnline()
            return
        }
        val outcome = SystemSpeech.afterError(error, holding, heard = segments.full().isNotEmpty(),
            canTryNext = compatibility && attempt + 1 < attempts.size)
        if (outcome == SystemSpeech.Outcome.NextService) {
            attempt++
            open(preferOnDevice = false)
            return
        }
        // 仅有错误回调不能证明ServerReady,不能据此把组件记成Down次优先Use的Server。
        heard(remember = SystemSpeech.failureOf(error) == null)
        when (outcome) {
            SystemSpeech.Outcome.Retry -> emptySegment()
            SystemSpeech.Outcome.Finish -> finish(SpeechEvent.Final(segments.full()))
            is SystemSpeech.Outcome.Fail -> finish(SpeechEvent.Failed(explained(outcome.why)))
            SystemSpeech.Outcome.NextService -> Unit
        }
    }

    /**
     * Speech inputServerSpeakNonePermissions:Vexia Zovex 的录音Permissions是开会话前查过的,所以多半是Speech inputServer自己的没给。查得出来就照实Speak是它,
     * 查不出来的照原来的Speak法。要在收拾Speech input器之前问:这次用的是哪个入口那时才知道。
     */
    private fun explained(why: SpeechFailure): SpeechFailure {
        if (why != SpeechFailure.NoPermission) return why
        val named = attempts.getOrNull(attempt)?.let(ComponentName::unflattenFromString)?.packageName
        return serviceWithoutMic(named, usingOnDevice)?.let { SpeechFailure.ServiceNoPermission(it) } ?: why
    }

    private fun request(): Intent =
        Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, tag)
            putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, context.packageName)
            // Go onlineSpeech input时:Phone有本机Speech inputCapabilities就请Server尽量离线Speech input
            if (!usingOnDevice && onDevice) putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
        }

    private fun listen() {
        val intent = request()
        main.removeCallbacks(silence)
        main.postDelayed(silence, NO_RESPONSE_MS)
        try {
            recognizer?.startListening(intent)
        } catch (_: RuntimeException) {
            handleError(SpeechRecognizer.ERROR_CLIENT)
        }
    }

    /**
     * 本机Speech input报这个Language用不了:问它装了哪些Language(安卓 13 起),有同一种Language", "写法不同的就Use那个写法再Listen。
     * Back false 是问不了(系统太旧", "这次会话问过了", "CallsError),由Calls方UseGo onlineSpeech input。
     */
    private fun retag(): Boolean {
        val rec = recognizer ?: return false
        if (retagged || Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return false
        retagged = true
        val callback = object : RecognitionSupportCallback {
            override fun onSupportResult(support: RecognitionSupport) = answer(support.installedOnDeviceLanguages)
            override fun onError(error: Int) = answer(emptyList())

            private fun answer(installed: List<String>) {
                if (!asking || recognizer !== rec || done()) return
                asking = false
                main.removeCallbacks(askTimeout)
                val other = SystemSpeech.installedTag(tag, installed)
                if (other == null || other == tag) {
                    toOnline()
                    return
                }
                tag = other
                listen()
                afterSwitch()
            }
        }
        asking = runCatching { rec.checkRecognitionSupport(request(), context.mainExecutor, callback) }.isSuccess
        if (asking) main.postDelayed(askTimeout, NO_RESPONSE_MS)
        return asking
    }

    /** 本机Speech input用不了这个Language:UseGo onlineSpeech input,Language照原来的写法送。 */
    private fun toOnline() {
        tag = languageTag
        open(preferOnDevice = false)
        afterSwitch()
    }

    /** Use了Speech input器orLanguage写法重NewListen之后:已经松开了就只收尾,WaitUp限重New算。 */
    private fun afterSwitch() {
        if (holding || done()) return
        recognizer?.stopListening()
        main.removeCallbacks(timeout)
        main.postDelayed(timeout, FINAL_WAIT_MS)
    }

    private fun finish(e: SpeechEvent) {
        main.removeCallbacks(timeout)
        out.finish(e)
        teardown()
    }

    /** 按着时这一段空了:按 [Restarts] 决定隔多久重开,or者不再重开", "按已Listen到的收尾。重开总是投到主线程稍后做,不在回调里直接开。 */
    private fun emptySegment() {
        when (val d = restarts.onEmpty(android.os.SystemClock.elapsedRealtime())) {
            Restarts.Decision.GiveUp -> finish(SpeechEvent.Final(segments.full()))
            is Restarts.Decision.Restart -> {
                restartPending = true
                main.postDelayed(restart, d.delayMs)
            }
        }
    }

    /** Server回了话:这一段不算No response。 */
    private fun heard(remember: Boolean = true) {
        answered = true
        main.removeCallbacks(silence)
        if (remember && !reported) {
            reported = true
            onAnswered(if (usingOnDevice) null else attempts.getOrNull(attempt))
        }
    }

    private fun teardown() {
        generation++
        bindingPending = false
        main.removeCallbacks(bindingTimeout)
        main.removeCallbacks(timeout)
        main.removeCallbacks(silence)
        main.removeCallbacks(restart)
        main.removeCallbacks(askTimeout)
        asking = false
        restartPending = false
        val rec = recognizer
        recognizer = null
        // 先摘掉再 destroy:destroy 里可能同步回调 onError,这时不能再Use引擎,否则会在Error处理里嵌套重开
        usingOnDevice = false
        rec?.let { runCatching { it.destroy() } }
        val lease = serviceLease
        serviceLease = null
        lease?.close()
    }

    private fun onMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) block() else main.post(block)
    }

    private fun firstText(results: Bundle?): String =
        results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()

    private fun listenerFor(rec: SpeechRecognizer) = object : RecognitionListener {
        // 一个Default入口可能连续回两个客户端错误;切Use后的旧回调不能Untilor污染NewSpeech input器。
        private fun current() = recognizer === rec && !done()
        override fun onReadyForSpeech(params: Bundle?) { if (current()) heard() }
        override fun onBeginningOfSpeech() { if (current()) heard() }
        override fun onBufferReceived(buffer: ByteArray?) { if (current()) heard() }
        override fun onEndOfSpeech() { if (current()) heard() }
        override fun onEvent(eventType: Int, params: Bundle?) { if (current()) heard() }

        override fun onRmsChanged(rmsdB: Float) {
            if (!current()) return
            heard()
            // Speech inputServer给的Large致在 -2..10 dB,压到 0..1 画波形
            out.send(SpeechEvent.Level(((rmsdB + 2f) / 12f).coerceIn(0f, 1f)))
        }

        override fun onPartialResults(partialResults: Bundle?) {
            if (!current()) return
            heard()
            val text = firstText(partialResults)
            if (text.isBlank()) return
            restarts.onSpeech()
            out.send(Segments.split(segments.partial(text)))
        }

        override fun onResults(results: Bundle?) {
            if (!current()) return
            heard()
            val text = firstText(results)
            segments.segmentDone(text)
            if (holding) {
                // Speech inputServer觉得一句Speak完了,但手还按着:接着ListenDown一段
                if (text.isBlank()) {
                    emptySegment()
                } else {
                    restarts.onSpeech()
                    out.send(Segments.split(segments.full()))
                    restartPending = true
                    main.post(restart)
                }
            } else {
                finish(SpeechEvent.Final(segments.full()))
            }
        }

        override fun onError(error: Int) {
            if (!current()) return
            handleError(error)
        }
    }

    // 放在所有属性之后:onMain 在主线程Up是当场执行,open 用到的计时器等属性此时都已初始化
    init {
        // Default的排第一(没记住点名试通的那个),orDefault的是 Vexia Zovex 自己", "不在候选里时,先用本机Speech input
        onMain { open(onDevice && (attempts.firstOrNull() == null || null !in attempts)) }
    }

    companion object {
        private const val TAG = "VexiaZovexSystemSpeech"

        /** 松开后等最终结果的Up限。 */
        const val FINAL_WAIT_MS = 2_000L

        /**
         * FromListen之后等Speech inputServer第一个回调(通常是 onReadyForSpeech,Works几百毫秒内到)的Up限。
         * 留出Speech inputServer进程冷启动的Time;超过就当这一段No response。
         */
        const val NO_RESPONSE_MS = 3_000L
    }
}
