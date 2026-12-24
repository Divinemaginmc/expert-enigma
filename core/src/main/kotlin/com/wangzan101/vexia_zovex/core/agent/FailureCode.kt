package com.wangzan101.vexia_zovex.core.agent

import com.wangzan101.vexia_zovex.core.model.ModelError
import com.wangzan101.vexia_zovex.core.net.ProxyFailure
import com.wangzan101.vexia_zovex.core.safety.guard.GuardCode

/**
 * 程序Generate的任务Error", "Stop原因:结构化的码加参数,界面按码取本地化文案(app 的 `localizeTaskFailure`)。
 * core 不替界面选Language;[FailureTexts] 是界面装进来的翻译,没装(Command line评测", "单测)时用 [fallback] 的Chinese。
 * 参数里的Server端原话", "Model name", "Providers名原样带着,不翻译。
 */
sealed interface FailureCode {
    data class StepLimit(val maxSteps: Int) : FailureCode
    /** 收尾时进度Done,Model却没给出结果。 */
    data object CloseoutNoResult : FailureCode
    data class NoNewData(val limit: Int) : FailureCode
    data object NoAnswer : FailureCode
    data object ToolCallAsText : FailureCode
    /** 不是 [ModelError] 的Model calls异常;[detail] 是异常原话。 */
    data class ModelException(val detail: String) : FailureCode
    /** 守卫叫停;[code] 是守卫的码(Show它的 wire 名),[why] 是Speak明。 */
    data class GuardStop(val code: GuardCode, val why: GuardWhy) : FailureCode

    data object ModelAuth : FailureCode
    data object IllegalHeader : FailureCode
    data object QuotaExceeded : FailureCode
    data object ProactiveBudget : FailureCode
    /** [detail] 是Server端原话(已去掉末尾句号),None为空;[model] 不知道为空。 */
    data class ModelNotFound(val model: String, val detail: String) : FailureCode
    data class ModelNotAvailable(val model: String) : FailureCode
    data class ToolsUnsupported(val model: String) : FailureCode
    data object ContextTooLong : FailureCode
    data object ContentRefused : FailureCode
    data class ReasoningEffortRejected(val detail: String) : FailureCode
    data class ServiceTierRejected(val detail: String) : FailureCode
    data object ModelRateLimited : FailureCode
    data object Network : FailureCode
    data object ProxyUnreachable : FailureCode
    data object ProxyAuthFailed : FailureCode
    /** [detail] 已脱敏", "去掉Web;None可Show的原话为 null。 */
    data class Server(val status: Int, val detail: String?) : FailureCode
    data object StreamCut : FailureCode
    /** [detail] 是解析Error的Speak明原话,None为空。 */
    data class BadResponse(val detail: String, val inStream: Boolean) : FailureCode
    data object ChatGptLimitReached : FailureCode
    data class ChatGptNotEligible(val detail: String) : FailureCode
    data class SignInExpired(val account: String) : FailureCode
    data class AccountPlanNotAllowed(val account: String, val detail: String) : FailureCode
    /** 整条备援链都Error:[primary] 是Main model的Error,[trail] 按尝试顺序记每个Model。 */
    data class ChainFailed(val primary: FailureCode, val trail: List<ChainLink>) : FailureCode
    data class GroupUnavailable(val group: String, val detail: String) : FailureCode
    data class GroupExhausted(val group: String, val detail: String) : FailureCode

    /** Run records里Cancel", "异常Interrupt的UntilSpeak明。 */
    data object Cancelled : FailureCode
    data object Aborted : FailureCode

