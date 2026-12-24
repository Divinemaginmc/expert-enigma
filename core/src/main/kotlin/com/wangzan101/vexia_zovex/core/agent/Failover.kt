package com.wangzan101.vexia_zovex.core.agent

import com.wangzan101.vexia_zovex.core.model.ModelError
import com.wangzan101.vexia_zovex.core.model.ModelErrors

/**
 * Main model链的切Use决策(Project 3):Main model这一步Error后,要不Change链Up的Next match", "Use哪一个。纯函数,便于单测。
 * 原则:错误出在这个ModelorAccount身Up(Key", "额度", "Model name", "没开通", "Not supportedTools", "套餐资格)Retry也没用,立刻Use;
 * 一时的故障(限流", "5xx", "网络", "流断or流里收到坏Content", "代理连不Up)先由 [RetryPolicy] 在同一个ModelUpRetry,
 * [ModelCaller.complete] Discard之后到这里,同样UseNext match。Content被拒", "整份Reply解析不了", "Thinking effort被拒不Use
 * (Use个Model多半一样;Context超长另有压缩处理),原样交出,ErrorSpeak法和None备援时一致。
 */
internal object Failover {
    /**
     * [e] 是链Up第 [fromIndex] 个ModelError的错误。BackNext match要试的Down标，不Use为 null。
     */
    fun nextIndex(e: ModelError, fromIndex: Int, chainSize: Int): Int? = when (e) {
        is ModelError.QuotaExceeded, is ModelError.Auth, is ModelError.IllegalHeader, is ModelError.ModelNotFound, is ModelError.ModelNotAvailable,
        is ModelError.ToolsUnsupported, is ModelError.SignInExpired, is ModelError.AccountPlanNotAllowed,
        is ModelError.ChatGptLimitReached, is ModelError.ChatGptNotEligible,
        is ModelError.RateLimited, is ModelError.Network, is ModelError.StreamCut,
        // 组CurrentNone人Ready/用尽:组内已经没法Use了,让链Up进Down一条
        is ModelError.GroupUnavailable, is ModelError.GroupExhausted,
        is ModelError.Server, is ModelError.Proxy ->
            (fromIndex + 1).takeIf { it < chainSize }
        // 流式途Medium读不懂的Content和流断开同一类(见 ModelErrors.streamFault);整份ReplyFormat不符的不Use
        is ModelError.BadResponse -> if (ModelErrors.streamFault(e)) (fromIndex + 1).takeIf { it < chainSize } else null
        else -> null
    }
}
