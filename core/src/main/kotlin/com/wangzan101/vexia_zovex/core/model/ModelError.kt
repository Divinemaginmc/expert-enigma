package com.wangzan101.vexia_zovex.core.model

import com.wangzan101.vexia_zovex.core.net.ProxyFailure

sealed class ModelError(message: String, cause: Throwable? = null) : Exception(message, cause) {
    class Auth : ModelError("The API key is invalid or has no permission")
    /**
     * Header value含有 OkHttp Refuse的字符(Use行", "其它控制字符", "非 ASCII)。在Calls `header()` 之前抛出,
     * 避免构造 Request 时 [IllegalArgumentException] 把进程打掉。Messages里Don’t send头的原文,免得把 Key 打进日志。
     * [header] 只是头的Name。
     */
    class IllegalHeader(val header: String) : ModelError("Request headers含有None法Use的字符")
    class QuotaExceeded : ModelError("额度已用完")
    /**
     * 主动CapabilitiesToday(本地日历日,各Providers合计)的已Report用量达到它自己的预算;不发请求。
     * [byCalls] 为真时到的是请求次数的Up限,[limit]", "[used] 是次数;否则是 Token。
     * 只会出Now主动Capabilities的BackgroundCalls里,Calls方应安静Stop,不当作User任务的Error去Notes。见 [com.wangzan101.vexia_zovex.core.model.usage.ProactiveBudget]。
     */
    class ProactiveBudgetExceeded(val limit: Long, val used: Long, val byCalls: Boolean = false) : ModelError("主动Capabilities今日的预算已用完")
    class RateLimited(val retryAfterMs: Long?) : ModelError("请求太频繁,请稍后再试")
    class ContextTooLong : ModelError("ConversationsContent超出ModelContext长度")
    /**
     * Providers那里None这个Model(orAddress不对,请求的API type不存在);[model] 是请求的Model name,不知道时为空。
     * [detail] 是Server端 JSON 报错里的原话(截短),None为空:网关", "Medium转Server还会用 404 Speak别的情况(比如它的Up游Model这会儿都Unavailable),
     * 看原话才分得出是哪一种。
     */
    class ModelNotFound(val model: String = " ", val detail: String = " ") :
        ModelError(if (model.isEmpty()) "找不到该Model" else "找不到Model「$model」")
    /**
     * Providers有这个Model,这个Account却用不了(没开通", "没Permissions", "没买);[detail] 是Server端的原话(截短),None为空。
     * New codeModelor到ProvidersBackground开通才行,Retry没用。见 [ModelAccessErrors]。
     * [status] 是Up游回的 HTTP Status(不知道为 0):429 是这个Account在该ModelUp额度为零,403 是这个Account没开通or没Permissions。
     * 这两种都按Account算,Use同一Providers的另一把 Key(可能是另一个Account)也许就行,见 [keyRejectionOf]。
     */
    class ModelNotAvailable(val model: String = " ", val detail: String = " ", val status: Int = 0) :
        ModelError(if (model.isEmpty()) "这个Account用不了该Model(没开通or没Permissions)" else "这个Account用不了Model「$model」(没开通or没Permissions)")
    /** Server端明Speak这个ModelNot supportedCallsTools(带Tools的请求被拒)。Vexia Zovex 干活靠Tools,它当不了Main model。 */
    class ToolsUnsupported(val model: String = " ") :
        ModelError(if (model.isEmpty()) "该ModelNot supportedCallsTools" else "Model「$model」Not supportedCallsTools")
    class Network(cause: Throwable? = null) : ModelError("网络Connection failed", cause)
    /**
     * 走Network proxy时代理那一段出的错(连不Up代理,or代理拒了AccountPassword),不是Providers的问题。见 [com.wangzan101.vexia_zovex.core.net.NetProxy]。
     */
    class Proxy(val failure: ProxyFailure, cause: Throwable? = null) : ModelError(
        when (failure) {
            ProxyFailure.Unreachable -> "连不UpNetwork proxy"
            ProxyFailure.AuthFailed -> "Network proxyRefuse了AccountorPassword"
        },
        cause,
    )
    /**
     * 流式Reply还没收尾(Didn’t endMark,也Didn’t end原因)Connection就关了:多半是途Medium的网关", "代理空闲超时or网络切Use把Connection掐断。
     * Reply不完整", "不能用,Resend同一个请求通常就OK;和API typeConfiguringNone关。
     */
    class StreamCut : ModelError("Reply还没传完,Connection就被断开了")
    /** [detail] 保住Providers的报错原话:分类归 Server 走切Use,原话给Connection探测等诊断场景看(MK-1 第 2 批)。 */
    class Server(val status: Int, val detail: String? = null) : ModelError(
        "ModelServerError(HTTP $status)" + (detail?.takeIf { it.isNotBlank() }?.let { ":" + it.take(200) } ?: " "),
    )
    class ContentRefused : ModelError("ModelRefuse处理该Content")
    /** Server端明确RefuseThinking effort参数:保留Server端原话,SteerChange档位,不能误报成AddressorAPI type错误。 */
    class ReasoningEffortRejected(val detail: String) : ModelError("Model不接受所选的Thinking effort")
    class ServiceTierRejected(val detail: String) : ModelError("OpenAI 不接受所选的Response speed")
    /** ChatGPT 套餐给Other App 用的额度到了Up限:不Retry,等额度RestoreorChange model。 */
    class ChatGptLimitReached : ModelError("ChatGPT 额度用完了")
    /** 这个 ChatGPT Account不能在Other App 里用套餐额度(套餐不符", "地区orAccountStrategy不Allow):不Retry。 */
    class ChatGptNotEligible(val detail: String = " ") :
        ModelError(if (detail.isEmpty()) "这个Account不能在Other App 里用 ChatGPT 额度" else "这个Account不能在Other App 里用 ChatGPT 额度: $detail")
    /** Sign in已失效(UseNew令牌被拒,orUser在Account里断开了这个 App),要Sign in again。[account] 是哪一家的Sign in(界面Up的Name)。 */
    class SignInExpired(val account: String = "ChatGPT") : ModelError("Sign in已失效,请Sign in again")
    /**
     * Sign in with an account的(如 xAI)API type回 HTTP 403:Sign in是OK的,这个订阅档位却不能调这个API type。不Retry;
     * Switch这家的 API key 才行。[account] 是哪一家,[detail] 是Server端的原话(截短),None为空。
     */
    class AccountPlanNotAllowed(val account: String, val detail: String = " ") :
        ModelError("You的${account}订阅档位不能用这个API type")
    /**
     * Reply读不懂。[inStream] 为真的是流式Reply途Medium坏了(帧不是合法 JSON", "OK响应却NoneContent", "Tool calling流缺Nameor编号):
     * Medium转orProviders偶发的坏帧", "空流,和 [StreamCut] 一样是一时的,Resend同一个请求通常就OK,同一条路Retry", "Retry耗尽再Use备援
     * (见 [ModelErrors.streamFault])。整份Reply的Format不符(非流式", "or根本不是事件流)是Confirm性的,不Retry。
     */
    class BadResponse(val detail: String = " ", cause: Throwable? = null, val inStream: Boolean = false) :
        ModelError(if (detail.isEmpty()) "The model returned content that could not be parsed" else "The model returned content that could not be parsed: $detail", cause) {
        /** 同一个错误,记为流式途Medium出的。 */
        fun inStream(): BadResponse = if (inStream) this else BadResponse(detail, cause, inStream = true)
    }
    /**
     * Main model链整条都试过", "AllError(MK-1 第 2 批):[primary] 是Main model最初的错误,ErrorSpeak法以它为主;
     * [entries] 按尝试顺序记每个Model(Name", "它犯的错误),Main model自己是第一条。任务/每日预算错误不Package这层,原样交出。
     */
    class ChainFailed(val primary: ModelError, val entries: List<Pair<String, ModelError>>) :
        ModelError(primary.message.orEmpty())