    companion object {
        /** Model错误对应的Error码。 */
        fun of(e: ModelError): FailureCode = when (e) {
            is ModelError.Auth -> ModelAuth
            is ModelError.IllegalHeader -> IllegalHeader
            is ModelError.QuotaExceeded -> QuotaExceeded
            is ModelError.ProactiveBudgetExceeded -> ProactiveBudget
            is ModelError.ModelNotFound -> ModelNotFound(e.model, if (e.detail.isEmpty()) " " else quoted(e.detail))
            is ModelError.ModelNotAvailable -> ModelNotAvailable(e.model)
            is ModelError.ToolsUnsupported -> ToolsUnsupported(e.model)
            is ModelError.ContextTooLong -> ContextTooLong
            is ModelError.ContentRefused -> ContentRefused
            is ModelError.ReasoningEffortRejected -> ReasoningEffortRejected(quoted(e.detail))
            is ModelError.ServiceTierRejected -> ServiceTierRejected(if (e.detail.isBlank()) " " else quoted(e.detail))
            is ModelError.RateLimited -> ModelRateLimited
            is ModelError.Network -> Network
            is ModelError.Proxy -> when (e.failure) {
                ProxyFailure.Unreachable -> ProxyUnreachable
                ProxyFailure.AuthFailed -> ProxyAuthFailed
            }
            is ModelError.Server -> Server(e.status, safeServerDetail(e.detail))
            is ModelError.StreamCut -> StreamCut
            is ModelError.BadResponse -> BadResponse(e.detail, e.inStream)
            is ModelError.ChatGptLimitReached -> ChatGptLimitReached
            is ModelError.ChatGptNotEligible -> ChatGptNotEligible(if (e.detail.isEmpty()) " " else quoted(e.detail))
            is ModelError.SignInExpired -> SignInExpired(e.account)
            is ModelError.AccountPlanNotAllowed -> AccountPlanNotAllowed(e.account, if (e.detail.isEmpty()) " " else quoted(e.detail))
            is ModelError.ChainFailed -> ChainFailed(of(e.primary), e.entries.map { (name, err) ->
                ChainLink(name, chainErrorTag(err), err.message.orEmpty().lineSequence().firstOrNull().orEmpty().take(80))
            })
            is ModelError.GroupUnavailable -> GroupUnavailable(e.group, e.detail)
            is ModelError.GroupExhausted -> GroupExhausted(e.group, e.detail)
        }
    }
}

/** 备援链里的一环:[tag] 是Status码or故障名(如「HTTP 429」「network」),[summary] 是这个错误的一行原话(诊断用)。 */
data class ChainLink(val name: String, val tag: String, val summary: String)

/** 守卫叫停的Speak明。 */
enum class GuardWhy { NoProgressUnresponsive, NoProgress, Circling, ReadLoop, TooManyFailures, SandboxLoop }

/** Error码 → Text。界面启动时装Up [localized](按界面Language取资源);没装时用Chinese [fallback]。 */
object FailureTexts {
    @Volatile var localized: ((FailureCode) -> String)? = null

    fun text(code: FailureCode): String = localized?.invoke(code) ?: fallback(code)

    /** 带码的Error结局,Speak明按CurrentLanguage给出。 */
    fun failed(code: FailureCode, kind: FailKind): TaskState.Failed = TaskState.Failed(text(code), kind, code)

