package com.wangzan101.vexia_zovex.voicecall

import com.wangzan101.vexia_zovex.core.frontdesk.DeskEvent
import com.wangzan101.vexia_zovex.core.frontdesk.DeskReport
import com.wangzan101.vexia_zovex.i18n.EnglishTexts
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** 通话页的错误/Until/Status文案映射:8+1 类错误", "5 种Until原因各占一条;RESUMED 超时落的 Ended(Background) 也有独立Speak法。 */
class VoiceCallCopyTest {

    @get:Rule val texts = EnglishTexts()

    @Test
    fun `每类错误各占一条文案`() {
        assertEquals("The voice credentials were rejected — check the setup", voiceCallErrorText(VoiceCallError.Auth))
        assertEquals("The selected voice model is unavailable — choose another model", voiceCallErrorText(VoiceCallError.ModelUnavailable))
        assertEquals("Connection timed out — try again", voiceCallErrorText(VoiceCallError.ConnectTimeout))
        assertEquals("The connection dropped", voiceCallErrorText(VoiceCallError.Disconnected))
        assertEquals("Too many requests — try again shortly", voiceCallErrorText(VoiceCallError.RateLimited))
        assertEquals("The voice service ran into an error", voiceCallErrorText(VoiceCallError.Provider))
        assertEquals("No sound from the microphone", voiceCallErrorText(VoiceCallError.MicSilent))
        assertEquals("Another app is using the audio channel", voiceCallErrorText(VoiceCallError.AudioFocus))
        assertEquals("Playback failed", voiceCallErrorText(VoiceCallError.Playback))
        assertEquals("A phone call is in progress — try again after it ends", voiceCallErrorText(VoiceCallError.Busy))
        assertEquals(VoiceCallError.entries.size, VoiceCallError.entries.map(::voiceCallErrorText).distinct().size)
    }

    @Test
    fun `每种Until原因各占一条文案`() {
        assertEquals("Call ended", voiceCallEndText(EndReason.Hangup))
        assertEquals("Ended from the notification", voiceCallEndText(EndReason.Notification))
        assertEquals("A phone call came in — call ended", voiceCallEndText(EndReason.IncomingCall))
        assertEquals("5 分钟None动静，Call ended", voiceCallEndText(EndReason.Idle, idleMinutes = 5))
        assertEquals("5 分钟None动静，Call ended", voiceCallStatusText(VoiceCallState.Ended(EndReason.Idle, idleMinutes = 5)))
        assertEquals("请回到 Vexia Zovex 再Resume", voiceCallEndText(EndReason.Background))
        assertEquals(EndReason.entries.size, EndReason.entries.map { voiceCallEndText(it, 5) }.distinct().size)
    }

    @Test
    fun `Running的Status词`() {
        assertEquals("Connecting…", voiceCallStatusText(VoiceCallState.Connecting))
        assertEquals("Checking the microphone…", voiceCallStatusText(VoiceCallState.MicCheck))
        assertEquals("Connected", voiceCallStatusText(VoiceCallState.Active(1_000L)))
        // 终态的Status词就是Until/错误文案
        assertEquals("Call ended", voiceCallStatusText(VoiceCallState.Ended(EndReason.Hangup)))
        assertEquals("Connection timed out — try again", voiceCallStatusText(VoiceCallState.Failed(VoiceCallError.ConnectTimeout, 1)))
    }

    @Test
    fun `前台汇报Speak成一句话,正文截到Up限`() {
        assertEquals("订日料那件，Done：七点两位", deskReportSpeech(DeskReport(DeskEvent.Succeeded("t1", "七点两位"), "订日料")))
        assertEquals("订日料那件，在问You：几点？", deskReportSpeech(DeskReport(DeskEvent.NeedsAnswer("t1", "几点？", null), "订日料")))
        // 只有通话里按协议帧截(1800 字);Chat和前台都不截
        val long = deskReportSpeech(DeskReport(DeskEvent.Succeeded("t1", "字".repeat(5_000)), "订日料"))
        assertTrue(long.length <= "订日料那件，".length + 1_800)
    }

    @Test
    fun `Type派单的结果回到本地`() {
        fun result(status: String) = buildJsonObject { put("status", status) }
        assertEquals("Working on it", typedDeskResult(result("started")))
        assertEquals("Working on it", typedDeskResult(result("queued")))
        assertEquals("Working on it", typedDeskResult(result("already_dispatched")))
        assertEquals("Could not finish it", typedDeskResult(result("failed")))
        assertEquals("Could not finish it", typedDeskResult(result("rejected")))
    }
}
