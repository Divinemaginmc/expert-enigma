package com.wangzan101.vexia_zovex.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class ModelFactsTest {
    @Test fun fillsOnlyWhatTheListLeftOut() {
        val filled = ModelFacts.fill("https://api.deepseek.com/", ListedModel("deepseek-flash", vision = false))
        assertEquals(1_048_576, filled.contextTokens)
        assertEquals(true, filled.toolCalls)
        // Providers列表Speak了的照用列表的
        assertEquals(false, filled.vision)
    }

    /** 百炼 Token Plan 用自己的Address,也能按Address补UpModel资料。 */
    @Test fun tokenPlanAddressHasItsOwnFacts() {
        val filled = ModelFacts.fill("https://token-plan.cn-beijing.maas.aliyuncs.com/compatible-mode/v1", ListedModel("qwen3.7-plus"))
        assertEquals(1_000_000, filled.contextTokens)
        assertEquals(true, filled.toolCalls)
    }

    @Test fun vendorPrefixAndUnknownModels() {
        assertEquals(1_000_000, ModelFacts.fill("https://api.anthropic.com", ListedModel("anthropic/claude-fable-5")).contextTokens)
        val unknown = ListedModel("not-a-real-model")
        assertSame(unknown, ModelFacts.fill("https://api.deepseek.com", unknown))
        val elsewhere = ListedModel("deepseek-flash")
        assertSame(elsewhere, ModelFacts.fill("https://example.com/v1", elsewhere))
    }

    /** 列不出Model的那几家:Built in资料里有这个Address就整份拿来当Model list;None的Address为 null。 */
    @Test fun listedGivesTheBuiltInModelsOfAnAddress() {
        val ark = ModelFacts.listed("https://ark.cn-beijing.volces.com/api/v3/")
        org.junit.Assert.assertTrue(!ark.isNullOrEmpty())
        org.junit.Assert.assertNull(ModelFacts.listed("https://relay.example.com/v1"))
    }
}