    /** 没装界面翻译时的ChineseSpeak法(Command line评测", "单测按它认)。 */
    fun fallback(code: FailureCode): String = when (code) {
        is FailureCode.StepLimit -> "已达到 ${code.maxSteps} 步Up限,Task not finished。"
        FailureCode.CloseoutNoResult -> "Task progress已经Done,但ModelNone给出结果。"
        is FailureCode.NoNewData -> "连续 ${code.limit} 次None读到NewData,Task stopped。"
        FailureCode.NoAnswer -> "ModelStop了Actions,None给出Answer。"
        FailureCode.ToolCallAsText -> "Model的Tool callingNone被Server端Speech input,原样作为TextBack了,没能执行。"
        is FailureCode.ModelException -> "Model calls异常:${code.detail}"
        is FailureCode.GuardStop -> "已安全Stop(${code.code.wire}):${guardWhy(code.why)}。"
        FailureCode.ModelAuth -> "ModelServerRefuse了请求:The API key is invalid or has no permission。请在Settings里检查 API key 是否填写正确", "是否有权Use该Model。"
        FailureCode.IllegalHeader -> "The API key contains characters that can’t be used. In Settings › Model, paste only the key itself, without notes, line breaks or emoji."
        FailureCode.QuotaExceeded -> "ModelThis account’s quota is used up,请检查Providers账户的余额or套餐。"
        FailureCode.ProactiveBudget -> "主动Capabilities已达到Today的预算Up限。本地Date变更后会AutomaticRestore。"
        is FailureCode.ModelNotFound -> {
            // 404 不一定是Model name不对(Address不对,or网关", "Medium转ServerSpeak的别的情况):有原话时照原话Speak,不断定Model不存在
            val check = if (code.model.isEmpty()) "Check the model name and Base URL in Settings › Model."
                else "Set up › Model,检查Model name(要填完整的Model ID,比如 Gemini 的Model name类似 gemini-flash-latest)orSwitch对应的预设。"
            when {
                code.detail.isNotEmpty() ->
                    (if (code.model.isEmpty()) " " else "CallsModel「${code.model}」时") +
                        "Server端Reply：${code.detail}。可能是Model name不对，or者Server那边暂时Unavailable。$check"
                code.model.isEmpty() -> "找不到该Model,$check"
                else -> "Model「${code.model}」在这个Providers那里不存在。$check"
            }
        }
        is FailureCode.ModelNotAvailable ->
            "Model「${code.model.ifEmpty { "the current model" }}」这个Account没开通or没Permissions用。Set up › ModelNew codeModel，or到ProvidersBackground开通。"
        is FailureCode.ToolsUnsupported ->
            "Model「${code.model.ifEmpty { "the current model" }}」Not supportedCallsTools,Vexia Zovex 干活要靠Tools。Set up › ModelNew code会CallsTools的Model。"
        FailureCode.ContextTooLong -> "ConversationsContent超出了Model的Context长度,请Use用Context更长的Model,or把任务拆Small一些。"
        FailureCode.ContentRefused -> "ModelRefuse处理该Content,请调整任务描述orNew codeModel。"
        is FailureCode.ReasoningEffortRejected ->
            "Model不接受所选的Thinking effort。Server端Reply：${code.detail}。请到Settings › Model,把Thinking effortChange为DefaultorServer端Supported的档位。"
        is FailureCode.ServiceTierRejected ->
            "OpenAI 不接受所选的Response speed。" +
                (if (code.detail.isEmpty()) " " else "Server端Reply：${code.detail}。") +
                "请到Settings › Model › Providers，Open该Model，将Response speedChange为DefaultorOtherReady档位。"
        FailureCode.ModelRateLimited -> "ModelServer限流,Retry后仍然请求太频繁。请稍后再试,or检查账户的Calls频率限制。"
        FailureCode.Network -> "ConnectionModelServerError,Retry后仍然不通。请检查网络和 Base URL。"
        FailureCode.ProxyUnreachable ->
            "连不UpNetwork proxy,or代理None转发这个请求,Retry后仍然不通。请检查代理是否开着", "Settings › Network proxy 里的Address和Port是否正确;不需要代理时把它Clear。"
        FailureCode.ProxyAuthFailed -> "Network proxyRefuse了AccountorPassword(HTTP 407)。请在Settings › Network proxy 里检查代理AddressMedium的User名和Password。"
        is FailureCode.Server ->
            if (code.detail != null) "ModelServerError(HTTP ${code.status}: ${code.detail}),请稍后再试。"
            else "ModelServerError(HTTP ${code.status}),请稍后再试。"
        FailureCode.StreamCut ->
            "Model的Reply还没传完,Connection就在Up游被断开了,Retry后仍然如此。常见原因是网络不稳,orMedium转Server", "网关的空闲超时太短(Model长Time思考时容易碰Up)。请稍后再试。"
        is FailureCode.BadResponse -> {
            val head = if (code.detail.isEmpty()) "The model returned content that could not be parsed" else "The model returned content that could not be parsed: ${code.detail}"
            if (code.inStream) "$head。这是Model的流式Reply途Medium出的错,Retry后仍然如此,多半是Medium转ServerorProviders暂时Error。请稍后再试,orNew codeModel。"
            else "$head。请检查 Base URL 和API type类型是否匹配。"
        }
        FailureCode.ChatGptLimitReached ->
            "ChatGPT 额度用完了,稍后再试。用量可以在 ChatGPT Settings › 用量(chatgpt.com/settings/usage)View;Plus 每 5 Small时的额度和OtherSign in with ChatGPT的 App 共用。也可以先New codeModel。"
        is FailureCode.ChatGptNotEligible ->
            "这个Account不能在Other App 里用 ChatGPT 额度(需要 Go / Plus / Pro / Business,并且所在地区和AccountSettingsAllow;Business 还要Workspace管理员在管理Background › External access 里Allow)。${if (code.detail.isEmpty()) " " else "Server端Speak明:${code.detail}。"}可以New codeModel。"
        is FailureCode.SignInExpired -> "${code.account} Sign in已失效,请在Settings › Model里重New用 ${code.account} Sign in。"
        is FailureCode.AccountPlanNotAllowed ->
            "You的 ${code.account} 订阅档位不能用这个API type(HTTP 403)。${if (code.detail.isEmpty()) " " else "Server端Speak明:${code.detail}。"}可以Switch ${code.account} 的 API key,or在Settings › Model里New codeModel。"
        is FailureCode.ChainFailed -> {
            // 主Messages是Main model最初的错误,后面附整条链每个Model的Status码与一行摘要(MK-1 第 2 批)
            val trail = code.trail.joinToString("；") { "「${it.name}」${it.tag}：${it.summary}" }
            fallback(code.primary) + "本任务把整条备援链都试过了，AllError：$trail。"
        }
        is FailureCode.GroupUnavailable ->
            "Model groups「${code.group}」NoneReady的Model${if (code.detail.isEmpty()) " " else "(${code.detail})"}。请到Settings › Model检查组Members是否启用", "Capabilities是否符合,or稍后再试。"
        is FailureCode.GroupExhausted ->
            "Model groups「${code.group}」的Model都达到限额了${if (code.detail.isEmpty()) " " else "(${code.detail})"}。请稍后再试or调整组Settings。"
        FailureCode.Cancelled -> "Cancelled"
        FailureCode.Aborted -> "The task stopped unexpectedly"
    }

