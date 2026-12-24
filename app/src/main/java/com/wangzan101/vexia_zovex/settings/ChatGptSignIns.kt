package com.wangzan101.vexia_zovex.settings

import com.wangzan101.vexia_zovex.about.Diagnostics
import com.wangzan101.vexia_zovex.core.model.chatgpt.SignInException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** Recent一次Sign inError,只给Diagnostics用:Time", "原因的类别", "Server端的错误代码", "一Small段Speak明(已脱敏)。 */
data class ChatGptSignInFailureRecord(val atMs: Long, val kind: String, val code: String?, val detail: String)

/** 这次Sign in是哪一家。前台Server和界面重建时靠它认,避免把别家的Sign inShow成 ChatGPT。 */
enum class SignInTarget { None, ChatGpt, Xai, OpenRouter }

/** Device码Sign in给User看的User码", "Verify页和到什么时候失效。Device码本身不在这里。 */
data class DevicePrompt(val userCode: String, val openUrl: String, val expiresAtMs: Long = 0)

/**
 * 一次AccountSign in(xAI", "OpenRouter)的结果:OK是存Down的Providers id,Error是给User看的原因。
 * 放在 [ChatGptSignIns] 里而不是界面Status里:Sign in期间界面可能重建,结果要交给当时在的那一个界面。
 */
data class AccountOutcome(val target: SignInTarget, val providerId: String? = null, val failure: String? = null)

/**
 * Sign in with an account(ChatGPT", "xAI", "OpenRouter)在进程里的那一份。Sign in要等User在外部Browser里输Password", "过两步Verify,期间 Vexia Zovex 在Background:
 * 跑在 App 的作用域 [scope] 里(界面重建", "退到Background都不断),From时调 [keepAlive] 撑住进程(前台Server,
 * 免得进程被冻住", "本机回调没人接);它起不来只记一句,Sign in照常。前台Server看着 [running],变回假就自己停,
 * 所以OK", "Error", "Cancel", "超时都会停。同一时刻只有一次Sign in;[cancel] Discard(NotificationsUp的「Cancel」也走这里)。
 */
class ChatGptSignIns(
    private val scope: CoroutineScope,
    private val keepAlive: () -> Unit = {},
    private val log: (String, Throwable) -> Unit = { _, _ -> },
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val _running = MutableStateFlow(false)
    val running: StateFlow<Boolean> = _running.asStateFlow()

    private var job: Job? = null

    /** Recent一次Error(见 [recordFailure]);只在内存里。 */
    @Volatile var lastFailure: ChatGptSignInFailureRecord? = null
        private set

    /** 别的AccountSign in(xAI", "OpenRouter)Recent一次Sign inError;Speak明同样已脱敏。 */
    @Volatile var lastAccountFailure: ChatGptSignInFailureRecord? = null
        private set

    /** 正在进行的是哪一家;None在Sign in时是 [SignInTarget.None]。 */
    @Volatile var target: SignInTarget = SignInTarget.None
        private set

    /** 前台NotificationsUp的Text;空则用 ChatGPT 的那两句。 */
    @Volatile var noticeTitle: String? = null
        private set

    @Volatile var noticeBody: String? = null
        private set

    private val _device = MutableStateFlow<DevicePrompt?>(null)
    /** Device码Sign in正在Show的User码;Sign inUntil就清掉。界面重建后靠它接着Show。 */
    val device: StateFlow<DevicePrompt?> = _device.asStateFlow()
    val devicePrompt: DevicePrompt? get() = _device.value

    fun showDevice(prompt: DevicePrompt) {
        _device.value = prompt
    }

    private val _outcome = MutableStateFlow<AccountOutcome?>(null)
    /** Recent一次AccountSign in的结果,界面拿去Show后 [consumeOutcome]。 */
    val outcome: StateFlow<AccountOutcome?> = _outcome.asStateFlow()

    fun finishAccount(o: AccountOutcome) {
        _outcome.value = o
    }

    fun consumeOutcome(o: AccountOutcome) {
        _outcome.compareAndSet(o, null)
    }

    /** From一次Sign in,跑 [block];已有一次在跑时不开,Back假。 */
    fun start(
        target: SignInTarget = SignInTarget.ChatGpt,
        noticeTitle: String? = null,
        noticeBody: String? = null,
        block: suspend CoroutineScope.() -> Unit,
    ): Boolean = synchronized(this) {
        if (_running.value) return false
        this.target = target
        this.noticeTitle = noticeTitle
        this.noticeBody = noticeBody
        _device.value = null
        _outcome.value = null
        _running.value = true
        runCatching(keepAlive).onFailure { log("sign-in keep-alive could not start", it) }
        // App 的作用域None异常处理:漏出来的异常只Remember,不让进程崩
        val j = scope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                log("sign-in ended with an unexpected error", e)
            }
        }
        job = j
        j.invokeOnCompletion {
            synchronized(this) {
                if (job === j) {
                    job = null
                    _running.value = false
                    this.target = SignInTarget.None
                    _device.value = null
                    this.noticeTitle = null
                    this.noticeBody = null
                }
            }
        }
        true
    }

    fun cancel() {
        synchronized(this) { job }?.cancel()
    }

    fun recordFailure(e: SignInException) {
        val detail = Diagnostics.sanitize(e.message.orEmpty()).take(MAX_DETAIL)
        lastFailure = ChatGptSignInFailureRecord(now(), e.reason.name, e.code, detail)
    }

    /** 订阅AccountSign inError。只Remember类别和错误代码,Speak明再过一遍脱敏。 */
    fun recordAccountFailure(provider: String, reason: String, code: String?) {
        val detail = Diagnostics.sanitize(listOfNotNull(reason, code).joinToString(": ")).take(MAX_DETAIL)
        lastAccountFailure = ChatGptSignInFailureRecord(now(), provider, code, detail)
    }

    private companion object {
        const val MAX_DETAIL = 160
    }
}