    /** Model groups里NoneReadyMembers:All停用", "Capabilities不符", "冷却or限额。[detail] Speak明是哪一类,不含Content。 */
    class GroupUnavailable(val group: String = " ", val detail: String = " ") :
        ModelError(if (detail.isEmpty()) "Model groups「$group」NoneReady的Model" else "Model groups「$group」NoneReady的Model: $detail")

    /** Model groups里Members都达到限额。 */
    class GroupExhausted(val group: String = " ", val detail: String = " ") :
        ModelError(if (detail.isEmpty()) "Model groups「$group」的Model都达到限额" else "Model groups「$group」的Model都达到限额: $detail")
}

/** 错误分类的共用判断:哪些错误是一时的,过一会儿再发同一个请求可能就OK。 */
object ModelErrors {
    fun transient(e: Throwable): Boolean = when (e) {
        is ModelError.RateLimited, is ModelError.Network -> true
        is ModelError.StreamCut, is ModelError.BadResponse -> streamFault(e)
        is ModelError.Server -> e.status in 500..599
        is ModelError.Proxy -> e.failure == ProxyFailure.Unreachable
        else -> false
    }

    /**
     * 这一次流式Reply本身坏了:途Interrupt开([ModelError.StreamCut]),or途Medium收到读不懂的Content([ModelError.BadResponse.inStream])。
     * Retry", "Use备援", "熔断都把这两种当同一类。
     */
    fun streamFault(e: Throwable): Boolean = e is ModelError.StreamCut || (e is ModelError.BadResponse && e.inStream)
}