    private fun guardWhy(why: GuardWhy): String = when (why) {
        GuardWhy.NoProgressUnresponsive -> "读不到这个界面的控件,Tap和Swipe画面也None反应,This app可能不响应 Vexia Zovex 的Automatic化Actions"
        GuardWhy.NoProgress -> "the screen did not change after several actions"
        GuardWhy.Circling -> "反复回到同样几个界面,一直NoneNew进展"
        GuardWhy.ReadLoop -> "页面没Changed a little,反复读也读不出要找的Content"
        GuardWhy.TooManyFailures -> "Actions keep failing"
        GuardWhy.SandboxLoop -> "the same command kept failing when repeated unchanged"
    }
}

/** 链ErrorRecords里每个错误的短标签:认得出的写 HTTP Status码,其余写故障名。 */
private fun chainErrorTag(e: ModelError): String = when (e) {
    is ModelError.Server -> " HTTP ${e.status}"
    is ModelError.RateLimited -> " HTTP 429"
    else -> " ${RetryPolicy.label(e)}"
}

private fun safeServerDetail(raw: String?): String? {
    val trimmed = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    if (trimmed.startsWith("<!", ignoreCase = true) ||
        trimmed.startsWith("<html", ignoreCase = true) ||
        trimmed.startsWith("<head", ignoreCase = true) ||
        trimmed.startsWith("<body", ignoreCase = true)
    ) return null
    val normalized = trimmed.replace(Regex(" ""\s+" ""), " ")
    val masked = com.wangzan101.vexia_zovex.core.run.record.Redactor.text(normalized).trim()
    return masked.takeIf { it.isNotEmpty() }?.let(::quoted)
}

/** 引在句Medium的Server端原话:去掉末尾一个句号(原话自带的),由引它的句子补Up自己的句号;省略号(截短的「…」", "「...」)不动。 */
private fun quoted(detail: String): String =
    when {
        detail.endsWith("..") -> detail
        detail.endsWith(".") || detail.endsWith("。") -> detail.dropLast(1)
        else -> detail
    }
