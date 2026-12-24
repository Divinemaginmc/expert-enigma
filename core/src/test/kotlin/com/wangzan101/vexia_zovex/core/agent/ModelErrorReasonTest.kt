package com.wangzan101.vexia_zovex.core.agent

import com.wangzan101.vexia_zovex.core.model.ModelError
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelErrorReasonTest {
    @Test fun rateLimitHasStableFailureCode() {
        val failure = StopRules.modelFailed(ModelError.RateLimited(null))
        assertEquals(FailKind.Model, failure.kind)
        assertEquals(FailureCode.ModelRateLimited, failure.code)
        assertEquals(FailureCode.Network, StopRules.modelFailed(ModelError.Network()).code)
    }

    /** 找不到Model:知道Model name时Speak清是哪个", "去哪Change", "Model nameLarge概长什么样;不知道时退回一般的Speak法。 */
    @Test fun modelNotFoundNamesTheModel() {
        assertEquals(
            "Model「gemini」在这个Providers那里不存在。Set up › Model,检查Model name(要填完整的Model ID,比如 Gemini 的Model name类似 gemini-flash-latest)orSwitch对应的预设。",
            StopRules.modelFailed(ModelError.ModelNotFound("gemini")).reason,
        )
        assertEquals("找不到该Model,Check the model name and Base URL in Settings › Model.", StopRules.modelFailed(ModelError.ModelNotFound()).reason)
        assertEquals("找不到Model「gemini」", ModelError.ModelNotFound("gemini").message)
    }

    /** 404 也可能是网关", "Medium转Server在Speak别的:有原话时照原话Speak", "不断定Model不存在,句末的点不重复;None原话时和Up面一样。 */
    @Test fun modelNotFoundCarriesWhatTheServerSaid() {
        assertEquals(
            "CallsModel「group/rpa」时Server端Reply：none of group/rpa's models is ready。可能是Model name不对，or者Server那边暂时Unavailable。" +
                "Set up › Model,检查Model name(要填完整的Model ID,比如 Gemini 的Model name类似 gemini-flash-latest)orSwitch对应的预设。",
            StopRules.modelFailed(ModelError.ModelNotFound("group/rpa", "none of group/rpa's models is ready")).reason,
        )
        assertEquals(
            "Server端Reply：The model `x` does not exist。可能是Model name不对，or者Server那边暂时Unavailable。Check the model name and Base URL in Settings › Model.",
            StopRules.modelFailed(ModelError.ModelNotFound(" ", "The model `x` does not exist.")).reason,
        )
        val said = StopRules.modelFailed(ModelError.ModelNotFound("m", "gone")).reason
        assertFalse(said.contains("不存在"))
    }

    /** 引在句Medium的Server端原话,三种带原话的Error都只去掉末尾一个句号;截短的省略号不动。 */
    @Test fun quotedServerTextDropsOneTrailingPeriod() {
        fun reasons(detail: String) = listOf(
            StopRules.modelFailed(ModelError.ModelNotFound("m", detail)).reason,
            StopRules.modelFailed(ModelError.ChatGptNotEligible(detail)).reason,
            StopRules.modelFailed(ModelError.AccountPlanNotAllowed("ChatGPT", detail)).reason,
        )
        reasons("Not allowed.").forEach { assertTrue(it, it.contains("Not allowed。") && !it.contains("Not allowed.")) }
        reasons("不Allow。").forEach { assertTrue(it, it.contains("不Allow。") && !it.contains("不Allow。。")) }
        reasons("Not allowed").forEach { assertTrue(it, it.contains("Not allowed。")) }
        reasons("Too long…").forEach { assertTrue(it, it.contains("Too long…。")) }
        reasons("Wait...").forEach { assertTrue(it, it.contains("Wait...。")) }
    }

    /** 这个Account用不了的Model", "Not supportedTools的Model:Speak清是哪个", "去哪Use,or到ProvidersBackground开通。 */
    @Test fun modelNotAvailableNamesTheModel() {
        assertEquals(
            "Model「qwen-max」这个Account没开通or没Permissions用。Set up › ModelNew codeModel，or到ProvidersBackground开通。",
            StopRules.modelFailed(ModelError.ModelNotAvailable("qwen-max", "not activated")).reason,
        )
        assertEquals(
            "Model「gemma」Not supportedCallsTools,Vexia Zovex 干活要靠Tools。Set up › ModelNew code会CallsTools的Model。",
            StopRules.modelFailed(ModelError.ToolsUnsupported("gemma")).reason,
        )
    }

    /** Thinking effort被Server端Refuse时保留参数错误并指向档位Settings,不再误报 Base URL orAPI type类型。 */
    @Test fun rejectedReasoningEffortPointsToTheActualSetting() {
        val detail = "Invalid value: 'ultra'. Supported values are: 'none', 'minimal', 'low', 'medium', 'high', 'xhigh', and 'max'."
        val reason = StopRules.modelFailed(ModelError.ReasoningEffortRejected(detail)).reason
        assertTrue(reason.contains(detail.dropLast(1)))
        assertTrue(reason.contains("Thinking effortChange为Default"))
        assertFalse(reason.contains("Base URL"))
        assertFalse(reason.contains("API type类型"))
    }

    /** 整条链Error:主Messages是Main model的错误,后面附每个Model的Status码与一行摘要(MK-1 第 2 批)。 */
    @Test fun chainFailedLeadsWithPrimaryAndListsTrail() {
        val primary = ModelError.RateLimited(null)
        val e = ModelError.ChainFailed(primary, listOf("inferx-main" to primary, "gemini-backup" to ModelError.Server(400)))
        val reason = StopRules.modelFailed(e).reason
        assertTrue(reason.startsWith(userReason(primary)))
        assertTrue(reason.contains("「inferx-main」 HTTP 429"))
        assertTrue(reason.contains("「gemini-backup」 HTTP 400"))
    }

    /** 断流有自己的Speak法", "不提 Base URL;真的解析不了(Format对不Up)才Notes检查 Base URL 和API type类型。 */
    @Test fun serverErrorIncludesQuotedDetailWhenPresentAndOmitsWhenBlank() {
        val withDetail = userReason(ModelError.Server(400, "Invalid schema: Pointer '/\$defs/Filter' does not exist."))
        assertTrue(withDetail.contains("HTTP 400: Invalid schema: Pointer '/\$defs/Filter' does not exist"))
        assertFalse(withDetail.contains("does not exist.)"))

        assertEquals("ModelServerError(HTTP 500),请稍后再试。", userReason(ModelError.Server(500, null)))
        assertEquals("ModelServerError(HTTP 502),请稍后再试。", userReason(ModelError.Server(502, "   ")))
        assertEquals("ModelServerError(HTTP 502),请稍后再试。", userReason(ModelError.Server(502, "<html><body>502 Bad Gateway</body></html>")))

        val redacted = userReason(ModelError.Server(400, "Invalid key sk-1234567890abcdef123456 or Bearer secretToken123456"))
        assertFalse(redacted.contains("sk-1234567890abcdef123456"))
        assertFalse(redacted.contains("secretToken123456"))
        assertTrue(redacted.contains("***"))
    }

    @Test fun streamCutIsNotBlamedOnConfiguration() {
        val cut = StopRules.modelFailed(ModelError.StreamCut()).reason
        assertTrue(cut.contains("Connection就在Up游被断开了"))
        assertTrue(cut.contains("Retry后"))
        assertFalse(cut.contains("Base URL"))
        assertFalse(cut.contains("API type类型"))
        assertTrue(StopRules.modelFailed(ModelError.BadResponse("流式响应不是合法 JSON")).reason.contains("请检查 Base URL 和API type类型是否匹配"))
    }

    /** 界面装了翻译后,core 产出的ErrorSpeak明按Error码取界面文案;码和参数原样带着。 */
    @Test fun installedTranslationRendersEveryStopRule() {
        try {
            FailureTexts.localized = { "L:$it" }
            assertEquals("L:${FailureCode.StepLimit(5)}", StopRules.stepLimit(5).reason)
            assertEquals(FailureCode.NoAnswer, StopRules.noAnswer().code)
            assertTrue(StopRules.modelFailed(ModelError.Server(502)).reason.startsWith("L:Server"))
            assertTrue(StopRules.modelFailed(IllegalStateException("x")).code is FailureCode.ModelException)
        } finally {
            FailureTexts.localized = null
        }
    }
}

private fun userReason(e: ModelError): String = FailureTexts.text(FailureCode.of(e))
