package com.wangzan101.vexia_zovex.core.cap.phone.skydive

import com.wangzan101.vexia_zovex.core.screen.visual.Shots
import com.wangzan101.vexia_zovex.core.tool.Args
import com.wangzan101.vexia_zovex.core.tool.EvidenceLog
import com.wangzan101.vexia_zovex.core.tool.FakeScreen
import com.wangzan101.vexia_zovex.core.tool.ToolConfig
import com.wangzan101.vexia_zovex.core.tool.ToolContext
import com.wangzan101.vexia_zovex.core.tool.ToolIndex
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.OkHttpClient
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SkydiveOperateTest {
    /** Sign in失效时给Model的那句指路:Skydive 页在Chat页RightUp角的 ⋯ Menu里,Settings里None入口。 */
    @Test fun signInNeededHintPointsToTheChatMenu() = runBlocking {
        val port = object : SkydivePort {
            override val http = OkHttpClient()
            override suspend fun credentials(fresh: Boolean): SkydiveCredentials = throw SkydiveSignInNeeded("token http_401")
            override suspend fun open(): SkydiveLink = throw AssertionError("must not open a session")
        }
        val capability = SkydiveCapability(port, FakeScreen())
        val ctx = ToolContext(
            ToolConfig(false, null, false, null, false, false, null, null, null, null, null),
            EvidenceLog(), ToolIndex(capability.tools()), null, Shots(),
        )
        capability.onTaskStart(ctx)
        val tool = capability.tools().single()
        val r = tool.execute(Args(tool.def, buildJsonObject { put("goal", "open settings") }), ctx)
        val next = r.content["next"]!!.jsonPrimitive.content
        // Chat页RightUp角的 ⋯ Menu →「Skydive live control」→ Sign in with ChatGPT
        assertTrue(next, next.contains("⋯") && next.contains("chat"))
        assertFalse(next, next.contains("Settings ›"))
    }
}
