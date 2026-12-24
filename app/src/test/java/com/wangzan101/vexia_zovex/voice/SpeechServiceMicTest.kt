package com.wangzan101.vexia_zovex.voice

import android.Manifest
import android.content.pm.PackageInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Speech inputServerSpeakNonePermissions时,缺Permissions的是谁:只有三样都Confirm才Speak是Speech inputServer。 */
class SpeechServiceMicTest {
    private val mic = Manifest.permission.RECORD_AUDIO
    private val granted = PackageInfo.REQUESTED_PERMISSION_GRANTED

    // 申请了没给", "申请了给了", "没申请", "读不全:分得清
    @Test fun readsTheRecordPermissionOfAnotherApp() {
        assertEquals(ServiceMic.Missing, SpeechServiceMic.of(arrayOf("a.b.OTHER", mic), intArrayOf(granted, 0)))
        assertEquals(ServiceMic.Granted, SpeechServiceMic.of(arrayOf("a.b.OTHER", mic), intArrayOf(0, granted)))
        // Mark里还有别的位(比如「永不过问」),只看「给了None」那一位
        assertEquals(ServiceMic.Granted, SpeechServiceMic.of(arrayOf(mic), intArrayOf(granted or 1)))
        assertEquals(ServiceMic.Missing, SpeechServiceMic.of(arrayOf(mic), intArrayOf(1)))
        assertEquals(ServiceMic.NotRequested, SpeechServiceMic.of(arrayOf("a.b.OTHER"), intArrayOf(granted)))
        assertEquals(ServiceMic.NotRequested, SpeechServiceMic.of(null, null))
        assertEquals(ServiceMic.NotRequested, SpeechServiceMic.of(emptyArray(), intArrayOf()))
        // 申请了,但Mark读不出来or对不Up:不DownConclusion
        assertEquals(ServiceMic.Unknown, SpeechServiceMic.of(arrayOf(mic), null))
        assertEquals(ServiceMic.Unknown, SpeechServiceMic.of(arrayOf("a.b.OTHER", mic), intArrayOf(granted)))
    }

    // 这次用的是哪个Server:点名的就是它;没点名的看系统设的Default;本机Speech input认不出来。不拿「登记的第一个」去猜
    @Test fun theServiceInUseIsTheNamedOneOrTheSystemDefaultNeverAGuess() {
        assertEquals("a.named", SpeechServiceMic.used("a.named", onDevice = false) { "a.default" })
        assertEquals("a.default", SpeechServiceMic.used(null, onDevice = false) { "a.default" })
        assertNull(SpeechServiceMic.used(null, onDevice = false) { null })
        assertNull(SpeechServiceMic.used(null, onDevice = true) { "a.default" })
        assertNull(SpeechServiceMic.used("a.named", onDevice = true) { "a.default" })
    }

    // 三样都Confirm才认定是Speech inputServer缺Permissions;有一样不Confirm就不Speak
    @Test fun onlyAConfirmedMissingPermissionNamesTheService() {
        val asked = mutableListOf<String>()
        fun missing(self: Boolean, pkg: String?, state: ServiceMic) =
            SpeechServiceMic.missing(self, pkg, { asked += it; state }, { "Name of $it" })
        assertEquals(SpeechServiceTarget("a.svc", "Name of a.svc"), missing(true, "a.svc", ServiceMic.Missing))
        // 它有Permissions", "没申请", "查不到:照原来的Speak法
        assertNull(missing(true, "a.svc", ServiceMic.Granted))
        assertNull(missing(true, "a.svc", ServiceMic.NotRequested))
        assertNull(missing(true, "a.svc", ServiceMic.Unknown))
        // 认不出是哪个Server:不查", "不Speak
        asked.clear()
        assertNull(missing(true, null, ServiceMic.Missing))
        assertNull(missing(true, " ", ServiceMic.Missing))
        // Vexia Zovex 自己就None录音Permissions:先解决自己的,不去Speak别人
        assertNull(missing(false, "a.svc", ServiceMic.Missing))
        assertEquals(emptyList<String>(), asked)
    }

    // Name是别的Apply自己起的:只留一行", "截短
    @Test fun theLabelIsFlattenedAndCapped() {
        assertEquals("系统 Voice 引擎", SpeechServiceMic.clean("  系统\nVoice\t 引擎 "))
        assertEquals(40, SpeechServiceMic.clean("长".repeat(200)).length)
        assertEquals(" ", SpeechServiceMic.clean(" \n "))
    }
}
